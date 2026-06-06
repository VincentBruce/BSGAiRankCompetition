package com.bsgai.clickhouseops.service.cluster.scale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.dto.cluster.scale.ScaleUpResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class ScaleUpCommandServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 6, 10, 0);

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final FakeTaskCommandService taskCommandService = new FakeTaskCommandService();
    private final ScaleUpProperties properties = properties();
    private final ScaleUpCommandService service = new ScaleUpCommandService(
            clusterRepository,
            taskRepository,
            taskCommandService,
            properties);

    @Test
    void runningTwoReplicaClusterSubmitsScaleOutTaskWithSafeParamsAndStableStepPlan() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING, 2));
        taskCommandService.returnedTask = task(
                "task-scale",
                OperationTaskStatus.PENDING,
                OperationTaskType.SCALE_OUT,
                JSON.objectNode()
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("fromReplicas", 2)
                        .put("targetReplicas", 3));

        ScaleUpResponse response = service.submit("cluster-a");

        assertThat(response).isEqualTo(new ScaleUpResponse(
                "cluster-a",
                "task-scale",
                "SCALE_OUT",
                "PENDING",
                2,
                3));
        assertThat(taskCommandService.lastType).isEqualTo(OperationTaskType.SCALE_OUT);
        assertThat(taskCommandService.lastTimeout).isEqualTo(Duration.ofMinutes(45));
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::stepCode)
                .containsExactly(
                        "PRECHECK_SCALE_UP",
                        "RUN_PRE_SCALE_CHECKS",
                        "WRITE_PRE_SCALE_SENTINEL",
                        "APPLY_CLICKHOUSE_SCALE_OUT",
                        "MARK_CLUSTER_EXPECTED_REPLICAS",
                        "WAIT_CLICKHOUSE_SCALE_READY",
                        "VERIFY_CLICKHOUSE_TOPOLOGY",
                        "VERIFY_PRE_SCALE_SENTINEL_ON_NEW_REPLICA",
                        "RUN_POST_SCALE_CHECKS",
                        "FINALIZE_SCALE_UP");
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::target)
                .containsExactly(
                        "scale:precheck",
                        "scale:precheck",
                        "clickhouse:sentinel",
                        "unitset:ch-a-clickhouse",
                        "cluster:cluster-a",
                        "unitset:ch-a-clickhouse",
                        "clickhouse:topology",
                        "clickhouse:2",
                        "scale:postcheck",
                        "scale:finalize");
        assertThat(taskCommandService.lastParams.toString())
                .contains("\"clusterId\":\"cluster-a\"")
                .contains("\"clusterName\":\"ch-a\"")
                .contains("\"namespace\":\"analytics\"")
                .contains("\"fromReplicas\":2")
                .contains("\"targetReplicas\":3")
                .contains("\"keeperReplicas\":3")
                .contains("\"clickHouseCpu\":\"2\"")
                .contains("\"clickHouseMemory\":\"4Gi\"")
                .contains("\"clickHouseDiskSize\":\"100Gi\"")
                .contains("\"storageClass\":\"standard\"")
                .contains("\"monitoringEnabled\":true")
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ")
                .doesNotContain("token")
                .doesNotContain("kubeconfig");
    }

    @Test
    void existingActiveScaleOutReturnsExistingTaskParamsWithoutCreatingNewTask() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING, 3));
        taskRepository.activeByClusterId = Optional.of(task(
                "task-existing",
                OperationTaskStatus.RUNNING,
                OperationTaskType.SCALE_OUT,
                JSON.objectNode()
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("fromReplicas", 2)
                        .put("targetReplicas", 3)));

        ScaleUpResponse response = service.submit("cluster-a");

        assertThat(response).isEqualTo(new ScaleUpResponse(
                "cluster-a",
                "task-existing",
                "SCALE_OUT",
                "RUNNING",
                2,
                3));
        assertThat(taskCommandService.callCount).isZero();
    }

    @Test
    void missingDeletedNonRunningOrInvalidReplicaClusterDoesNotCreateTask() {
        clusterRepository.activeById = Optional.empty();
        assertThatThrownBy(() -> service.submit("missing"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_NOT_FOUND));

        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.CREATING, 2));
        assertThatThrownBy(() -> service.submit("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_SCALE_UP_STATE_CONFLICT));

        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING, 3));
        assertThatThrownBy(() -> service.submit("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_SCALE_UP_STATE_CONFLICT));

        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING, 1));
        assertThatThrownBy(() -> service.submit("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_SCALE_UP_STATE_CONFLICT));

        assertThat(taskCommandService.callCount).isZero();
    }

    @Test
    void activeDifferentTaskConflictReturnsConfirmedErrorBeforeReplicaValidation() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING, 3));
        taskRepository.activeByClusterId = Optional.of(task(
                "task-diagnosis",
                OperationTaskStatus.RUNNING,
                OperationTaskType.HEALTH_DIAGNOSIS,
                JSON.objectNode()));

        assertThatThrownBy(() -> service.submit("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVE_TASK_CONFLICT));

        assertThat(taskCommandService.callCount).isZero();
    }

    private static ScaleUpProperties properties() {
        ScaleUpProperties properties = new ScaleUpProperties();
        properties.setTaskTimeout(Duration.ofMinutes(45));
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

    private static OperationTask task(
            String id,
            OperationTaskStatus status,
            OperationTaskType type,
            JsonNode params) {
        return new OperationTask(
                id,
                "cluster-a",
                type,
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

    private static final class FakeTaskRepository extends OperationTaskRepository {
        private Optional<OperationTask> activeByClusterId = Optional.empty();

        private FakeTaskRepository() {
            super(null, null);
        }

        @Override
        public Optional<OperationTask> findActiveByClusterId(String clusterId) {
            return activeByClusterId;
        }
    }

    private static final class FakeTaskCommandService extends TaskCommandService {
        private OperationTaskType lastType;
        private JsonNode lastParams;
        private List<TaskStepPlan> lastSteps = List.of();
        private Duration lastTimeout;
        private OperationTask returnedTask;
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
            lastType = type;
            lastParams = params;
            lastSteps = plannedSteps;
            lastTimeout = timeout;
            return returnedTask;
        }
    }
}
