package com.bsgai.clickhouseops.service.cluster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesServicePortSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesServiceSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.dto.cluster.ClusterDetailResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterEventsResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterListResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterResourcesResponse;
import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;
import com.bsgai.clickhouseops.dto.cluster.ReadinessStatus;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterPage;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class ClusterReadServiceContractTest {

    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 6, 1, 10, 30, 0);
    private static final JsonNode EMPTY_JSON = JsonNodeFactory.instance.objectNode();

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeClusterResourceRepository resourceRepository = new FakeClusterResourceRepository();
    private final FakeOperationTaskRepository taskRepository = new FakeOperationTaskRepository();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter();
    private final ClusterReadService service = new ClusterReadService(
            clusterRepository, resourceRepository, taskRepository, kubernetesAdapter);

    @Test
    void listAggregatesDbKubernetesReadinessMonitoringAndLastOperationWithoutNPlusOne() {
        Cluster running = cluster("cluster-a", "analytics", "ch-a", ClusterLifecyclePhase.RUNNING, 2, true);
        Cluster creating = cluster("cluster-b", "analytics", "ch-b", ClusterLifecyclePhase.CREATING, 3, false);
        clusterRepository.page = new ClusterPage(List.of(running, creating), 2);
        resourceRepository.byClusterIds.put("cluster-a", List.of(unitSetResource("resource-a", running, ClusterResourceComponent.CLICKHOUSE)));
        resourceRepository.byClusterIds.put("cluster-b", List.of(unitSetResource("resource-b", creating, ClusterResourceComponent.KEEPER)));
        taskRepository.latestByClusterId.put("cluster-a", task("task-new", "cluster-a", OperationTaskType.HEALTH_DIAGNOSIS, OperationTaskStatus.SUCCEEDED, 5));
        kubernetesAdapter.readinessByClusterId.put("cluster-a", new KubernetesReadinessSnapshot(true, 2, 3));
        kubernetesAdapter.readinessByClusterId.put("cluster-b", new KubernetesReadinessSnapshot(true, 0, 0));

        ClusterListResponse response = service.listClusters(null, null, 1, 20);

        assertThat(response.total()).isEqualTo(2);
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().getFirst().readiness().status()).isEqualTo(ReadinessStatus.READY);
        assertThat(response.items().getFirst().readiness().reasonCode())
                .isEqualTo(ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY);
        assertThat(response.items().getFirst().readiness().evidence())
                .containsEntry("clickHouseExpected", 2)
                .containsEntry("clickHouseReady", 2)
                .containsEntry("keeperExpected", 3)
                .containsEntry("keeperReady", 3);
        assertThat(response.items().getFirst().monitoring().status()).isEqualTo("NOT_CHECKED");
        assertThat(response.items().getFirst().lastOperation().taskId()).isEqualTo("task-new");
        assertThat(response.items().get(1).readiness().status()).isEqualTo(ReadinessStatus.CREATING);
        assertThat(response.items().get(1).monitoring().status()).isEqualTo("DISABLED");
        assertThat(kubernetesAdapter.readinessCallCount).hasValue(1);
        assertThat(kubernetesAdapter.readinessRequests).hasSize(2);
    }

    @ParameterizedTest
    @MethodSource("readinessMappingCases")
    void readinessMappingFollowsLifecyclePriorityAndRunningKubernetesState(
            ClusterLifecyclePhase lifecyclePhase,
            KubernetesReadinessSnapshot snapshot,
            RuntimeException kubernetesFailure,
            ReadinessStatus expectedStatus,
            ReadinessReasonCode expectedReasonCode) {
        Cluster cluster = cluster("cluster-mapping", "analytics", "ch-map", lifecyclePhase, 2, true);
        clusterRepository.page = new ClusterPage(List.of(cluster), 1);
        resourceRepository.byClusterIds.put(cluster.id(), List.of(unitSetResource("resource-map", cluster, ClusterResourceComponent.CLICKHOUSE)));
        if (snapshot != null) {
            kubernetesAdapter.readinessByClusterId.put(cluster.id(), snapshot);
        }
        kubernetesAdapter.readinessFailure = kubernetesFailure;

        ClusterListResponse response = service.listClusters(null, null, 1, 20);

        assertThat(response.items().getFirst().readiness().status()).isEqualTo(expectedStatus);
        assertThat(response.items().getFirst().readiness().reasonCode()).isEqualTo(expectedReasonCode);
    }

    @Test
    void detailUsesActiveClusterTopLevelUnitSetsAndMarksUnreadableStatusUnknown() {
        Cluster cluster = cluster("cluster-detail", "analytics", "ch-detail", ClusterLifecyclePhase.RUNNING, 2, true);
        clusterRepository.activeById.put(cluster.id(), cluster);
        resourceRepository.byClusterIds.put(cluster.id(), List.of(unitSetResource("resource-detail", cluster, ClusterResourceComponent.CLICKHOUSE)));
        taskRepository.latestByClusterId.put(cluster.id(), task("task-detail", cluster.id(), OperationTaskType.CREATE, OperationTaskStatus.FAILED, 2));
        kubernetesAdapter.unitSetsByName.put(
                "analytics/ch-detail-clickhouse",
                new KubernetesUnitSetSnapshot(
                        "CLICKHOUSE",
                        "ch-detail-clickhouse",
                        "analytics",
                        2,
                        null,
                        ResourceReadinessStatus.UNKNOWN,
                        null,
                        ReadinessReasonCode.K8S_STATUS_UNREADABLE));
        kubernetesAdapter.readinessByClusterId.put(cluster.id(), new KubernetesReadinessSnapshot(false, null, 3));

        ClusterDetailResponse response = service.getCluster(cluster.id());

        assertThat(response.id()).isEqualTo(cluster.id());
        assertThat(response.spec().clickHouseReplicas()).isEqualTo(2);
        assertThat(response.readiness().status()).isEqualTo(ReadinessStatus.UNKNOWN);
        assertThat(response.readiness().reasonCode()).isEqualTo(ReadinessReasonCode.K8S_STATUS_UNREADABLE);
        assertThat(response.unitSets()).hasSize(1);
        assertThat(response.unitSets().getFirst().readyReplicas()).isNull();
        assertThat(response.lastOperation().taskId()).isEqualTo("task-detail");
    }

    @Test
    void missingOrDeletedClusterReturnsBusiness404() {
        assertThatThrownBy(() -> service.getCluster("missing"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_NOT_FOUND));
    }

    @Test
    void resourcesReturnBusinessErrorForKubernetesReadFailureAndNeverPartialArrays() {
        Cluster cluster = cluster("cluster-resources", "analytics", "ch-resources", ClusterLifecyclePhase.RUNNING, 2, true);
        clusterRepository.activeById.put(cluster.id(), cluster);
        kubernetesAdapter.resourcesFailure = kubernetesFailure("token=/raw-token");

        assertThatThrownBy(() -> service.getResources(cluster.id()))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.KUBERNETES_RESOURCE_READ_FAILED));
    }

    @Test
    void resourcesExposePvcAttributionDegradationSignal() {
        Cluster cluster = cluster("cluster-resources-ok", "analytics", "ch-resources-ok", ClusterLifecyclePhase.RUNNING, 2, true);
        clusterRepository.activeById.put(cluster.id(), cluster);
        kubernetesAdapter.resources = new KubernetesClusterResourcesSnapshot(
                List.of(),
                List.of(),
                List.of(),
                List.of(new KubernetesServiceSnapshot(
                        "CLICKHOUSE",
                        "ch-resources-ok",
                        "analytics",
                        "ClusterIP",
                        List.of(new KubernetesServicePortSnapshot("http", 8123, "TCP")),
                        "10.0.0.1")),
                List.of(),
                List.of(),
                2);

        ClusterResourcesResponse response = service.getResources(cluster.id());

        assertThat(response.clusterId()).isEqualTo(cluster.id());
        assertThat(response.services()).hasSize(1);
        assertThat(response.unattributedPvcCount()).isEqualTo(2);
    }

    @Test
    void eventsReturnBusinessErrorForKubernetesReadFailure() {
        Cluster cluster = cluster("cluster-events", "analytics", "ch-events", ClusterLifecyclePhase.RUNNING, 2, true);
        clusterRepository.activeById.put(cluster.id(), cluster);
        kubernetesAdapter.eventsFailure = kubernetesFailure("password=raw");

        assertThatThrownBy(() -> service.getEvents(cluster.id(), 20))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.KUBERNETES_RESOURCE_READ_FAILED));
    }

    @Test
    void eventsReturnSnapshotsWithoutPersistenceOrGeneratedDisplayText() {
        Cluster cluster = cluster("cluster-events-ok", "analytics", "ch-events-ok", ClusterLifecyclePhase.RUNNING, 2, true);
        clusterRepository.activeById.put(cluster.id(), cluster);
        kubernetesAdapter.events = List.of(new KubernetesEventSnapshot(
                "Warning",
                "FailedScheduling",
                "0/3 nodes are available",
                "Pod",
                "ch-events-ok-0",
                BASE_TIME,
                BASE_TIME.plusMinutes(2),
                3));

        ClusterEventsResponse response = service.getEvents(cluster.id(), 20);

        assertThat(response.clusterId()).isEqualTo(cluster.id());
        assertThat(response.limit()).isEqualTo(20);
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().getFirst().message()).isEqualTo("0/3 nodes are available");
    }

    private static Stream<Arguments> readinessMappingCases() {
        return Stream.of(
                Arguments.of(
                        ClusterLifecyclePhase.CREATING,
                        new KubernetesReadinessSnapshot(true, 2, 3),
                        null,
                        ReadinessStatus.CREATING,
                        ReadinessReasonCode.LIFECYCLE_CREATING),
                Arguments.of(
                        ClusterLifecyclePhase.DELETING,
                        new KubernetesReadinessSnapshot(true, 2, 3),
                        null,
                        ReadinessStatus.DELETING,
                        ReadinessReasonCode.LIFECYCLE_DELETING),
                Arguments.of(
                        ClusterLifecyclePhase.CREATE_FAILED,
                        new KubernetesReadinessSnapshot(true, 2, 3),
                        null,
                        ReadinessStatus.FAILED,
                        ReadinessReasonCode.LIFECYCLE_FAILED),
                Arguments.of(
                        ClusterLifecyclePhase.DELETE_FAILED,
                        new KubernetesReadinessSnapshot(true, 2, 3),
                        null,
                        ReadinessStatus.FAILED,
                        ReadinessReasonCode.LIFECYCLE_FAILED),
                Arguments.of(
                        ClusterLifecyclePhase.RUNNING,
                        null,
                        ExternalSystemException.of(ExternalSystem.KUBERNETES, ExternalErrorType.TIMEOUT, "Kubernetes failed"),
                        ReadinessStatus.UNKNOWN,
                        ReadinessReasonCode.K8S_READ_FAILED),
                Arguments.of(
                        ClusterLifecyclePhase.RUNNING,
                        new KubernetesReadinessSnapshot(false, null, 3),
                        null,
                        ReadinessStatus.UNKNOWN,
                        ReadinessReasonCode.K8S_STATUS_UNREADABLE),
                Arguments.of(
                        ClusterLifecyclePhase.RUNNING,
                        new KubernetesReadinessSnapshot(true, 2, 3),
                        null,
                        ReadinessStatus.READY,
                        ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY),
                Arguments.of(
                        ClusterLifecyclePhase.RUNNING,
                        new KubernetesReadinessSnapshot(true, 1, 3),
                        null,
                        ReadinessStatus.NOT_READY,
                        ReadinessReasonCode.EXPECTED_REPLICAS_NOT_READY));
    }

    private Cluster cluster(
            String id,
            String namespace,
            String name,
            ClusterLifecyclePhase lifecyclePhase,
            int clickHouseReplicas,
            boolean monitoringEnabled) {
        return new Cluster(
                id,
                name,
                namespace,
                "26.3.9.8",
                clickHouseReplicas,
                3,
                "2",
                "4Gi",
                "100Gi",
                "standard",
                monitoringEnabled,
                lifecyclePhase,
                BASE_TIME,
                BASE_TIME.plusMinutes(1),
                null);
    }

    private ClusterResource unitSetResource(String id, Cluster cluster, ClusterResourceComponent component) {
        return new ClusterResource(
                id,
                cluster.id(),
                "UnitSet",
                "upm.syntropycloud.io/v1alpha2",
                cluster.name() + "-" + component.databaseValue(),
                cluster.namespace(),
                component,
                BASE_TIME);
    }

    private OperationTask task(
            String id,
            String clusterId,
            OperationTaskType type,
            OperationTaskStatus status,
            int createdAtMinutes) {
        return new OperationTask(id, clusterId, type, status, null, EMPTY_JSON, null, null, null, BASE_TIME.plusMinutes(createdAtMinutes));
    }

    private ExternalSystemException kubernetesFailure(String message) {
        return ExternalSystemException.of(ExternalSystem.KUBERNETES, ExternalErrorType.UNKNOWN, message);
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private ClusterPage page = new ClusterPage(List.of(), 0);
        private final Map<String, Cluster> activeById = new HashMap<>();

        private FakeClusterRepository() {
            super(null);
        }

        @Override
        public ClusterPage findActivePage(String keyword, ClusterLifecyclePhase phase, int page, int size) {
            return this.page;
        }

        @Override
        public Optional<Cluster> findActiveById(String id) {
            return Optional.ofNullable(activeById.get(id));
        }
    }

    private static final class FakeClusterResourceRepository extends ClusterResourceRepository {
        private final Map<String, List<ClusterResource>> byClusterIds = new LinkedHashMap<>();

        private FakeClusterResourceRepository() {
            super(null);
        }

        @Override
        public Map<String, List<ClusterResource>> findByClusterIds(List<String> clusterIds) {
            Map<String, List<ClusterResource>> result = new LinkedHashMap<>();
            clusterIds.forEach(clusterId -> result.put(clusterId, byClusterIds.getOrDefault(clusterId, List.of())));
            return result;
        }

        @Override
        public List<ClusterResource> findByClusterId(String clusterId) {
            return byClusterIds.getOrDefault(clusterId, List.of());
        }
    }

    private static final class FakeOperationTaskRepository extends OperationTaskRepository {
        private final Map<String, OperationTask> latestByClusterId = new HashMap<>();

        private FakeOperationTaskRepository() {
            super(null, null);
        }

        @Override
        public Map<String, OperationTask> findLatestByClusterIds(List<String> clusterIds) {
            Map<String, OperationTask> result = new HashMap<>();
            clusterIds.stream()
                    .filter(latestByClusterId::containsKey)
                    .forEach(clusterId -> result.put(clusterId, latestByClusterId.get(clusterId)));
            return result;
        }

        @Override
        public Optional<OperationTask> findLatestByClusterId(String clusterId) {
            return Optional.ofNullable(latestByClusterId.get(clusterId));
        }
    }

    private static final class FakeKubernetesAdapter implements KubernetesAdapter {
        private final Map<String, KubernetesReadinessSnapshot> readinessByClusterId = new HashMap<>();
        private final Map<String, KubernetesUnitSetSnapshot> unitSetsByName = new HashMap<>();
        private final List<KubernetesClusterRef> readinessRequests = new ArrayList<>();
        private final AtomicInteger readinessCallCount = new AtomicInteger();
        private RuntimeException readinessFailure;
        private KubernetesClusterResourcesSnapshot resources = KubernetesClusterResourcesSnapshot.empty();
        private RuntimeException resourcesFailure;
        private List<KubernetesEventSnapshot> events = List.of();
        private RuntimeException eventsFailure;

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
            readinessCallCount.incrementAndGet();
            readinessRequests.addAll(clusters);
            if (readinessFailure != null) {
                throw readinessFailure;
            }
            return readinessByClusterId;
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            return unitSetRefs.stream()
                    .map(ref -> unitSetsByName.get(ref.namespace() + "/" + ref.name()))
                    .filter(java.util.Objects::nonNull)
                    .toList();
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            if (resourcesFailure != null) {
                throw resourcesFailure;
            }
            return resources;
        }

        @Override
        public List<KubernetesEventSnapshot> readEvents(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs,
                int limit) {
            if (eventsFailure != null) {
                throw eventsFailure;
            }
            return events.stream().limit(limit).toList();
        }

        @Override
        public void close() {
        }
    }
}
