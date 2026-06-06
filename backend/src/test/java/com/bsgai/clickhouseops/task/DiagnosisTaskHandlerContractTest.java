package com.bsgai.clickhouseops.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseRow;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.prometheus.PrometheusAdapter;
import com.bsgai.clickhouseops.client.prometheus.PrometheusQueryResponse;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemSource;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisItemRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.service.diagnosis.DefaultClusterHealthChecker;
import com.bsgai.clickhouseops.service.diagnosis.DiagnosisTaskHandler;
import com.bsgai.clickhouseops.service.diagnosis.DiagnosisVerdictAggregator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

class DiagnosisTaskHandlerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 5, 10, 30);

    private final FakeRunRepository runRepository = new FakeRunRepository();
    private final FakeItemRepository itemRepository = new FakeItemRepository();
    private final FakeResourceRepository resourceRepository = new FakeResourceRepository();
    private final FakeCredentialRepository credentialRepository = new FakeCredentialRepository();
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter();
    private final FakeClickHouseSqlExecutor sqlExecutor = new FakeClickHouseSqlExecutor();
    private final FakePrometheusAdapter prometheusAdapter = new FakePrometheusAdapter();
    private final Clock clock = Clock.fixed(Instant.parse("2026-06-05T02:30:00Z"), ZoneId.of("Asia/Shanghai"));
    private final DiagnosisTaskHandler handler = new DiagnosisTaskHandler(
            runRepository,
            itemRepository,
            new DefaultClusterHealthChecker(
                    resourceRepository,
                    credentialRepository,
                    kubernetesAdapter,
                    sqlExecutor,
                    prometheusAdapter,
                    clusterCreateProperties()),
            new DiagnosisVerdictAggregator(),
            clock);

    @BeforeEach
    void setUp() {
        credentialRepository.credential = Optional.of(credential(CredentialStatus.ACTIVE));
        kubernetesAdapter.secretValue = Optional.of(new KubernetesSecretValue("runtime-password", "rv-1"));
        prometheusAdapter.response = successPrometheusResponse(true);
    }

    @Test
    void successPathWritesSixItemsAndFinalizesFromPersistedItemsWithoutSensitiveStepResults() {
        prometheusAdapter.response = successPrometheusResponse(false);

        handler.execute(context(task("task-success")));

        assertThat(runRepository.transitions)
                .containsExactly("diag-a:PENDING->RUNNING", "diag-a:RUNNING->SUCCEEDED:WARN");
        assertThat(itemsBySeq())
                .extracting(DiagnosisItem::checkKey)
                .containsExactly(
                        "K8S_UNITSET_READY",
                        "K8S_POD_READY",
                        "CLICKHOUSE_LOGIN",
                        "CLICKHOUSE_REPLICA_STATUS",
                        "KEEPER_UNITSET_READY",
                        "PROMETHEUS_AVAILABLE");
        assertThat(itemsBySeq())
                .extracting(DiagnosisItem::status)
                .containsExactly(
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.WARN);
        assertThat(itemRepository.items.getLast().source()).isEqualTo(DiagnosisItemSource.NO_DATA);
        assertThat(sqlExecutor.calls)
                .containsExactly(
                        "query:runtime-password:SELECT_ONE",
                        "query:runtime-password:SELECT_ONE",
                        "query:runtime-password:REPLICA_STATUS",
                        "query:runtime-password:REPLICA_STATUS");
        assertThat(serializedStepResults())
                .contains("K8S_UNITSET_READY")
                .contains("PROMETHEUS_AVAILABLE")
                .doesNotContain("runtime-password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT 1")
                .doesNotContain("system.replicas")
                .doesNotContain("raw external");
    }

    @Test
    void expectedExternalFailuresBecomeItemsAndHandlerContinuesToFinalizeTask() {
        kubernetesAdapter.readFailure = ExternalSystemException.of(
                ExternalSystem.KUBERNETES,
                ExternalErrorType.TIMEOUT,
                "raw Secret data password=runtime-password");
        kubernetesAdapter.secretFailure = ExternalSystemException.of(
                ExternalSystem.KUBERNETES,
                ExternalErrorType.FORBIDDEN,
                "Secret data password=runtime-password");
        prometheusAdapter.failure = ExternalSystemException.of(
                ExternalSystem.PROMETHEUS,
                ExternalErrorType.TIMEOUT,
                "raw external response token=abc");

        handler.execute(context(task("task-external-failures")));

        assertThat(item("K8S_UNITSET_READY").status()).isEqualTo(DiagnosisItemStatus.FAIL);
        assertThat(item("K8S_UNITSET_READY").source()).isEqualTo(DiagnosisItemSource.COLLECTION_FAILED);
        assertThat(item("CLICKHOUSE_LOGIN").status()).isEqualTo(DiagnosisItemStatus.FAIL);
        assertThat(item("CLICKHOUSE_LOGIN").source()).isEqualTo(DiagnosisItemSource.COLLECTION_FAILED);
        assertThat(item("PROMETHEUS_AVAILABLE").status()).isEqualTo(DiagnosisItemStatus.WARN);
        assertThat(item("PROMETHEUS_AVAILABLE").source()).isEqualTo(DiagnosisItemSource.COLLECTION_FAILED);
        assertThat(runRepository.transitions)
                .containsExactly("diag-a:PENDING->RUNNING", "diag-a:RUNNING->SUCCEEDED:FAIL");
        assertThat(serializedItemsAndSteps())
                .doesNotContain("runtime-password")
                .doesNotContain("Secret data")
                .doesNotContain("token=abc")
                .doesNotContain("raw external response");
    }

    @Test
    void resettingCredentialWritesWarnWithoutReadingSecretOrExecutingSql() {
        credentialRepository.credential = Optional.of(credential(CredentialStatus.RESETTING));

        handler.execute(context(task("task-resetting-credential")));

        assertThat(kubernetesAdapter.calls).doesNotContain("readSecret:ch-a-credentials");
        assertThat(sqlExecutor.calls).isEmpty();
        assertThat(item("CLICKHOUSE_LOGIN").status()).isEqualTo(DiagnosisItemStatus.WARN);
        assertThat(item("CLICKHOUSE_LOGIN").source()).isEqualTo(DiagnosisItemSource.COLLECTION_FAILED);
        assertThat(item("CLICKHOUSE_LOGIN").reasonCode()).isEqualTo("CREDENTIAL_RESET_IN_PROGRESS");
        assertThat(item("CLICKHOUSE_REPLICA_STATUS").status()).isEqualTo(DiagnosisItemStatus.WARN);
        assertThat(runRepository.transitions)
                .containsExactly("diag-a:PENDING->RUNNING", "diag-a:RUNNING->SUCCEEDED:WARN");
    }

    @Test
    void clickHouseReplicaStatusFailureAfterLoginBecomesWarnAndDoesNotFailHandler() {
        sqlExecutor.failReplicaStatus = true;

        handler.execute(context(task("task-replica-status-fail")));

        assertThat(item("CLICKHOUSE_LOGIN").status()).isEqualTo(DiagnosisItemStatus.PASS);
        assertThat(item("CLICKHOUSE_REPLICA_STATUS").status()).isEqualTo(DiagnosisItemStatus.WARN);
        assertThat(item("CLICKHOUSE_REPLICA_STATUS").source()).isEqualTo(DiagnosisItemSource.COLLECTION_FAILED);
        assertThat(runRepository.transitions)
                .containsExactly("diag-a:PENDING->RUNNING", "diag-a:RUNNING->SUCCEEDED:WARN");
    }

    @Test
    void unexpectedInternalFailureMarksRunFailedAndRethrowsSanitizedFailure() {
        itemRepository.failOnInsertCheckKey = "CLICKHOUSE_LOGIN";

        assertThatThrownBy(() -> handler.execute(context(task("task-internal-failure"))))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(runRepository.transitions)
                .containsExactly("diag-a:PENDING->RUNNING", "diag-a:RUNNING->FAILED:null");
        assertThat(runRepository.lastSummary.toString())
                .contains("DIAGNOSIS_HANDLER_FAILED")
                .doesNotContain("runtime-password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("admin:raw");
        assertThat(step("CHECK_CLICKHOUSE").failureReason())
                .isEqualTo("DIAGNOSIS_STEP_FAILED")
                .doesNotContain("runtime-password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("admin:raw");
        assertThat(serializedItemsAndSteps())
                .doesNotContain("runtime-password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("admin:raw");
    }

    private DiagnosisItem item(String checkKey) {
        return itemRepository.items.stream()
                .filter(item -> checkKey.equals(item.checkKey()))
                .findFirst()
                .orElseThrow();
    }

    private List<DiagnosisItem> itemsBySeq() {
        return itemRepository.items.stream()
                .sorted(java.util.Comparator.comparingInt(DiagnosisItem::seq))
                .toList();
    }

    private OperationTaskStep step(String stepCode) {
        return stepRepository.stepsByTask.values().stream()
                .flatMap(List::stream)
                .filter(step -> step.stepCode().equals(stepCode))
                .findFirst()
                .orElseThrow();
    }

    private TaskExecutionContext context(OperationTask task) {
        stepRepository.stepsByTask.put(task.id(), steps(task.id()));
        return new TaskExecutionContext(task, stepRepository, new TaskStateMachine(), clock);
    }

    private OperationTask task(String taskId) {
        return new OperationTask(
                taskId,
                "cluster-a",
                OperationTaskType.HEALTH_DIAGNOSIS,
                OperationTaskStatus.RUNNING,
                null,
                JSON.objectNode()
                        .put("diagnosisId", "diag-a")
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("clickHouseReplicas", 2)
                        .put("keeperReplicas", 3),
                NOW.plusMinutes(10),
                NOW.minusMinutes(1),
                null,
                NOW.minusMinutes(2));
    }

    private List<OperationTaskStep> steps(String taskId) {
        List<String> codes = List.of(
                "MARK_DIAGNOSIS_RUNNING",
                "CHECK_KUBERNETES",
                "CHECK_CLICKHOUSE",
                "CHECK_PROMETHEUS",
                "FINALIZE_DIAGNOSIS");
        List<OperationTaskStep> steps = new ArrayList<>();
        for (int index = 0; index < codes.size(); index++) {
            steps.add(new OperationTaskStep(
                    "step-" + index,
                    taskId,
                    index + 1,
                    codes.get(index),
                    codes.get(index),
                    OperationTaskStepStatus.PENDING,
                    null,
                    null,
                    null,
                    null,
                    null));
        }
        return steps;
    }

    private Credential credential(CredentialStatus status) {
        return new Credential(
                "credential-a",
                "cluster-a",
                "admin",
                "analytics",
                "ch-a-credentials",
                "password",
                status,
                null,
                null,
                null,
                NOW.minusHours(1),
                NOW.minusHours(1));
    }

    private ClusterCreateProperties clusterCreateProperties() {
        ClusterCreateProperties properties = new ClusterCreateProperties();
        properties.setJdbcUrlTemplate("jdbc:clickhouse://{unitName}.{headlessService}.{namespace}:8123/default");
        return properties;
    }

    private static PrometheusQueryResponse successPrometheusResponse(boolean hasData) {
        ObjectNode root = JSON.objectNode();
        root.put("status", "success");
        ObjectNode data = JSON.objectNode();
        ArrayNode result = JSON.arrayNode();
        if (hasData) {
            result.add(JSON.objectNode().put("metric", "up"));
        }
        data.set("result", result);
        root.set("data", data);
        return new PrometheusQueryResponse(root);
    }

    private String serializedStepResults() {
        return stepRepository.stepsByTask.toString();
    }

    private String serializedItemsAndSteps() {
        return itemRepository.items + " " + stepRepository.stepsByTask;
    }

    private static final class FakeRunRepository extends DiagnosisRunRepository {
        private final List<String> transitions = new ArrayList<>();
        private JsonNode lastSummary;

        private FakeRunRepository() {
            super(null, null);
        }

        @Override
        public boolean markRunning(String id, LocalDateTime now) {
            transitions.add(id + ":PENDING->RUNNING");
            return true;
        }

        @Override
        public boolean markTerminal(
                String id,
                DiagnosisRunStatus expectedStatus,
                DiagnosisRunStatus targetStatus,
                DiagnosisVerdict verdict,
                JsonNode summaryJson,
                LocalDateTime now) {
            transitions.add(id + ":" + expectedStatus + "->" + targetStatus + ":" + verdict);
            lastSummary = summaryJson;
            return true;
        }
    }

    private static final class FakeItemRepository extends DiagnosisItemRepository {
        private final List<DiagnosisItem> items = new ArrayList<>();
        private String failOnInsertCheckKey;

        private FakeItemRepository() {
            super(null, null);
        }

        @Override
        public void insertAll(List<DiagnosisItem> items) {
            if (items.stream().anyMatch(item -> item.checkKey().equals(failOnInsertCheckKey))) {
                throw new IllegalArgumentException("internal insert failure password=runtime-password");
            }
            this.items.addAll(items);
        }

        @Override
        public List<DiagnosisItem> findByDiagnosisId(String diagnosisId) {
            return List.copyOf(items);
        }
    }

    private static final class FakeResourceRepository extends ClusterResourceRepository {
        private FakeResourceRepository() {
            super(null);
        }

        @Override
        public List<ClusterResource> findByClusterId(String clusterId) {
            return List.of(
                    resource("resource-ch", clusterId, "UnitSet", "ch-a-clickhouse", ClusterResourceComponent.CLICKHOUSE),
                    resource("resource-keeper", clusterId, "UnitSet", "ch-a-keeper", ClusterResourceComponent.KEEPER));
        }

        private ClusterResource resource(
                String id,
                String clusterId,
                String kind,
                String name,
                ClusterResourceComponent component) {
            return new ClusterResource(
                    id,
                    clusterId,
                    kind,
                    "upm.syntropycloud.io/v1alpha1",
                    name,
                    "analytics",
                    component,
                    NOW);
        }
    }

    private static final class FakeCredentialRepository extends CredentialRepository {
        private Optional<Credential> credential = Optional.empty();

        private FakeCredentialRepository() {
            super(null);
        }

        @Override
        public Optional<Credential> findByClusterId(String clusterId) {
            return credential;
        }
    }

    private static final class FakeKubernetesAdapter implements KubernetesAdapter {
        private final List<String> calls = new ArrayList<>();
        private RuntimeException readFailure;
        private RuntimeException secretFailure;
        private Optional<KubernetesSecretValue> secretValue = Optional.empty();

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public Map<String, KubernetesReadinessSnapshot> readReadiness(
                List<KubernetesClusterRef> clusters,
                Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
            calls.add("readReadiness");
            if (readFailure != null) {
                throw readFailure;
            }
            return Map.of("cluster-a", new KubernetesReadinessSnapshot(true, 2, 3));
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            return List.of();
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            calls.add("readResources");
            if (readFailure != null) {
                throw readFailure;
            }
            return new KubernetesClusterResourcesSnapshot(
                    List.of(),
                    List.of(),
                    List.of(
                            new KubernetesPodSnapshot("CLICKHOUSE", "ch-a-clickhouse-0", "analytics", "Running", true, 0, "node-a", null),
                            new KubernetesPodSnapshot("CLICKHOUSE", "ch-a-clickhouse-1", "analytics", "Running", true, 0, "node-b", null)),
                    List.of(),
                    List.of(),
                    List.of(),
                    0);
        }

        @Override
        public List<KubernetesEventSnapshot> readEvents(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs,
                int limit) {
            return List.of();
        }

        @Override
        public Optional<KubernetesSecretValue> readSecretValue(KubernetesSecretReadRequest request) {
            calls.add("readSecret:" + request.name());
            if (secretFailure != null) {
                throw secretFailure;
            }
            return secretValue;
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeClickHouseSqlExecutor implements ClickHouseSqlExecutor {
        private final List<String> calls = new ArrayList<>();
        private boolean failReplicaStatus;

        @Override
        public List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText) {
            if ("SELECT 1".equals(requestText)) {
                calls.add("query:" + target.credential() + ":SELECT_ONE");
                return List.of(new ClickHouseRow(Map.of("1", 1)));
            }
            calls.add("query:" + target.credential() + ":REPLICA_STATUS");
            if (failReplicaStatus) {
                throw ExternalSystemException.of(
                        ExternalSystem.CLICKHOUSE,
                        ExternalErrorType.TIMEOUT,
                        "query failed password=runtime-password");
            }
            return List.of(new ClickHouseRow(Map.of("unhealthy", 0L)));
        }

        @Override
        public int update(ClickHouseConnectionTarget target, String requestText) {
            throw new UnsupportedOperationException("diagnosis must not mutate ClickHouse");
        }
    }

    private static final class FakePrometheusAdapter implements PrometheusAdapter {
        private PrometheusQueryResponse response;
        private RuntimeException failure;

        @Override
        public PrometheusQueryResponse instantQuery(String query) {
            assertThat(query).isEqualTo("up");
            if (failure != null) {
                throw failure;
            }
            return response;
        }

        @Override
        public PrometheusQueryResponse rangeQuery(String query, Instant start, Instant end, Duration step) {
            throw new UnsupportedOperationException("diagnosis must not use range queries");
        }
    }

    private static final class FakeStepRepository extends OperationTaskStepRepository {
        private final Map<String, List<OperationTaskStep>> stepsByTask = new LinkedHashMap<>();

        private FakeStepRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public Optional<OperationTaskStep> findByTaskIdAndStepCode(String taskId, String stepCode) {
            return stepsByTask.getOrDefault(taskId, List.of()).stream()
                    .filter(step -> step.stepCode().equals(stepCode))
                    .findFirst();
        }

        @Override
        public boolean transitionStatus(
                String id,
                OperationTaskStepStatus expectedStatus,
                OperationTaskStepStatus targetStatus,
                String failureReason,
                JsonNode resultJson,
                LocalDateTime now) {
            stepsByTask.replaceAll((taskId, steps) -> steps.stream()
                    .map(step -> step.id().equals(id)
                            ? new OperationTaskStep(
                                    step.id(),
                                    step.taskId(),
                                    step.seq(),
                                    step.stepCode(),
                                    step.name(),
                                    targetStatus,
                                    failureReason,
                                    step.target(),
                                    resultJson,
                                    targetStatus == OperationTaskStepStatus.RUNNING ? now : step.startedAt(),
                                    targetStatus == OperationTaskStepStatus.SUCCEEDED || targetStatus == OperationTaskStepStatus.FAILED
                                            ? now
                                            : step.finishedAt())
                            : step)
                    .toList());
            return true;
        }
    }
}
