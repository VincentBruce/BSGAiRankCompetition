package com.bsgai.clickhouseops.client.prometheus;

import com.bsgai.clickhouseops.config.external.PrometheusExternalProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;
import tools.jackson.databind.ObjectMapper;

public class PrometheusRestClientAdapter implements PrometheusAdapter {

    private final PrometheusExternalProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public PrometheusRestClientAdapter(PrometheusExternalProperties properties, ObjectMapper objectMapper) {
        this(properties, buildRestClient(properties), objectMapper);
    }

    public PrometheusRestClientAdapter(
            PrometheusExternalProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public PrometheusQueryResponse instantQuery(String query) {
        validateConfigured();
        validateQuery(query);
        return request(uriBuilder -> uriBuilder
                .path("/api/v1/query")
                .queryParam("query", query)
                .build());
    }

    @Override
    public PrometheusQueryResponse rangeQuery(String query, Instant start, Instant end, Duration step) {
        validateConfigured();
        validateQuery(query);
        if (start == null || end == null || step == null || step.isZero() || step.isNegative()) {
            throw PrometheusExceptionMapper.misconfigured("Prometheus range request parameters are invalid.");
        }
        return request(uriBuilder -> uriBuilder
                .path("/api/v1/query_range")
                .queryParam("query", query)
                .queryParam("start", start.getEpochSecond())
                .queryParam("end", end.getEpochSecond())
                .queryParam("step", step.getSeconds())
                .build());
    }

    private PrometheusQueryResponse request(java.util.function.Function<UriBuilder, URI> uriFunction) {
        try {
            String body = restClient.get()
                    .uri(uriFunction)
                    .retrieve()
                    .body(String.class);
            return new PrometheusQueryResponse(objectMapper.readTree(body));
        } catch (Exception exception) {
            throw PrometheusExceptionMapper.map(exception);
        }
    }

    private void validateConfigured() {
        if (properties.getBaseUrl() == null || properties.getBaseUrl().toString().isBlank()) {
            throw PrometheusExceptionMapper.misconfigured("Prometheus base URL is not configured.");
        }
    }

    private void validateQuery(String query) {
        if (query == null || query.isBlank()) {
            throw PrometheusExceptionMapper.misconfigured("Prometheus query text is missing.");
        }
    }

    private static RestClient buildRestClient(PrometheusExternalProperties properties) {
        RestClient.Builder builder = RestClient.builder();
        if (properties.getBaseUrl() != null) {
            builder.baseUrl(properties.getBaseUrl().toString());
        }
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getConnectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.getReadTimeout());
        return builder.requestFactory(requestFactory).build();
    }
}
