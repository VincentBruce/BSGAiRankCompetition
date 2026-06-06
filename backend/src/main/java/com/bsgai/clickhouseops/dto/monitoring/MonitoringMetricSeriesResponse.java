package com.bsgai.clickhouseops.dto.monitoring;

import java.util.List;

public record MonitoringMetricSeriesResponse(
        String metric,
        String unit,
        String status,
        String source,
        String reasonCode,
        List<MonitoringSeriesLineResponse> series) {
}
