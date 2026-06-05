package com.bsgai.clickhouseops.client.kubernetes;

import java.util.Map;

public record KubernetesConfigMapApplyRequest(
        String namespace,
        String name,
        String clusterId,
        String clusterName,
        KubernetesResourceComponent component,
        Map<String, String> data,
        Map<String, String> labels,
        Map<String, String> annotations) {

    public KubernetesConfigMapApplyRequest {
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        KubernetesRequestValidation.requireNotBlank(clusterId, "clusterId");
        KubernetesRequestValidation.requireNotBlank(clusterName, "clusterName");
        if (component != KubernetesResourceComponent.CLUSTER) {
            throw new IllegalArgumentException("component must be cluster");
        }
        data = KubernetesRequestValidation.requireNotEmptyMap(data, "data");
        labels = KubernetesRequestValidation.copyNullableMap(labels);
        annotations = KubernetesRequestValidation.copyNullableMap(annotations);
    }

    @Override
    public String toString() {
        return "KubernetesConfigMapApplyRequest[namespace=" + namespace
                + ", name=" + name
                + ", clusterId=" + clusterId
                + ", clusterName=" + clusterName
                + ", component=" + component.sourceValue()
                + ", dataKeys=" + data.keySet()
                + ", labelKeys=" + labels.keySet()
                + ", annotationKeys=" + annotations.keySet()
                + "]";
    }
}
