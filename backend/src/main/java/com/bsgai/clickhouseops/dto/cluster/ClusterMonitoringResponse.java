package com.bsgai.clickhouseops.dto.cluster;

public record ClusterMonitoringResponse(
        boolean enabled,
        String status) {
}
