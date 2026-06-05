package com.bsgai.clickhouseops.service.task;

import com.bsgai.clickhouseops.config.task.TaskRuntimeProperties;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.support.RepositorySensitiveDataGuard;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.task.TaskHandlerRegistry;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

@Service
public class TaskCommandService {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final OperationTaskRepository taskRepository;
    private final OperationTaskStepRepository stepRepository;
    private final TaskHandlerRegistry handlerRegistry;
    private final TaskRuntimeProperties properties;
    private final Clock clock;

    public TaskCommandService(
            OperationTaskRepository taskRepository,
            OperationTaskStepRepository stepRepository,
            TaskHandlerRegistry handlerRegistry,
            TaskRuntimeProperties properties,
            Clock clock) {
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.handlerRegistry = handlerRegistry;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public OperationTask createTask(
            String clusterId,
            OperationTaskType type,
            JsonNode params,
            List<TaskStepPlan> plannedSteps) {
        return createTask(clusterId, type, params, plannedSteps, properties.getDefaultTimeout());
    }

    @Transactional
    public OperationTask createTask(
            String clusterId,
            OperationTaskType type,
            JsonNode params,
            List<TaskStepPlan> plannedSteps,
            Duration timeout) {
        validateRequest(type, params, plannedSteps);
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        Optional<OperationTask> activeTask = taskRepository.findActiveByClusterId(clusterId);
        if (activeTask.isPresent()) {
            return resolveActiveTask(type, activeTask.orElseThrow());
        }
        JsonNode safeParams = params == null ? JSON.objectNode() : params;
        try {
            return insertNewTask(clusterId, type, safeParams, plannedSteps, timeout);
        } catch (DataIntegrityViolationException exception) {
            return resolveAfterActiveGuardCollision(clusterId, type, safeParams, plannedSteps, timeout);
        }
    }

    private void validateRequest(OperationTaskType type, JsonNode params, List<TaskStepPlan> plannedSteps) {
        if (!handlerRegistry.supports(type)) {
            throw new IllegalStateException("No registered task handler for " + type);
        }
        if (plannedSteps == null || plannedSteps.isEmpty()) {
            throw new IllegalArgumentException("planned steps must not be empty");
        }
        for (TaskStepPlan step : plannedSteps) {
            if (step.stepCode() == null || step.stepCode().isBlank()) {
                throw new IllegalArgumentException("stepCode must not be blank");
            }
        }
        RepositorySensitiveDataGuard.rejectJson("params", params);
    }

    private OperationTask resolveAfterActiveGuardCollision(
            String clusterId,
            OperationTaskType type,
            JsonNode params,
            List<TaskStepPlan> plannedSteps,
            Duration timeout) {
        Optional<OperationTask> activeTask = taskRepository.findActiveByClusterId(clusterId);
        if (activeTask.isPresent()) {
            return resolveActiveTask(type, activeTask.orElseThrow());
        }
        try {
            return insertNewTask(clusterId, type, params, plannedSteps, timeout);
        } catch (DataIntegrityViolationException retryFailure) {
            throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
        }
    }

    private OperationTask resolveActiveTask(OperationTaskType requestedType, OperationTask activeTask) {
        if (activeTask.type() == requestedType) {
            return activeTask;
        }
        throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
    }

    private OperationTask insertNewTask(
            String clusterId,
            OperationTaskType type,
            JsonNode params,
            List<TaskStepPlan> plannedSteps,
            Duration timeout) {
        LocalDateTime now = LocalDateTime.now(clock);
        OperationTask task = new OperationTask(
                newId(),
                clusterId,
                type,
                OperationTaskStatus.PENDING,
                null,
                params,
                now.plus(timeout),
                null,
                null,
                now);
        taskRepository.insert(task);
        stepRepository.insertAll(plannedSteps(task.id(), plannedSteps));
        return task;
    }

    private List<OperationTaskStep> plannedSteps(String taskId, List<TaskStepPlan> plannedSteps) {
        return java.util.stream.IntStream.range(0, plannedSteps.size())
                .mapToObj(index -> {
                    TaskStepPlan plan = plannedSteps.get(index);
                    return new OperationTaskStep(
                            newId(),
                            taskId,
                            index + 1,
                            plan.stepCode(),
                            plan.stepCode(),
                            OperationTaskStepStatus.PENDING,
                            null,
                            plan.target(),
                            null,
                            null,
                            null);
                })
                .toList();
    }

    private String newId() {
        return UUID.randomUUID().toString();
    }
}
