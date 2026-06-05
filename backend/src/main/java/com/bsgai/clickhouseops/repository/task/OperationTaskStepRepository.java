package com.bsgai.clickhouseops.repository.task;

import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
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
import tools.jackson.databind.ObjectMapper;

@Repository
public class OperationTaskStepRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RowMapper<OperationTaskStep> stepRowMapper;

    public OperationTaskStepRepository(NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.stepRowMapper = this::mapStep;
    }

    @Transactional
    public void insert(OperationTaskStep step) {
        insertAll(List.of(step));
    }

    @Transactional
    public void insertAll(List<OperationTaskStep> steps) {
        if (steps.isEmpty()) {
            return;
        }
        String taskId = steps.getFirst().taskId();
        if (steps.stream().anyMatch(step -> !taskId.equals(step.taskId()))) {
            throw new IllegalArgumentException("All task steps must belong to the same task");
        }
        lockExistingTask(taskId);
        for (OperationTaskStep step : steps) {
            insertUnlocked(step);
        }
    }

    public List<OperationTaskStep> findByTaskId(String taskId) {
        return jdbcTemplate.query(
                """
                select id, task_id, seq, step_code, name, status, failure_reason, target,
                       result_json, started_at, finished_at
                from operation_task_steps
                where task_id = :taskId
                order by seq
                """,
                Map.of("taskId", taskId),
                stepRowMapper);
    }

    public Optional<OperationTaskStep> findByTaskIdAndStepCode(String taskId, String stepCode) {
        return jdbcTemplate.query(
                """
                select id, task_id, seq, step_code, name, status, failure_reason, target,
                       result_json, started_at, finished_at
                from operation_task_steps
                where task_id = :taskId
                  and step_code = :stepCode
                order by seq
                limit 1
                """,
                Map.of("taskId", taskId, "stepCode", stepCode),
                stepRowMapper)
                .stream()
                .findFirst();
    }

    @Transactional
    public boolean transitionStatus(
            String id,
            OperationTaskStepStatus expectedStatus,
            OperationTaskStepStatus targetStatus,
            String failureReason,
            tools.jackson.databind.JsonNode resultJson,
            LocalDateTime now) {
        RepositorySensitiveDataGuard.rejectFailureReason("failure_reason", failureReason);
        RepositorySensitiveDataGuard.rejectJson("result_json", resultJson);
        int updatedRows = jdbcTemplate.update(
                """
                update operation_task_steps
                set status = :targetStatus,
                    failure_reason = :failureReason,
                    result_json = :resultJson,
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
                        .addValue("resultJson", resultJson == null ? null : JdbcJson.write(objectMapper, "result_json", resultJson))
                        .addValue("terminal", isTerminal(targetStatus))
                        .addValue("now", now));
        return updatedRows == 1;
    }

    @Transactional
    public int finalizeActiveStepsForTerminalTask(
            String taskId,
            OperationTaskStatus terminalStatus,
            String failureReason,
            LocalDateTime now) {
        if (terminalStatus == OperationTaskStatus.SUCCEEDED) {
            if (hasActiveSteps(taskId)) {
                throw new IllegalStateException("Cannot mark task succeeded while active steps remain");
            }
            return 0;
        }
        RepositorySensitiveDataGuard.rejectFailureReason("failure_reason", failureReason);
        OperationTaskStepStatus runningTarget = terminalStatus == OperationTaskStatus.TIMEOUT
                ? OperationTaskStepStatus.TIMEOUT
                : OperationTaskStepStatus.FAILED;
        int runningUpdated = jdbcTemplate.update(
                """
                update operation_task_steps
                set status = :targetStatus,
                    failure_reason = :failureReason,
                    finished_at = case when finished_at is null then :now else finished_at end
                where task_id = :taskId
                  and status = 'RUNNING'
                """,
                new MapSqlParameterSource()
                        .addValue("taskId", taskId)
                        .addValue("targetStatus", runningTarget.name())
                        .addValue("failureReason", failureReason)
                        .addValue("now", now));
        int pendingUpdated = jdbcTemplate.update(
                """
                update operation_task_steps
                set status = 'SKIPPED',
                    failure_reason = null,
                    finished_at = case when finished_at is null then :now else finished_at end
                where task_id = :taskId
                  and status = 'PENDING'
                """,
                Map.of("taskId", taskId, "now", now));
        return runningUpdated + pendingUpdated;
    }

    public boolean hasActiveSteps(String taskId) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from operation_task_steps
                where task_id = :taskId
                  and status in ('PENDING', 'RUNNING')
                """,
                Map.of("taskId", taskId),
                Integer.class);
        return count != null && count > 0;
    }

    @Transactional
    public int markPendingStepsSkippedAfter(String taskId, int seq, LocalDateTime now) {
        return jdbcTemplate.update(
                """
                update operation_task_steps
                set status = 'SKIPPED',
                    failure_reason = null,
                    finished_at = case when finished_at is null then :now else finished_at end
                where task_id = :taskId
                  and seq > :seq
                  and status = 'PENDING'
                """,
                Map.of("taskId", taskId, "seq", seq, "now", now));
    }

    private void insertUnlocked(OperationTaskStep step) {
        RepositorySensitiveDataGuard.rejectFailureReason("failure_reason", step.failureReason());
        RepositorySensitiveDataGuard.rejectJson("result_json", step.resultJson());
        jdbcTemplate.update(
                """
                insert into operation_task_steps (
                    id, task_id, seq, step_code, name, status, failure_reason,
                    target, result_json, started_at, finished_at
                ) values (
                    :id, :taskId, :seq, :stepCode, :name, :status, :failureReason,
                    :target, :resultJson, :startedAt, :finishedAt
                )
                """,
                new MapSqlParameterSource()
                        .addValue("id", step.id())
                        .addValue("taskId", step.taskId())
                        .addValue("seq", step.seq())
                        .addValue("stepCode", step.stepCode())
                        .addValue("name", step.name())
                        .addValue("status", step.status().name())
                        .addValue("failureReason", step.failureReason())
                        .addValue("target", step.target())
                        .addValue("resultJson", nullableJson(step))
                        .addValue("startedAt", step.startedAt())
                        .addValue("finishedAt", step.finishedAt()));
    }

    private String nullableJson(OperationTaskStep step) {
        return step.resultJson() == null ? null : JdbcJson.write(objectMapper, "result_json", step.resultJson());
    }

    private void lockExistingTask(String taskId) {
        List<String> taskIds = jdbcTemplate.query(
                """
                select id
                from operation_tasks
                where id = :taskId
                for update
                """,
                Map.of("taskId", taskId),
                (resultSet, rowNumber) -> resultSet.getString("id"));
        if (taskIds.isEmpty()) {
            throw new RepositoryIntegrityException("Task does not exist: " + taskId);
        }
    }

    private OperationTaskStep mapStep(ResultSet resultSet, int rowNumber) throws SQLException {
        return new OperationTaskStep(
                resultSet.getString("id"),
                resultSet.getString("task_id"),
                resultSet.getInt("seq"),
                resultSet.getString("step_code"),
                resultSet.getString("name"),
                OperationTaskStepStatus.valueOf(resultSet.getString("status")),
                resultSet.getString("failure_reason"),
                resultSet.getString("target"),
                JdbcJson.read(objectMapper, "result_json", resultSet.getString("result_json")),
                JdbcValues.nullableLocalDateTime(resultSet, "started_at"),
                JdbcValues.nullableLocalDateTime(resultSet, "finished_at"));
    }

    private boolean isTerminal(OperationTaskStepStatus status) {
        return status == OperationTaskStepStatus.SUCCEEDED
                || status == OperationTaskStepStatus.FAILED
                || status == OperationTaskStepStatus.TIMEOUT
                || status == OperationTaskStepStatus.SKIPPED;
    }
}
