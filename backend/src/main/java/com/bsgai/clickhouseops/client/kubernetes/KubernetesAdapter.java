package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.client.common.ExternalSystem;
import java.util.List;
import java.util.Map;

public interface KubernetesAdapter extends AutoCloseable {

    ExternalSystem system();

    void validateConfiguration();

    Map<String, KubernetesReadinessSnapshot> readReadiness(
            List<KubernetesClusterRef> clusters,
            Map<String, List<KubernetesResourceRef>> resourcesByClusterId);

    List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs);

    KubernetesClusterResourcesSnapshot readResources(
            KubernetesClusterRef cluster,
            List<KubernetesResourceRef> topLevelResourceRefs);

    List<KubernetesEventSnapshot> readEvents(
            KubernetesClusterRef cluster,
            List<KubernetesResourceRef> topLevelResourceRefs,
            int limit);

    default KubernetesOperationResult applyUnitSet(KubernetesUnitSetApplyRequest request) {
        throw new UnsupportedOperationException("Kubernetes write operations are not supported by this adapter.");
    }

    default KubernetesOperationResult deleteUnitSet(KubernetesUnitSetDeleteRequest request) {
        throw new UnsupportedOperationException("Kubernetes write operations are not supported by this adapter.");
    }

    default KubernetesOperationResult applySecret(KubernetesSecretApplyRequest request) {
        throw new UnsupportedOperationException("Kubernetes write operations are not supported by this adapter.");
    }

    default KubernetesOperationResult deleteSecret(KubernetesSecretDeleteRequest request) {
        throw new UnsupportedOperationException("Kubernetes write operations are not supported by this adapter.");
    }

    default KubernetesOperationResult deletePod(KubernetesPodDeleteRequest request) {
        throw new UnsupportedOperationException("Kubernetes write operations are not supported by this adapter.");
    }

    @Override
    void close();
}
