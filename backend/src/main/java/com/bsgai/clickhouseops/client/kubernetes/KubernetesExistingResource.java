package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesExistingResource(String kind, String namespace, String name) {

    public KubernetesExistingResource {
        KubernetesRequestValidation.requireNotBlank(kind, "kind");
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
    }
}
