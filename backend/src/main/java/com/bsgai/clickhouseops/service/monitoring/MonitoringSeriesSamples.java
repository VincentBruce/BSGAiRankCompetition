package com.bsgai.clickhouseops.service.monitoring;

import java.util.List;
import java.util.Map;

public record MonitoringSeriesSamples(
        Map<String, String> labels,
        List<MonitoringPoint> points) {
}
