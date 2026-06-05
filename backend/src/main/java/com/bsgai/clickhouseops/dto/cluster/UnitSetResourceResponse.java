package com.bsgai.clickhouseops.dto.cluster;

public record UnitSetResourceResponse(
        String component,
        String name,
        String namespace,
        Integer desiredReplicas,
        Integer readyReplicas,
        ResourceReadinessStatus readinessStatus,
        String observedStatus,
        ReadinessReasonCode reasonCode) {
}
