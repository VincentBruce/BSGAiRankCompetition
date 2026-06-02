package com.bsgai.clickhouseops.client.clickhouse;

public record ClickHouseConnectionTarget(String jdbcUrl, String username, String credential) {
}
