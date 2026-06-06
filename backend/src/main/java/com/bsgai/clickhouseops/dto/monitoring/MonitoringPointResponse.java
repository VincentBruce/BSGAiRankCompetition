package com.bsgai.clickhouseops.dto.monitoring;

import java.math.BigDecimal;

public record MonitoringPointResponse(
        String at,
        BigDecimal value) {
}
