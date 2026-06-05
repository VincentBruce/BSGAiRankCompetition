package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesReadinessSnapshot(
        boolean statusReadable,
        Integer clickHouseReady,
        Integer keeperReady) {
}
