package com.bsgai.clickhouseops.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesConfigMapDeleteRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodTemplateSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretDeleteRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetDeleteRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.service.cluster.delete.ClusterDeletePlanner;
import com.bsgai.clickhouseops.service.cluster.delete.ClusterDeleteProperties;
import com.bsgai.clickhouseops.service.cluster.delete.ClusterDeleteTaskHandler;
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

class ClusterDeleteTaskHandlerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 5, 12, 0);

    private final MutableClock clock = new MutableClock(Instant.parse("2026-06-05T04:00:00Z"));
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter(clock);
    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final ClusterDeleteTaskHandler handler = new ClusterDeleteTaskHandler(
            new ClusterDeletePlanner(),
            kubernetesAdapter,
            clusterRepository,
            properties(),
            clock);

    @Test
    void handlerExecutesConfirmedStepOrderAndSoftDeletesClusterWithoutSensitiveStepResults() {
        handler.execute(context(task("task-success", NOW.plusMinutes(10))));

        assertThat(kubernetesAdapter.calls).containsExactly(
                "deleteUnitSet:ch-prod-clickhouse",
                "readResources:CLICKHOUSE",
                "deleteConfigMap:ch-prod-clickhouse-config-template",
                "deleteSecret:ch-prod-credentials",
                "deleteUnitSet:ch-prod-keeper",
                "readResources:KEEPER",
                "deleteSecret:ch-prod-agent-aes");
        assertThat(clusterRepository.lifecycleUpdates).isEmpty();
        assertThat(clusterRepository.softDeletes).containsExactly("cluster-delete");
        assertThat(serializedSteps())
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("AES_SECRET_KEY")
                .doesNotContain("kubeconfig")
                .doesNotContain("token")
                .doesNotContain("manifest");
    }

    @Test
    void notFoundDeleteResultsAreTreatedAsSuccessfulCleanup() {
        kubernetesAdapter.defaultDeleteStatus = KubernetesOperationStatus.NOT_FOUND;

        handler.execute(context(task("task-not-found", NOW.plusMinutes(10))));

        assertThat(kubernetesAdapter.calls).containsExactly(
                "deleteUnitSet:ch-prod-clickhouse",
                "readResources:CLICKHOUSE",
                "deleteConfigMap:ch-prod-clickhouse-config-template",
                "deleteSecret:ch-prod-credentials",
                "deleteUnitSet:ch-prod-keeper",
                "readResources:KEEPER",
                "deleteSecret:ch-prod-agent-aes");
        assertThat(clusterRepository.softDeletes).containsExactly("cluster-delete");
    }

    @Test
    void ownershipMismatchFailsTaskAndDoesNotContinueLaterSteps() {
        kubernetesAdapter.deleteStatuses.put("UnitSet/ch-prod-clickhouse", KubernetesOperationStatus.OWNERSHIP_MISMATCH);

        assertThatThrownBy(() -> handler.execute(context(task("task-mismatch", NOW.plusMinutes(10)))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ownership");

        assertThat(kubernetesAdapter.calls).containsExactly("deleteUnitSet:ch-prod-clickhouse");
        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-delete:DELETING->DELETE_FAILED");
        assertThat(clusterRepository.softDeletes).isEmpty();
    }

    @Test
    void clickHouseResidualBlocksConfigSecretKeeperAndMarksDeleteFailedOnDeadline() {
        kubernetesAdapter.residualByComponent.put("CLICKHOUSE", residualSnapshot("CLICKHOUSE", "ch-prod-clickhouse"));

        assertThatThrownBy(() -> handler.execute(context(task("task-clickhouse-residual", NOW.plusSeconds(1)))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Residual Kubernetes resources remain");

        assertThat(kubernetesAdapter.calls).containsExactly(
                "deleteUnitSet:ch-prod-clickhouse",
                "readResources:CLICKHOUSE");
        assertThat(kubernetesAdapter.calls).doesNotContain("deleteUnitSet:ch-prod-keeper");
        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-delete:DELETING->DELETE_FAILED");
        assertThat(serializedSteps())
                .contains("UnitSet analytics/ch-prod-clickhouse component=CLICKHOUSE")
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("manifest");
    }

    @Test
    void keeperResidualBlocksSoftDeleteAndMarksDeleteFailedOnDeadline() {
        kubernetesAdapter.residualByComponent.put("KEEPER", residualSnapshot("KEEPER", "ch-prod-keeper"));

        assertThatThrownBy(() -> handler.execute(context(task("task-keeper-residual", NOW.plusSeconds(1)))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Residual Kubernetes resources remain");

        assertThat(kubernetesAdapter.calls).containsExactly(
                "deleteUnitSet:ch-prod-clickhouse",
                "readResources:CLICKHOUSE",
                "deleteConfigMap:ch-prod-clickhouse-config-template",
                "deleteSecret:ch-prod-credentials",
                "deleteUnitSet:ch-prod-keeper",
                "readResources:KEEPER");
        assertThat(clusterRepository.softDeletes).isEmpty();
        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-delete:DELETING->DELETE_FAILED");
    }

    private TaskExecutionContext context(OperationTask task) {
        stepRepository.stepsByTask.put(task.id(), steps(task.id()));
        return new TaskExecutionContext(task, stepRepository, new TaskStateMachine(), clock);
    }

    private OperationTask task(String taskId, LocalDateTime deadline) {
        return new OperationTask(
                taskId,
                "cluster-delete",
                OperationTaskType.DELETE,
                OperationTaskStatus.RUNNING,
                null,
                JSON.objectNode()
                        .put("clusterId", "cluster-delete")
                        .put("name", "ch-prod")
                        .put("namespace", "analytics")
                        .put("clickHouseVersion", "26.3.9.8")
                        .put("clickHouseReplicas", 2)
                        .put("keeperReplicas", 3),
                deadline,
                NOW.minusMinutes(1),
                null,
                NOW.minusMinutes(2));
    }

    private List<OperationTaskStep> steps(String taskId) {
        List<String> codes = List.of(
                "DELETE_CLICKHOUSE_UNITSET",
                "WAIT_CLICKHOUSE_RESOURCES_DELETED",
                "DELETE_CLICKHOUSE_CONFIG_TEMPLATE",
                "DELETE_CREDENTIAL_SECRET",
                "DELETE_KEEPER_UNITSET",
                "WAIT_KEEPER_RESOURCES_DELETED",
                "DELETE_UNIT_AGENT_AES_SECRET",
                "MARK_CLUSTER_DELETED");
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

    private KubernetesClusterResourcesSnapshot residualSnapshot(String component, String unitSetName) {
        return new KubernetesClusterResourcesSnapshot(
                List.of(new KubernetesUnitSetSnapshot(
                        component,
                        unitSetName,
                        "analytics",
                        component.equals("CLICKHOUSE") ? 2 : 3,
                        0,
                        ResourceReadinessStatus.NOT_READY,
                        "Deleting",
                        null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new KubernetesPodTemplateSnapshot(component, unitSetName + "-podtemplate", "analytics")),
                0);
    }

    private String serializedSteps() {
        return stepRepository.stepsByTask.values().toString();
    }

    private static ClusterDeleteProperties properties() {
        ClusterDeleteProperties properties = new ClusterDeleteProperties();
        properties.setResidualPollInterval(Duration.ofMillis(1));
        return properties;
    }

    private static final class FakeKubernetesAdapter implements KubernetesAdapter {
        private final MutableClock clock;
        private final List<String> calls = new ArrayList<>();
        private final Map<String, KubernetesOperationStatus> deleteStatuses = new LinkedHashMap<>();
        private final Map<String, KubernetesClusterResourcesSnapshot> residualByComponent = new LinkedHashMap<>();
        private KubernetesOperationStatus defaultDeleteStatus = KubernetesOperationStatus.DELETED;

        private FakeKubernetesAdapter(MutableClock clock) {
            this.clock = clock;
        }

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public KubernetesOperationResult deleteUnitSet(KubernetesUnitSetDeleteRequest request) {
            calls.add("deleteUnitSet:" + request.name());
            return result("UnitSet", request.namespace(), request.name());
        }

        @Override
        public KubernetesOperationResult deleteConfigMap(KubernetesConfigMapDeleteRequest request) {
            calls.add("deleteConfigMap:" + request.name());
            return result("ConfigMap", request.namespace(), request.name());
        }

        @Override
        public KubernetesOperationResult deleteSecret(KubernetesSecretDeleteRequest request) {
            calls.add("deleteSecret:" + request.name());
            return result("Secret", request.namespace(), request.name());
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            String component = topLevelResourceRefs.stream()
                    .filter(ref -> "UnitSet".equals(ref.kind()))
                    .map(KubernetesResourceRef::component)
                    .map(String::toUpperCase)
                    .findFirst()
                    .orElse("UNKNOWN");
            calls.add("readResources:" + component);
            KubernetesClusterResourcesSnapshot snapshot =
                    residualByComponent.getOrDefault(component, KubernetesClusterResourcesSnapshot.empty());
            if (residualByComponent.containsKey(component)) {
                clock.advance(Duration.ofSeconds(2));
            }
            return snapshot;
        }

        private KubernetesOperationResult result(String kind, String namespace, String name) {
            KubernetesOperationStatus status = deleteStatuses.getOrDefault(kind + "/" + name, defaultDeleteStatus);
            return new KubernetesOperationResult(status, kind, namespace, name);
        }

        @Override
        public Map<String, KubernetesReadinessSnapshot> readReadiness(
                List<KubernetesClusterRef> clusters,
                Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
            return Map.of();
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            return List.of();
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

    private static final class FakeClusterRepository extends ClusterRepository {
        private final List<String> lifecycleUpdates = new ArrayList<>();
        private final List<String> softDeletes = new ArrayList<>();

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

        @Override
        public boolean softDelete(String id, LocalDateTime deletedAt) {
            softDeletes.add(id);
            return true;
        }

        @Override
        public boolean softDelete(String id, ClusterLifecyclePhase expectedPhase, LocalDateTime deletedAt) {
            softDeletes.add(id);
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

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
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
