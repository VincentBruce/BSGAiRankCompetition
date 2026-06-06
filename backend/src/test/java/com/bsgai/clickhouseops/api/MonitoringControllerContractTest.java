package com.bsgai.clickhouseops.api;

import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertEnvelope;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertError;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertTidHeaderMatchesBody;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.responseBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bsgai.clickhouseops.common.tid.TidFilter;
import com.bsgai.clickhouseops.config.api.ApiErrorMessageProperties;
import com.bsgai.clickhouseops.controller.MonitoringController;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringCurrentSampleResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringMetricCurrentResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringMetricSeriesResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringPointResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSeriesLineResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSeriesResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSummaryResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.exception.GlobalExceptionHandler;
import com.bsgai.clickhouseops.service.monitoring.MonitoringService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(controllers = MonitoringController.class)
@Import({MonitoringControllerContractTest.FakeServiceConfiguration.class, GlobalExceptionHandler.class, TidFilter.class})
@EnableConfigurationProperties(ApiErrorMessageProperties.class)
class MonitoringControllerContractTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeMonitoringService monitoringService;

    @Test
    void summaryReturnsWrappedAllMetricFamiliesWithoutSensitiveFields() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters/cluster-a/monitoring/summary")
                        .param("window", "15m"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(body.get("returnCode")).isEqualTo("0");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload)
                .containsEntry("clusterId", "cluster-a")
                .containsEntry("clusterName", "ch-a")
                .containsEntry("window", "15m")
                .containsEntry("generatedAt", "2026-06-06 11:30:00");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> metrics = (List<Map<String, Object>>) payload.get("metrics");
        assertThat(metrics)
                .extracting(metric -> metric.get("metric"))
                .containsExactly("POD_CPU", "POD_MEMORY", "QUERY_QPS", "ACTIVE_PARTS", "REPLICA_STATUS", "MUTATION_MERGE");
        assertThat(metrics.getFirst())
                .containsEntry("unit", "cores")
                .containsEntry("status", "OK")
                .containsEntry("source", "PROMETHEUS")
                .containsEntry("reasonCode", null);
        assertThat(monitoringService.lastSummaryWindow).isEqualTo("15m");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("token")
                .doesNotContain("kubeconfig")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ")
                .doesNotContain("raw Prometheus");
    }

    @Test
    void seriesReturnsWrappedAllMetricFamiliesWithFixedRangeMapping() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters/cluster-a/monitoring/series")
                        .param("range", "6h"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload)
                .containsEntry("clusterId", "cluster-a")
                .containsEntry("range", "6h")
                .containsEntry("stepSeconds", 300)
                .containsEntry("startAt", "2026-06-06 05:30:00")
                .containsEntry("endAt", "2026-06-06 11:30:00");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> metrics = (List<Map<String, Object>>) payload.get("metrics");
        assertThat(metrics)
                .extracting(metric -> metric.get("metric"))
                .containsExactly("POD_CPU", "POD_MEMORY", "QUERY_QPS", "ACTIVE_PARTS", "REPLICA_STATUS", "MUTATION_MERGE");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> series = (List<Map<String, Object>>) metrics.get(2).get("series");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> points = (List<Map<String, Object>>) series.getFirst().get("points");
        assertThat(points.getFirst()).containsEntry("at", "2026-06-06 11:30:00");
        assertThat(monitoringService.lastSeriesRange).isEqualTo("6h");
    }

    @Test
    void invalidWindowAndRangeUseValidationErrorContract() throws Exception {
        MvcResult badWindow = mockMvc.perform(get("/api/clusters/cluster-a/monitoring/summary")
                        .param("window", "1h"))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertError(responseBody(badWindow), "-400001", "参数校验错误");

        MvcResult badRange = mockMvc.perform(get("/api/clusters/cluster-a/monitoring/series")
                        .param("range", "2h"))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertError(responseBody(badRange), "-400001", "参数校验错误");
    }

    @Test
    void missingOrDeletedClusterUsesClusterNotFoundContract() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters/missing/monitoring/summary"))
                .andExpect(status().isNotFound())
                .andReturn();

        assertError(responseBody(result), "-404101", "集群不存在");
    }

    @TestConfiguration
    static class FakeServiceConfiguration {
        @Bean
        FakeMonitoringService monitoringService() {
            return new FakeMonitoringService();
        }
    }

    static final class FakeMonitoringService implements MonitoringService {
        private String lastSummaryWindow;
        private String lastSeriesRange;

        @Override
        public MonitoringSummaryResponse summary(String clusterId, String window) {
            lastSummaryWindow = window;
            if ("missing".equals(clusterId)) {
                throw new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND);
            }
            if ("1h".equals(window)) {
                throw new BusinessException(ApiErrorCode.VALIDATION_ERROR);
            }
            return new MonitoringSummaryResponse(
                    clusterId,
                    "ch-a",
                    window,
                    "2026-06-06 11:30:00",
                    List.of(
                            current("POD_CPU", "cores"),
                            current("POD_MEMORY", "bytes"),
                            current("QUERY_QPS", "qps"),
                            current("ACTIVE_PARTS", "count"),
                            current("REPLICA_STATUS", "count"),
                            current("MUTATION_MERGE", "count")));
        }

        @Override
        public MonitoringSeriesResponse series(String clusterId, String range) {
            lastSeriesRange = range;
            if ("2h".equals(range)) {
                throw new BusinessException(ApiErrorCode.VALIDATION_ERROR);
            }
            return new MonitoringSeriesResponse(
                    clusterId,
                    "ch-a",
                    range,
                    300,
                    "2026-06-06 05:30:00",
                    "2026-06-06 11:30:00",
                    List.of(
                            metricSeries("POD_CPU", "cores"),
                            metricSeries("POD_MEMORY", "bytes"),
                            metricSeries("QUERY_QPS", "qps"),
                            metricSeries("ACTIVE_PARTS", "count"),
                            metricSeries("REPLICA_STATUS", "count"),
                            metricSeries("MUTATION_MERGE", "count")));
        }

        private MonitoringMetricCurrentResponse current(String metric, String unit) {
            return new MonitoringMetricCurrentResponse(
                    metric,
                    unit,
                    "OK",
                    "PROMETHEUS",
                    null,
                    List.of(new MonitoringCurrentSampleResponse(
                            Map.of("pod", "ch-a-clickhouse-0"),
                            new BigDecimal("0.42"),
                            "2026-06-06 11:30:00")));
        }

        private MonitoringMetricSeriesResponse metricSeries(String metric, String unit) {
            return new MonitoringMetricSeriesResponse(
                    metric,
                    unit,
                    "OK",
                    "PROMETHEUS",
                    null,
                    List.of(new MonitoringSeriesLineResponse(
                            Map.of("pod", "ch-a-clickhouse-0"),
                            List.of(new MonitoringPointResponse("2026-06-06 11:30:00", new BigDecimal("0.42"))))));
        }
    }
}
