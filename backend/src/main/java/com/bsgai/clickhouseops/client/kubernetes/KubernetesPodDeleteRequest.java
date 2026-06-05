package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesPodDeleteRequest(
        String namespace,
        String name,
        String clusterId) {

    public KubernetesPodDeleteRequest {
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        KubernetesRequestValidation.requireNotBlank(clusterId, "clusterId");
    }
}
