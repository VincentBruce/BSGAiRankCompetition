package com.bsgai.clickhouseops.dto.monitoring;

import java.util.List;
import java.util.Map;

public record MonitoringSeriesLineResponse(
        Map<String, String> labels,
        List<MonitoringPointResponse> points) {
}
