package com.bsgai.clickhouseops.dto.cluster;

import java.util.List;

public record ClusterDetailResponse(
        String id,
        String name,
        String namespace,
        String version,
        ClusterSpecResponse spec,
        String lifecyclePhase,
        ClusterReadinessResponse readiness,
        ClusterMonitoringResponse monitoring,
        List<UnitSetResourceResponse> unitSets,
        LastOperationResponse lastOperation,
        String createdAt,
        String updatedAt) {
}
