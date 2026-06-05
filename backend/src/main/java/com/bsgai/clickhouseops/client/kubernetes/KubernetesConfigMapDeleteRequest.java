package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesConfigMapDeleteRequest(
        String namespace,
        String name,
        String clusterId) {

    public KubernetesConfigMapDeleteRequest {
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        KubernetesRequestValidation.requireNotBlank(clusterId, "clusterId");
    }
}
