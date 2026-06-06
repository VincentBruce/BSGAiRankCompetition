package com.bsgai.clickhouseops.service.monitoring;

import java.math.BigDecimal;

public record MonitoringPoint(
        String at,
        BigDecimal value) {
}
