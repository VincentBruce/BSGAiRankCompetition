package com.bsgai.clickhouseops.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialAuditAction;
import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;
import com.bsgai.clickhouseops.model.credential.CredentialAuditResult;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialAuditLogRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import com.bsgai.clickhouseops.support.MySqlContainerSupport;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CredentialRepositoryContractTest extends MySqlContainerSupport {

    @Autowired
    private ClusterRepository clusterRepository;

    @Autowired
    private CredentialRepository credentialRepository;

    @Autowired
    private CredentialAuditLogRepository auditLogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void schemaContainsCredentialTablesWithoutPasswordLikeColumnsOrPhysicalForeignKeys() {
        assertThat(tableNames()).contains("credentials", "credential_audit_logs");
        assertThat(columnNames("credentials"))
                .contains(
                        "cluster_id",
                        "username",
                        "secret_namespace",
                        "secret_name",
                        "secret_key",
                        "last_viewed_at",
                        "last_copied_at",
                        "last_reset_at")
                .noneMatch(column -> column.contains("password"))
                .noneMatch(column -> column.contains("hash"))
                .noneMatch(column -> column.contains("cipher"));
        assertThat(columnNames("credential_audit_logs"))
                .noneMatch(column -> column.contains("password"))
                .noneMatch(column -> column.contains("hash"))
                .noneMatch(column -> column.contains("cipher"));
        assertThat(foreignKeyCount("credentials")).isZero();
        assertThat(foreignKeyCount("credential_audit_logs")).isZero();
    }

    @Test
    void credentialRepositoryLocksActiveParentAndEnforcesUniqueClusterAndStatusTransitions() {
        Cluster cluster = cluster("cluster-credential-" + suffix(), ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(cluster);
        Credential credential = credential("credential-a", cluster.id(), CredentialStatus.ACTIVE);

        credentialRepository.insert(credential);

        assertThat(credentialRepository.findByClusterId(cluster.id())).hasValue(credential);
        assertThatThrownBy(() -> credentialRepository.insert(credential("credential-b", cluster.id(), CredentialStatus.ACTIVE)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> credentialRepository.insert(credential("credential-missing", "missing-cluster", CredentialStatus.ACTIVE)))
                .isInstanceOf(RepositoryIntegrityException.class);

        assertThat(credentialRepository.transitionStatus(
                        credential.id(), CredentialStatus.ACTIVE, CredentialStatus.RESETTING, at(10)))
                .isTrue();
        assertThat(credentialRepository.transitionStatus(
                        credential.id(), CredentialStatus.ACTIVE, CredentialStatus.OUT_OF_SYNC, at(11)))
                .isFalse();
        assertThat(credentialRepository.transitionStatus(
                        credential.id(), CredentialStatus.RESETTING, CredentialStatus.ACTIVE, at(12)))
                .isTrue();

        clusterRepository.softDelete(cluster.id(), at(20));
        assertThatThrownBy(() -> credentialRepository.insert(credential("credential-deleted", cluster.id(), CredentialStatus.ACTIVE)))
                .isInstanceOf(RepositoryIntegrityException.class);
    }

    @Test
    void credentialSchemaRejectsInvalidEnumsAndAuditMessagesRejectSensitiveMaterial() {
        Cluster cluster = cluster("cluster-credential-enum-" + suffix(), ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(cluster);
        Credential credential = credential("credential-enum", cluster.id(), CredentialStatus.ACTIVE);
        credentialRepository.insert(credential);

        assertThatThrownBy(() -> insertCredentialWithStatus(cluster.id(), "BROKEN"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertAudit(cluster.id(), credential.id(), "BROKEN", "SUCCEEDED"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertAudit(cluster.id(), credential.id(), "VIEW", "BROKEN"))
                .isInstanceOf(DataAccessException.class);

        assertThatThrownBy(() -> auditLogRepository.insert(audit(
                        "audit-sensitive",
                        cluster.id(),
                        credential.id(),
                        CredentialAuditAction.VIEW,
                        CredentialAuditResult.FAILED,
                        "raw password should not persist")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void auditLogsAreReturnedNewestFirstAndNeverExposeCredentialValues() {
        Cluster cluster = cluster("cluster-audit-" + suffix(), ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(cluster);
        Credential credential = credential("credential-audit", cluster.id(), CredentialStatus.ACTIVE);
        credentialRepository.insert(credential);

        auditLogRepository.insert(audit(
                "audit-old",
                cluster.id(),
                credential.id(),
                CredentialAuditAction.VIEW,
                CredentialAuditResult.SUCCEEDED,
                null,
                at(10)));
        auditLogRepository.insert(audit(
                "audit-new",
                cluster.id(),
                credential.id(),
                CredentialAuditAction.RESET_FAILED,
                CredentialAuditResult.FAILED,
                "SQL_CONFIG_USER_READONLY",
                at(20)));

        List<CredentialAuditLog> audits = auditLogRepository.findByClusterId(cluster.id());

        assertThat(audits).extracting(CredentialAuditLog::id).containsExactly("audit-new", "audit-old");
        assertThat(audits.toString())
                .doesNotContain("runtime-credential-value")
                .doesNotContain("jdbc:clickhouse://admin")
                .doesNotContain("ALTER USER");
    }

    private List<String> tableNames() {
        return jdbcTemplate.queryForList(
                """
                select table_name
                from information_schema.tables
                where table_schema = database()
                """,
                String.class);
    }

    private List<String> columnNames(String tableName) {
        return jdbcTemplate.queryForList(
                """
                select column_name
                from information_schema.columns
                where table_schema = database()
                  and table_name = ?
                order by ordinal_position
                """,
                String.class,
                tableName);
    }

    private int foreignKeyCount(String tableName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from information_schema.table_constraints
                where table_schema = database()
                  and table_name = ?
                  and constraint_type = 'FOREIGN KEY'
                """,
                Integer.class,
                tableName);
        return count == null ? 0 : count;
    }

    private void insertCredentialWithStatus(String clusterId, String status) {
        jdbcTemplate.update(
                """
                insert into credentials (
                    id, cluster_id, username, secret_namespace, secret_name, secret_key,
                    status, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                "credential-invalid-" + suffix(),
                clusterId,
                "admin",
                "analytics",
                "ch-credentials",
                "password",
                status,
                at(0),
                at(0));
    }

    private void insertAudit(String clusterId, String credentialId, String action, String result) {
        jdbcTemplate.update(
                """
                insert into credential_audit_logs (
                    id, cluster_id, credential_id, action, result, actor, message, created_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                "audit-invalid-" + suffix(),
                clusterId,
                credentialId,
                action,
                result,
                "system-admin",
                null,
                at(0));
    }

    private Cluster cluster(String id, ClusterLifecyclePhase phase) {
        return new Cluster(
                id,
                "ch-" + suffix(),
                "analytics",
                "26.3.9.8",
                2,
                3,
                "2",
                "4Gi",
                "100Gi",
                null,
                true,
                phase,
                at(0),
                at(0),
                null);
    }

    private Credential credential(String id, String clusterId, CredentialStatus status) {
        return new Credential(
                id,
                clusterId,
                "admin",
                "analytics",
                "ch-credentials",
                "password",
                status,
                null,
                null,
                null,
                at(0),
                at(0));
    }

    private CredentialAuditLog audit(
            String id,
            String clusterId,
            String credentialId,
            CredentialAuditAction action,
            CredentialAuditResult result,
            String message) {
        return audit(id, clusterId, credentialId, action, result, message, at(0));
    }

    private CredentialAuditLog audit(
            String id,
            String clusterId,
            String credentialId,
            CredentialAuditAction action,
            CredentialAuditResult result,
            String message,
            LocalDateTime createdAt) {
        return new CredentialAuditLog(id, clusterId, credentialId, action, result, "system-admin", message, createdAt);
    }

    private LocalDateTime at(int seconds) {
        return LocalDateTime.of(2026, 6, 5, 10, 30, seconds);
    }

    private String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
