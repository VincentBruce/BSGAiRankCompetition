package com.bsgai.clickhouseops.service.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.dto.task.TaskDetailResponse;
import com.bsgai.clickhouseops.dto.task.TaskListResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskPage;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;

class TaskReadServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 6, 1, 10, 30);

    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final TaskReadService service = new TaskReadService(taskRepository, stepRepository, clusterRepository);

    @Test
    void listReturnsFilteredPageWithoutParamsOrStepsAndToleratesMissingClusterRows() {
        OperationTask task = task("task-a", "cluster-a", OperationTaskType.CREATE, OperationTaskStatus.RUNNING);
        OperationTask orphanedHistory = task("task-b", "cluster-missing", OperationTaskType.DELETE, OperationTaskStatus.FAILED);
        taskRepository.page = new OperationTaskPage(List.of(task, orphanedHistory), 2);
        clusterRepository.clusters.put("cluster-a", cluster("cluster-a", "ch-a", "analytics"));

        TaskListResponse response = service.listTasks(
                "cluster-a",
                OperationTaskType.CREATE,
                OperationTaskStatus.RUNNING,
                1,
                20);

        assertThat(taskRepository.lastClusterId).isEqualTo("cluster-a");
        assertThat(taskRepository.lastType).isEqualTo(OperationTaskType.CREATE);
        assertThat(taskRepository.lastStatus).isEqualTo(OperationTaskStatus.RUNNING);
        assertThat(response.total()).isEqualTo(2);
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().getFirst().clusterName()).isEqualTo("ch-a");
        assertThat(response.items().getFirst().namespace()).isEqualTo("analytics");
        assertThat(response.items().get(1).clusterName()).isNull();
        assertThat(response.items().get(1).namespace()).isNull();
    }

    @Test
    void detailReturnsStepsBySequenceAndKeepsResultJsonType() {
        OperationTask task = task("task-detail", "cluster-a", OperationTaskType.CREATE, OperationTaskStatus.FAILED);
        taskRepository.byId.put(task.id(), task);
        clusterRepository.clusters.put("cluster-a", cluster("cluster-a", "ch-a", "analytics"));
        stepRepository.steps.put(
                task.id(),
                List.of(
                        step("step-b", task.id(), 2, "CREATE_CH_UNITSET", OperationTaskStepStatus.SKIPPED),
                        step("step-a", task.id(), 1, "CREATE_KEEPER_UNITSET", OperationTaskStepStatus.SUCCEEDED)));

        TaskDetailResponse response = service.getTask(task.id());

        assertThat(response.id()).isEqualTo(task.id());
        assertThat(response.clusterName()).isEqualTo("ch-a");
        assertThat(response.steps()).extracting("seq").containsExactly(1, 2);
        assertThat(response.steps().getFirst().stepCode()).isEqualTo("CREATE_KEEPER_UNITSET");
        assertThat(response.steps().getFirst().result().isObject()).isTrue();
    }

    @Test
    void missingTaskReturnsBusiness404() {
        assertThatThrownBy(() -> service.getTask("missing"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.TASK_NOT_FOUND));
    }

    private static OperationTask task(
            String id,
            String clusterId,
            OperationTaskType type,
            OperationTaskStatus status) {
        return new OperationTask(
                id,
                clusterId,
                type,
                status,
                status == OperationTaskStatus.FAILED ? "task failed" : null,
                JSON.objectNode().put("mustNotReturn", true),
                BASE_TIME.plusMinutes(30),
                status == OperationTaskStatus.PENDING ? null : BASE_TIME.plusMinutes(1),
                status == OperationTaskStatus.PENDING || status == OperationTaskStatus.RUNNING ? null : BASE_TIME.plusMinutes(2),
                BASE_TIME);
    }

    private static OperationTaskStep step(
            String id,
            String taskId,
            int seq,
            String stepCode,
            OperationTaskStepStatus status) {
        return new OperationTaskStep(
                id,
                taskId,
                seq,
                stepCode,
                "Do not return this name",
                status,
                null,
                "keeper",
                JSON.objectNode().put("ready", true),
                BASE_TIME.plusSeconds(seq),
                status == OperationTaskStepStatus.PENDING ? null : BASE_TIME.plusSeconds(seq + 10));
    }

    private static Cluster cluster(String id, String name, String namespace) {
        return new Cluster(
                id,
                name,
                namespace,
                "26.3.9.8",
                2,
                3,
                "2",
                "4Gi",
                "100Gi",
                null,
                true,
                ClusterLifecyclePhase.RUNNING,
                BASE_TIME,
                BASE_TIME,
                null);
    }

    private static final class FakeTaskRepository extends OperationTaskRepository {
        private final Map<String, OperationTask> byId = new LinkedHashMap<>();
        private OperationTaskPage page = new OperationTaskPage(List.of(), 0);
        private String lastClusterId;
        private OperationTaskType lastType;
        private OperationTaskStatus lastStatus;

        FakeTaskRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public OperationTaskPage findPage(
                String clusterId,
                OperationTaskType type,
                OperationTaskStatus status,
                int page,
                int size) {
            lastClusterId = clusterId;
            lastType = type;
            lastStatus = status;
            return this.page;
        }

        @Override
        public Optional<OperationTask> findById(String id) {
            return Optional.ofNullable(byId.get(id));
        }
    }

    private static final class FakeStepRepository extends OperationTaskStepRepository {
        private final Map<String, List<OperationTaskStep>> steps = new LinkedHashMap<>();

        FakeStepRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public List<OperationTaskStep> findByTaskId(String taskId) {
            return steps.getOrDefault(taskId, List.of()).stream()
                    .sorted(java.util.Comparator.comparingInt(OperationTaskStep::seq))
                    .toList();
        }
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private final Map<String, Cluster> clusters = new LinkedHashMap<>();

        FakeClusterRepository() {
            super(null);
        }

        @Override
        public Map<String, Cluster> findByIds(List<String> ids) {
            Map<String, Cluster> result = new LinkedHashMap<>();
            ids.forEach(id -> {
                if (clusters.containsKey(id)) {
                    result.put(id, clusters.get(id));
                }
            });
            return result;
        }

        @Override
        public Optional<Cluster> findById(String id) {
            return Optional.ofNullable(clusters.get(id));
        }
    }
}
