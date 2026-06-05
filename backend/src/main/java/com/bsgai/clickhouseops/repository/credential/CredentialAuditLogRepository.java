package com.bsgai.clickhouseops.repository.credential;

import com.bsgai.clickhouseops.model.credential.CredentialAuditAction;
import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;
import com.bsgai.clickhouseops.model.credential.CredentialAuditResult;
import com.bsgai.clickhouseops.repository.support.JdbcValues;
import com.bsgai.clickhouseops.repository.support.RepositorySensitiveDataGuard;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CredentialAuditLogRepository {

    private static final RowMapper<CredentialAuditLog> AUDIT_ROW_MAPPER = CredentialAuditLogRepository::mapAuditLog;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public CredentialAuditLogRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(CredentialAuditLog auditLog) {
        RepositorySensitiveDataGuard.rejectFailureReason("message", auditLog.message());
        jdbcTemplate.update(
                """
                insert into credential_audit_logs (
                    id, cluster_id, credential_id, action, result, actor, message, created_at
                ) values (
                    :id, :clusterId, :credentialId, :action, :result, :actor, :message, :createdAt
                )
                """,
                new MapSqlParameterSource()
                        .addValue("id", auditLog.id())
                        .addValue("clusterId", auditLog.clusterId())
                        .addValue("credentialId", auditLog.credentialId())
                        .addValue("action", auditLog.action().name())
                        .addValue("result", auditLog.result().name())
                        .addValue("actor", auditLog.actor())
                        .addValue("message", auditLog.message())
                        .addValue("createdAt", auditLog.createdAt()));
    }

    public List<CredentialAuditLog> findByClusterId(String clusterId) {
        return jdbcTemplate.query(
                """
                select id, cluster_id, credential_id, action, result, actor, message, created_at
                from credential_audit_logs
                where cluster_id = :clusterId
                order by created_at desc, id desc
                """,
                Map.of("clusterId", clusterId),
                AUDIT_ROW_MAPPER);
    }

    private static CredentialAuditLog mapAuditLog(ResultSet resultSet, int rowNumber) throws SQLException {
        return new CredentialAuditLog(
                resultSet.getString("id"),
                resultSet.getString("cluster_id"),
                resultSet.getString("credential_id"),
                CredentialAuditAction.valueOf(resultSet.getString("action")),
                CredentialAuditResult.valueOf(resultSet.getString("result")),
                resultSet.getString("actor"),
                resultSet.getString("message"),
                JdbcValues.localDateTime(resultSet, "created_at"));
    }
}
