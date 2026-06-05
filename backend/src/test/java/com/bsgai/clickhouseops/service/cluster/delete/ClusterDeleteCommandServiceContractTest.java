package com.bsgai.clickhouseops.service.cluster.delete;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.dto.cluster.delete.ClusterDeleteResponse;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class ClusterDeleteCommandServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-05T04:00:00Z"),
            ZoneId.of("Asia/Shanghai"));

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final FakeTaskCommandService taskCommandService = new FakeTaskCommandService();
    private final ClusterDeleteCommandService service = new ClusterDeleteCommandService(
            new ClusterDeletePlanner(),
            clusterRepository,
            taskRepository,
            taskCommandService,
            properties(),
            CLOCK);

    @Test
    void runningClusterSubmitsDeleteTaskAfterGuardedLifecycleUpdate() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));

        ClusterDeleteResponse response = service.delete("cluster-delete");

        assertThat(response).isEqualTo(new ClusterDeleteResponse("cluster-delete", "task-delete", "PENDING"));
        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-delete:RUNNING->DELETING");
        assertThat(taskCommandService.lastType).isEqualTo(OperationTaskType.DELETE);
        assertThat(taskCommandService.lastTimeout).isEqualTo(Duration.ofMinutes(45));
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::stepCode)
                .containsExactly(
                        "DELETE_CLICKHOUSE_UNITSET",
                        "WAIT_CLICKHOUSE_RESOURCES_DELETED",
                        "DELETE_CLICKHOUSE_CONFIG_TEMPLATE",
                        "DELETE_CREDENTIAL_SECRET",
                        "DELETE_KEEPER_UNITSET",
                        "WAIT_KEEPER_RESOURCES_DELETED",
                        "DELETE_UNIT_AGENT_AES_SECRET",
                        "MARK_CLUSTER_DELETED");
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::target)
                .containsExactly(
                        "unitset:ch-prod-clickhouse",
                        "component:clickhouse",
                        "configmap:ch-prod-clickhouse-config-template",
                        "secret:ch-prod-credentials",
                        "unitset:ch-prod-keeper",
                        "component:keeper",
                        "secret:ch-prod-agent-aes",
                        "cluster:cluster-delete");
        assertThat(taskCommandService.lastParams.toString())
                .contains("\"clusterId\":\"cluster-delete\"")
                .contains("\"name\":\"ch-prod\"")
                .contains("\"namespace\":\"analytics\"")
                .contains("\"clickHouseVersion\":\"26.3.9.8\"")
                .contains("\"clickHouseReplicas\":2")
                .contains("\"keeperReplicas\":3")
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("AES")
                .doesNotContain("kubeconfig")
                .doesNotContain("token")
                .doesNotContain("manifest")
                .doesNotContain("SQL");
    }

    @Test
    void createFailedAndDeleteFailedClustersCanSubmitDelete() {
        for (ClusterLifecyclePhase phase : List.of(ClusterLifecyclePhase.CREATE_FAILED, ClusterLifecyclePhase.DELETE_FAILED)) {
            clusterRepository.reset(cluster(phase));

            ClusterDeleteResponse response = service.delete("cluster-delete");

            assertThat(response.taskId()).isEqualTo("task-delete");
            assertThat(clusterRepository.lifecycleUpdates)
                    .containsExactly("cluster-delete:" + phase + "->DELETING");
        }
    }

    @Test
    void activeDeleteTaskReturnsExistingTaskWithoutLifecycleMutation() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.DELETING));
        taskRepository.activeByClusterId = Optional.of(task("task-existing", OperationTaskType.DELETE));

        ClusterDeleteResponse response = service.delete("cluster-delete");

        assertThat(response).isEqualTo(new ClusterDeleteResponse("cluster-delete", "task-existing", "PENDING"));
        assertThat(clusterRepository.lifecycleUpdates).isEmpty();
        assertThat(taskCommandService.lastParams).isNull();
    }

    @Test
    void stateConflictsDoNotCreateDeleteTask() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.CREATING));

        assertThatThrownBy(() -> service.delete("cluster-delete"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_DELETE_STATE_CONFLICT));

        assertThat(clusterRepository.lifecycleUpdates).isEmpty();
        assertThat(taskCommandService.lastParams).isNull();

        clusterRepository.reset(cluster(ClusterLifecyclePhase.DELETING));

        assertThatThrownBy(() -> service.delete("cluster-delete"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_DELETE_STATE_CONFLICT));
    }

    @Test
    void activeNonDeleteTaskWinsOverDeleteStateConflict() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.CREATING));
        taskRepository.activeByClusterId = Optional.of(task("task-create", OperationTaskType.CREATE));

        assertThatThrownBy(() -> service.delete("cluster-delete"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVE_TASK_CONFLICT));

        assertThat(clusterRepository.lifecycleUpdates).isEmpty();
        assertThat(taskCommandService.lastParams).isNull();
    }

    @Test
    void missingOrDeletedClusterReturnsNotFound() {
        clusterRepository.activeById = Optional.empty();

        assertThatThrownBy(() -> service.delete("cluster-delete"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_NOT_FOUND));
    }

    private static ClusterDeleteProperties properties() {
        ClusterDeleteProperties properties = new ClusterDeleteProperties();
        properties.setTaskTimeout(Duration.ofMinutes(45));
        return properties;
    }

    private static Cluster cluster(ClusterLifecyclePhase phase) {
        return new Cluster(
                "cluster-delete",
                "ch-prod",
                "analytics",
                "26.3.9.8",
                2,
                3,
                "500m",
                "2Gi",
                "100Gi",
                "standard",
                true,
                phase,
                LocalDateTime.of(2026, 6, 5, 20, 0),
                LocalDateTime.of(2026, 6, 5, 20, 0),
                phase == ClusterLifecyclePhase.DELETED ? LocalDateTime.of(2026, 6, 5, 20, 1) : null);
    }

    private static OperationTask task(String id, OperationTaskType type) {
        return new OperationTask(
                id,
                "cluster-delete",
                type,
                OperationTaskStatus.PENDING,
                null,
                JSON.objectNode(),
                LocalDateTime.of(2026, 6, 5, 21, 0),
                null,
                null,
                LocalDateTime.of(2026, 6, 5, 20, 0));
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private Optional<Cluster> activeById = Optional.empty();
        private final List<String> lifecycleUpdates = new ArrayList<>();

        private FakeClusterRepository() {
            super(null);
        }

        void reset(Cluster cluster) {
            activeById = Optional.of(cluster);
            lifecycleUpdates.clear();
        }

        @Override
        public Optional<Cluster> findActiveById(String id) {
            return activeById;
        }

        @Override
        public boolean updateLifecycle(
                String id,
                ClusterLifecyclePhase expectedPhase,
                ClusterLifecyclePhase targetPhase,
                LocalDateTime updatedAt) {
            lifecycleUpdates.add(id + ":" + expectedPhase + "->" + targetPhase);
            return true;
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
            lastType = type;
            lastParams = params;
            lastSteps = List.copyOf(plannedSteps);
            lastTimeout = timeout;
            return new OperationTask(
                    "task-delete",
                    clusterId,
                    type,
                    OperationTaskStatus.PENDING,
                    null,
                    params,
                    LocalDateTime.of(2026, 6, 5, 21, 0),
                    null,
                    null,
                    LocalDateTime.of(2026, 6, 5, 20, 0));
        }
    }
}
