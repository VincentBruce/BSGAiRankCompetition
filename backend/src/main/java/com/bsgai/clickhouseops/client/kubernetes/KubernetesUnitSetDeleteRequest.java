package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesUnitSetDeleteRequest(
        String apiVersion,
        String namespace,
        String name,
        String clusterId) {

    public KubernetesUnitSetDeleteRequest {
        KubernetesRequestValidation.requireNotBlank(apiVersion, "apiVersion");
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        KubernetesRequestValidation.requireNotBlank(clusterId, "clusterId");
    }
}
