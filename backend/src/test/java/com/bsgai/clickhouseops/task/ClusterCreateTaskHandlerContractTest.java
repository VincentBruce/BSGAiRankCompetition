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
import com.bsgai.clickhouseops.client.kubernetes.KubernetesConfigMapApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesConfigMapSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.config.task.TaskRuntimeProperties;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreatePlanner;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateTaskHandler;
import com.bsgai.clickhouseops.service.cluster.create.ClusterSensitiveValueGenerator;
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
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class ClusterCreateTaskHandlerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-05T04:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 5, 12, 0);

    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter();
    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final FakeClickHouseSqlExecutor clickHouseSqlExecutor = new FakeClickHouseSqlExecutor();
    private final ClusterCreateTaskHandler handler = new ClusterCreateTaskHandler(
            new ClusterCreatePlanner(() -> "cluster-create"),
            kubernetesAdapter,
            new DeterministicSensitiveValueGenerator(),
            properties(),
            clusterRepository,
            clickHouseSqlExecutor,
            CLOCK);

    @Test
    void handlerExecutesConfirmedStepOrderAndMarksClusterRunningWithoutSensitiveStepResults() {
        kubernetesAdapter.sourceConfigMap = sourceConfigMap();

        handler.execute(context(task("task-success")));

        assertThat(kubernetesAdapter.calls).containsExactly(
                "applySecret:ch-prod-credentials",
                "applySecret:ch-prod-agent-aes",
                "applyUnitSet:ch-prod-keeper",
                "readUnitSets:ch-prod-keeper",
                "readConfigMap:upm-system/clickhouse-26.3.9.8-config-template",
                "applyConfigMap:ch-prod-clickhouse-config-template",
                "applyUnitSet:ch-prod-clickhouse",
                "readUnitSets:ch-prod-clickhouse");
        assertThat(clickHouseSqlExecutor.targets)
                .extracting(ClickHouseConnectionTarget::username)
                .containsExactly("admin", "admin", "default", "admin", "admin", "default");
        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-create:CREATING->RUNNING");
        assertThat(kubernetesAdapter.appliedConfigMap.annotations())
                .containsEntry("kubectl.kubernetes.io/default-container-version", "26.3.9.8");
        String renderedConfig = renderedConfig();
        assertThat(renderedConfig)
                .contains("password_sha256_hex")
                .contains("sha256sum")
                .contains("secretRead \"ch-prod-credentials\"")
                .contains("<no_password/>")
                .doesNotContainPattern("(?s)<password_sha256_hex>[0-9a-f]{64}</password_sha256_hex>")
                .doesNotContainPattern("(?s)<default>\\s*<profile>default</profile>\\s*<networks>\\s*<ip>::/0</ip>")
                .doesNotContain("max_concurrent_queries")
                .doesNotContain(DeterministicSensitiveValueGenerator.PASSWORD);
        assertThat(serializedStepResults())
                .doesNotContain(DeterministicSensitiveValueGenerator.PASSWORD)
                .doesNotContain(DeterministicSensitiveValueGenerator.AES_KEY)
                .doesNotContain("password_sha256_hex")
                .doesNotContain("jdbc:clickhouse")
                .doesNotContain("SELECT");
    }

    @Test
    void sourceConfigMapMissingFailsClusterAndSkipsClickHouseUnitSetAndVerification() {
        kubernetesAdapter.sourceConfigMap = Optional.empty();

        assertThatThrownBy(() -> handler.execute(context(task("task-source-missing"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ConfigMap source is missing");

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-create:CREATING->CREATE_FAILED");
        assertThat(kubernetesAdapter.calls)
                .doesNotContain("applyUnitSet:ch-prod-clickhouse");
        assertThat(clickHouseSqlExecutor.targets).isEmpty();
        assertThat(serializedStepFailures()).doesNotContain("password", "SELECT", "jdbc:clickhouse");
    }

    @Test
    void sourceConfigMapReadExceptionFailsClusterWithSanitizedReason() {
        kubernetesAdapter.configMapReadFailure = ExternalSystemException.of(
                ExternalSystem.KUBERNETES,
                ExternalErrorType.FORBIDDEN,
                "Kubernetes external call failed: FORBIDDEN");

        assertThatThrownBy(() -> handler.execute(context(task("task-source-read-failure"))))
                .isInstanceOf(ExternalSystemException.class);

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-create:CREATING->CREATE_FAILED");
        assertThat(kubernetesAdapter.calls)
                .contains("readConfigMap:upm-system/clickhouse-26.3.9.8-config-template")
                .doesNotContain("applyUnitSet:ch-prod-clickhouse");
        assertThat(serializedStepFailures()).doesNotContain("password", "SELECT", "jdbc:clickhouse", "template-body");
    }

    @Test
    void targetConfigMapOwnershipMismatchFailsClusterAndSkipsClickHouseUnitSet() {
        kubernetesAdapter.sourceConfigMap = sourceConfigMap();
        kubernetesAdapter.configMapApplyStatus = KubernetesOperationStatus.OWNERSHIP_MISMATCH;

        assertThatThrownBy(() -> handler.execute(context(task("task-configmap-mismatch"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ownership");

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-create:CREATING->CREATE_FAILED");
        assertThat(kubernetesAdapter.calls)
                .contains("applyConfigMap:ch-prod-clickhouse-config-template")
                .doesNotContain("applyUnitSet:ch-prod-clickhouse");
    }

    @Test
    void targetConfigMapApplyExceptionFailsClusterWithSanitizedReason() {
        kubernetesAdapter.sourceConfigMap = sourceConfigMap();
        kubernetesAdapter.configMapApplyFailure = ExternalSystemException.of(
                ExternalSystem.KUBERNETES,
                ExternalErrorType.FORBIDDEN,
                "Kubernetes external call failed: FORBIDDEN");

        assertThatThrownBy(() -> handler.execute(context(task("task-configmap-apply-failure"))))
                .isInstanceOf(ExternalSystemException.class);

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-create:CREATING->CREATE_FAILED");
        assertThat(kubernetesAdapter.calls)
                .contains("applyConfigMap:ch-prod-clickhouse-config-template")
                .doesNotContain("applyUnitSet:ch-prod-clickhouse");
        assertThat(serializedStepFailures())
                .doesNotContain(DeterministicSensitiveValueGenerator.PASSWORD)
                .doesNotContain("password_sha256_hex")
                .doesNotContain("template-body");
    }

    @Test
    void runtimeSecretFailureStopsBeforeKeeperAndDoesNotLeakSecretValue() {
        kubernetesAdapter.secretFailure = ExternalSystemException.of(
                ExternalSystem.KUBERNETES,
                ExternalErrorType.FORBIDDEN,
                "Kubernetes external call failed: FORBIDDEN");

        assertThatThrownBy(() -> handler.execute(context(task("task-secret-failure"))))
                .isInstanceOf(ExternalSystemException.class);

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-create:CREATING->CREATE_FAILED");
        assertThat(kubernetesAdapter.calls)
                .containsExactly("applySecret:ch-prod-credentials");
        assertThat(serializedStepFailures())
                .doesNotContain(DeterministicSensitiveValueGenerator.PASSWORD)
                .doesNotContain(DeterministicSensitiveValueGenerator.AES_KEY);
    }

    @Test
    void credentialVerificationFailureMarksCreateFailedAndDoesNotDeleteResources() {
        kubernetesAdapter.sourceConfigMap = sourceConfigMap();
        clickHouseSqlExecutor.adminEmptyCredentialAccepted = true;

        assertThatThrownBy(() -> handler.execute(context(task("task-verify-failure"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Admin empty credential");

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-create:CREATING->CREATE_FAILED");
        assertThat(kubernetesAdapter.calls).noneMatch(call -> call.startsWith("delete"));
        assertThat(serializedStepResults()).doesNotContain(DeterministicSensitiveValueGenerator.PASSWORD);
    }

    @Test
    void defaultEmptyCredentialAcceptanceMarksCreateFailed() {
        kubernetesAdapter.sourceConfigMap = sourceConfigMap();
        clickHouseSqlExecutor.defaultEmptyCredentialAccepted = true;

        assertThatThrownBy(() -> handler.execute(context(task("task-default-verify-failure"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Default empty credential");

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-create:CREATING->CREATE_FAILED");
        assertThat(kubernetesAdapter.calls).noneMatch(call -> call.startsWith("delete"));
        assertThat(serializedStepResults()).doesNotContain(DeterministicSensitiveValueGenerator.PASSWORD);
    }

    @Test
    void credentialVerificationExternalFailureStoresGenericStepReason() {
        kubernetesAdapter.sourceConfigMap = sourceConfigMap();
        clickHouseSqlExecutor.authenticatedFailure = ExternalSystemException.of(
                ExternalSystem.CLICKHOUSE,
                ExternalErrorType.UNKNOWN,
                "jdbc:clickhouse://ch-prod-clickhouse-0.analytics.svc.cluster.local:8123/default SELECT 1");

        assertThatThrownBy(() -> handler.execute(context(task("task-verify-external-failure"))))
                .isInstanceOf(ExternalSystemException.class);

        assertThat(serializedStepFailures())
                .contains("External system call failed with redacted detail.")
                .doesNotContain("jdbc:clickhouse")
                .doesNotContain("SELECT");
    }

    private TaskExecutionContext context(OperationTask task) {
        stepRepository.stepsByTask.put(task.id(), steps(task.id()));
        return new TaskExecutionContext(task, stepRepository, new TaskStateMachine(), CLOCK);
    }

    private OperationTask task(String taskId) {
        return new OperationTask(
                taskId,
                "cluster-create",
                OperationTaskType.CREATE,
                OperationTaskStatus.RUNNING,
                null,
                JSON.objectNode()
                        .put("clusterId", "cluster-create")
                        .put("name", "ch-prod")
                        .put("namespace", "analytics")
                        .put("clickHouseReplicas", 2)
                        .put("clickHouseCpu", "500m")
                        .put("clickHouseMemory", "2Gi")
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
                "WRITE_RUNTIME_SECRETS",
                "CREATE_KEEPER_UNITSET",
                "WAIT_KEEPER_READY",
                "APPLY_CLICKHOUSE_CONFIG_TEMPLATE",
                "CREATE_CLICKHOUSE_UNITSET",
                "WAIT_CLICKHOUSE_READY",
                "VERIFY_CLICKHOUSE_CREDENTIAL",
                "MARK_CLUSTER_RUNNING");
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

    private String serializedStepResults() {
        return stepRepository.stepsByTask.values().toString();
    }

    private String serializedStepFailures() {
        return stepRepository.stepsByTask.values().toString();
    }

    private Optional<KubernetesConfigMapSnapshot> sourceConfigMap() {
        return Optional.of(new KubernetesConfigMapSnapshot(
                "upm-system",
                "clickhouse-26.3.9.8-config-template",
                Map.of("clickhouse", sourceTemplate())));
    }

    private String sourceTemplate() {
        return """
                <clickhouse>
                  <profiles>
                    <default>
                      <max_threads>{{ getv "/settings/max_threads" }}</max_threads>
                      <max_concurrent_queries>{{ getv "/settings/max_concurrent_queries" }}</max_concurrent_queries>
                    </default>
                  </profiles>
                  <users>
                    <default>
                      <profile>default</profile>
                      <networks>
                        <ip>::/0</ip>
                      </networks>
                      <access_management>1</access_management>
                    </default>
                  </users>
                </clickhouse>
                """;
    }

    private String renderedConfig() {
        return kubernetesAdapter.appliedConfigMap.data().get("clickhouse");
    }

    private static ClusterCreateProperties properties() {
        ClusterCreateProperties properties = new ClusterCreateProperties();
        properties.setTaskTimeout(Duration.ofMinutes(60));
        properties.setReadyPollInterval(Duration.ofMillis(1));
        properties.setPackageNamespace("upm-system");
        properties.setJdbcUrlTemplate("jdbc:clickhouse://{unitName}.{headlessService}.{namespace}.svc.cluster.local:8123/default");
        return properties;
    }

    private static final class DeterministicSensitiveValueGenerator extends ClusterSensitiveValueGenerator {
        static final String PASSWORD = "FixedCreatePassword_1234567890ab";
        static final String AES_KEY = "0123456789abcdef0123456789abcdef";

        @Override
        public String generateInitialPassword() {
            return PASSWORD;
        }

        @Override
        public String generateUnitAgentAesKey() {
            return AES_KEY;
        }
    }

    private static final class FakeKubernetesAdapter implements KubernetesAdapter {
        private final List<String> calls = new ArrayList<>();
        private Optional<KubernetesConfigMapSnapshot> sourceConfigMap = Optional.empty();
        private KubernetesOperationStatus configMapApplyStatus = KubernetesOperationStatus.APPLIED;
        private RuntimeException secretFailure;
        private RuntimeException configMapReadFailure;
        private RuntimeException configMapApplyFailure;
        private KubernetesConfigMapApplyRequest appliedConfigMap;

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public KubernetesOperationResult applySecret(KubernetesSecretApplyRequest request) {
            calls.add("applySecret:" + request.name());
            if (secretFailure != null) {
                throw secretFailure;
            }
            return new KubernetesOperationResult(KubernetesOperationStatus.APPLIED, "Secret", request.namespace(), request.name());
        }

        @Override
        public KubernetesOperationResult applyUnitSet(KubernetesUnitSetApplyRequest request) {
            calls.add("applyUnitSet:" + request.name());
            return new KubernetesOperationResult(KubernetesOperationStatus.APPLIED, "UnitSet", request.namespace(), request.name());
        }

        @Override
        public Optional<KubernetesConfigMapSnapshot> readConfigMap(String namespace, String name) {
            calls.add("readConfigMap:" + namespace + "/" + name);
            if (configMapReadFailure != null) {
                throw configMapReadFailure;
            }
            return sourceConfigMap;
        }

        @Override
        public KubernetesOperationResult applyConfigMap(KubernetesConfigMapApplyRequest request) {
            calls.add("applyConfigMap:" + request.name());
            if (configMapApplyFailure != null) {
                throw configMapApplyFailure;
            }
            appliedConfigMap = request;
            return new KubernetesOperationResult(configMapApplyStatus, "ConfigMap", request.namespace(), request.name());
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            KubernetesResourceRef ref = unitSetRefs.getFirst();
            calls.add("readUnitSets:" + ref.name());
            int expected = ref.name().endsWith("-keeper") ? 3 : 2;
            return List.of(new KubernetesUnitSetSnapshot(
                    ref.component().toUpperCase(),
                    ref.name(),
                    ref.namespace(),
                    expected,
                    expected,
                    ResourceReadinessStatus.READY,
                    "Running",
                    null));
        }

        @Override
        public Map<String, KubernetesReadinessSnapshot> readReadiness(
                List<KubernetesClusterRef> clusters,
                Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
            return Map.of();
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            return KubernetesClusterResourcesSnapshot.empty();
        }

        @Override
        public List<KubernetesEventSnapshot> readEvents(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs,
                int limit) {
            return List.of();
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeClickHouseSqlExecutor implements ClickHouseSqlExecutor {
        private final List<ClickHouseConnectionTarget> targets = new ArrayList<>();
        private boolean adminEmptyCredentialAccepted;
        private boolean defaultEmptyCredentialAccepted;
        private RuntimeException authenticatedFailure;

        @Override
        public List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText) {
            targets.add(target);
            if (!target.credential().isEmpty() && authenticatedFailure != null) {
                throw authenticatedFailure;
            }
            if (target.credential().isEmpty()
                    && "admin".equals(target.username())
                    && !adminEmptyCredentialAccepted) {
                throw ExternalSystemException.of(
                        ExternalSystem.CLICKHOUSE,
                        ExternalErrorType.AUTHENTICATION_FAILED,
                        "ClickHouse external call failed: AUTHENTICATION_FAILED");
            }
            if (target.credential().isEmpty()
                    && "default".equals(target.username())
                    && !defaultEmptyCredentialAccepted) {
                throw ExternalSystemException.of(
                        ExternalSystem.CLICKHOUSE,
                        ExternalErrorType.AUTHENTICATION_FAILED,
                        "ClickHouse external call failed: AUTHENTICATION_FAILED");
            }
            return List.of();
        }

        @Override
        public int update(ClickHouseConnectionTarget target, String requestText) {
            throw new UnsupportedOperationException("create handler must not run SQL bootstrap");
        }
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private final List<String> lifecycleUpdates = new ArrayList<>();

        private FakeClusterRepository() {
            super(null);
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

    private static final class FakeStepRepository extends OperationTaskStepRepository {
        private final Map<String, List<OperationTaskStep>> stepsByTask = new LinkedHashMap<>();

        private FakeStepRepository() {
            super(null, null);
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
            for (Map.Entry<String, List<OperationTaskStep>> entry : stepsByTask.entrySet()) {
                List<OperationTaskStep> steps = new ArrayList<>(entry.getValue());
                for (int index = 0; index < steps.size(); index++) {
                    OperationTaskStep step = steps.get(index);
                    if (step.id().equals(id) && step.status() == expectedStatus) {
                        steps.set(index, new OperationTaskStep(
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
                                targetStatus == OperationTaskStepStatus.RUNNING ? null : now));
                        stepsByTask.put(entry.getKey(), steps);
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
