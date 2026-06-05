package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesResourceRef(
        String clusterId,
        String kind,
        String apiVersion,
        String name,
        String namespace,
        String component) {
}
