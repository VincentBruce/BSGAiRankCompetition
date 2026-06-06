package com.bsgai.clickhouseops.service.monitoring;

import java.math.BigDecimal;
import java.util.Map;

public record MonitoringSample(
        Map<String, String> labels,
        BigDecimal value,
        String at) {
}
