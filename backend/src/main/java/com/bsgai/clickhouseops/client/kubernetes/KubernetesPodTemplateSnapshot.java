package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesPodTemplateSnapshot(
        String component,
        String name,
        String namespace) {
}
