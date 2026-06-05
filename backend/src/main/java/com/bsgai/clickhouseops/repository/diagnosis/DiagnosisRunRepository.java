package com.bsgai.clickhouseops.repository.diagnosis;

import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRun;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict;
import com.bsgai.clickhouseops.repository.support.JdbcJson;
import com.bsgai.clickhouseops.repository.support.JdbcValues;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import com.bsgai.clickhouseops.repository.support.RepositorySensitiveDataGuard;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
public class DiagnosisRunRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RowMapper<DiagnosisRun> runRowMapper;

    public DiagnosisRunRepository(NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.runRowMapper = this::mapRun;
    }

    @Transactional
    public void insert(DiagnosisRun run) {
        RepositorySensitiveDataGuard.rejectJson("summary_json", run.summaryJson());
        lockExistingActiveCluster(run.clusterId());
        jdbcTemplate.update(
                """
                insert into diagnosis_runs (
                    id, cluster_id, task_id, status, verdict, summary_json,
                    started_at, finished_at, created_at, updated_at
                ) values (
                    :id, :clusterId, :taskId, :status, :verdict, :summaryJson,
                    :startedAt, :finishedAt, :createdAt, :updatedAt
                )
                """,
                new MapSqlParameterSource()
                        .addValue("id", run.id())
                        .addValue("clusterId", run.clusterId())
                        .addValue("taskId", run.taskId())
                        .addValue("status", run.status().name())
                        .addValue("verdict", run.verdict() == null ? null : run.verdict().name())
                        .addValue("summaryJson", nullableJson("summary_json", run.summaryJson()))
                        .addValue("startedAt", run.startedAt())
                        .addValue("finishedAt", run.finishedAt())
                        .addValue("createdAt", run.createdAt())
                        .addValue("updatedAt", run.updatedAt()));
    }

    public Optional<DiagnosisRun> findById(String id) {
        return single(jdbcTemplate.query(
                """
                select id, cluster_id, task_id, status, verdict, summary_json,
                       started_at, finished_at, created_at, updated_at
                from diagnosis_runs
                where id = :id
                """,
                Map.of("id", id),
                runRowMapper));
    }

    public Optional<DiagnosisRun> findByTaskId(String taskId) {
        return single(jdbcTemplate.query(
                """
                select id, cluster_id, task_id, status, verdict, summary_json,
                       started_at, finished_at, created_at, updated_at
                from diagnosis_runs
                where task_id = :taskId
                """,
                Map.of("taskId", taskId),
                runRowMapper));
    }

    public Optional<DiagnosisRun> findActiveByClusterId(String clusterId) {
        return single(jdbcTemplate.query(
                """
                select id, cluster_id, task_id, status, verdict, summary_json,
                       started_at, finished_at, created_at, updated_at
                from diagnosis_runs
                where cluster_id = :clusterId
                  and status in ('PENDING', 'RUNNING')
                order by created_at asc, id asc
                limit 1
                """,
                Map.of("clusterId", clusterId),
                runRowMapper));
    }

    public List<DiagnosisRun> findActiveRuns() {
        return jdbcTemplate.query(
                """
                select id, cluster_id, task_id, status, verdict, summary_json,
                       started_at, finished_at, created_at, updated_at
                from diagnosis_runs
                where status in ('PENDING', 'RUNNING')
                order by created_at asc, id asc
                """,
                runRowMapper);
    }

    public DiagnosisRunPage findPageByClusterId(String clusterId, int page, int size) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("clusterId", clusterId)
                .addValue("limit", size)
                .addValue("offset", (page - 1) * size);
        List<DiagnosisRun> items = jdbcTemplate.query(
                """
                select id, cluster_id, task_id, status, verdict, summary_json,
                       started_at, finished_at, created_at, updated_at
                from diagnosis_runs
                where cluster_id = :clusterId
                order by created_at desc, id desc
                limit :limit offset :offset
                """,
                parameters,
                runRowMapper);
        Long total = jdbcTemplate.queryForObject(
                """
                select count(*)
                from diagnosis_runs
                where cluster_id = :clusterId
                """,
                parameters,
                Long.class);
        return new DiagnosisRunPage(items, total == null ? 0 : total);
    }

    @Transactional
    public boolean markRunning(String id, LocalDateTime now) {
        int updatedRows = jdbcTemplate.update(
                """
                update diagnosis_runs
                set status = 'RUNNING',
                    started_at = case when started_at is null then :now else started_at end,
                    updated_at = :now
                where id = :id
                  and status = 'PENDING'
                """,
                Map.of("id", id, "now", now));
        return updatedRows == 1;
    }

    @Transactional
    public boolean markTerminal(
            String id,
            DiagnosisRunStatus expectedStatus,
            DiagnosisRunStatus targetStatus,
            DiagnosisVerdict verdict,
            JsonNode summaryJson,
            LocalDateTime now) {
        RepositorySensitiveDataGuard.rejectJson("summary_json", summaryJson);
        int updatedRows = jdbcTemplate.update(
                """
                update diagnosis_runs
                set status = :targetStatus,
                    verdict = :verdict,
                    summary_json = :summaryJson,
                    finished_at = case when finished_at is null then :now else finished_at end,
                    updated_at = :now
                where id = :id
                  and status = :expectedStatus
                """,
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("expectedStatus", expectedStatus.name())
                        .addValue("targetStatus", targetStatus.name())
                        .addValue("verdict", verdict == null ? null : verdict.name())
                        .addValue("summaryJson", nullableJson("summary_json", summaryJson))
                        .addValue("now", now));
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

    private String nullableJson(String columnName, JsonNode value) {
        return value == null ? null : JdbcJson.write(objectMapper, columnName, value);
    }

    private Optional<DiagnosisRun> single(List<DiagnosisRun> runs) {
        return runs.stream().findFirst();
    }

    private DiagnosisRun mapRun(ResultSet resultSet, int rowNumber) throws SQLException {
        String verdict = resultSet.getString("verdict");
        return new DiagnosisRun(
                resultSet.getString("id"),
                resultSet.getString("cluster_id"),
                resultSet.getString("task_id"),
                DiagnosisRunStatus.valueOf(resultSet.getString("status")),
                verdict == null ? null : DiagnosisVerdict.valueOf(verdict),
                JdbcJson.read(objectMapper, "summary_json", resultSet.getString("summary_json")),
                JdbcValues.nullableLocalDateTime(resultSet, "started_at"),
                JdbcValues.nullableLocalDateTime(resultSet, "finished_at"),
                JdbcValues.localDateTime(resultSet, "created_at"),
                JdbcValues.localDateTime(resultSet, "updated_at"));
    }
}
