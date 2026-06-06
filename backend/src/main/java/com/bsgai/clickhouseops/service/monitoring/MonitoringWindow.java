package com.bsgai.clickhouseops.service.monitoring;

import java.time.Duration;

public enum MonitoringWindow {
    FIVE_MINUTES("5m", Duration.ofMinutes(5)),
    FIFTEEN_MINUTES("15m", Duration.ofMinutes(15));

    private final String value;
    private final Duration duration;

    MonitoringWindow(String value, Duration duration) {
        this.value = value;
        this.duration = duration;
    }

    public String value() {
        return value;
    }

    public Duration duration() {
        return duration;
    }

    static MonitoringWindow parse(String value) {
        if (value == null || value.isBlank()) {
            return FIVE_MINUTES;
        }
        return switch (value) {
            case "5m" -> FIVE_MINUTES;
            case "15m" -> FIFTEEN_MINUTES;
            default -> throw new IllegalArgumentException("Unsupported monitoring window: " + value);
        };
    }
}
