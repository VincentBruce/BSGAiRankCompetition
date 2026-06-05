package com.bsgai.clickhouseops.client.kubernetes;

import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaim;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.Service;
import java.util.List;
import java.util.Map;

interface KubernetesResourceClient {

    GenericKubernetesResource getGeneric(KubernetesResourceRef ref);

    List<GenericKubernetesResource> listGeneric(String apiVersion, String kind, String namespace, Map<String, String> labels);

    List<Pod> listPods(String namespace, Map<String, String> labels);

    List<Service> listServices(String namespace, Map<String, String> labels);

    List<PersistentVolumeClaim> listPersistentVolumeClaims(String namespace, Map<String, String> labels);

    List<Event> listEvents(String namespace);
}
