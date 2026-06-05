package com.bsgai.clickhouseops.service.diagnosis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisDetailResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisListResponse;
import com.bsgai.clickhouseops.dto.diagnosis.SubmitDiagnosisResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemLayer;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemSource;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRun;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisItemRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunPage;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class DiagnosisServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-05T02:30:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 5, 10, 30);

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeDiagnosisRunRepository runRepository = new FakeDiagnosisRunRepository();
    private final FakeDiagnosisItemRepository itemRepository = new FakeDiagnosisItemRepository();
    private final FakeTaskCommandService taskCommandService = new FakeTaskCommandService();
    private final DiagnosisCommandService commandService = new DiagnosisCommandService(
            clusterRepository,
            taskCommandService,
            runRepository,
            CLOCK);
    private final DiagnosisReadService readService = new DiagnosisReadService(
            clusterRepository,
            runRepository,
            itemRepository);

    @Test
    void runningClusterSubmitsHealthDiagnosisTaskAndPersistsRunWithSafeParams() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        taskCommandService.returnedTask = task(
                "task-created",
                OperationTaskStatus.PENDING,
                JSON.objectNode()
                        .put("diagnosisId", "diag-created")
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("clickHouseReplicas", 2)
                        .put("keeperReplicas", 3));

        SubmitDiagnosisResponse response = commandService.submit("cluster-a");

        assertThat(response).isEqualTo(new SubmitDiagnosisResponse("diag-created", "task-created", "PENDING"));
        assertThat(taskCommandService.lastType).isEqualTo(OperationTaskType.HEALTH_DIAGNOSIS);
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::stepCode)
                .containsExactly(
                        "MARK_DIAGNOSIS_RUNNING",
                        "CHECK_KUBERNETES",
                        "CHECK_CLICKHOUSE",
                        "CHECK_PROMETHEUS",
                        "FINALIZE_DIAGNOSIS");
        assertThat(taskCommandService.lastParams.toString())
                .contains("\"diagnosisId\"")
                .contains("\"clusterId\":\"cluster-a\"")
                .contains("\"clusterName\":\"ch-a\"")
                .contains("\"namespace\":\"analytics\"")
                .contains("\"clickHouseReplicas\":2")
                .contains("\"keeperReplicas\":3")
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ")
                .doesNotContain("raw external");
        assertThat(runRepository.inserted)
                .singleElement()
                .satisfies(run -> {
                    assertThat(run.id()).isEqualTo("diag-created");
                    assertThat(run.taskId()).isEqualTo("task-created");
                    assertThat(run.status()).isEqualTo(DiagnosisRunStatus.PENDING);
                    assertThat(run.verdict()).isNull();
                });
    }

    @Test
    void existingActiveHealthDiagnosisReturnsExistingRunWithoutGuessingNewDiagnosisId() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        taskCommandService.returnedTask = task(
                "task-existing",
                OperationTaskStatus.RUNNING,
                JSON.objectNode()
                        .put("diagnosisId", "diag-existing")
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("clickHouseReplicas", 2)
                        .put("keeperReplicas", 3));
        runRepository.byTaskId.put("task-existing", run(
                "diag-existing",
                "task-existing",
                DiagnosisRunStatus.RUNNING,
                null));

        SubmitDiagnosisResponse response = commandService.submit("cluster-a");

        assertThat(response).isEqualTo(new SubmitDiagnosisResponse("diag-existing", "task-existing", "RUNNING"));
        assertThat(runRepository.inserted).isEmpty();
    }

    @Test
    void submitRejectsMissingDeletedOrNonRunningClusterAndActiveDifferentTaskConflict() {
        clusterRepository.activeById = Optional.empty();
        assertThatThrownBy(() -> commandService.submit("missing"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_NOT_FOUND));

        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.CREATING));
        assertThatThrownBy(() -> commandService.submit("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_DIAGNOSIS_STATE_CONFLICT));

        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        taskCommandService.failure = new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
        assertThatThrownBy(() -> commandService.submit("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVE_TASK_CONFLICT));
    }

    @Test
    void listUsesActiveClusterViewPaginationCountsAndDoesNotReturnItemDetails() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        DiagnosisRun run = run(
                "diag-list",
                "task-list",
                DiagnosisRunStatus.SUCCEEDED,
                DiagnosisVerdict.WARN);
        runRepository.page = new DiagnosisRunPage(List.of(run), 1);

        DiagnosisListResponse response = readService.list("cluster-a", 1, 20);

        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(20);
        assertThat(response.total()).isEqualTo(1);
        assertThat(response.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo("diag-list");
            assertThat(item.status()).isEqualTo("SUCCEEDED");
            assertThat(item.verdict()).isEqualTo("WARN");
            assertThat(item.itemCounts().pass()).isEqualTo(5);
            assertThat(item.itemCounts().warn()).isEqualTo(1);
            assertThat(item.itemCounts().fail()).isZero();
        });
        assertThat(response.toString())
                .doesNotContain("checkKey")
                .doesNotContain("password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ");
    }

    @Test
    void listMissingOrDeletedClusterReturnsClusterNotFound() {
        clusterRepository.activeById = Optional.empty();

        assertThatThrownBy(() -> readService.list("cluster-a", 1, 20))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_NOT_FOUND));
    }

    @Test
    void detailReturnsHistoricalItemsSortedBySeqWithoutDisplayLabelsOrSensitiveFields() {
        DiagnosisRun run = run(
                "diag-detail",
                "task-detail",
                DiagnosisRunStatus.SUCCEEDED,
                DiagnosisVerdict.FAIL);
        runRepository.byId.put(run.id(), run);
        itemRepository.byDiagnosisId.put(run.id(), List.of(
                item(1, "K8S_UNITSET_READY", DiagnosisItemStatus.PASS),
                item(2, "K8S_POD_READY", DiagnosisItemStatus.FAIL)));

        DiagnosisDetailResponse response = readService.get("diag-detail");

        assertThat(response.id()).isEqualTo("diag-detail");
        assertThat(response.status()).isEqualTo("SUCCEEDED");
        assertThat(response.verdict()).isEqualTo("FAIL");
        assertThat(response.summary().fail()).isEqualTo(1);
        assertThat(response.items())
                .extracting(item -> item.checkKey())
                .containsExactly("K8S_UNITSET_READY", "K8S_POD_READY");
        assertThat(response.toString())
                .doesNotContain("label")
                .doesNotContain("displayName")
                .doesNotContain("displayText")
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ");
    }

    @Test
    void detailMissingDiagnosisReturns404105() {
        assertThatThrownBy(() -> readService.get("missing-diagnosis"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.DIAGNOSIS_NOT_FOUND));
    }

    private static Cluster cluster(ClusterLifecyclePhase phase) {
        return new Cluster(
                "cluster-a",
                "ch-a",
                "analytics",
                "26.3.9.8",
                2,
                3,
                "2",
                "4Gi",
                "100Gi",
                null,
                true,
                phase,
                NOW,
                NOW,
                null);
    }

    private static OperationTask task(String id, OperationTaskStatus status, JsonNode params) {
        return new OperationTask(
                id,
                "cluster-a",
                OperationTaskType.HEALTH_DIAGNOSIS,
                status,
                null,
                params,
                NOW.plusMinutes(30),
                status == OperationTaskStatus.PENDING ? null : NOW.plusSeconds(1),
                null,
                NOW);
    }

    private static DiagnosisRun run(
            String id,
            String taskId,
            DiagnosisRunStatus status,
            DiagnosisVerdict verdict) {
        return new DiagnosisRun(
                id,
                "cluster-a",
                taskId,
                status,
                verdict,
                JSON.objectNode().put("pass", 5).put("warn", verdict == DiagnosisVerdict.WARN ? 1 : 0).put("fail", verdict == DiagnosisVerdict.FAIL ? 1 : 0),
                status == DiagnosisRunStatus.PENDING ? null : NOW.plusSeconds(1),
                status == DiagnosisRunStatus.SUCCEEDED ? NOW.plusSeconds(2) : null,
                NOW,
                NOW);
    }

    private static DiagnosisItem item(int seq, String checkKey, DiagnosisItemStatus status) {
        return new DiagnosisItem(
                "item-" + seq,
                "diag-detail",
                seq,
                DiagnosisItemLayer.KUBERNETES,
                checkKey,
                status,
                status == DiagnosisItemStatus.FAIL ? DiagnosisItemSource.KUBERNETES : DiagnosisItemSource.NO_DATA,
                status == DiagnosisItemStatus.FAIL ? "EXPECTED_REPLICAS_NOT_READY" : null,
                JSON.objectNode().put("expectedClickHouseUnits", 2).put("readyClickHouseUnits", status == DiagnosisItemStatus.FAIL ? 1 : 2),
                NOW.plusSeconds(seq));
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
        private OperationTask returnedTask;
        private RuntimeException failure;

        private FakeTaskCommandService() {
            super(null, null, null, null, null);
        }

        @Override
        public OperationTask createTask(
                String clusterId,
                OperationTaskType type,
                JsonNode params,
                List<TaskStepPlan> plannedSteps) {
            if (failure != null) {
                throw failure;
            }
            lastType = type;
            lastParams = params;
            lastSteps = List.copyOf(plannedSteps);
            return returnedTask == null
                    ? task("task-created", OperationTaskStatus.PENDING, params)
                    : returnedTask;
        }
    }

    private static final class FakeDiagnosisRunRepository extends DiagnosisRunRepository {
        private final Map<String, DiagnosisRun> byTaskId = new LinkedHashMap<>();
        private final Map<String, DiagnosisRun> byId = new LinkedHashMap<>();
        private final List<DiagnosisRun> inserted = new ArrayList<>();
        private DiagnosisRunPage page = new DiagnosisRunPage(List.of(), 0);

        private FakeDiagnosisRunRepository() {
            super(null, null);
        }

        @Override
        public void insert(DiagnosisRun run) {
            inserted.add(run);
            byTaskId.put(run.taskId(), run);
            byId.put(run.id(), run);
        }

        @Override
        public Optional<DiagnosisRun> findByTaskId(String taskId) {
            return Optional.ofNullable(byTaskId.get(taskId));
        }

        @Override
        public Optional<DiagnosisRun> findById(String id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public DiagnosisRunPage findPageByClusterId(String clusterId, int page, int size) {
            return this.page;
        }
    }

    private static final class FakeDiagnosisItemRepository extends DiagnosisItemRepository {
        private final Map<String, List<DiagnosisItem>> byDiagnosisId = new LinkedHashMap<>();

        private FakeDiagnosisItemRepository() {
            super(null, null);
        }

        @Override
        public List<DiagnosisItem> findByDiagnosisId(String diagnosisId) {
            return byDiagnosisId.getOrDefault(diagnosisId, List.of());
        }
    }
}
