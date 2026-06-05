package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesPvcSnapshot(
        String component,
        String name,
        String namespace,
        String phase,
        String capacity,
        String storageClass,
        String volumeName) {
}
