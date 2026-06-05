package com.bsgai.clickhouseops.client.kubernetes;

import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaim;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import java.util.List;
import java.util.Map;

final class Fabric8KubernetesResourceClient implements KubernetesResourceClient {

    private static final String POD_MONITOR_KIND = "PodMonitor";
    private static final String POD_MONITOR_CRD_NAME = "podmonitors.monitoring.coreos.com";

    private final KubernetesClient client;

    Fabric8KubernetesResourceClient(KubernetesClient client) {
        this.client = client;
    }

    @Override
    public boolean namespaceExists(String namespace) {
        return client.namespaces().withName(namespace).get() != null;
    }

    @Override
    public boolean resourceExists(KubernetesResourceRef ref) {
        try {
            if (POD_MONITOR_KIND.equals(ref.kind()) && !podMonitorCrdExists()) {
                return false;
            }
            return switch (ref.kind()) {
                case "Secret" -> client.secrets().inNamespace(ref.namespace()).withName(ref.name()).get() != null;
                case "Pod" -> client.pods().inNamespace(ref.namespace()).withName(ref.name()).get() != null;
                case "PersistentVolumeClaim" -> client.persistentVolumeClaims()
                        .inNamespace(ref.namespace())
                        .withName(ref.name())
                        .get() != null;
                case "Service" -> client.services().inNamespace(ref.namespace()).withName(ref.name()).get() != null;
                case "ConfigMap" -> client.configMaps().inNamespace(ref.namespace()).withName(ref.name()).get() != null;
                default -> getGeneric(ref) != null;
            };
        } catch (KubernetesClientException exception) {
            if (POD_MONITOR_KIND.equals(ref.kind()) && exception.getCode() == 404) {
                return false;
            }
            throw exception;
        }
    }

    private boolean podMonitorCrdExists() {
        return client.apiextensions()
                .v1()
                .customResourceDefinitions()
                .withName(POD_MONITOR_CRD_NAME)
                .get() != null;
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
    public GenericKubernetesResource applyGeneric(GenericKubernetesResource resource) {
        return client.resource(resource)
                .inNamespace(resource.getMetadata().getNamespace())
                .createOrReplace();
    }

    @Override
    public void deleteGeneric(KubernetesResourceRef ref) {
        client.genericKubernetesResources(ref.apiVersion(), ref.kind())
                .inNamespace(ref.namespace())
                .withName(ref.name())
                .delete();
    }

    @Override
    public Secret getSecret(String namespace, String name) {
        return client.secrets().inNamespace(namespace).withName(name).get();
    }

    @Override
    public Secret applySecret(Secret secret) {
        return client.secrets()
                .inNamespace(secret.getMetadata().getNamespace())
                .resource(secret)
                .createOrReplace();
    }

    @Override
    public ConfigMap getConfigMap(String namespace, String name) {
        return client.configMaps().inNamespace(namespace).withName(name).get();
    }

    @Override
    public ConfigMap applyConfigMap(ConfigMap configMap) {
        return client.configMaps()
                .inNamespace(configMap.getMetadata().getNamespace())
                .resource(configMap)
                .createOrReplace();
    }

    @Override
    public void deleteConfigMap(String namespace, String name) {
        client.configMaps().inNamespace(namespace).withName(name).delete();
    }

    @Override
    public void deleteSecret(String namespace, String name) {
        client.secrets().inNamespace(namespace).withName(name).delete();
    }

    @Override
    public Pod getPod(String namespace, String name) {
        return client.pods().inNamespace(namespace).withName(name).get();
    }

    @Override
    public void deletePod(String namespace, String name) {
        client.pods().inNamespace(namespace).withName(name).delete();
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
