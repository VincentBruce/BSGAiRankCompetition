package com.bsgai.clickhouseops.service.monitoring;

public record MonitoringClusterTarget(
        String clusterId,
        String clusterName,
        String namespace,
        int replicas) {
}
