package com.bsgai.clickhouseops.service.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.config.task.TaskRuntimeProperties;
import com.bsgai.clickhouseops.task.TaskHandlerRegistry;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;

class TaskCommandServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-01T02:30:00Z"),
            ZoneId.of("Asia/Shanghai"));

    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final TaskRuntimeProperties properties = runtimeProperties();
    private final TaskHandlerRegistry handlerRegistry = new TaskHandlerRegistry(List.of(new TestTaskHandler(OperationTaskType.CREATE)));
    private final TaskCommandService service = new TaskCommandService(
            taskRepository,
            stepRepository,
            handlerRegistry,
            properties,
            CLOCK);

    @Test
    void createsPendingTaskAndPlannedStepsInOneCommand() {
        OperationTask task = service.createTask(
                "cluster-a",
                OperationTaskType.CREATE,
                null,
                List.of(new TaskStepPlan("CREATE_KEEPER_UNITSET", "keeper"), new TaskStepPlan("CREATE_CH_UNITSET", "clickhouse")));

        assertThat(task.status()).isEqualTo(OperationTaskStatus.PENDING);
        assertThat(task.clusterId()).isEqualTo("cluster-a");
        assertThat(task.params()).isEqualTo(JSON.objectNode());
        assertThat(task.deadline()).isEqualTo(LocalDateTime.of(2026, 6, 1, 11, 0));
        assertThat(taskRepository.insertedTasks).containsExactly(task);
        assertThat(stepRepository.insertedSteps)
                .extracting(OperationTaskStep::seq)
                .containsExactly(1, 2);
        assertThat(stepRepository.insertedSteps)
                .allSatisfy(step -> {
                    assertThat(step.taskId()).isEqualTo(task.id());
                    assertThat(step.name()).isEqualTo(step.stepCode());
                    assertThat(step.status()).isEqualTo(OperationTaskStepStatus.PENDING);
                });
    }

    @Test
    void createTaskCanUseBusinessSpecificTimeoutWithoutChangingDefaultOverload() {
        OperationTask task = service.createTask(
                "cluster-create",
                OperationTaskType.CREATE,
                JSON.objectNode().put("clusterId", "cluster-create"),
                List.of(new TaskStepPlan("WRITE_RUNTIME_SECRETS", "secret:ch-a-credentials")),
                Duration.ofMinutes(60));

        assertThat(task.deadline()).isEqualTo(LocalDateTime.of(2026, 6, 1, 11, 30));

        taskRepository.activeTask = null;
        OperationTask defaultTimeoutTask = service.createTask(
                "cluster-default",
                OperationTaskType.CREATE,
                JSON.objectNode().put("clusterId", "cluster-default"),
                List.of(new TaskStepPlan("WRITE_RUNTIME_SECRETS", "secret:ch-b-credentials")));
        assertThat(defaultTimeoutTask.deadline()).isEqualTo(LocalDateTime.of(2026, 6, 1, 11, 0));
    }

    @Test
    void sameClusterSameTypeActiveTaskReturnsExistingWithoutComparingParams() {
        OperationTask existing = task("task-existing", OperationTaskType.CREATE, OperationTaskStatus.RUNNING);
        taskRepository.activeTask = existing;

        OperationTask task = service.createTask(
                "cluster-a",
                OperationTaskType.CREATE,
                JSON.objectNode().put("different", true),
                List.of(new TaskStepPlan("CREATE_KEEPER_UNITSET", "keeper")));

        assertThat(task).isSameAs(existing);
        assertThat(taskRepository.insertedTasks).isEmpty();
        assertThat(stepRepository.insertedSteps).isEmpty();
    }

    @Test
    void sameClusterDifferentTypeActiveTaskReturnsBusinessConflict() {
        taskRepository.activeTask = task("task-existing", OperationTaskType.DELETE, OperationTaskStatus.PENDING);

        assertThatThrownBy(() -> service.createTask(
                        "cluster-a",
                        OperationTaskType.CREATE,
                        JSON.objectNode(),
                        List.of(new TaskStepPlan("CREATE_KEEPER_UNITSET", "keeper"))))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVE_TASK_CONFLICT));
    }

    @Test
    void activeTaskGuardCollisionRereadsAndReturnsSameTypeActiveTask() {
        OperationTask existing = task("task-existing", OperationTaskType.CREATE, OperationTaskStatus.PENDING);
        taskRepository.failNextInsertWithActiveGuard = true;
        taskRepository.activeTaskAfterInsertFailure = existing;

        OperationTask task = service.createTask(
                "cluster-a",
                OperationTaskType.CREATE,
                JSON.objectNode(),
                List.of(new TaskStepPlan("CREATE_KEEPER_UNITSET", "keeper")));

        assertThat(task).isSameAs(existing);
        assertThat(stepRepository.insertedSteps).isEmpty();
    }

    @Test
    void activeTaskGuardCollisionRereadsAndReturnsDifferentTypeConflict() {
        taskRepository.failNextInsertWithActiveGuard = true;
        taskRepository.activeTaskAfterInsertFailure = task("task-existing", OperationTaskType.DELETE, OperationTaskStatus.PENDING);

        assertThatThrownBy(() -> service.createTask(
                        "cluster-a",
                        OperationTaskType.CREATE,
                        JSON.objectNode(),
                        List.of(new TaskStepPlan("CREATE_KEEPER_UNITSET", "keeper"))))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVE_TASK_CONFLICT));
    }

    @Test
    void rejectsUnsupportedHandlerEmptyStepsAndSensitiveParams() {
        assertThatThrownBy(() -> new TaskCommandService(
                                taskRepository,
                                stepRepository,
                                new TaskHandlerRegistry(List.of()),
                                properties,
                                CLOCK)
                        .createTask(
                                "cluster-a",
                                OperationTaskType.CREATE,
                                JSON.objectNode(),
                                List.of(new TaskStepPlan("CREATE_KEEPER_UNITSET", "keeper"))))
                .isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> service.createTask("cluster-a", OperationTaskType.CREATE, JSON.objectNode(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> service.createTask(
                        "cluster-a",
                        OperationTaskType.CREATE,
                        JSON.objectNode().put("password", "raw"),
                        List.of(new TaskStepPlan("CREATE_KEEPER_UNITSET", "keeper"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static TaskRuntimeProperties runtimeProperties() {
        TaskRuntimeProperties properties = new TaskRuntimeProperties();
        properties.setDefaultTimeout(Duration.ofMinutes(30));
        return properties;
    }

    private static OperationTask task(String id, OperationTaskType type, OperationTaskStatus status) {
        return new OperationTask(
                id,
                "cluster-a",
                type,
                status,
                null,
                JSON.objectNode(),
                LocalDateTime.of(2026, 6, 1, 11, 0),
                null,
                null,
                LocalDateTime.of(2026, 6, 1, 10, 30));
    }

    private static final class TestTaskHandler implements com.bsgai.clickhouseops.task.TaskHandler {
        private final OperationTaskType type;

        private TestTaskHandler(OperationTaskType type) {
            this.type = type;
        }

        @Override
        public OperationTaskType taskType() {
            return type;
        }

        @Override
        public void execute(com.bsgai.clickhouseops.task.TaskExecutionContext context) {
        }
    }

    private static class FakeTaskRepository extends OperationTaskRepository {
        private final List<OperationTask> insertedTasks = new ArrayList<>();
        private OperationTask activeTask;
        private OperationTask activeTaskAfterInsertFailure;
        private boolean failNextInsertWithActiveGuard;

        FakeTaskRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public Optional<OperationTask> findActiveByClusterId(String clusterId) {
            return Optional.ofNullable(activeTask);
        }

        @Override
        public void insert(OperationTask task) {
            if (failNextInsertWithActiveGuard) {
                failNextInsertWithActiveGuard = false;
                activeTask = activeTaskAfterInsertFailure;
                throw new DataIntegrityViolationException("Duplicate entry 'ACTIVE:cluster-a'");
            }
            insertedTasks.add(task);
            activeTask = task;
        }
    }

    private static class FakeStepRepository extends OperationTaskStepRepository {
        private final List<OperationTaskStep> insertedSteps = new ArrayList<>();

        FakeStepRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public void insertAll(List<OperationTaskStep> steps) {
            insertedSteps.addAll(steps);
        }
    }
}
