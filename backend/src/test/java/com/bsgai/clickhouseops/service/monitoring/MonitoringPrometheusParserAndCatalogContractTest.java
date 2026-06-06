package com.bsgai.clickhouseops.service.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.prometheus.PrometheusQueryResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

class MonitoringPrometheusParserAndCatalogContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-06-06T03:30:00Z"), ZoneId.of("Asia/Shanghai"));

    private final MonitoringPrometheusResponseParser parser = new MonitoringPrometheusResponseParser(CLOCK);
    private final MonitoringPrometheusQueryCatalog catalog = new MonitoringPrometheusQueryCatalog();

    @Test
    void parsesVectorSamplesAndDropsPrometheusNanAndInfValuesWithoutFailingMetric() {
        PrometheusQueryResponse response = new PrometheusQueryResponse(root("vector", List.of(
                vectorResult("ch-a-clickhouse-0", "0.42"),
                vectorResult("ch-a-clickhouse-1", "NaN"),
                vectorResult("ch-a-clickhouse-2", "+Inf"),
                vectorResult("ch-a-clickhouse-3", "-Inf"))));

        List<MonitoringSample> samples = parser.parseVector(response);

        assertThat(samples).hasSize(1);
        assertThat(samples.getFirst().labels()).containsEntry("pod", "ch-a-clickhouse-0");
        assertThat(samples.getFirst().value()).isEqualByComparingTo(new BigDecimal("0.42"));
        assertThat(samples.getFirst().at()).isEqualTo("2026-06-06 11:30:00");
    }

    @Test
    void parsesMatrixSeriesIntoStableLabelsAndPoints() {
        ObjectNode series = JSON.objectNode();
        series.set("metric", JSON.objectNode().put("replica", "0"));
        ArrayNode values = JSON.arrayNode();
        values.add(sample(1780716540, "2.5"));
        values.add(sample(1780716600, "3.25"));
        series.set("values", values);

        List<MonitoringSeriesSamples> parsed = parser.parseMatrix(new PrometheusQueryResponse(root("matrix", List.of(series))));

        assertThat(parsed).hasSize(1);
        assertThat(parsed.getFirst().labels()).containsEntry("replica", "0");
        assertThat(parsed.getFirst().points())
                .extracting(MonitoringPoint::at)
                .containsExactly("2026-06-06 11:29:00", "2026-06-06 11:30:00");
        assertThat(parsed.getFirst().points().getLast().value()).isEqualByComparingTo(new BigDecimal("3.25"));
    }

    @Test
    void formatsSampleTimeWithInjectedClockZone() {
        MonitoringPrometheusResponseParser utcParser = new MonitoringPrometheusResponseParser(
                Clock.fixed(Instant.parse("2026-06-06T03:30:00Z"), ZoneId.of("UTC")));

        List<MonitoringSample> samples = utcParser.parseVector(
                new PrometheusQueryResponse(root("vector", List.of(vectorResult("ch-a-clickhouse-0", "0.42")))));

        assertThat(samples.getFirst().at()).isEqualTo("2026-06-06 03:30:00");
    }

    @Test
    void rejectsEndpointLevelInvalidPrometheusPayloads() {
        ObjectNode root = JSON.objectNode();
        root.put("status", "error");
        root.set("data", JSON.objectNode().put("resultType", "vector").set("result", JSON.arrayNode()));

        assertThatThrownBy(() -> parser.parseVector(new PrometheusQueryResponse(root)))
                .isInstanceOf(MonitoringPrometheusParseException.class);
    }

    @Test
    void rejectsMetricLocalMalformedNumericStringButNotPrometheusSpecialValues() {
        PrometheusQueryResponse response = new PrometheusQueryResponse(root("vector", List.of(
                vectorResult("ch-a-clickhouse-0", "not-a-number"))));

        assertThatThrownBy(() -> parser.parseVector(response))
                .isInstanceOf(MonitoringPrometheusParseException.class);
    }

    @Test
    void queryCatalogUsesFixedMetricsAndScopesEveryQueryToClusterIdentity() {
        MonitoringClusterTarget target = new MonitoringClusterTarget("cluster-a", "ch-a", "analytics", 2);

        for (MonitoringMetricFamily metric : MonitoringMetricFamily.values()) {
            String query = catalog.summaryQuery(metric, target, MonitoringWindow.FIVE_MINUTES);
            assertThat(query)
                    .contains("analytics")
                    .contains("cluster-a")
                    .contains("ch-a")
                    .doesNotContain("rawQuery");
        }

        assertThat(MonitoringMetricFamily.values())
                .extracting(MonitoringMetricFamily::name)
                .containsExactly("POD_CPU", "POD_MEMORY", "QUERY_QPS", "ACTIVE_PARTS", "REPLICA_STATUS", "MUTATION_MERGE");
        assertThat(MonitoringRange.FIFTEEN_MINUTES.stepSeconds()).isEqualTo(30);
        assertThat(MonitoringRange.ONE_HOUR.stepSeconds()).isEqualTo(60);
        assertThat(MonitoringRange.SIX_HOURS.stepSeconds()).isEqualTo(300);
    }

    @Test
    void rangeQueryReceivesFixedStepAndSummaryWindowOnlyChangesPromqlText() {
        MonitoringClusterTarget target = new MonitoringClusterTarget("cluster-a", "ch-a", "analytics", 2);

        String fiveMinuteQuery = catalog.summaryQuery(MonitoringMetricFamily.QUERY_QPS, target, MonitoringWindow.FIVE_MINUTES);
        String fifteenMinuteQuery = catalog.summaryQuery(MonitoringMetricFamily.QUERY_QPS, target, MonitoringWindow.FIFTEEN_MINUTES);
        MonitoringRangeQuery rangeQuery = catalog.rangeQuery(MonitoringMetricFamily.QUERY_QPS, target, MonitoringRange.ONE_HOUR);

        assertThat(fiveMinuteQuery).contains("[5m]");
        assertThat(fifteenMinuteQuery).contains("[15m]");
        assertThat(rangeQuery.query()).doesNotContain("[5m]").doesNotContain("[15m]");
        assertThat(rangeQuery.step()).isEqualTo(java.time.Duration.ofSeconds(60));
    }

    private ObjectNode root(String resultType, List<ObjectNode> results) {
        ObjectNode root = JSON.objectNode();
        root.put("status", "success");
        ObjectNode data = JSON.objectNode();
        data.put("resultType", resultType);
        ArrayNode result = JSON.arrayNode();
        results.forEach(result::add);
        data.set("result", result);
        root.set("data", data);
        return root;
    }

    private ObjectNode vectorResult(String pod, String value) {
        ObjectNode result = JSON.objectNode();
        result.set("metric", JSON.objectNode()
                .put("pod", pod)
                .put("ignored_empty", ""));
        result.set("value", sample(1780716600, value));
        return result;
    }

    private ArrayNode sample(long epochSeconds, String value) {
        ArrayNode sample = JSON.arrayNode();
        sample.add(epochSeconds);
        sample.add(value);
        return sample;
    }
}
