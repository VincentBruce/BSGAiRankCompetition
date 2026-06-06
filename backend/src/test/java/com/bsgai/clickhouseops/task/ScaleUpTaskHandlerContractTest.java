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
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.service.cluster.scale.ScaleUpProperties;
import com.bsgai.clickhouseops.service.cluster.scale.ScaleUpTaskHandler;
import com.bsgai.clickhouseops.service.diagnosis.ClusterHealthChecker;
import com.bsgai.clickhouseops.service.diagnosis.HealthCheckRequest;
import com.bsgai.clickhouseops.service.diagnosis.HealthCheckResult;
import com.bsgai.clickhouseops.service.diagnosis.HealthCheckSource;
import com.bsgai.clickhouseops.service.diagnosis.HealthCheckStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;

class ScaleUpTaskHandlerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 6, 10, 0);

    private final List<String> events = new ArrayList<>();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-06-06T02:00:00Z"));
    private final FakeClusterRepository clusterRepository = new FakeClusterRepository(events);
    private final FakeResourceRepository resourceRepository = new FakeResourceRepository();
    private final FakeCredentialRepository credentialRepository = new FakeCredentialRepository();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter(events);
    private final FakeSqlExecutor sqlExecutor = new FakeSqlExecutor(events);
    private final FakeHealthChecker healthChecker = new FakeHealthChecker(events);
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final ScaleUpProperties properties = properties();
    private final ScaleUpTaskHandler handler = new ScaleUpTaskHandler(
            clusterRepository,
            resourceRepository,
            credentialRepository,
            kubernetesAdapter,
            sqlExecutor,
            healthChecker,
            properties,
            clusterCreateProperties(),
            clock);

    @BeforeEach
    void setUp() {
        clusterRepository.activeById = Optional.of(cluster(2, ClusterLifecyclePhase.RUNNING));
        credentialRepository.credential = Optional.of(credential(CredentialStatus.ACTIVE));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("precheck-password", "rv-0"));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("sentinel-password", "rv-1"));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("topology-password", "rv-2"));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("verify-password", "rv-3"));
        kubernetesAdapter.unitSets.add(List.of(unitSet(2, 2), keeperUnitSet()));
        kubernetesAdapter.unitSets.add(List.of(unitSet(3, 3)));
        kubernetesAdapter.resources = resources(2);
        sqlExecutor.topologyReplicaCounts.add(3L);
        sqlExecutor.unhealthyReplicaCounts.add(0L);
        sqlExecutor.unhealthyReplicaCounts.add(0L);
        sqlExecutor.unhealthyReplicaCounts.add(0L);
        sqlExecutor.sentinelReadableOnReplica2 = true;
    }

    @Test
    void successPathAppliesUnitSetMarksDbWaitsTopologyVerifiesSentinelAndPersistsOnlySafeStepResults() {
        handler.execute(context(task()));

        assertThat(handler.taskType()).isEqualTo(OperationTaskType.SCALE_OUT);
        assertThat(events)
                .containsSubsequence(
                        "health:2",
                        "sql-update:0:SENTINEL_DDL",
                        "sql-update:1:SENTINEL_DDL",
                        "sql-update:0:SENTINEL_WRITE",
                        "apply:ch-a-clickhouse:3",
                        "mark:2->3",
                        "readUnitSets",
                        "sql-query:2:TOPOLOGY",
                        "sql-query:2:SENTINEL_READ",
                        "health:3");
        assertThat(kubernetesAdapter.appliedUnitSet).isNotNull();
        assertThat(kubernetesAdapter.appliedUnitSet.spec())
                .containsEntry("type", "clickhouse")
                .containsEntry("version", "26.3.9.8")
                .containsEntry("units", 3);
        assertThat(kubernetesAdapter.appliedUnitSet.annotations())
                .containsEntry("upm.api/clickhouse-keeper.service-name", "ch-a-keeper");
        assertThat(clusterRepository.currentReplicas).isEqualTo(3);
        assertThat(healthChecker.requests)
                .extracting(HealthCheckRequest::expectedClickHouseReplicas)
                .containsExactly(2, 3);
        assertThat(serializedSteps())
                .contains("PRECHECKED")
                .contains("WRITTEN")
                .contains("APPLIED")
                .contains("READY")
                .contains("VERIFIED")
                .doesNotContain("precheck-password")
                .doesNotContain("sentinel-password")
                .doesNotContain("topology-password")
                .doesNotContain("verify-password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ")
                .doesNotContain("CREATE ")
                .doesNotContain("INSERT ")
                .doesNotContain("token")
                .doesNotContain("kubeconfig");
    }

    @Test
    void precheckFailureStopsBeforeSentinelApplyOrDbUpdate() {
        credentialRepository.credential = Optional.of(credential(CredentialStatus.OUT_OF_SYNC));

        assertThatThrownBy(() -> handler.execute(context(task())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SCALE_UP_CREDENTIAL_UNAVAILABLE");

        assertThat(kubernetesAdapter.appliedUnitSet).isNull();
        assertThat(clusterRepository.currentReplicas).isEqualTo(2);
        assertThat(sqlExecutor.calls).isEmpty();
        assertThat(step("PRECHECK_SCALE_UP").failureReason()).isEqualTo("SCALE_UP_CREDENTIAL_UNAVAILABLE");
    }

    @Test
    void preScaleCheckFailBlocksBeforeSentinelApplyAndDbUpdate() {
        healthChecker.preResults = List.of(check("CLICKHOUSE_LOGIN", HealthCheckStatus.FAIL));

        assertThatThrownBy(() -> handler.execute(context(task())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SCALE_UP_PRECHECK_FAILED");

        assertThat(sqlExecutor.calls).isEmpty();
        assertThat(kubernetesAdapter.appliedUnitSet).isNull();
        assertThat(clusterRepository.currentReplicas).isEqualTo(2);
        assertThat(step("RUN_PRE_SCALE_CHECKS").failureReason()).isEqualTo("SCALE_UP_PRECHECK_FAILED");
    }

    @Test
    void preScaleWarnContinuesAndRecordsOnlySummary() {
        healthChecker.preResults = List.of(
                check("PROMETHEUS_AVAILABLE", HealthCheckStatus.WARN),
                check("CLICKHOUSE_LOGIN", HealthCheckStatus.PASS));

        handler.execute(context(task()));

        assertThat(step("RUN_PRE_SCALE_CHECKS").resultJson().toString())
                .contains("\"warn\":1")
                .contains("\"fail\":0")
                .doesNotContain("PROMETHEUS raw response")
                .doesNotContain("password");
        assertThat(kubernetesAdapter.appliedUnitSet).isNotNull();
        assertThat(clusterRepository.currentReplicas).isEqualTo(3);
    }

    @Test
    void dbUpdateRunsOnlyAfterApplyAndFailureDoesNotRollbackOrWait() {
        clusterRepository.markResult = false;

        assertThatThrownBy(() -> handler.execute(context(task())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SCALE_UP_EXPECTED_REPLICA_UPDATE_FAILED");

        assertThat(events).containsSubsequence("apply:ch-a-clickhouse:3", "mark:2->3");
        assertThat(events).doesNotContain("sql-query:2:TOPOLOGY");
        assertThat(clusterRepository.currentReplicas).isEqualTo(2);
        assertThat(step("MARK_CLUSTER_EXPECTED_REPLICAS").failureReason())
                .isEqualTo("SCALE_UP_EXPECTED_REPLICA_UPDATE_FAILED");
    }

    @Test
    void failureAfterDbUpdateDoesNotRollbackExpectedReplicas() {
        healthChecker.postResults = List.of(check("CLICKHOUSE_REPLICA_STATUS", HealthCheckStatus.FAIL));

        assertThatThrownBy(() -> handler.execute(context(task())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SCALE_UP_POSTCHECK_FAILED");

        assertThat(clusterRepository.currentReplicas).isEqualTo(3);
        assertThat(clusterRepository.rollbackCalls).isZero();
        assertThat(step("RUN_POST_SCALE_CHECKS").failureReason()).isEqualTo("SCALE_UP_POSTCHECK_FAILED");
    }

    @Test
    void sentinelReadFromOldReplicaCannotSubstituteNewReplicaVerification() {
        properties.setPollInterval(Duration.ofMillis(1));
        sqlExecutor.sentinelReadableOnReplica2 = false;
        sqlExecutor.advanceClockOnSentinelRead = Duration.ofMinutes(11);

        assertThatThrownBy(() -> handler.execute(context(task())))
                .isInstanceOf(TaskDeadlineExceededException.class);

        assertThat(sqlExecutor.calls).contains("query:2:SENTINEL_READ");
        assertThat(sqlExecutor.calls).doesNotContain("query:0:SENTINEL_READ", "query:1:SENTINEL_READ");
        assertThat(clusterRepository.currentReplicas).isEqualTo(3);
    }

    @Test
    void sqlFailureReasonAndStepResultAreSanitized() {
        sqlExecutor.failure = ExternalSystemException.of(
                ExternalSystem.CLICKHOUSE,
                ExternalErrorType.TIMEOUT,
                "SELECT 1 failed password=topology-password jdbc:clickhouse://raw");
        sqlExecutor.advanceClockOnFailure = Duration.ofMinutes(11);

        assertThatThrownBy(() -> handler.execute(context(task())))
                .isInstanceOf(TaskDeadlineExceededException.class);

        assertThat(step("VERIFY_CLICKHOUSE_TOPOLOGY").failureReason())
                .isEqualTo("SCALE_UP_STEP_TIMEOUT")
                .doesNotContain("password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT");
        assertThat(serializedSteps())
                .doesNotContain("topology-password")
                .doesNotContain("jdbc:clickhouse://raw")
                .doesNotContain("SELECT 1 failed");
    }

    @Test
    void fatalClickHouseTopologyFailureFailsFastWithSafeReason() {
        sqlExecutor.failure = ExternalSystemException.of(
                ExternalSystem.CLICKHOUSE,
                ExternalErrorType.AUTHENTICATION_FAILED,
                "auth failed password=topology-password jdbc:clickhouse://raw");
        sqlExecutor.advanceClockOnFailure = Duration.ofMinutes(11);

        assertThatThrownBy(() -> handler.execute(context(task())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SCALE_UP_TOPOLOGY_UNREADY");

        assertThat(step("VERIFY_CLICKHOUSE_TOPOLOGY").failureReason())
                .isEqualTo("SCALE_UP_TOPOLOGY_UNREADY")
                .doesNotContain("password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("auth failed");
        assertThat(clusterRepository.currentReplicas).isEqualTo(3);
        assertThat(clusterRepository.rollbackCalls).isZero();
    }

    private TaskExecutionContext context(OperationTask task) {
        stepRepository.stepsByTask.put(task.id(), steps(task.id()));
        return new TaskExecutionContext(task, stepRepository, new TaskStateMachine(), clock);
    }

    private OperationTask task() {
        return new OperationTask(
                "task-scale",
                "cluster-a",
                OperationTaskType.SCALE_OUT,
                OperationTaskStatus.RUNNING,
                null,
                JSON.objectNode()
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("fromReplicas", 2)
                        .put("targetReplicas", 3)
                        .put("keeperReplicas", 3)
                        .put("clickHouseCpu", "2")
                        .put("clickHouseMemory", "4Gi")
                        .put("clickHouseDiskSize", "100Gi")
                        .put("storageClass", "standard")
                        .put("monitoringEnabled", true),
                NOW.plusMinutes(10),
                NOW.minusMinutes(1),
                null,
                NOW.minusMinutes(2));
    }

    private List<OperationTaskStep> steps(String taskId) {
        List<String> codes = List.of(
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
        List<OperationTaskStep> steps = new ArrayList<>();
        for (int index = 0; index < codes.size(); index++) {
            String code = codes.get(index);
            steps.add(new OperationTaskStep(
                    "step-" + index,
                    taskId,
                    index + 1,
                    code,
                    code,
                    OperationTaskStepStatus.PENDING,
                    null,
                    code,
                    null,
                    null,
                    null));
        }
        return steps;
    }

    private OperationTaskStep step(String stepCode) {
        return stepRepository.stepsByTask.values().stream()
                .flatMap(List::stream)
                .filter(step -> step.stepCode().equals(stepCode))
                .findFirst()
                .orElseThrow();
    }

    private String serializedSteps() {
        return stepRepository.stepsByTask.toString();
    }

    private ScaleUpProperties properties() {
        ScaleUpProperties properties = new ScaleUpProperties();
        properties.setTaskTimeout(Duration.ofMinutes(45));
        properties.setPollInterval(Duration.ofMillis(1));
        return properties;
    }

    private ClusterCreateProperties clusterCreateProperties() {
        ClusterCreateProperties properties = new ClusterCreateProperties();
        properties.setJdbcUrlTemplate("jdbc:clickhouse://{unitName}.{headlessService}.{namespace}:8123/default");
        return properties;
    }

    private Cluster cluster(int replicas, ClusterLifecyclePhase phase) {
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
                null);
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

    private KubernetesClusterResourcesSnapshot resources(int replicas) {
        List<KubernetesUnitSnapshot> units = new ArrayList<>();
        List<KubernetesPodSnapshot> pods = new ArrayList<>();
        for (int index = 0; index < replicas; index++) {
            units.add(new KubernetesUnitSnapshot(
                    "CLICKHOUSE",
                    "ch-a-clickhouse-" + index,
                    "analytics",
                    "ch-a-clickhouse-" + index,
                    ResourceReadinessStatus.READY,
                    "Running",
                    ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY));
            pods.add(new KubernetesPodSnapshot(
                    "CLICKHOUSE",
                    "ch-a-clickhouse-" + index,
                    "analytics",
                    "Running",
                    true,
                    0,
                    "node-" + index,
                    ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY,
                    "uid-" + index,
                    false,
                    true));
        }
        return new KubernetesClusterResourcesSnapshot(
                List.of(unitSet(replicas, replicas), keeperUnitSet()),
                units,
                pods,
                List.of(),
                List.of(),
                List.of(),
                0);
    }

    private KubernetesUnitSetSnapshot unitSet(int desired, int ready) {
        return new KubernetesUnitSetSnapshot(
                "CLICKHOUSE",
                "ch-a-clickhouse",
                "analytics",
                desired,
                ready,
                desired == ready ? ResourceReadinessStatus.READY : ResourceReadinessStatus.NOT_READY,
                desired == ready ? "Running" : "Pending",
                desired == ready ? ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY : ReadinessReasonCode.EXPECTED_REPLICAS_NOT_READY);
    }

    private KubernetesUnitSetSnapshot keeperUnitSet() {
        return new KubernetesUnitSetSnapshot(
                "KEEPER",
                "ch-a-keeper",
                "analytics",
                3,
                3,
                ResourceReadinessStatus.READY,
                "Running",
                ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY);
    }

    private HealthCheckResult check(String key, HealthCheckStatus status) {
        return new HealthCheckResult(
                key,
                status,
                status == HealthCheckStatus.PASS ? HealthCheckSource.CLICKHOUSE_SQL : HealthCheckSource.COLLECTION_FAILED,
                status == HealthCheckStatus.PASS ? null : key + "_FAILED",
                JSON.objectNode().put("summary", key));
    }

    private static ClusterResource resource(String id, String kind, String name, ClusterResourceComponent component) {
        return new ClusterResource(
                id,
                "cluster-a",
                kind,
                "upm.syntropycloud.io/v1alpha2",
                name,
                "analytics",
                component,
                NOW);
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private final List<String> events;
        private Optional<Cluster> activeById = Optional.empty();
        private int currentReplicas = 2;
        private boolean markResult = true;
        private int rollbackCalls;

        private FakeClusterRepository(List<String> events) {
            super(null);
            this.events = events;
        }

        @Override
        public Optional<Cluster> findActiveById(String id) {
            return activeById;
        }

        @Override
        public boolean markClickHouseReplicas(
                String id,
                ClusterLifecyclePhase expectedPhase,
                int expectedReplicas,
                int targetReplicas,
                LocalDateTime updatedAt) {
            events.add("mark:" + expectedReplicas + "->" + targetReplicas);
            if (markResult) {
                currentReplicas = targetReplicas;
            }
            return markResult;
        }
    }

    private static final class FakeResourceRepository extends ClusterResourceRepository {
        private FakeResourceRepository() {
            super(null);
        }

        @Override
        public List<ClusterResource> findByClusterId(String clusterId) {
            return List.of(
                    resource("resource-ch", "UnitSet", "ch-a-clickhouse", ClusterResourceComponent.CLICKHOUSE),
                    resource("resource-keeper", "UnitSet", "ch-a-keeper", ClusterResourceComponent.KEEPER));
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
        private final List<String> events;
        private final ArrayDeque<KubernetesSecretValue> secretValues = new ArrayDeque<>();
        private final ArrayDeque<List<KubernetesUnitSetSnapshot>> unitSets = new ArrayDeque<>();
        private KubernetesClusterResourcesSnapshot resources = KubernetesClusterResourcesSnapshot.empty();
        private KubernetesUnitSetApplyRequest appliedUnitSet;

        private FakeKubernetesAdapter(List<String> events) {
            this.events = events;
        }

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public Map<String, com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot> readReadiness(
                List<KubernetesClusterRef> clusters,
                Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
            return Map.of();
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            events.add("readUnitSets");
            List<KubernetesUnitSetSnapshot> snapshots = unitSets.poll();
            return snapshots == null ? List.of() : snapshots;
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            events.add("readResources");
            return resources;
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
            KubernetesSecretValue value = secretValues.poll();
            return value == null ? Optional.empty() : Optional.of(value);
        }

        @Override
        public KubernetesOperationResult applyUnitSet(KubernetesUnitSetApplyRequest request) {
            appliedUnitSet = request;
            events.add("apply:" + request.name() + ":" + request.spec().get("units"));
            return new KubernetesOperationResult(KubernetesOperationStatus.APPLIED, "UnitSet", request.namespace(), request.name());
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeSqlExecutor implements ClickHouseSqlExecutor {
        private final List<String> events;
        private final List<String> calls = new ArrayList<>();
        private final ArrayDeque<Long> topologyReplicaCounts = new ArrayDeque<>();
        private final ArrayDeque<Long> unhealthyReplicaCounts = new ArrayDeque<>();
        private boolean sentinelReadableOnReplica2;
        private RuntimeException failure;
        private Duration advanceClockOnFailure;
        private Duration advanceClockOnSentinelRead;

        private FakeSqlExecutor(List<String> events) {
            this.events = events;
        }

        @Override
        public List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText) {
            if (failure != null) {
                if (advanceClockOnFailure != null) {
                    MutableClock.current().advance(advanceClockOnFailure);
                }
                throw failure;
            }
            int replica = replica(target);
            String kind = queryKind(requestText);
            calls.add("query:" + replica + ":" + kind);
            events.add("sql-query:" + replica + ":" + kind);
            if ("TOPOLOGY".equals(kind)) {
                return List.of(new ClickHouseRow(Map.of("replica_count", topologyReplicaCounts.removeFirst())));
            }
            if ("REPLICA_STATUS".equals(kind)) {
                return List.of(new ClickHouseRow(Map.of("unhealthy", unhealthyReplicaCounts.removeFirst())));
            }
            if ("SENTINEL_READ".equals(kind)) {
                if (advanceClockOnSentinelRead != null) {
                    MutableClock.current().advance(advanceClockOnSentinelRead);
                }
                return sentinelReadableOnReplica2 && replica == 2
                        ? List.of(new ClickHouseRow(Map.of("sentinel_id", sentinelId(requestText))))
                        : List.of();
            }
            return List.of(new ClickHouseRow(Map.of("1", 1)));
        }

        @Override
        public int update(ClickHouseConnectionTarget target, String requestText) {
            int replica = replica(target);
            String kind = updateKind(requestText);
            calls.add("update:" + replica + ":" + kind);
            events.add("sql-update:" + replica + ":" + kind);
            return 1;
        }

        private int replica(ClickHouseConnectionTarget target) {
            String jdbcUrl = target.jdbcUrl();
            if (jdbcUrl.contains("clickhouse-2")) {
                return 2;
            }
            if (jdbcUrl.contains("clickhouse-1")) {
                return 1;
            }
            return 0;
        }

        private String queryKind(String requestText) {
            if (requestText.contains("system.clusters")) {
                return "TOPOLOGY";
            }
            if (requestText.contains("system.replicas")) {
                return "REPLICA_STATUS";
            }
            if (requestText.contains("scale_sentinel")) {
                return "SENTINEL_READ";
            }
            return "SELECT_ONE";
        }

        private String updateKind(String requestText) {
            if (requestText.contains("INSERT INTO")) {
                return "SENTINEL_WRITE";
            }
            if (requestText.contains("scale_sentinel")) {
                return "SENTINEL_DDL";
            }
            return "SQL_UPDATE";
        }

        private String sentinelId(String requestText) {
            String marker = "sentinel_id = '";
            int start = requestText.indexOf(marker);
            if (start < 0) {
                return "";
            }
            int valueStart = start + marker.length();
            int valueEnd = requestText.indexOf("'", valueStart);
            return valueEnd < 0 ? "" : requestText.substring(valueStart, valueEnd);
        }
    }

    private static final class FakeHealthChecker implements ClusterHealthChecker {
        private final List<String> events;
        private final List<HealthCheckRequest> requests = new ArrayList<>();
        private List<HealthCheckResult> preResults = List.of();
        private List<HealthCheckResult> postResults = List.of();

        private FakeHealthChecker(List<String> events) {
            this.events = events;
        }

        @Override
        public List<HealthCheckResult> check(HealthCheckRequest request) {
            requests.add(request);
            events.add("health:" + request.expectedClickHouseReplicas());
            return request.expectedClickHouseReplicas() == 2 ? preResults : postResults;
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

    private static final class MutableClock extends Clock {
        private static final ThreadLocal<MutableClock> ACTIVE = new ThreadLocal<>();
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
            ACTIVE.set(this);
        }

        static MutableClock current() {
            return ACTIVE.get();
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Shanghai");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
