package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesServicePortSnapshot(
        String name,
        int port,
        String protocol) {
}
