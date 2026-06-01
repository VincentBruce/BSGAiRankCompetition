package com.bsgai.clickhouseops.client;

public class ClickHouseInvalidResponseException extends RuntimeException {

    public ClickHouseInvalidResponseException(String message) {
        super(message);
    }
}
