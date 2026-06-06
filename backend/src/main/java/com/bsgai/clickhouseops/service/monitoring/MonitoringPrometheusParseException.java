package com.bsgai.clickhouseops.service.monitoring;

public class MonitoringPrometheusParseException extends RuntimeException {

    public MonitoringPrometheusParseException(String message) {
        super(message, null);
    }
}
