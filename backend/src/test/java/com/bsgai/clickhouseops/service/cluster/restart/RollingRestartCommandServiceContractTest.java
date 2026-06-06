package com.bsgai.clickhouseops.service.cluster.restart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.dto.cluster.restart.RollingRestartResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class RollingRestartCommandServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 6, 10, 0);

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeTaskCommandService taskCommandService = new FakeTaskCommandService();
    private final RollingRestartProperties properties = properties();
    private final RollingRestartCommandService service = new RollingRestartCommandService(
            clusterRepository,
            taskCommandService,
            properties);

    @Test
    void runningClusterSubmitsRollingRestartTaskWithSafeParamsAndStableStepPlan() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING, 2));
        taskCommandService.returnedTask = task(
                "task-rolling",
                OperationTaskStatus.PENDING,
                JSON.objectNode()
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("clickHouseReplicas", 2));

        RollingRestartResponse response = service.submit("cluster-a");

        assertThat(response).isEqualTo(new RollingRestartResponse(
                "cluster-a",
                "task-rolling",
                "ROLLING_RESTART",
                "PENDING",
                2));
        assertThat(taskCommandService.lastType).isEqualTo(OperationTaskType.ROLLING_RESTART);
        assertThat(taskCommandService.lastTimeout).isEqualTo(Duration.ofMinutes(30));
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::stepCode)
                .containsExactly(
                        "PRECHECK_ROLLING_RESTART",
                        "DELETE_CLICKHOUSE_POD_0",
                        "WAIT_CLICKHOUSE_UNIT_READY_0",
                        "VERIFY_CLICKHOUSE_UNIT_0",
                        "DELETE_CLICKHOUSE_POD_1",
                        "WAIT_CLICKHOUSE_UNIT_READY_1",
                        "VERIFY_CLICKHOUSE_UNIT_1");
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::target)
                .containsExactly(
                        "restart:precheck",
                        "clickhouse:0",
                        "clickhouse:0",
                        "clickhouse:0",
                        "clickhouse:1",
                        "clickhouse:1",
                        "clickhouse:1");
        assertThat(taskCommandService.lastParams.toString())
                .contains("\"clusterId\":\"cluster-a\"")
                .contains("\"clusterName\":\"ch-a\"")
                .contains("\"namespace\":\"analytics\"")
                .contains("\"clickHouseReplicas\":2")
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ")
                .doesNotContain("token")
                .doesNotContain("kubeconfig");
    }

    @Test
    void existingActiveRollingRestartReturnsExistingTaskStatusAndDoesNotRewriteParams() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING, 3));
        taskCommandService.returnedTask = task(
                "task-existing",
                OperationTaskStatus.RUNNING,
                JSON.objectNode()
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("clickHouseReplicas", 3));

        RollingRestartResponse response = service.submit("cluster-a");

        assertThat(response).isEqualTo(new RollingRestartResponse(
                "cluster-a",
                "task-existing",
                "ROLLING_RESTART",
                "RUNNING",
                3));
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::stepCode)
                .containsExactly(
                        "PRECHECK_ROLLING_RESTART",
                        "DELETE_CLICKHOUSE_POD_0",
                        "WAIT_CLICKHOUSE_UNIT_READY_0",
                        "VERIFY_CLICKHOUSE_UNIT_0",
                        "DELETE_CLICKHOUSE_POD_1",
                        "WAIT_CLICKHOUSE_UNIT_READY_1",
                        "VERIFY_CLICKHOUSE_UNIT_1",
                        "DELETE_CLICKHOUSE_POD_2",
                        "WAIT_CLICKHOUSE_UNIT_READY_2",
                        "VERIFY_CLICKHOUSE_UNIT_2");
    }

    @Test
    void missingDeletedOrNonRunningClusterDoesNotCreateTask() {
        clusterRepository.activeById = Optional.empty();
        assertThatThrownBy(() -> service.submit("missing"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_NOT_FOUND));

        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.CREATING, 2));
        assertThatThrownBy(() -> service.submit("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_ROLLING_RESTART_STATE_CONFLICT));

        assertThat(taskCommandService.callCount).isZero();
    }

    @Test
    void activeDifferentTaskConflictPropagatesWithoutExternalCalls() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING, 2));
        taskCommandService.failure = new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);

        assertThatThrownBy(() -> service.submit("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVE_TASK_CONFLICT));

        assertThat(taskCommandService.callCount).isEqualTo(1);
    }

    private static RollingRestartProperties properties() {
        RollingRestartProperties properties = new RollingRestartProperties();
        properties.setTaskTimeout(Duration.ofMinutes(30));
        properties.setPollInterval(Duration.ofSeconds(5));
        return properties;
    }

    private static Cluster cluster(ClusterLifecyclePhase phase, int replicas) {
        return new Cluster(
                "cluster-a",
                "ch-a",
                "analytics",
                "26.3.9.8",
                replicas,
                3,
                "2",
                "4Gi",
                "100Gi",
                "standard",
                true,
                phase,
                NOW,
                NOW,
                phase == ClusterLifecyclePhase.DELETED ? NOW.plusMinutes(1) : null);
    }

    private static OperationTask task(String id, OperationTaskStatus status, JsonNode params) {
        return new OperationTask(
                id,
                "cluster-a",
                OperationTaskType.ROLLING_RESTART,
                status,
                null,
                params,
                NOW.plusMinutes(30),
                status == OperationTaskStatus.PENDING ? null : NOW.minusMinutes(1),
                null,
                NOW);
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private Optional<Cluster> activeById = Optional.empty();

        private FakeClusterRepository() {
            super(null);
        }

        @Override
        public Optional<Cluster> findActiveById(String id) {
            return activeById;
        }
    }

    private static final class FakeTaskCommandService extends TaskCommandService {
        private OperationTaskType lastType;
        private JsonNode lastParams;
        private List<TaskStepPlan> lastSteps = List.of();
        private Duration lastTimeout;
        private OperationTask returnedTask;
        private RuntimeException failure;
        private int callCount;

        private FakeTaskCommandService() {
            super(null, null, null, null, null);
        }

        @Override
        public OperationTask createTask(
                String clusterId,
                OperationTaskType type,
                JsonNode params,
                List<TaskStepPlan> plannedSteps,
                Duration timeout) {
            callCount++;
            if (failure != null) {
                throw failure;
            }
            lastType = type;
            lastParams = params;
            lastSteps = plannedSteps;
            lastTimeout = timeout;
            return returnedTask;
        }
    }
}
