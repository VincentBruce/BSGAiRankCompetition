package com.bsgai.clickhouseops.client;

import java.util.Map;

public record ClickHouseRow(Map<String, Object> values) {
}
