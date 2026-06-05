package com.bsgai.clickhouseops.client.clickhouse;

public record ClickHouseConnectionTarget(String jdbcUrl, String username, String credential) {

    @Override
    public String toString() {
        return "ClickHouseConnectionTarget[jdbcUrl=<redacted>, username="
                + username
                + ", credential=<redacted>]";
    }
}
