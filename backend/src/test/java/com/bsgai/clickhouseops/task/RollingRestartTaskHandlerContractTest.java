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
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodDeleteRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSnapshot;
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
import com.bsgai.clickhouseops.service.cluster.restart.RollingRestartProperties;
import com.bsgai.clickhouseops.service.cluster.restart.RollingRestartTaskHandler;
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

class RollingRestartTaskHandlerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 6, 10, 0);

    private final List<String> events = new ArrayList<>();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-06-06T02:00:00Z"));
    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeResourceRepository resourceRepository = new FakeResourceRepository();
    private final FakeCredentialRepository credentialRepository = new FakeCredentialRepository();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter(events);
    private final FakeSqlExecutor sqlExecutor = new FakeSqlExecutor(events);
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final RollingRestartProperties properties = properties();
    private final RollingRestartTaskHandler handler = new RollingRestartTaskHandler(
            clusterRepository,
            resourceRepository,
            credentialRepository,
            kubernetesAdapter,
            sqlExecutor,
            properties,
            clusterCreateProperties(),
            clock);

    @BeforeEach
    void setUp() {
        clusterRepository.activeById = Optional.of(cluster(2, ClusterLifecyclePhase.RUNNING));
        credentialRepository.credential = Optional.of(credential(CredentialStatus.ACTIVE));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("precheck-password", "rv-0"));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("verify-password-unit0", "rv-1"));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("verify-password-unit1", "rv-2"));
        kubernetesAdapter.resources.add(snapshot(2, List.of("old-0", "old-1"), List.of(true, true), List.of(true, true)));
        kubernetesAdapter.resources.add(snapshot(2, List.of("new-0", "old-1"), List.of(true, true), List.of(true, true)));
        kubernetesAdapter.resources.add(snapshot(2, List.of("new-0", "new-1"), List.of(true, true), List.of(true, true)));
    }

    @Test
    void twoReplicasRestartUnitByUnitAndVerifyEveryReplicaWithFreshSecret() {
        handler.execute(context(task(2)));

        assertThat(kubernetesAdapter.deletedPods)
                .containsExactly("ch-a-clickhouse-0", "ch-a-clickhouse-1");
        assertThat(events)
                .containsSubsequence(
                        "delete:ch-a-clickhouse-0",
                        "query:verify-password-unit0:SELECT_ONE",
                        "query:verify-password-unit0:REPLICA_STATUS",
                        "delete:ch-a-clickhouse-1",
                        "query:verify-password-unit1:SELECT_ONE",
                        "query:verify-password-unit1:REPLICA_STATUS");
        assertThat(sqlExecutor.calls)
                .hasSize(8)
                .allSatisfy(call -> assertThat(call).doesNotContain("precheck-password"));
        assertThat(kubernetesAdapter.secretReadCount).isEqualTo(3);
        assertThat(serializedSteps())
                .doesNotContain("precheck-password")
                .doesNotContain("verify-password-unit0")
                .doesNotContain("verify-password-unit1")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT 1")
                .doesNotContain("system.replicas");
    }

    @Test
    void threeReplicasUseTheSameStableUnitOrder() {
        clusterRepository.activeById = Optional.of(cluster(3, ClusterLifecyclePhase.RUNNING));
        kubernetesAdapter.resetRuntime();
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("precheck-password", "rv-0"));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("verify-password-unit0", "rv-1"));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("verify-password-unit1", "rv-2"));
        kubernetesAdapter.secretValues.add(new KubernetesSecretValue("verify-password-unit2", "rv-3"));
        kubernetesAdapter.resources.add(snapshot(3, List.of("old-0", "old-1", "old-2"), List.of(true, true, true), List.of(true, true, true)));
        kubernetesAdapter.resources.add(snapshot(3, List.of("new-0", "old-1", "old-2"), List.of(true, true, true), List.of(true, true, true)));
        kubernetesAdapter.resources.add(snapshot(3, List.of("new-0", "new-1", "old-2"), List.of(true, true, true), List.of(true, true, true)));
        kubernetesAdapter.resources.add(snapshot(3, List.of("new-0", "new-1", "new-2"), List.of(true, true, true), List.of(true, true, true)));

        handler.execute(context(task(3)));

        assertThat(kubernetesAdapter.deletedPods)
                .containsExactly("ch-a-clickhouse-0", "ch-a-clickhouse-1", "ch-a-clickhouse-2");
        assertThat(sqlExecutor.calls).hasSize(18);
    }

    @Test
    void precheckCredentialUnavailableFailsBeforeAnyPodDelete() {
        credentialRepository.credential = Optional.of(credential(CredentialStatus.OUT_OF_SYNC));

        assertThatThrownBy(() -> handler.execute(context(task(2))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("ROLLING_RESTART_CREDENTIAL_UNAVAILABLE");

        assertThat(kubernetesAdapter.deletedPods).isEmpty();
        assertThat(sqlExecutor.calls).isEmpty();
        assertThat(step("PRECHECK_ROLLING_RESTART").failureReason())
                .isEqualTo("ROLLING_RESTART_CREDENTIAL_UNAVAILABLE");
    }

    @Test
    void precheckMissingTargetPodFailsClosedBeforeDelete() {
        kubernetesAdapter.resources.clear();
        kubernetesAdapter.resources.add(snapshotWithoutPod(2, 0));

        assertThatThrownBy(() -> handler.execute(context(task(2))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("ROLLING_RESTART_TARGET_UNRESOLVED");

        assertThat(kubernetesAdapter.deletedPods).isEmpty();
    }

    @Test
    void precheckRejectsPodNotOwnedByControlPlaneBeforeDelete() {
        kubernetesAdapter.resources.clear();
        kubernetesAdapter.resources.add(snapshotWithOwnership(2, 0, false));

        assertThatThrownBy(() -> handler.execute(context(task(2))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("ROLLING_RESTART_POD_OWNERSHIP_MISMATCH");

        assertThat(kubernetesAdapter.deletedPods).isEmpty();
    }

    @Test
    void deleteNotFoundOrOwnershipMismatchFailsAndStopsBeforeNextUnit() {
        kubernetesAdapter.deleteStatuses.put("ch-a-clickhouse-0", KubernetesOperationStatus.NOT_FOUND);

        assertThatThrownBy(() -> handler.execute(context(task(2))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("ROLLING_RESTART_POD_DELETE_FAILED");

        assertThat(kubernetesAdapter.deletedPods).containsExactly("ch-a-clickhouse-0");
        assertThat(sqlExecutor.calls).isEmpty();
        assertThat(step("DELETE_CLICKHOUSE_POD_0").failureReason())
                .isEqualTo("ROLLING_RESTART_POD_DELETE_FAILED");
    }

    @Test
    void waitRequiresRecreatedPodUidAndKeepsPollingWhenTargetTemporarilyAbsent() {
        kubernetesAdapter.resources.clear();
        kubernetesAdapter.resources.add(snapshot(2, List.of("old-0", "old-1"), List.of(true, true), List.of(true, true)));
        kubernetesAdapter.resources.add(snapshotWithoutPod(2, 0));
        kubernetesAdapter.resources.add(snapshot(2, List.of("old-0", "old-1"), List.of(true, true), List.of(true, true)));
        kubernetesAdapter.resources.add(snapshot(2, List.of("new-0", "old-1"), List.of(true, true), List.of(true, true)));
        kubernetesAdapter.resources.add(snapshot(2, List.of("new-0", "new-1"), List.of(true, true), List.of(true, true)));

        handler.execute(context(task(2)));

        assertThat(kubernetesAdapter.readResourcesCount).isGreaterThanOrEqualTo(5);
        assertThat(kubernetesAdapter.deletedPods)
                .containsExactly("ch-a-clickhouse-0", "ch-a-clickhouse-1");
    }

    @Test
    void unitZeroNotReadyBeforeDeadlinePreventsDeletingUnitOne() {
        properties.setPollInterval(Duration.ofMillis(1));
        kubernetesAdapter.resources.clear();
        kubernetesAdapter.resources.add(snapshot(2, List.of("old-0", "old-1"), List.of(true, true), List.of(true, true)));
        kubernetesAdapter.resources.add(snapshot(2, List.of("new-0", "old-1"), List.of(false, true), List.of(true, true)));
        kubernetesAdapter.advanceClockOnRead = Duration.ofMinutes(11);

        assertThatThrownBy(() -> handler.execute(context(task(2))))
                .isInstanceOf(TaskDeadlineExceededException.class);

        assertThat(kubernetesAdapter.deletedPods).containsExactly("ch-a-clickhouse-0");
        assertThat(sqlExecutor.calls).isEmpty();
    }

    @Test
    void sqlVerifyFailureStopsSubsequentPodDeleteAndDoesNotPersistSensitiveFailure() {
        sqlExecutor.failure = ExternalSystemException.of(
                ExternalSystem.CLICKHOUSE,
                ExternalErrorType.TIMEOUT,
                "SELECT 1 failed password=verify-password-unit0 jdbc:clickhouse://raw");

        assertThatThrownBy(() -> handler.execute(context(task(2))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("ROLLING_RESTART_SQL_VERIFY_FAILED");

        assertThat(kubernetesAdapter.deletedPods).containsExactly("ch-a-clickhouse-0");
        assertThat(step("VERIFY_CLICKHOUSE_UNIT_0").failureReason())
                .isEqualTo("ROLLING_RESTART_SQL_VERIFY_FAILED")
                .doesNotContain("password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT");
        assertThat(serializedSteps())
                .doesNotContain("verify-password-unit0")
                .doesNotContain("jdbc:clickhouse://raw")
                .doesNotContain("SELECT 1 failed");
    }

    @Test
    void keeperPodIsNeverDeleted() {
        handler.execute(context(task(2)));

        assertThat(kubernetesAdapter.deletedPods)
                .allSatisfy(podName -> assertThat(podName).doesNotContain("keeper"));
    }

    private TaskExecutionContext context(OperationTask task) {
        stepRepository.stepsByTask.put(task.id(), steps(task.id(), task.params().get("clickHouseReplicas").asInt()));
        return new TaskExecutionContext(task, stepRepository, new TaskStateMachine(), clock);
    }

    private OperationTask task(int replicas) {
        return new OperationTask(
                "task-rolling",
                "cluster-a",
                OperationTaskType.ROLLING_RESTART,
                OperationTaskStatus.RUNNING,
                null,
                JSON.objectNode()
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("clickHouseReplicas", replicas),
                NOW.plusMinutes(10),
                NOW.minusMinutes(1),
                null,
                NOW.minusMinutes(2));
    }

    private List<OperationTaskStep> steps(String taskId, int replicas) {
        List<String> codes = new ArrayList<>();
        codes.add("PRECHECK_ROLLING_RESTART");
        for (int index = 0; index < replicas; index++) {
            codes.add("DELETE_CLICKHOUSE_POD_" + index);
            codes.add("WAIT_CLICKHOUSE_UNIT_READY_" + index);
            codes.add("VERIFY_CLICKHOUSE_UNIT_" + index);
        }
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
                    code.equals("PRECHECK_ROLLING_RESTART") ? "restart:precheck" : "clickhouse",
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

    private RollingRestartProperties properties() {
        RollingRestartProperties properties = new RollingRestartProperties();
        properties.setTaskTimeout(Duration.ofMinutes(30));
        properties.setPollInterval(Duration.ofMillis(1));
        return properties;
    }

    private com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties clusterCreateProperties() {
        com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties properties =
                new com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties();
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

    private KubernetesClusterResourcesSnapshot snapshot(
            int replicas,
            List<String> podUids,
            List<Boolean> unitReady,
            List<Boolean> podReady) {
        return snapshot(replicas, podUids, unitReady, podReady, true, null);
    }

    private KubernetesClusterResourcesSnapshot snapshotWithOwnership(int replicas, int podIndex, boolean owned) {
        return snapshot(replicas, List.of("old-0", "old-1"), List.of(true, true), List.of(true, true), owned, podIndex);
    }

    private KubernetesClusterResourcesSnapshot snapshotWithoutPod(int replicas, int missingPodIndex) {
        KubernetesClusterResourcesSnapshot full = snapshot(replicas, List.of("old-0", "old-1"), List.of(true, true), List.of(true, true));
        List<KubernetesPodSnapshot> pods = full.pods().stream()
                .filter(pod -> !pod.name().endsWith("-" + missingPodIndex))
                .toList();
        return new KubernetesClusterResourcesSnapshot(full.unitSets(), full.units(), pods, full.services(), full.pvcs(), full.podTemplates(), 0);
    }

    private KubernetesClusterResourcesSnapshot snapshot(
            int replicas,
            List<String> podUids,
            List<Boolean> unitReady,
            List<Boolean> podReady,
            boolean owned,
            Integer ownershipPodIndex) {
        List<KubernetesUnitSetSnapshot> unitSets = List.of(
                new KubernetesUnitSetSnapshot(
                        "CLICKHOUSE",
                        "ch-a-clickhouse",
                        "analytics",
                        replicas,
                        replicas,
                        ResourceReadinessStatus.READY,
                        "Running",
                        ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY),
                new KubernetesUnitSetSnapshot(
                        "KEEPER",
                        "ch-a-keeper",
                        "analytics",
                        3,
                        3,
                        ResourceReadinessStatus.READY,
                        "Running",
                        ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY));
        List<KubernetesUnitSnapshot> units = new ArrayList<>();
        List<KubernetesPodSnapshot> pods = new ArrayList<>();
        for (int index = 0; index < replicas; index++) {
            boolean ready = unitReady.get(index);
            units.add(new KubernetesUnitSnapshot(
                    "CLICKHOUSE",
                    "ch-a-clickhouse-" + index,
                    "analytics",
                    "ch-a-clickhouse-" + index,
                    ready ? ResourceReadinessStatus.READY : ResourceReadinessStatus.NOT_READY,
                    ready ? "Running" : "Pending",
                    ready ? ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY : ReadinessReasonCode.EXPECTED_REPLICAS_NOT_READY));
            boolean podIsOwned = ownershipPodIndex != null && ownershipPodIndex == index ? owned : true;
            pods.add(new KubernetesPodSnapshot(
                    "CLICKHOUSE",
                    "ch-a-clickhouse-" + index,
                    "analytics",
                    podReady.get(index) ? "Running" : "Pending",
                    podReady.get(index),
                    0,
                    "node-" + index,
                    podReady.get(index) ? ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY : ReadinessReasonCode.EXPECTED_REPLICAS_NOT_READY,
                    podUids.get(index),
                    false,
                    podIsOwned));
        }
        pods.add(new KubernetesPodSnapshot(
                "KEEPER",
                "ch-a-keeper-0",
                "analytics",
                "Running",
                true,
                0,
                "node-k",
                ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY,
                "keeper-uid-0",
                false,
                true));
        return new KubernetesClusterResourcesSnapshot(unitSets, units, pods, List.of(), List.of(), List.of(), 0);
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
        private Optional<Cluster> activeById = Optional.empty();

        private FakeClusterRepository() {
            super(null);
        }

        @Override
        public Optional<Cluster> findActiveById(String id) {
            return activeById;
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
        private final ArrayDeque<KubernetesClusterResourcesSnapshot> resources = new ArrayDeque<>();
        private final ArrayDeque<KubernetesSecretValue> secretValues = new ArrayDeque<>();
        private final List<String> deletedPods = new ArrayList<>();
        private final Map<String, KubernetesOperationStatus> deleteStatuses = new LinkedHashMap<>();
        private Duration advanceClockOnRead;
        private int readResourcesCount;
        private int secretReadCount;

        private FakeKubernetesAdapter(List<String> events) {
            this.events = events;
        }

        private void resetRuntime() {
            resources.clear();
            secretValues.clear();
            deletedPods.clear();
            deleteStatuses.clear();
            readResourcesCount = 0;
            secretReadCount = 0;
            events.clear();
        }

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
            return Map.of();
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            events.add("readUnitSets");
            KubernetesClusterResourcesSnapshot snapshot = resources.peek();
            return snapshot == null ? List.of() : snapshot.unitSets();
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            events.add("readResources");
            readResourcesCount++;
            if (advanceClockOnRead != null && readResourcesCount > 1) {
                MutableClock activeClock = MutableClock.current();
                if (activeClock != null) {
                    activeClock.advance(advanceClockOnRead);
                }
            }
            KubernetesClusterResourcesSnapshot snapshot = resources.poll();
            if (snapshot == null) {
                throw ExternalSystemException.of(ExternalSystem.KUBERNETES, ExternalErrorType.TIMEOUT, "transient read timeout");
            }
            return snapshot;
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
            secretReadCount++;
            KubernetesSecretValue value = secretValues.poll();
            return value == null ? Optional.empty() : Optional.of(value);
        }

        @Override
        public KubernetesOperationResult deletePod(KubernetesPodDeleteRequest request) {
            deletedPods.add(request.name());
            events.add("delete:" + request.name());
            KubernetesOperationStatus status = deleteStatuses.getOrDefault(request.name(), KubernetesOperationStatus.DELETED);
            return new KubernetesOperationResult(status, "Pod", request.namespace(), request.name());
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeSqlExecutor implements ClickHouseSqlExecutor {
        private final List<String> events;
        private final List<String> calls = new ArrayList<>();
        private RuntimeException failure;

        private FakeSqlExecutor(List<String> events) {
            this.events = events;
        }

        @Override
        public List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText) {
            String kind = "SELECT 1".equals(requestText) ? "SELECT_ONE" : "REPLICA_STATUS";
            String call = "query:" + target.credential() + ":" + kind;
            calls.add(call);
            events.add(call);
            if (failure != null) {
                throw failure;
            }
            if ("SELECT_ONE".equals(kind)) {
                return List.of(new ClickHouseRow(Map.of("1", 1)));
            }
            return List.of(new ClickHouseRow(Map.of("unhealthy", 0L)));
        }

        @Override
        public int update(ClickHouseConnectionTarget target, String requestText) {
            throw new UnsupportedOperationException("rolling restart must not mutate ClickHouse");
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
