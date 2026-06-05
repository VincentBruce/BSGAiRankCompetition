package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesSecretDeleteRequest(
        String namespace,
        String name,
        String clusterId) {

    public KubernetesSecretDeleteRequest {
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        KubernetesRequestValidation.requireNotBlank(clusterId, "clusterId");
    }
}
