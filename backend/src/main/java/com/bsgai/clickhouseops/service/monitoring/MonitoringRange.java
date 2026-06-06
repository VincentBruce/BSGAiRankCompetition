package com.bsgai.clickhouseops.service.monitoring;

import java.time.Duration;

public enum MonitoringRange {
    FIFTEEN_MINUTES("15m", Duration.ofMinutes(15), 30),
    ONE_HOUR("1h", Duration.ofHours(1), 60),
    SIX_HOURS("6h", Duration.ofHours(6), 300);

    private final String value;
    private final Duration duration;
    private final int stepSeconds;

    MonitoringRange(String value, Duration duration, int stepSeconds) {
        this.value = value;
        this.duration = duration;
        this.stepSeconds = stepSeconds;
    }

    public String value() {
        return value;
    }

    public Duration duration() {
        return duration;
    }

    public int stepSeconds() {
        return stepSeconds;
    }

    static MonitoringRange parse(String value) {
        if (value == null || value.isBlank()) {
            return ONE_HOUR;
        }
        return switch (value) {
            case "15m" -> FIFTEEN_MINUTES;
            case "1h" -> ONE_HOUR;
            case "6h" -> SIX_HOURS;
            default -> throw new IllegalArgumentException("Unsupported monitoring range: " + value);
        };
    }
}
