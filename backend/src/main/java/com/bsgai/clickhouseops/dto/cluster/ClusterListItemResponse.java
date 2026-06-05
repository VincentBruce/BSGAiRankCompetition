package com.bsgai.clickhouseops.dto.cluster;

public record ClusterListItemResponse(
        String id,
        String name,
        String namespace,
        int clickHouseReplicas,
        int keeperReplicas,
        String lifecyclePhase,
        ClusterReadinessResponse readiness,
        ClusterMonitoringResponse monitoring,
        LastOperationResponse lastOperation,
        String createdAt) {
}
