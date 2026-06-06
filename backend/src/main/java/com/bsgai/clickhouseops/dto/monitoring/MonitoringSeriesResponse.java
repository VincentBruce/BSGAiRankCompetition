package com.bsgai.clickhouseops.dto.monitoring;

import java.util.List;

public record MonitoringSeriesResponse(
        String clusterId,
        String clusterName,
        String range,
        int stepSeconds,
        String startAt,
        String endAt,
        List<MonitoringMetricSeriesResponse> metrics) {
}
