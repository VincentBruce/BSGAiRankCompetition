package com.bsgai.clickhouseops.service.monitoring;

import java.time.Duration;

public record MonitoringRangeQuery(
        String query,
        Duration step) {
}
