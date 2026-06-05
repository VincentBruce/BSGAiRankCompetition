package com.bsgai.clickhouseops.model.diagnosis;

public enum DiagnosisItemSource {
    KUBERNETES,
    CLICKHOUSE_SQL,
    CLICKHOUSE_SYSTEM_TABLE,
    PROMETHEUS,
    COLLECTION_FAILED,
    NO_DATA
}
