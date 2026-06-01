package com.bsgai.clickhouseops.client;

import com.bsgai.clickhouseops.config.ClickHouseExternalProperties;
import java.util.Properties;

public final class ClickHouseJdbcSettingsBuilder {

    private ClickHouseJdbcSettingsBuilder() {
    }

    public static Properties build(ClickHouseExternalProperties properties) {
        Properties jdbcProperties = new Properties();
        jdbcProperties.setProperty("connection_timeout", String.valueOf(properties.getConnectTimeout().toMillis()));
        jdbcProperties.setProperty("socket_timeout", String.valueOf(properties.getSocketTimeout().toMillis()));
        return jdbcProperties;
    }
}
