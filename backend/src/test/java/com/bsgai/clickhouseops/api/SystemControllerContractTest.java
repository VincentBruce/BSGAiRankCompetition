package com.bsgai.clickhouseops.api;

import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertEnvelope;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertError;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertTidHeaderMatchesBody;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.responseBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bsgai.clickhouseops.common.tid.TidFilter;
import com.bsgai.clickhouseops.config.api.ApiErrorMessageProperties;
import com.bsgai.clickhouseops.controller.SystemController;
import com.bsgai.clickhouseops.exception.GlobalExceptionHandler;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(controllers = SystemController.class)
@Import({GlobalExceptionHandler.class, TidFilter.class})
@EnableConfigurationProperties(ApiErrorMessageProperties.class)
class SystemControllerContractTest {

    private static final String VALID_TID = "tid-999-4f2d8c8e9a1341d58b7b4a65dfd5d120";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthReturnsWrappedPayloadAndGeneratedTid() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/system/health"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(body.get("returnCode")).isEqualTo("0");
        assertThat(MDC.get("tid")).isNull();
        assertThat(body.get("returnMessage")).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> returnMessage = (Map<String, Object>) body.get("returnMessage");
        assertThat(returnMessage)
                .containsEntry("status", "UP")
                .containsEntry("service", "clickhouse-ops-backend");
    }

    @Test
    void healthReusesValidTidFromRequestHeader() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/system/health").header("X-Tid", VALID_TID))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(body.get("tid")).isEqualTo(VALID_TID);
    }

    @Test
    void healthReplacesInvalidTidFromRequestHeader() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/system/health").header("X-Tid", "tid-999-not-valid"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(body.get("tid")).isNotEqualTo("tid-999-not-valid");
    }

    @Test
    void unsupportedMethodReturnsWrappedError() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/system/health"))
                .andExpect(status().isMethodNotAllowed())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertError(body, "-405001", "请求方法不支持");
    }
}
