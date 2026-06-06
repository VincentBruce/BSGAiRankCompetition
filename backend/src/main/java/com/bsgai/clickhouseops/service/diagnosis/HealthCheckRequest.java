package com.bsgai.clickhouseops.service.diagnosis;

public record HealthCheckRequest(
        String clusterId,
        String clusterName,
        String namespace,
        int expectedClickHouseReplicas,
        int keeperReplicas) {
}
