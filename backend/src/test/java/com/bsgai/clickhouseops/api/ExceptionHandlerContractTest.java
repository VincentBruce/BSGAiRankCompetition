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
import com.bsgai.clickhouseops.exception.GlobalExceptionHandler;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(controllers = ContractFixtureController.class)
@Import({GlobalExceptionHandler.class, TidFilter.class})
@EnableConfigurationProperties(ApiErrorMessageProperties.class)
class ExceptionHandlerContractTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void beanValidationFailureReturnsValidationError() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/contract-fixture/validated-body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertError(body, "-400001", "参数校验错误");
        assertThat(validationFields(body)).anySatisfy(field -> assertThat(field)
                .containsEntry("field", "clusterName")
                .containsEntry("message", "不能为空"));
    }

    @Test
    void missingRequiredQueryParameterReturnsValidationError() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/contract-fixture/required-query"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-400001", "参数校验错误");
    }

    @Test
    void missingRequiredHeaderReturnsValidationError() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/contract-fixture/required-header"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-400001", "参数校验错误");
    }

    @Test
    void malformedJsonReturnsRequestFormatError() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/contract-fixture/json")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clusterName\":"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-400002", "请求格式错误");
    }

    @Test
    void queryParameterTypeMismatchReturnsRequestFormatError() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/contract-fixture/query-type").param("replicas", "two"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-400002", "请求格式错误");
    }

    @Test
    void pathVariableTypeMismatchReturnsRequestFormatError() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/contract-fixture/path-type/not-a-number"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-400002", "请求格式错误");
    }

    @Test
    void headerTypeMismatchReturnsRequestFormatError() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/contract-fixture/header-type").header("X-Replicas", "two"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-400002", "请求格式错误");
    }

    @Test
    void missingEndpointReturnsWrappedNotFoundError() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/contract-fixture/missing"))
                .andExpect(status().isNotFound())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertError(body, "-404001", "接口不存在");
    }

    @Test
    void unsupportedMediaTypeReturnsWrappedError() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/contract-fixture/media")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain text"))
                .andExpect(status().isUnsupportedMediaType())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-415001", "媒体类型不支持");
    }

    @Test
    void unexpectedExceptionReturnsInternalErrorWithoutExceptionDetails() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/contract-fixture/unexpected"))
                .andExpect(status().isInternalServerError())
                .andReturn();

        String responseContent = result.getResponse().getContentAsString();
        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertError(body, "-620", "Java 内部系统异常");
        assertThat(responseContent)
                .doesNotContain("RuntimeException")
                .doesNotContain("IllegalStateException")
                .doesNotContain("java.lang")
                .doesNotContain("com.bsgai.clickhouseops")
                .doesNotContain("classified internal detail");
    }

    @SuppressWarnings("unchecked")
    private static Iterable<Map<String, Object>> validationFields(Map<String, Object> body) {
        Map<String, Object> returnMessage = (Map<String, Object>) body.get("returnMessage");
        return (Iterable<Map<String, Object>>) returnMessage.get("fields");
    }

}
