package com.bsgai.clickhouseops.repository.task;

import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.repository.support.JdbcJson;
import com.bsgai.clickhouseops.repository.support.JdbcValues;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import com.bsgai.clickhouseops.repository.support.RepositorySensitiveDataGuard;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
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
}
