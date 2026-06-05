package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesSecretReadRequest(
        String namespace,
        String name,
        String key,
        String clusterId) {

    public KubernetesSecretReadRequest {
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        KubernetesRequestValidation.requireNotBlank(key, "key");
        KubernetesRequestValidation.requireNotBlank(clusterId, "clusterId");
    }

    @Override
    public String toString() {
        return "KubernetesSecretReadRequest[namespace=" + namespace
                + ", name=" + name
                + ", key=" + key
                + ", clusterId=" + clusterId
                + "]";
    }
}
