package com.bsgai.clickhouseops.service.cluster.create;

import static org.assertj.core.api.Assertions.assertThat;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesExistingResource;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ClusterCreatePreflightServiceContractTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 5, 12, 0);

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter();
    private final ClusterCreatePreflightService service = new ClusterCreatePreflightService(
            clusterRepository,
            kubernetesAdapter,
            new ClusterCreatePlanner(() -> "cluster-preflight"));

    @Test
    void activeClusterNameBlocksBeforeKubernetesReads() {
        clusterRepository.activeByName.put("analytics/ch-prod", cluster("existing", ClusterLifecyclePhase.RUNNING, null));

        ClusterCreatePreflightResult result = service.preflight(command(true));

        assertThat(result.status()).isEqualTo(ClusterCreatePreflightStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo(ClusterCreatePreflightFailureReason.ACTIVE_CLUSTER_EXISTS);
        assertThat(result.blocker()).isNull();
        assertThat(kubernetesAdapter.calls).isEmpty();
    }

    @Test
    void deletedClusterDoesNotBlockWhenActiveNameQueryIsEmpty() {
        kubernetesAdapter.namespaceExists = true;

        ClusterCreatePreflightResult result = service.preflight(command(false));

        assertThat(result.status()).isEqualTo(ClusterCreatePreflightStatus.PASSED);
        assertThat(kubernetesAdapter.calls).containsExactly("namespaceExists:analytics", "findExistingResources:analytics");
    }

    @Test
    void missingNamespaceBlocksAndSkipsResidualChecks() {
        kubernetesAdapter.namespaceExists = false;

        ClusterCreatePreflightResult result = service.preflight(command(true));

        assertThat(result.status()).isEqualTo(ClusterCreatePreflightStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo(ClusterCreatePreflightFailureReason.NAMESPACE_NOT_FOUND);
        assertThat(kubernetesAdapter.calls).containsExactly("namespaceExists:analytics");
    }

    @Test
    void kubernetesReadFailureIsMappedToSanitizedPreflightFailure() {
        kubernetesAdapter.namespaceFailure = ExternalSystemException.of(
                ExternalSystem.KUBERNETES,
                ExternalErrorType.FORBIDDEN,
                "token=raw password=raw");

        ClusterCreatePreflightResult result = service.preflight(command(true));

        assertThat(result.status()).isEqualTo(ClusterCreatePreflightStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo(ClusterCreatePreflightFailureReason.KUBERNETES_READ_FAILED);
        assertThat(result.message().toLowerCase()).doesNotContain("token", "password");
    }

    @Test
    void residualResourceBlocksAndReturnsExactBlocker() {
        kubernetesAdapter.namespaceExists = true;
        kubernetesAdapter.existingResources = List.of(new KubernetesExistingResource(
                "PodTemplate",
                "analytics",
                "ch-prod-clickhouse-podtemplate"));

        ClusterCreatePreflightResult result = service.preflight(command(true));

        assertThat(result.status()).isEqualTo(ClusterCreatePreflightStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo(ClusterCreatePreflightFailureReason.RESIDUAL_RESOURCE_EXISTS);
        assertThat(result.blocker()).isEqualTo(new KubernetesExistingResource(
                "PodTemplate",
                "analytics",
                "ch-prod-clickhouse-podtemplate"));
    }

    @Test
    void residualCheckUsesDeterministicTopLevelAndDerivedResourceNames() {
        kubernetesAdapter.namespaceExists = true;

        ClusterCreatePreflightResult result = service.preflight(command(true));

        assertThat(result.status()).isEqualTo(ClusterCreatePreflightStatus.PASSED);
        assertThat(kubernetesAdapter.lastResourceRefs)
                .extracting(ref -> ref.kind() + ":" + ref.name())
                .contains(
                        "UnitSet:ch-prod-keeper",
                        "UnitSet:ch-prod-clickhouse",
                        "Secret:ch-prod-credentials",
                        "Secret:ch-prod-agent-aes",
                        "Unit:ch-prod-keeper-0",
                        "Unit:ch-prod-keeper-1",
                        "Unit:ch-prod-keeper-2",
                        "Unit:ch-prod-clickhouse-0",
                        "Unit:ch-prod-clickhouse-1",
                        "Pod:ch-prod-clickhouse-0",
                        "PersistentVolumeClaim:ch-prod-clickhouse-0-data",
                        "Service:ch-prod-clickhouse-svc",
                        "Service:ch-prod-clickhouse-headless-svc",
                        "Service:ch-prod-clickhouse-0-svc",
                        "ConfigMap:ch-prod-clickhouse-config-template",
                        "ConfigMap:ch-prod-clickhouse-0-config-value",
                        "PodTemplate:ch-prod-clickhouse-podtemplate",
                        "PodMonitor:ch-prod-clickhouse-exporter-podmon");
    }

    @Test
    void disabledMonitoringDoesNotAskForPodMonitorResiduals() {
        kubernetesAdapter.namespaceExists = true;

        ClusterCreatePreflightResult result = service.preflight(command(false));

        assertThat(result.status()).isEqualTo(ClusterCreatePreflightStatus.PASSED);
        assertThat(kubernetesAdapter.lastResourceRefs)
                .extracting(KubernetesResourceRef::kind)
                .doesNotContain("PodMonitor");
    }

    private ClusterCreateCommand command(boolean monitoringEnabled) {
        return new ClusterCreateCommand(
                "ch-prod",
                "analytics",
                2,
                "500m",
                "2Gi",
                "100Gi",
                null,
                monitoringEnabled);
    }

    private Cluster cluster(String id, ClusterLifecyclePhase phase, LocalDateTime deletedAt) {
        return new Cluster(
                id,
                "ch-prod",
                "analytics",
                "26.3.9.8",
                2,
                3,
                "500m",
                "2Gi",
                "100Gi",
                null,
                true,
                phase,
                NOW,
                NOW,
                deletedAt);
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private final Map<String, Cluster> activeByName = new HashMap<>();

        private FakeClusterRepository() {
            super(null);
        }

        @Override
        public Optional<Cluster> findActiveByName(String namespace, String name) {
            return Optional.ofNullable(activeByName.get(namespace + "/" + name));
        }
    }

    private static final class FakeKubernetesAdapter implements KubernetesAdapter {
        private final List<String> calls = new ArrayList<>();
        private boolean namespaceExists;
        private RuntimeException namespaceFailure;
        private List<KubernetesExistingResource> existingResources = List.of();
        private List<KubernetesResourceRef> lastResourceRefs = List.of();

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public boolean namespaceExists(String namespace) {
            calls.add("namespaceExists:" + namespace);
            if (namespaceFailure != null) {
                throw namespaceFailure;
            }
            return namespaceExists;
        }

        @Override
        public List<KubernetesExistingResource> findExistingResources(
                String namespace,
                List<KubernetesResourceRef> resourceRefs) {
            calls.add("findExistingResources:" + namespace);
            lastResourceRefs = List.copyOf(resourceRefs);
            return existingResources;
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
}
