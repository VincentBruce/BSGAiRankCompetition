package com.bsgai.clickhouseops.dto.cluster;

public record UnitResourceResponse(
        String component,
        String name,
        String namespace,
        String podName,
        ResourceReadinessStatus readinessStatus,
        String observedStatus,
        ReadinessReasonCode reasonCode) {
}
