package com.bsgai.clickhouseops.client.prometheus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.config.external.PrometheusExternalProperties;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class PrometheusExternalContractTest {

    private static final String BASE_URL = "http://prometheus.example";

    @Test
    void adapterMapsHttpStatusFailuresUsingMockRestServiceServer() {
        Map<HttpStatus, ExternalErrorType> expectedTypes = Map.of(
                HttpStatus.UNAUTHORIZED, ExternalErrorType.AUTHENTICATION_FAILED,
                HttpStatus.FORBIDDEN, ExternalErrorType.FORBIDDEN,
                HttpStatus.NOT_FOUND, ExternalErrorType.NOT_FOUND,
                HttpStatus.CONFLICT, ExternalErrorType.CONFLICT);

        expectedTypes.forEach((status, expectedType) -> {
            RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
            MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo(BASE_URL + "/api/v1/query?query=contract_query"))
                    .andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON).body("{}"));

            PrometheusRestClientAdapter adapter = adapter(builder);

            assertThatThrownBy(() -> adapter.instantQuery("contract_query"))
                    .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                        assertThat(exception.getSystem()).isEqualTo(ExternalSystem.PROMETHEUS);
                        assertThat(exception.getType()).isEqualTo(expectedType);
                        assertThat(exception.getCause()).isNull();
                    });
            server.verify();
        });
    }

    @Test
    void adapterMapsUnexpectedStatusAndJsonParseFailuresToInvalidResponse() {
        RestClient.Builder serverErrorBuilder = RestClient.builder().baseUrl(BASE_URL);
        MockRestServiceServer serverError = MockRestServiceServer.bindTo(serverErrorBuilder).build();
        serverError.expect(requestTo(BASE_URL + "/api/v1/query?query=contract_query"))
                .andRespond(withServerError().body("upstream failed"));

        assertThatThrownBy(() -> adapter(serverErrorBuilder).instantQuery("contract_query"))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception ->
                        assertThat(exception.getType()).isEqualTo(ExternalErrorType.INVALID_RESPONSE));
        serverError.verify();

        RestClient.Builder invalidJsonBuilder = RestClient.builder().baseUrl(BASE_URL);
        MockRestServiceServer invalidJson = MockRestServiceServer.bindTo(invalidJsonBuilder).build();
        invalidJson.expect(requestTo(BASE_URL + "/api/v1/query?query=contract_query"))
                .andRespond(withSuccess("{not-json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adapter(invalidJsonBuilder).instantQuery("contract_query"))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception ->
                        assertThat(exception.getType()).isEqualTo(ExternalErrorType.INVALID_RESPONSE));
        invalidJson.verify();
    }

    @Test
    void adapterDefinesGenericInstantAndRangeRequestBoundaries() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(BASE_URL + "/api/v1/query?query=contract_query"))
                .andRespond(withSuccess("{\"status\":\"success\",\"data\":{}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/api/v1/query_range?query=contract_query&start=1&end=2&step=1"))
                .andRespond(withSuccess("{\"status\":\"success\",\"data\":{}}", MediaType.APPLICATION_JSON));

        PrometheusRestClientAdapter adapter = adapter(builder);

        assertThat(adapter.instantQuery("contract_query").body().get("status").asText()).isEqualTo("success");
        assertThat(adapter.rangeQuery(
                        "contract_query", Instant.ofEpochSecond(1), Instant.ofEpochSecond(2), Duration.ofSeconds(1))
                .body().get("status").asText()).isEqualTo("success");
        server.verify();
    }

    @Test
    void mapperClassifiesTimeoutUnavailableAndBaseUrlMisconfiguration() {
        assertThat(PrometheusExceptionMapper.map(
                        new ResourceAccessException("read timed out", new java.net.SocketTimeoutException("timeout")))
                .getType()).isEqualTo(ExternalErrorType.TIMEOUT);
        assertThat(PrometheusExceptionMapper.map(new ResourceAccessException("connection refused", new ConnectException()))
                .getType()).isEqualTo(ExternalErrorType.UNAVAILABLE);
        assertThat(PrometheusExceptionMapper.map(new ResourceAccessException("dns failed", new UnknownHostException()))
                .getType()).isEqualTo(ExternalErrorType.UNAVAILABLE);

        PrometheusExternalProperties properties = new PrometheusExternalProperties();
        PrometheusRestClientAdapter adapter = new PrometheusRestClientAdapter(
                properties, RestClient.builder().build(), new ObjectMapper());

        assertThatThrownBy(() -> adapter.instantQuery("contract_query"))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getSystem()).isEqualTo(ExternalSystem.PROMETHEUS);
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.MISCONFIGURED);
                });
    }

    private PrometheusRestClientAdapter adapter(RestClient.Builder builder) {
        PrometheusExternalProperties properties = new PrometheusExternalProperties();
        properties.setBaseUrl(URI.create(BASE_URL));
        return new PrometheusRestClientAdapter(properties, builder.build(), new ObjectMapper());
    }
}
