package com.bsgai.clickhouseops.service.diagnosis;

public enum HealthCheckSource {
    KUBERNETES,
    CLICKHOUSE_SQL,
    CLICKHOUSE_SYSTEM_TABLE,
    PROMETHEUS,
    COLLECTION_FAILED,
    NO_DATA
}
