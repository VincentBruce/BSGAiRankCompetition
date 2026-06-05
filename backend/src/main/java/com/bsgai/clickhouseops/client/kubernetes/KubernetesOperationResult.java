package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesOperationResult(
        KubernetesOperationStatus status,
        String kind,
        String namespace,
        String name) {

    public KubernetesOperationResult {
        if (status == null) {
            throw new IllegalArgumentException("status must not be null");
        }
        KubernetesRequestValidation.requireNotBlank(kind, "kind");
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
    }
}
