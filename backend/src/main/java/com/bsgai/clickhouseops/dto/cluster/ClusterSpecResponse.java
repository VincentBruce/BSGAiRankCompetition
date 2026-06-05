package com.bsgai.clickhouseops.dto.cluster;

public record ClusterSpecResponse(
        int clickHouseReplicas,
        int keeperReplicas,
        String cpu,
        String memory,
        String diskSize,
        String storageClass,
        boolean monitoringEnabled) {
}
