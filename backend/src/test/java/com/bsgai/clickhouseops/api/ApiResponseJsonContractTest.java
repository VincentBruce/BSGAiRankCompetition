package com.bsgai.clickhouseops.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ApiResponseJsonContractTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TIME = "2026-06-01 10:30:00";
    private static final String TID = "tid-999-4f2d8c8e9a1341d58b7b4a65dfd5d120";

    @ParameterizedTest
    @MethodSource("nativeJsonValues")
    void returnMessagePreservesNativeJsonType(Object value, JsonType jsonType) throws Exception {
        ApiResponse<Object> response = new ApiResponse<>(TIME, TID, value, "0");

        JsonNode root = OBJECT_MAPPER.readTree(OBJECT_MAPPER.writeValueAsString(response));

        assertThat(root.size()).isEqualTo(4);
        assertThat(root.has("time")).isTrue();
        assertThat(root.has("tid")).isTrue();
        assertThat(root.has("returnMessage")).isTrue();
        assertThat(root.has("returnCode")).isTrue();
        assertThat(jsonType.matches(root.get("returnMessage"))).isTrue();
    }

    private static Stream<Arguments> nativeJsonValues() {
        return Stream.of(
                Arguments.of(Map.of("status", "UP"), JsonType.OBJECT),
                Arguments.of(List.of("one", "two"), JsonType.ARRAY),
                Arguments.of("plain text", JsonType.STRING),
                Arguments.of(new BigDecimal("42.5"), JsonType.NUMBER),
                Arguments.of(true, JsonType.BOOLEAN),
                Arguments.of(null, JsonType.NULL));
    }

    enum JsonType {
        OBJECT {
            @Override
            boolean matches(JsonNode node) {
                return node.isObject();
            }
        },
        ARRAY {
            @Override
            boolean matches(JsonNode node) {
                return node.isArray();
            }
        },
        STRING {
            @Override
            boolean matches(JsonNode node) {
                return node.isTextual();
            }
        },
        NUMBER {
            @Override
            boolean matches(JsonNode node) {
                return node.isNumber();
            }
        },
        BOOLEAN {
            @Override
            boolean matches(JsonNode node) {
                return node.isBoolean();
            }
        },
        NULL {
            @Override
            boolean matches(JsonNode node) {
                return node.isNull();
            }
        };

        abstract boolean matches(JsonNode node);
    }
}
