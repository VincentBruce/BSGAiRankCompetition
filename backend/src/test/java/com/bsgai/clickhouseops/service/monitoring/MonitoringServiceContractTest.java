package com.bsgai.clickhouseops.service.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseRow;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.prometheus.PrometheusAdapter;
import com.bsgai.clickhouseops.client.prometheus.PrometheusQueryResponse;
import com.bsgai.clickhouseops.config.monitoring.MonitoringProperties;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringMetricCurrentResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringMetricSeriesResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSeriesResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSummaryResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

class MonitoringServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeCredentialRepository credentialRepository = new FakeCredentialRepository();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter();
    private final FakeClickHouseSqlExecutor sqlExecutor = new FakeClickHouseSqlExecutor();
    private final FakePrometheusAdapter prometheusAdapter = new FakePrometheusAdapter();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-06-06T03:30:00Z"));
    private final MonitoringProperties properties = new MonitoringProperties();
    private final DefaultMonitoringService service = new DefaultMonitoringService(
            clusterRepository,
            prometheusAdapter,
            new MonitoringPrometheusResponseParser(clock),
            new MonitoringPrometheusQueryCatalog(),
            fallbackReader(),
            properties,
            clock);

    @BeforeEach
    void setUp() {
        properties.setCollectionBudget(Duration.ofSeconds(10));
        clusterRepository.cluster = Optional.of(cluster(true, ClusterLifecyclePhase.RUNNING));
        credentialRepository.credential = Optional.of(credential(CredentialStatus.ACTIVE));
        kubernetesAdapter.secretValue = Optional.of(new KubernetesSecretValue("runtime-credential", "rv-1"));
        sqlExecutor.rowsByReplica.put(0, fallbackRows("0"));
        sqlExecutor.rowsByReplica.put(1, fallbackRows("1"));
        prometheusAdapter.defaultResponse = vector("0.42");
    }

    @Test
    void invalidWindowRangeAndMissingClusterUseConfirmedApiCodes() {
        assertThatThrownBy(() -> service.summary("cluster-a", "1h"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.VALIDATION_ERROR));
        assertThatThrownBy(() -> service.series("cluster-a", "2h"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.VALIDATION_ERROR));

        clusterRepository.cluster = Optional.empty();

        assertThatThrownBy(() -> service.summary("missing", "5m"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_NOT_FOUND));
    }

    @Test
    void disabledAndNonRunningClustersReturnAllMetricsWithoutAnyExternalCall() {
        clusterRepository.cluster = Optional.of(cluster(false, ClusterLifecyclePhase.RUNNING));

        MonitoringSummaryResponse disabled = service.summary("cluster-a", "5m");

        assertThat(disabled.metrics()).hasSize(6);
        assertThat(disabled.metrics())
                .allSatisfy(metric -> assertMetricState(metric, "DISABLED", "DISABLED", "MONITORING_DISABLED"));
        assertThat(prometheusAdapter.calls).isEmpty();
        assertThat(kubernetesAdapter.secretReads).isEmpty();
        assertThat(sqlExecutor.calls).isEmpty();

        clusterRepository.cluster = Optional.of(cluster(true, ClusterLifecyclePhase.CREATING));

        MonitoringSummaryResponse notApplicable = service.summary("cluster-a", "5m");

        assertThat(notApplicable.metrics())
                .allSatisfy(metric -> assertMetricState(metric, "NOT_APPLICABLE", "NOT_APPLICABLE", "CLUSTER_NOT_RUNNING"));
        assertThat(prometheusAdapter.calls).isEmpty();
        assertThat(kubernetesAdapter.secretReads).isEmpty();
        assertThat(sqlExecutor.calls).isEmpty();
    }

    @Test
    void prometheusSuccessReturnsOkForEveryMetricAndNeverReadsCredentialSecret() {
        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertThat(response.generatedAt()).isEqualTo("2026-06-06 11:30:00");
        assertThat(response.metrics()).hasSize(6);
        assertThat(response.metrics())
                .allSatisfy(metric -> assertMetricState(metric, "OK", "PROMETHEUS", null));
        assertThat(prometheusAdapter.calls).hasSize(6);
        assertThat(kubernetesAdapter.secretReads).isEmpty();
        assertThat(sqlExecutor.calls).isEmpty();
    }

    @Test
    void prometheusNoSamplesUsesBatchedFallbackForFallbackMetricsOnly() {
        prometheusAdapter.defaultResponse = emptyVector();

        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertMetricState(metric(response, "POD_CPU"), "NO_DATA", "NO_DATA_YET", "PROMETHEUS_NO_SAMPLES");
        assertMetricState(metric(response, "POD_MEMORY"), "NO_DATA", "NO_DATA_YET", "PROMETHEUS_NO_SAMPLES");
        assertMetricState(metric(response, "QUERY_QPS"), "DEGRADED", "SYSTEM_TABLE_FALLBACK", "PROMETHEUS_NO_SAMPLES");
        assertMetricState(metric(response, "ACTIVE_PARTS"), "DEGRADED", "SYSTEM_TABLE_FALLBACK", "PROMETHEUS_NO_SAMPLES");
        assertMetricState(metric(response, "REPLICA_STATUS"), "DEGRADED", "SYSTEM_TABLE_FALLBACK", "PROMETHEUS_NO_SAMPLES");
        assertMetricState(metric(response, "MUTATION_MERGE"), "DEGRADED", "SYSTEM_TABLE_FALLBACK", "PROMETHEUS_NO_SAMPLES");
        assertThat(kubernetesAdapter.secretReads).hasSize(1);
        assertThat(sqlExecutor.calls).hasSize(2);
        assertThat(sqlExecutor.calls)
                .extracting(call -> call.replica)
                .containsExactly(0, 1);
    }

    @Test
    void prometheusEndpointFailureSkipsRemainingPrometheusCallsAndFallbackMetricsInheritReason() {
        prometheusAdapter.failure = ExternalSystemException.of(
                ExternalSystem.PROMETHEUS,
                ExternalErrorType.TIMEOUT,
                "raw Prometheus token=abc");

        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertThat(prometheusAdapter.calls).hasSize(1);
        assertMetricState(metric(response, "POD_CPU"), "FAILED", "COLLECTION_FAILED", "PROMETHEUS_UNAVAILABLE");
        assertMetricState(metric(response, "POD_MEMORY"), "FAILED", "COLLECTION_FAILED", "PROMETHEUS_UNAVAILABLE");
        assertMetricState(metric(response, "QUERY_QPS"), "DEGRADED", "SYSTEM_TABLE_FALLBACK", "PROMETHEUS_UNAVAILABLE");
        assertThat(kubernetesAdapter.secretReads).hasSize(1);
        assertThat(response.toString())
                .doesNotContain("token=abc")
                .doesNotContain("raw Prometheus")
                .doesNotContain("runtime-credential")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ");
    }

    @Test
    void prometheusEndpointInvalidResponseUsesEndpointInvalidReasonBeforeFallback() {
        prometheusAdapter.failure = ExternalSystemException.of(
                ExternalSystem.PROMETHEUS,
                ExternalErrorType.INVALID_RESPONSE,
                "raw Prometheus response password=abc");

        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertThat(prometheusAdapter.calls).hasSize(1);
        assertMetricState(
                metric(response, "POD_CPU"),
                "FAILED",
                "COLLECTION_FAILED",
                "PROMETHEUS_ENDPOINT_INVALID_RESPONSE");
        assertMetricState(
                metric(response, "QUERY_QPS"),
                "DEGRADED",
                "SYSTEM_TABLE_FALLBACK",
                "PROMETHEUS_ENDPOINT_INVALID_RESPONSE");
    }

    @Test
    void metricLocalParserFailureDoesNotSkipFollowingPrometheusMetrics() {
        prometheusAdapter.responses.add(invalidMetricVector());
        prometheusAdapter.responses.add(vector("1024"));
        prometheusAdapter.responses.add(vector("3.2"));
        prometheusAdapter.responses.add(vector("4"));
        prometheusAdapter.responses.add(vector("0"));
        prometheusAdapter.responses.add(vector("1"));

        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertThat(prometheusAdapter.calls).hasSize(6);
        assertMetricState(metric(response, "POD_CPU"), "FAILED", "COLLECTION_FAILED", "PROMETHEUS_METRIC_INVALID_RESPONSE");
        assertMetricState(metric(response, "POD_MEMORY"), "OK", "PROMETHEUS", null);
    }

    @Test
    void partialReplicaFallbackOverridesOriginalPrometheusReason() {
        prometheusAdapter.defaultResponse = emptyVector();
        sqlExecutor.failedReplicas.add(1);

        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertMetricState(metric(response, "QUERY_QPS"), "DEGRADED", "SYSTEM_TABLE_FALLBACK", "PARTIAL_REPLICA_COLLECTION");
        assertThat(metric(response, "QUERY_QPS").current()).hasSize(1);
        assertThat(sqlExecutor.calls).hasSize(2);
    }

    @Test
    void fallbackAllReplicaFailuresReturnSystemTableCollectionFailed() {
        prometheusAdapter.defaultResponse = emptyVector();
        sqlExecutor.failedReplicas.add(0);
        sqlExecutor.failedReplicas.add(1);

        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertMetricState(
                metric(response, "QUERY_QPS"),
                "FAILED",
                "COLLECTION_FAILED",
                "SYSTEM_TABLE_COLLECTION_FAILED");
        assertThat(sqlExecutor.calls).hasSize(2);
    }

    @Test
    void credentialUnavailableMakesFallbackMetricsFailedWithoutReadingSecretOrLeakingData() {
        prometheusAdapter.defaultResponse = emptyVector();
        credentialRepository.credential = Optional.of(credential(CredentialStatus.OUT_OF_SYNC));
        kubernetesAdapter.secretValue = Optional.of(new KubernetesSecretValue("raw-secret-value", "rv-1"));

        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertMetricState(metric(response, "QUERY_QPS"), "FAILED", "COLLECTION_FAILED", "CREDENTIAL_UNAVAILABLE");
        assertThat(kubernetesAdapter.secretReads).isEmpty();
        assertThat(sqlExecutor.calls).isEmpty();
        assertThat(response.toString())
                .doesNotContain("raw-secret-value")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ");
    }

    @Test
    void seriesFallbackReturnsOnlyEndAtSinglePointAndNeverMixesPrometheusWithFallbackCurve() {
        prometheusAdapter.defaultResponse = emptyMatrix();

        MonitoringSeriesResponse response = service.series("cluster-a", "1h");

        assertThat(response.startAt()).isEqualTo("2026-06-06 10:30:00");
        assertThat(response.endAt()).isEqualTo("2026-06-06 11:30:00");
        assertThat(response.stepSeconds()).isEqualTo(60);
        MonitoringMetricSeriesResponse qps = seriesMetric(response, "QUERY_QPS");
        assertMetricState(qps, "DEGRADED", "SYSTEM_TABLE_FALLBACK", "PROMETHEUS_NO_SAMPLES");
        assertThat(qps.series()).hasSize(2);
        assertThat(qps.series().getFirst().points())
                .hasSize(1)
                .allSatisfy(point -> assertThat(point.at()).isEqualTo("2026-06-06 11:30:00"));
        assertThat(qps.series().getFirst().points().getFirst().value()).isEqualByComparingTo("3.2");
    }

    @Test
    void exhaustedBudgetMarksRemainingMetricsAndStartsNoMoreExternalCalls() {
        properties.setCollectionBudget(Duration.ofMillis(1));
        prometheusAdapter.advanceAfterCall = Duration.ofMillis(2);

        MonitoringSummaryResponse response = service.summary("cluster-a", "5m");

        assertMetricState(metric(response, "POD_CPU"), "OK", "PROMETHEUS", null);
        assertMetricState(metric(response, "POD_MEMORY"), "FAILED", "COLLECTION_FAILED", "REQUEST_BUDGET_EXCEEDED");
        assertMetricState(metric(response, "QUERY_QPS"), "FAILED", "COLLECTION_FAILED", "REQUEST_BUDGET_EXCEEDED");
        assertThat(prometheusAdapter.calls).hasSize(1);
        assertThat(kubernetesAdapter.secretReads).isEmpty();
        assertThat(sqlExecutor.calls).isEmpty();
    }

    private MonitoringSystemTableFallbackReader fallbackReader() {
        ClusterCreateProperties createProperties = new ClusterCreateProperties();
        createProperties.setJdbcUrlTemplate("jdbc:clickhouse://{unitName}.{headlessService}.{namespace}:8123/default");
        return new MonitoringSystemTableFallbackReader(
                credentialRepository,
                kubernetesAdapter,
                sqlExecutor,
                createProperties,
                clock);
    }

    private void assertMetricState(
            MonitoringMetricCurrentResponse metric,
            String status,
            String source,
            String reasonCode) {
        assertThat(metric.status()).isEqualTo(status);
        assertThat(metric.source()).isEqualTo(source);
        assertThat(metric.reasonCode()).isEqualTo(reasonCode);
    }

    private void assertMetricState(
            MonitoringMetricSeriesResponse metric,
            String status,
            String source,
            String reasonCode) {
        assertThat(metric.status()).isEqualTo(status);
        assertThat(metric.source()).isEqualTo(source);
        assertThat(metric.reasonCode()).isEqualTo(reasonCode);
    }

    private MonitoringMetricCurrentResponse metric(MonitoringSummaryResponse response, String metric) {
        return response.metrics().stream()
                .filter(candidate -> metric.equals(candidate.metric()))
                .findFirst()
                .orElseThrow();
    }

    private MonitoringMetricSeriesResponse seriesMetric(MonitoringSeriesResponse response, String metric) {
        return response.metrics().stream()
                .filter(candidate -> metric.equals(candidate.metric()))
                .findFirst()
                .orElseThrow();
    }

    private Cluster cluster(boolean monitoringEnabled, ClusterLifecyclePhase phase) {
        return new Cluster(
                "cluster-a",
                "ch-a",
                "analytics",
                "25.3",
                2,
                3,
                "2",
                "4Gi",
                "20Gi",
                "standard",
                monitoringEnabled,
                phase,
                LocalDateTime.of(2026, 6, 6, 10, 0),
                LocalDateTime.of(2026, 6, 6, 10, 0),
                null);
    }

    private Credential credential(CredentialStatus status) {
        return new Credential(
                "credential-a",
                "cluster-a",
                "admin",
                "analytics",
                "ch-a-credentials",
                "password",
                status,
                null,
                null,
                null,
                LocalDateTime.of(2026, 6, 6, 10, 0),
                LocalDateTime.of(2026, 6, 6, 10, 0));
    }

    private List<ClickHouseRow> fallbackRows(String replica) {
        return List.of(
                row("QUERY_QPS", replica, "3.2"),
                row("ACTIVE_PARTS", replica, "12"),
                row("REPLICA_STATUS", replica, "0"),
                row("MUTATION_MERGE", replica, "1"));
    }

    private ClickHouseRow row(String metric, String replica, String value) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("metric", metric);
        values.put("replica", replica);
        values.put("dimension", "");
        values.put("value", value);
        return new ClickHouseRow(values);
    }

    private PrometheusQueryResponse vector(String value) {
        return new PrometheusQueryResponse(root("vector", List.of(vectorResult(value))));
    }

    private PrometheusQueryResponse emptyVector() {
        return new PrometheusQueryResponse(root("vector", List.of()));
    }

    private PrometheusQueryResponse emptyMatrix() {
        return new PrometheusQueryResponse(root("matrix", List.of()));
    }

    private PrometheusQueryResponse invalidMetricVector() {
        return new PrometheusQueryResponse(root("vector", List.of(vectorResult("not-a-number"))));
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

    private ObjectNode vectorResult(String value) {
        ObjectNode result = JSON.objectNode();
        result.set("metric", JSON.objectNode().put("pod", "ch-a-clickhouse-0"));
        ArrayNode sample = JSON.arrayNode();
        sample.add(1780716600);
        sample.add(value);
        result.set("value", sample);
        return result;
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private Optional<Cluster> cluster = Optional.empty();

        private FakeClusterRepository() {
            super(null);
        }

        @Override
        public Optional<Cluster> findActiveById(String id) {
            return cluster;
        }
    }

    private static final class FakeCredentialRepository extends CredentialRepository {
        private Optional<Credential> credential = Optional.empty();

        private FakeCredentialRepository() {
            super(null);
        }

        @Override
        public Optional<Credential> findByClusterId(String clusterId) {
            return credential;
        }
    }

    private final class FakePrometheusAdapter implements PrometheusAdapter {
        private final List<String> calls = new ArrayList<>();
        private final ArrayDeque<PrometheusQueryResponse> responses = new ArrayDeque<>();
        private PrometheusQueryResponse defaultResponse;
        private ExternalSystemException failure;
        private Duration advanceAfterCall = Duration.ZERO;

        @Override
        public PrometheusQueryResponse instantQuery(String query) {
            calls.add("instant:" + query);
            if (!advanceAfterCall.isZero()) {
                clock.advance(advanceAfterCall);
            }
            if (failure != null) {
                throw failure;
            }
            return responses.isEmpty() ? defaultResponse : responses.removeFirst();
        }

        @Override
        public PrometheusQueryResponse rangeQuery(String query, Instant start, Instant end, Duration step) {
            calls.add("range:" + query + ":" + step.toSeconds());
            if (failure != null) {
                throw failure;
            }
            return responses.isEmpty() ? defaultResponse : responses.removeFirst();
        }
    }

    private static final class FakeKubernetesAdapter implements KubernetesAdapter {
        private final List<KubernetesSecretReadRequest> secretReads = new ArrayList<>();
        private Optional<KubernetesSecretValue> secretValue = Optional.empty();

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public Map<String, KubernetesReadinessSnapshot> readReadiness(
                List<KubernetesClusterRef> clusters,
                Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
            return Map.of();
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            return List.of();
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            return KubernetesClusterResourcesSnapshot.empty();
        }

        @Override
        public List<KubernetesEventSnapshot> readEvents(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs,
                int limit) {
            return List.of();
        }

        @Override
        public Optional<KubernetesSecretValue> readSecretValue(KubernetesSecretReadRequest request) {
            secretReads.add(request);
            return secretValue;
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeClickHouseSqlExecutor implements ClickHouseSqlExecutor {
        private final List<SqlCall> calls = new ArrayList<>();
        private final Map<Integer, List<ClickHouseRow>> rowsByReplica = new LinkedHashMap<>();
        private final List<Integer> failedReplicas = new ArrayList<>();

        @Override
        public List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText) {
            int replica = replicaIndex(target.jdbcUrl());
            calls.add(new SqlCall(replica, target, requestText));
            if (failedReplicas.contains(replica)) {
                throw ExternalSystemException.of(
                        ExternalSystem.CLICKHOUSE,
                        ExternalErrorType.TIMEOUT,
                        "SQL failed raw-secret-value");
            }
            return rowsByReplica.getOrDefault(replica, List.of());
        }

        @Override
        public int update(ClickHouseConnectionTarget target, String requestText) {
            return 0;
        }

        private int replicaIndex(String jdbcUrl) {
            if (jdbcUrl.contains("clickhouse-1.")) {
                return 1;
            }
            if (jdbcUrl.contains("clickhouse-2.")) {
                return 2;
            }
            return 0;
        }
    }

    private record SqlCall(int replica, ClickHouseConnectionTarget target, String requestText) {
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Shanghai");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
