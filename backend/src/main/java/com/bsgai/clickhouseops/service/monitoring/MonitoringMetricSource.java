package com.bsgai.clickhouseops.service.monitoring;

enum MonitoringMetricSource {
    PROMETHEUS,
    SYSTEM_TABLE_FALLBACK,
    COLLECTION_FAILED,
    NO_DATA_YET,
    DISABLED,
    NOT_APPLICABLE
}
