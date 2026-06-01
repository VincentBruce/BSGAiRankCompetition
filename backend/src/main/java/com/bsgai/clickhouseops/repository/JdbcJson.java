package com.bsgai.clickhouseops.repository;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

final class JdbcJson {

    private JdbcJson() {
    }

    static String write(ObjectMapper objectMapper, String columnName, JsonNode value) {
        if (value == null) {
            throw new IllegalArgumentException(columnName + " must not be null");
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Failed to serialize " + columnName, exception);
        }
    }

    static JsonNode read(ObjectMapper objectMapper, String columnName, String value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.readTree(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Failed to parse " + columnName, exception);
        }
    }
}
