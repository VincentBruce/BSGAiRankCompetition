package com.bsgai.clickhouseops.client.kubernetes;

import java.util.Map;

public record KubernetesConfigMapSnapshot(
        String namespace,
        String name,
        Map<String, String> data) {

    public KubernetesConfigMapSnapshot {
        KubernetesRequestValidation.requireNotBlank(namespace, "namespace");
        KubernetesRequestValidation.requireNotBlank(name, "name");
        data = KubernetesRequestValidation.copyNullableMap(data);
    }
}
