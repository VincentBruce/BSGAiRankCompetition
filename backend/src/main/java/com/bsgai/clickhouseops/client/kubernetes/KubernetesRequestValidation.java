package com.bsgai.clickhouseops.client.kubernetes;

import java.util.Map;

final class KubernetesRequestValidation {

    private KubernetesRequestValidation() {
    }

    static void requireNotBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }

    static <K, V> Map<K, V> copyNullableMap(Map<K, V> value) {
        return value == null ? Map.of() : Map.copyOf(value);
    }

    static <K, V> Map<K, V> requireMap(Map<K, V> value, String field) {
        if (value == null) {
            throw new IllegalArgumentException(field + " must not be null");
        }
        return Map.copyOf(value);
    }

    static <K, V> Map<K, V> requireNotEmptyMap(Map<K, V> value, String field) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        return Map.copyOf(value);
    }
}
