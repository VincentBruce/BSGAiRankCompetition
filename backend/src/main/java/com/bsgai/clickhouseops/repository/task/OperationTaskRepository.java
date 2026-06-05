package com.bsgai.clickhouseops.repository.task;

import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.support.JdbcJson;
import com.bsgai.clickhouseops.repository.support.JdbcValues;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import com.bsgai.clickhouseops.repository.support.RepositorySensitiveDataGuard;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
public class OperationTaskRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RowMapper<OperationTask> taskRowMapper;

    public OperationTaskRepository(NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.taskRowMapper = this::mapTask;
    }

    @Transactional
    public void insert(OperationTask task) {
        RepositorySensitiveDataGuard.rejectFailureReason("failure_reason", task.failureReason());
        RepositorySensitiveDataGuard.rejectJson("params", task.params());
        lockExistingActiveCluster(task.clusterId());
        jdbcTemplate.update(
                """
                insert into operation_tasks (
                    id, cluster_id, type, status, failure_reason, params,
                    deadline, started_at, finished_at, created_at
                ) values (
                    :id, :clusterId, :type, :status, :failureReason, :params,
                    :deadline, :startedAt, :finishedAt, :createdAt
                )
                """,
                new MapSqlParameterSource()
                        .addValue("id", task.id())
                        .addValue("clusterId", task.clusterId())
                        .addValue("type", task.type().name())
                        .addValue("status", task.status().name())
                        .addValue("failureReason", task.failureReason())
                        .addValue("params", JdbcJson.write(objectMapper, "params", task.params()))
                        .addValue("deadline", task.deadline())
                        .addValue("startedAt", task.startedAt())
                        .addValue("finishedAt", task.finishedAt())
                        .addValue("createdAt", task.createdAt()));
    }

    public Optional<OperationTask> findById(String id) {
        return single(jdbcTemplate.query(
                """
                select id, cluster_id, type, status, failure_reason, params,
                       deadline, started_at, finished_at, created_at
                from operation_tasks
                where id = :id
                """,
                Map.of("id", id),
                taskRowMapper));
    }

    public Optional<OperationTask> findLatestByClusterId(String clusterId) {
        return single(jdbcTemplate.query(
                """
                select id, cluster_id, type, status, failure_reason, params,
                       deadline, started_at, finished_at, created_at
                from operation_tasks
                where cluster_id = :clusterId
                order by created_at desc, id desc
                limit 1
                """,
                Map.of("clusterId", clusterId),
                taskRowMapper));
    }

    public OperationTaskPage findPage(
            String clusterId,
            OperationTaskType type,
            OperationTaskStatus status,
            int page,
            int size) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("limit", size)
                .addValue("offset", (page - 1) * size);
        String whereClause = pageWhereClause(clusterId, type, status, parameters);
        List<OperationTask> items = jdbcTemplate.query(
                """
                select id, cluster_id, type, status, failure_reason, params,
                       deadline, started_at, finished_at, created_at
                from operation_tasks
                %s
                order by created_at desc, id desc
                limit :limit offset :offset
                """.formatted(whereClause),
                parameters,
                taskRowMapper);
        Long total = jdbcTemplate.queryForObject(
                """
                select count(*)
                from operation_tasks
                %s
                """.formatted(whereClause),
                parameters,
                Long.class);
        return new OperationTaskPage(items, total == null ? 0 : total);
    }

    public Map<String, OperationTask> findLatestByClusterIds(List<String> clusterIds) {
        if (clusterIds.isEmpty()) {
            return Map.of();
        }
        List<OperationTask> tasks = jdbcTemplate.query(
                """
                select id, cluster_id, type, status, failure_reason, params,
                       deadline, started_at, finished_at, created_at
                from (
                    select operation_tasks.*,
                           row_number() over (partition by cluster_id order by created_at desc, id desc) as rn
                    from operation_tasks
                    where cluster_id in (:clusterIds)
                ) ranked_tasks
                where rn = 1
                order by cluster_id
                """,
                Map.of("clusterIds", clusterIds),
                taskRowMapper);
        Map<String, OperationTask> result = new LinkedHashMap<>();
        tasks.forEach(task -> result.put(task.clusterId(), task));
        return result;
    }

    public Optional<OperationTask> findActiveByClusterId(String clusterId) {
        return single(jdbcTemplate.query(
                """
                select id, cluster_id, type, status, failure_reason, params,
                       deadline, started_at, finished_at, created_at
                from operation_tasks
                where cluster_id = :clusterId
                  and status in ('PENDING', 'RUNNING')
                order by created_at, id
                limit 1
                """,
                Map.of("clusterId", clusterId),
                taskRowMapper));
    }

    public List<OperationTask> findActiveTasks() {
        return jdbcTemplate.query(
                """
                select id, cluster_id, type, status, failure_reason, params,
                       deadline, started_at, finished_at, created_at
                from operation_tasks
                where status in ('PENDING', 'RUNNING')
                order by created_at asc, id asc
                """,
                taskRowMapper);
    }

    public List<OperationTask> findExpiredActiveTasks(LocalDateTime now) {
        return jdbcTemplate.query(
                """
                select id, cluster_id, type, status, failure_reason, params,
                       deadline, started_at, finished_at, created_at
                from operation_tasks
                where status in ('PENDING', 'RUNNING')
                  and deadline is not null
                  and deadline < :now
                order by created_at asc, id asc
                """,
                Map.of("now", now),
                taskRowMapper);
    }

    @Transactional
    public Optional<OperationTask> claimNextPending(LocalDateTime now) {
        Optional<OperationTask> pending = single(jdbcTemplate.query(
                """
                select id, cluster_id, type, status, failure_reason, params,
                       deadline, started_at, finished_at, created_at
                from operation_tasks
                where status = 'PENDING'
                  and (deadline is null or deadline > :now)
                order by created_at asc, id asc
                limit 1
                for update skip locked
                """,
                Map.of("now", now),
                taskRowMapper));
        if (pending.isEmpty()) {
            return Optional.empty();
        }
        OperationTask task = pending.orElseThrow();
        boolean updated = transitionStatus(task.id(), OperationTaskStatus.PENDING, OperationTaskStatus.RUNNING, null, now);
        return updated ? findById(task.id()) : Optional.empty();
    }

    @Transactional
    public boolean updateStatus(
            String id, OperationTaskStatus status, String failureReason, LocalDateTime finishedAt) {
        RepositorySensitiveDataGuard.rejectFailureReason("failure_reason", failureReason);
        int updatedRows = jdbcTemplate.update(
                """
                update operation_tasks
                set status = :status,
                    failure_reason = :failureReason,
                    finished_at = :finishedAt
                where id = :id
                """,
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("status", status.name())
                        .addValue("failureReason", failureReason)
                        .addValue("finishedAt", finishedAt));
        return updatedRows == 1;
    }

    @Transactional
    public boolean transitionStatus(
            String id,
            OperationTaskStatus expectedStatus,
            OperationTaskStatus targetStatus,
            String failureReason,
            LocalDateTime now) {
        RepositorySensitiveDataGuard.rejectFailureReason("failure_reason", failureReason);
        int updatedRows = jdbcTemplate.update(
                """
                update operation_tasks
                set status = :targetStatus,
                    failure_reason = :failureReason,
                    started_at = case
                        when :targetStatus = 'RUNNING' and started_at is null then :now
                        else started_at
                    end,
                    finished_at = case
                        when :terminal = true and finished_at is null then :now
                        else finished_at
                    end
                where id = :id
                  and status = :expectedStatus
                """,
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("expectedStatus", expectedStatus.name())
                        .addValue("targetStatus", targetStatus.name())
                        .addValue("failureReason", failureReason)
                        .addValue("terminal", isTerminal(targetStatus))
                        .addValue("now", now));
        return updatedRows == 1;
    }

    private String pageWhereClause(
            String clusterId,
            OperationTaskType type,
            OperationTaskStatus status,
            MapSqlParameterSource parameters) {
        StringBuilder where = new StringBuilder("where 1 = 1");
        if (clusterId != null && !clusterId.isBlank()) {
            where.append(" and cluster_id = :clusterId");
            parameters.addValue("clusterId", clusterId);
        }
        if (type != null) {
            where.append(" and type = :type");
            parameters.addValue("type", type.name());
        }
        if (status != null) {
            where.append(" and status = :status");
            parameters.addValue("status", status.name());
        }
        return where.toString();
    }

    private boolean isTerminal(OperationTaskStatus status) {
        return status == OperationTaskStatus.SUCCEEDED
                || status == OperationTaskStatus.FAILED
                || status == OperationTaskStatus.TIMEOUT;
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

    private Optional<OperationTask> single(List<OperationTask> tasks) {
        return tasks.stream().findFirst();
    }

    private OperationTask mapTask(ResultSet resultSet, int rowNumber) throws SQLException {
        return new OperationTask(
                resultSet.getString("id"),
                resultSet.getString("cluster_id"),
                OperationTaskType.valueOf(resultSet.getString("type")),
                OperationTaskStatus.valueOf(resultSet.getString("status")),
                resultSet.getString("failure_reason"),
                JdbcJson.read(objectMapper, "params", resultSet.getString("params")),
                JdbcValues.nullableLocalDateTime(resultSet, "deadline"),
                JdbcValues.nullableLocalDateTime(resultSet, "started_at"),
                JdbcValues.nullableLocalDateTime(resultSet, "finished_at"),
                JdbcValues.localDateTime(resultSet, "created_at"));
    }
}
