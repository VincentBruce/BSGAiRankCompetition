package com.bsgai.clickhouseops.service.monitoring;

import com.bsgai.clickhouseops.client.prometheus.PrometheusQueryResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
public class MonitoringPrometheusResponseParser {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Clock clock;

    public MonitoringPrometheusResponseParser(Clock clock) {
        this.clock = clock;
    }

    public List<MonitoringSample> parseVector(PrometheusQueryResponse response) {
        JsonNode result = result(response, "vector");
        List<MonitoringSample> samples = new ArrayList<>();
        result.values().forEach(node -> parseVectorSample(node).ifPresent(samples::add));
        return List.copyOf(samples);
    }

    public List<MonitoringSeriesSamples> parseMatrix(PrometheusQueryResponse response) {
        JsonNode result = result(response, "matrix");
        List<MonitoringSeriesSamples> series = new ArrayList<>();
        result.values().forEach(node -> {
            Map<String, String> labels = labels(node.get("metric"));
            JsonNode values = node.get("values");
            if (values == null || !values.isArray()) {
                throw new MonitoringPrometheusParseException("Prometheus matrix values are invalid.");
            }
            List<MonitoringPoint> points = new ArrayList<>();
            values.values().forEach(value -> parsePoint(value).ifPresent(points::add));
            if (!points.isEmpty()) {
                series.add(new MonitoringSeriesSamples(labels, List.copyOf(points)));
            }
        });
        return List.copyOf(series);
    }

    private JsonNode result(PrometheusQueryResponse response, String expectedType) {
        JsonNode body = response == null ? null : response.body();
        if (body == null || !"success".equals(body.path("status").asText())) {
            throw new MonitoringPrometheusParseException("Prometheus response status is invalid.");
        }
        JsonNode data = body.get("data");
        if (data == null || !data.isObject()) {
            throw new MonitoringPrometheusParseException("Prometheus response data is missing.");
        }
        if (!expectedType.equals(data.path("resultType").asText())) {
            throw new MonitoringPrometheusParseException("Prometheus result type is invalid.");
        }
        JsonNode result = data.get("result");
        if (result == null || !result.isArray()) {
            throw new MonitoringPrometheusParseException("Prometheus result is missing.");
        }
        return result;
    }

    private Optional<MonitoringSample> parseVectorSample(JsonNode node) {
        Map<String, String> labels = labels(node.get("metric"));
        return parsePoint(node.get("value"))
                .map(point -> new MonitoringSample(labels, point.value(), point.at()));
    }

    private Optional<MonitoringPoint> parsePoint(JsonNode value) {
        if (value == null || !value.isArray() || value.size() < 2) {
            throw new MonitoringPrometheusParseException("Prometheus sample tuple is invalid.");
        }
        long epochSeconds = epochSeconds(value.get(0));
        JsonNode rawValue = value.get(1);
        if (rawValue == null || !rawValue.isTextual()) {
            throw new MonitoringPrometheusParseException("Prometheus sample value is invalid.");
        }
        String text = rawValue.asText();
        if ("NaN".equals(text) || "+Inf".equals(text) || "-Inf".equals(text)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new MonitoringPoint(format(epochSeconds), new BigDecimal(text)));
        } catch (NumberFormatException exception) {
            throw new MonitoringPrometheusParseException("Prometheus sample value is malformed.");
        }
    }

    private long epochSeconds(JsonNode value) {
        if (value == null) {
            throw new MonitoringPrometheusParseException("Prometheus sample timestamp is missing.");
        }
        if (value.isNumber()) {
            return value.asLong();
        }
        if (value.isTextual()) {
            try {
                return new BigDecimal(value.asText()).longValue();
            } catch (NumberFormatException exception) {
                throw new MonitoringPrometheusParseException("Prometheus sample timestamp is malformed.");
            }
        }
        throw new MonitoringPrometheusParseException("Prometheus sample timestamp is invalid.");
    }

    private Map<String, String> labels(JsonNode metric) {
        if (metric == null || !metric.isObject()) {
            return Map.of();
        }
        Map<String, String> labels = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : iterable(metric.properties())) {
            if (entry.getValue() != null
                    && entry.getValue().isTextual()
                    && !entry.getValue().asText().isBlank()
                    && safe(entry.getKey())
                    && safe(entry.getValue().asText())) {
                labels.put(entry.getKey(), entry.getValue().asText());
            }
        }
        return Map.copyOf(labels);
    }

    private String format(long epochSeconds) {
        return LocalDateTime.ofInstant(Instant.ofEpochSecond(epochSeconds), clock.getZone()).format(FORMATTER);
    }

    private boolean safe(String value) {
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        return !lower.contains("password")
                && !lower.contains("secret")
                && !lower.contains("token")
                && !lower.contains("apikey")
                && !lower.contains("api_key")
                && !lower.contains("kubeconfig")
                && !lower.contains("jdbc:");
    }

    private Iterable<Map.Entry<String, JsonNode>> iterable(Iterable<Map.Entry<String, JsonNode>> entries) {
        return entries;
    }
}
