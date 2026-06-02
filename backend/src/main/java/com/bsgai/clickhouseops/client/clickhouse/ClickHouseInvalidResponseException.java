package com.bsgai.clickhouseops.client.clickhouse;

public class ClickHouseInvalidResponseException extends RuntimeException {

    public ClickHouseInvalidResponseException(String message) {
        super(message);
    }
}
