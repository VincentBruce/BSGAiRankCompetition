package com.bsgai.clickhouseops.dto.monitoring;

import java.util.List;

public record MonitoringSummaryResponse(
        String clusterId,
        String clusterName,
        String window,
        String generatedAt,
        List<MonitoringMetricCurrentResponse> metrics) {
}
