package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.client.common.ExternalSystem;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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

    default boolean namespaceExists(String namespace) {
        throw new UnsupportedOperationException("Kubernetes namespace preflight is not supported by this adapter.");
    }

    default List<KubernetesExistingResource> findExistingResources(
            String namespace,
            List<KubernetesResourceRef> resourceRefs) {
        throw new UnsupportedOperationException("Kubernetes residual resource preflight is not supported by this adapter.");
    }

    default KubernetesOperationResult applyUnitSet(KubernetesUnitSetApplyRequest request) {
        throw new UnsupportedOperationException("Kubernetes write operations are not supported by this adapter.");
    }

    default KubernetesOperationResult deleteUnitSet(KubernetesUnitSetDeleteRequest request) {
        throw new UnsupportedOperationException("Kubernetes write operations are not supported by this adapter.");
    }

    default KubernetesOperationResult applySecret(KubernetesSecretApplyRequest request) {
        throw new UnsupportedOperationException("Kubernetes write operations are not supported by this adapter.");
    }

    default Optional<KubernetesSecretValue> readSecretValue(KubernetesSecretReadRequest request) {
        throw new UnsupportedOperationException("Kubernetes Secret reads are not supported by this adapter.");
    }

    default Optional<KubernetesConfigMapSnapshot> readConfigMap(String namespace, String name) {
        throw new UnsupportedOperationException("Kubernetes ConfigMap reads are not supported by this adapter.");
    }

    default KubernetesOperationResult applyConfigMap(KubernetesConfigMapApplyRequest request) {
        throw new UnsupportedOperationException("Kubernetes ConfigMap writes are not supported by this adapter.");
    }

    default KubernetesOperationResult deleteConfigMap(KubernetesConfigMapDeleteRequest request) {
        throw new UnsupportedOperationException("Kubernetes ConfigMap writes are not supported by this adapter.");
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
