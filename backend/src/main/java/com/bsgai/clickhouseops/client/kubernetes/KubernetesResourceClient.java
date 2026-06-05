package com.bsgai.clickhouseops.client.kubernetes;

import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaim;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.Service;
import java.util.List;
import java.util.Map;

interface KubernetesResourceClient {

    default boolean namespaceExists(String namespace) {
        throw new UnsupportedOperationException("namespace preflight is not supported by this resource client");
    }

    default boolean resourceExists(KubernetesResourceRef ref) {
        throw new UnsupportedOperationException("resource preflight is not supported by this resource client");
    }

    GenericKubernetesResource getGeneric(KubernetesResourceRef ref);

    List<GenericKubernetesResource> listGeneric(String apiVersion, String kind, String namespace, Map<String, String> labels);

    GenericKubernetesResource applyGeneric(GenericKubernetesResource resource);

    void deleteGeneric(KubernetesResourceRef ref);

    Secret getSecret(String namespace, String name);

    Secret applySecret(Secret secret);

    default ConfigMap getConfigMap(String namespace, String name) {
        throw new UnsupportedOperationException("ConfigMap reads are not supported by this resource client");
    }

    default ConfigMap applyConfigMap(ConfigMap configMap) {
        throw new UnsupportedOperationException("ConfigMap writes are not supported by this resource client");
    }

    default void deleteConfigMap(String namespace, String name) {
        throw new UnsupportedOperationException("ConfigMap writes are not supported by this resource client");
    }

    void deleteSecret(String namespace, String name);

    Pod getPod(String namespace, String name);

    void deletePod(String namespace, String name);

    List<Pod> listPods(String namespace, Map<String, String> labels);

    List<Service> listServices(String namespace, Map<String, String> labels);

    List<PersistentVolumeClaim> listPersistentVolumeClaims(String namespace, Map<String, String> labels);

    List<Event> listEvents(String namespace);
}
