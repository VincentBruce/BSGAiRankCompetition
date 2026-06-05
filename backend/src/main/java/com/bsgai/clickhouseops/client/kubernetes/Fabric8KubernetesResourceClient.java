package com.bsgai.clickhouseops.client.kubernetes;

import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaim;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.client.KubernetesClient;
import java.util.List;
import java.util.Map;

final class Fabric8KubernetesResourceClient implements KubernetesResourceClient {

    private final KubernetesClient client;

    Fabric8KubernetesResourceClient(KubernetesClient client) {
        this.client = client;
    }

    @Override
    public GenericKubernetesResource getGeneric(KubernetesResourceRef ref) {
        return client.genericKubernetesResources(ref.apiVersion(), ref.kind())
                .inNamespace(ref.namespace())
                .withName(ref.name())
                .get();
    }

    @Override
    public List<GenericKubernetesResource> listGeneric(
            String apiVersion,
            String kind,
            String namespace,
            Map<String, String> labels) {
        return client.genericKubernetesResources(apiVersion, kind)
                .inNamespace(namespace)
                .withLabels(labels)
                .list()
                .getItems();
    }

    @Override
    public List<Pod> listPods(String namespace, Map<String, String> labels) {
        return client.pods().inNamespace(namespace).withLabels(labels).list().getItems();
    }

    @Override
    public List<Service> listServices(String namespace, Map<String, String> labels) {
        return client.services().inNamespace(namespace).withLabels(labels).list().getItems();
    }

    @Override
    public List<PersistentVolumeClaim> listPersistentVolumeClaims(String namespace, Map<String, String> labels) {
        return client.persistentVolumeClaims().inNamespace(namespace).withLabels(labels).list().getItems();
    }

    @Override
    public List<Event> listEvents(String namespace) {
        return client.v1().events().inNamespace(namespace).list().getItems();
    }
}
