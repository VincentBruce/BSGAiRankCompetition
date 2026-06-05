package com.bsgai.clickhouseops.client.kubernetes;

import java.util.Map;

public record KubernetesUnitSetApplyRequest(
        String apiVersion,
        String namespace,
        String name,
        String clusterId,
        String clusterName,
        KubernetesResourceComponent component,
        Map<String, String> labels,
        Map<String, Object> spec,
        Map<String, String> annotations) {

    public KubernetesUnitSetApplyRequest(
            String apiVersion,
            String namespace,
            String name,
            String clusterId,
            String clusterName,
            KubernetesResourceComponent component,
            Map<String, Object> spec,
            Map<String, String> annotations) {
        this(apiVersion, namespace, name, clusterId, clusterName, component, Map.of(), spec, annotations);
    }

    public KubernetesUnitSetApplyRequest {
        KubernetesRequestValidation.requireNotBlank(apiVersion, "apiVersion");
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        KubernetesRequestValidation.requireNotBlank(clusterId, "clusterId");
        KubernetesRequestValidation.requireNotBlank(clusterName, "clusterName");
        if (component == null || !component.isUnitSetComponent()) {
            throw new IllegalArgumentException("component must be clickhouse or keeper");
        }
        labels = KubernetesRequestValidation.copyNullableMap(labels);
        spec = KubernetesRequestValidation.requireMap(spec, "spec");
        annotations = KubernetesRequestValidation.copyNullableMap(annotations);
    }
}
