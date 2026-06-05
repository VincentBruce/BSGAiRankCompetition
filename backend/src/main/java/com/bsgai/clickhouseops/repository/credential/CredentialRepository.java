package com.bsgai.clickhouseops.repository.credential;

import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.repository.support.JdbcValues;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CredentialRepository {

    private static final RowMapper<Credential> CREDENTIAL_ROW_MAPPER = CredentialRepository::mapCredential;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public CredentialRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public void insert(Credential credential) {
        lockExistingActiveCluster(credential.clusterId());
        jdbcTemplate.update(
                """
                insert into credentials (
                    id, cluster_id, username, secret_namespace, secret_name, secret_key,
                    status, last_viewed_at, last_copied_at, last_reset_at, created_at, updated_at
                ) values (
                    :id, :clusterId, :username, :secretNamespace, :secretName, :secretKey,
                    :status, :lastViewedAt, :lastCopiedAt, :lastResetAt, :createdAt, :updatedAt
                )
                """,
                new MapSqlParameterSource()
                        .addValue("id", credential.id())
                        .addValue("clusterId", credential.clusterId())
                        .addValue("username", credential.username())
                        .addValue("secretNamespace", credential.secretNamespace())
                        .addValue("secretName", credential.secretName())
                        .addValue("secretKey", credential.secretKey())
                        .addValue("status", credential.status().name())
                        .addValue("lastViewedAt", credential.lastViewedAt())
                        .addValue("lastCopiedAt", credential.lastCopiedAt())
                        .addValue("lastResetAt", credential.lastResetAt())
                        .addValue("createdAt", credential.createdAt())
                        .addValue("updatedAt", credential.updatedAt()));
    }

    public Optional<Credential> findByClusterId(String clusterId) {
        return single(jdbcTemplate.query(
                """
                select id, cluster_id, username, secret_namespace, secret_name, secret_key,
                       status, last_viewed_at, last_copied_at, last_reset_at, created_at, updated_at
                from credentials
                where cluster_id = :clusterId
                """,
                Map.of("clusterId", clusterId),
                CREDENTIAL_ROW_MAPPER));
    }

    public List<Credential> findByStatus(CredentialStatus status) {
        return jdbcTemplate.query(
                """
                select id, cluster_id, username, secret_namespace, secret_name, secret_key,
                       status, last_viewed_at, last_copied_at, last_reset_at, created_at, updated_at
                from credentials
                where status = :status
                order by updated_at, id
                """,
                Map.of("status", status.name()),
                CREDENTIAL_ROW_MAPPER);
    }

    @Transactional
    public boolean updateLastViewedAt(String id, LocalDateTime now) {
        return updateTimestamp(id, "last_viewed_at", now);
    }

    @Transactional
    public boolean updateLastCopiedAt(String id, LocalDateTime now) {
        return updateTimestamp(id, "last_copied_at", now);
    }

    @Transactional
    public boolean transitionStatus(
            String id,
            CredentialStatus expectedStatus,
            CredentialStatus targetStatus,
            LocalDateTime now) {
        int updatedRows = jdbcTemplate.update(
                """
                update credentials
                set status = :targetStatus,
                    updated_at = :updatedAt
                where id = :id
                  and status = :expectedStatus
                """,
                Map.of(
                        "id", id,
                        "expectedStatus", expectedStatus.name(),
                        "targetStatus", targetStatus.name(),
                        "updatedAt", now));
        return updatedRows == 1;
    }

    @Transactional
    public boolean markResetSucceeded(String id, LocalDateTime now) {
        int updatedRows = jdbcTemplate.update(
                """
                update credentials
                set status = 'ACTIVE',
                    last_reset_at = :now,
                    updated_at = :now
                where id = :id
                  and status = 'RESETTING'
                """,
                Map.of("id", id, "now", now));
        return updatedRows == 1;
    }

    private boolean updateTimestamp(String id, String columnName, LocalDateTime now) {
        int updatedRows = jdbcTemplate.update(
                """
                update credentials
                set %s = :now,
                    updated_at = :now
                where id = :id
                """.formatted(columnName),
                Map.of("id", id, "now", now));
        return updatedRows == 1;
    }

    private void lockExistingActiveCluster(String clusterId) {
        List<String> deletedMarkers = jdbcTemplate.query(
                """
                select case when deleted_at is null then 'ACTIVE' else 'DELETED' end as deleted_marker
                from clusters
                where id = :clusterId
                for update
                """,
                Map.of("clusterId", clusterId),
                (resultSet, rowNumber) -> resultSet.getString("deleted_marker"));
        if (deletedMarkers.isEmpty()) {
            throw new RepositoryIntegrityException("Cluster does not exist: " + clusterId);
        }
        if ("DELETED".equals(deletedMarkers.getFirst())) {
            throw new RepositoryIntegrityException("Cluster has been deleted: " + clusterId);
        }
    }

    private static Optional<Credential> single(List<Credential> credentials) {
        return credentials.stream().findFirst();
    }

    private static Credential mapCredential(ResultSet resultSet, int rowNumber) throws SQLException {
        return new Credential(
                resultSet.getString("id"),
                resultSet.getString("cluster_id"),
                resultSet.getString("username"),
                resultSet.getString("secret_namespace"),
                resultSet.getString("secret_name"),
                resultSet.getString("secret_key"),
                CredentialStatus.valueOf(resultSet.getString("status")),
                JdbcValues.nullableLocalDateTime(resultSet, "last_viewed_at"),
                JdbcValues.nullableLocalDateTime(resultSet, "last_copied_at"),
                JdbcValues.nullableLocalDateTime(resultSet, "last_reset_at"),
                JdbcValues.localDateTime(resultSet, "created_at"),
                JdbcValues.localDateTime(resultSet, "updated_at"));
    }
}
