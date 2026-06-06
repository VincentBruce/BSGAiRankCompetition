package com.bsgai.clickhouseops.dto.monitoring;

import java.math.BigDecimal;
import java.util.Map;

public record MonitoringCurrentSampleResponse(
        Map<String, String> labels,
        BigDecimal value,
        String at) {
}
