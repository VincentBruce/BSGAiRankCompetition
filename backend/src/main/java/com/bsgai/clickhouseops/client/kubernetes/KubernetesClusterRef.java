package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesClusterRef(
        String id,
        String name,
        String namespace) {
}
