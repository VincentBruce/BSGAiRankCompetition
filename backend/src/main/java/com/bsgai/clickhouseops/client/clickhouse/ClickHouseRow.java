package com.bsgai.clickhouseops.client.clickhouse;

import java.util.Map;

public record ClickHouseRow(Map<String, Object> values) {
}
