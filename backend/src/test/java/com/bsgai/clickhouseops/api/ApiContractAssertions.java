package com.bsgai.clickhouseops.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Map;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

final class ApiContractAssertions {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TID_PATTERN = "^tid-999-[0-9a-f]{32}$";

    private ApiContractAssertions() {
    }

    static Map<String, Object> responseBody(MvcResult result) throws IOException {
        return OBJECT_MAPPER.readValue(
                result.getResponse().getContentAsString(),
                new TypeReference<>() {
                });
    }

    static void assertEnvelope(Map<String, Object> body) {
        assertThat(body.keySet()).containsExactlyInAnyOrder("time", "tid", "returnMessage", "returnCode");
        assertThat(body.get("time")).isInstanceOf(String.class);
        assertThat((String) body.get("time")).matches("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}$");
        assertThat(body.get("tid")).isInstanceOf(String.class);
        assertThat((String) body.get("tid")).matches(TID_PATTERN);
        assertThat(body.get("returnCode")).isInstanceOf(String.class);
        assertThat(body).containsKey("returnMessage");
    }

    static void assertTidHeaderMatchesBody(MvcResult result, Map<String, Object> body) {
        assertThat(result.getResponse().getHeader("X-Tid")).isEqualTo(body.get("tid"));
    }

    static void assertError(Map<String, Object> body, String returnCode, String message) {
        assertThat(body.get("returnCode")).isEqualTo(returnCode);
        assertThat(body.get("returnMessage")).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> returnMessage = (Map<String, Object>) body.get("returnMessage");
        assertThat(returnMessage.get("message")).isEqualTo(message);
    }
}
