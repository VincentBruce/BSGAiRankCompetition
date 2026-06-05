package com.bsgai.clickhouseops.dto.cluster;

import java.util.Map;

public record ClusterReadinessResponse(
        ReadinessStatus status,
        ReadinessReasonCode reasonCode,
        Map<String, Object> evidence) {
}
