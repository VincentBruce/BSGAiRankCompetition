package com.bsgai.clickhouseops.client;

public record ClickHouseConnectionTarget(String jdbcUrl, String username, String credential) {
}
