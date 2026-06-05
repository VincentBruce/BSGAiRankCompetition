package com.bsgai.clickhouseops.client.kubernetes;

import java.util.Map;

public record KubernetesSecretApplyRequest(
        String namespace,
        String name,
        String clusterId,
        String clusterName,
        KubernetesResourceComponent component,
        Map<String, String> stringData,
        Map<String, String> data,
        Map<String, String> annotations) {

    public KubernetesSecretApplyRequest {
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        KubernetesRequestValidation.requireNotBlank(clusterId, "clusterId");
        KubernetesRequestValidation.requireNotBlank(clusterName, "clusterName");
        if (component != KubernetesResourceComponent.CLUSTER) {
            throw new IllegalArgumentException("component must be cluster");
        }
        stringData = KubernetesRequestValidation.copyNullableMap(stringData);
        data = KubernetesRequestValidation.copyNullableMap(data);
        if (stringData.isEmpty() && data.isEmpty()) {
            throw new IllegalArgumentException("stringData or data must not be empty");
        }
        annotations = KubernetesRequestValidation.copyNullableMap(annotations);
    }

    @Override
    public String toString() {
        return "KubernetesSecretApplyRequest[namespace=" + namespace
                + ", name=" + name
                + ", clusterId=" + clusterId
                + ", clusterName=" + clusterName
                + ", component=" + component.sourceValue()
                + ", stringDataKeys=" + stringData.keySet()
                + ", dataKeys=" + data.keySet()
                + ", annotationKeys=" + annotations.keySet()
                + "]";
    }
}
