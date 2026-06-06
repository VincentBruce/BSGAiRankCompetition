package com.bsgai.clickhouseops.service.monitoring;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.prometheus.PrometheusAdapter;
import com.bsgai.clickhouseops.config.monitoring.MonitoringProperties;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringCurrentSampleResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringMetricCurrentResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringMetricSeriesResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringPointResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSeriesLineResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSeriesResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSummaryResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class DefaultMonitoringService implements MonitoringService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ClusterRepository clusterRepository;
    private final PrometheusAdapter prometheusAdapter;
    private final MonitoringPrometheusResponseParser parser;
    private final MonitoringPrometheusQueryCatalog queryCatalog;
    private final MonitoringSystemTableFallbackReader fallbackReader;
    private final MonitoringProperties properties;
    private final Clock clock;

    public DefaultMonitoringService(
            ClusterRepository clusterRepository,
            PrometheusAdapter prometheusAdapter,
            MonitoringPrometheusResponseParser parser,
            MonitoringPrometheusQueryCatalog queryCatalog,
            MonitoringSystemTableFallbackReader fallbackReader,
            MonitoringProperties properties,
            Clock clock) {
        this.clusterRepository = clusterRepository;
        this.prometheusAdapter = prometheusAdapter;
        this.parser = parser;
        this.queryCatalog = queryCatalog;
        this.fallbackReader = fallbackReader;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public MonitoringSummaryResponse summary(String clusterId, String windowValue) {
        MonitoringWindow window = window(windowValue);
        Cluster cluster = activeCluster(clusterId);
        String generatedAt = format(now());
        MonitoringClusterTarget target = target(cluster);
        List<MetricState> metrics = preconditionStates(cluster, false);
        if (metrics.isEmpty()) {
            metrics = collectSummary(target, window, generatedAt);
        }
        return new MonitoringSummaryResponse(
                cluster.id(),
                cluster.name(),
                window.value(),
                generatedAt,
                metrics.stream().map(this::currentResponse).toList());
    }

    @Override
    public MonitoringSeriesResponse series(String clusterId, String rangeValue) {
        MonitoringRange range = range(rangeValue);
        Cluster cluster = activeCluster(clusterId);
        LocalDateTime end = now();
        LocalDateTime start = end.minus(range.duration());
        MonitoringClusterTarget target = target(cluster);
        List<MetricState> metrics = preconditionStates(cluster, true);
        if (metrics.isEmpty()) {
            metrics = collectSeries(target, range, start, end);
        }
        return new MonitoringSeriesResponse(
                cluster.id(),
                cluster.name(),
                range.value(),
                range.stepSeconds(),
                format(start),
                format(end),
                metrics.stream().map(this::seriesResponse).toList());
    }

    private List<MetricState> collectSummary(
            MonitoringClusterTarget target,
            MonitoringWindow window,
            String generatedAt) {
        MonitoringRequestBudget budget = new MonitoringRequestBudget(clock, properties.getCollectionBudget());
        Map<MonitoringMetricFamily, MetricState> states = new EnumMap<>(MonitoringMetricFamily.class);
        Map<MonitoringMetricFamily, MonitoringReasonCode> fallbackReasons = new EnumMap<>(MonitoringMetricFamily.class);
        MonitoringReasonCode endpointFailure = null;
        MonitoringMetricFamily[] metrics = MonitoringMetricFamily.values();
        for (int index = 0; index < metrics.length; index++) {
            MonitoringMetricFamily metric = metrics[index];
            if (endpointFailure != null) {
                recordPrometheusFailure(states, fallbackReasons, metric, endpointFailure);
                continue;
            }
            if (!budget.hasRemaining()) {
                fallbackReasons.clear();
                markBudgetExceeded(states, metrics, index, false);
                return ordered(states);
            }
            try {
                List<MonitoringSample> samples = parser.parseVector(
                        prometheusAdapter.instantQuery(queryCatalog.summaryQuery(metric, target, window)));
                recordPrometheusSamples(states, fallbackReasons, metric, samples, false);
            } catch (MonitoringPrometheusParseException exception) {
                recordPrometheusFailure(
                        states,
                        fallbackReasons,
                        metric,
                        MonitoringReasonCode.PROMETHEUS_METRIC_INVALID_RESPONSE);
            } catch (RuntimeException exception) {
                endpointFailure = endpointReason(exception);
                recordPrometheusFailure(states, fallbackReasons, metric, endpointFailure);
            }
        }
        applyFallback(states, fallbackReasons, target, generatedAt, window.duration(), budget, false);
        return ordered(states);
    }

    private List<MetricState> collectSeries(
            MonitoringClusterTarget target,
            MonitoringRange range,
            LocalDateTime start,
            LocalDateTime end) {
        MonitoringRequestBudget budget = new MonitoringRequestBudget(clock, properties.getCollectionBudget());
        Map<MonitoringMetricFamily, MetricState> states = new EnumMap<>(MonitoringMetricFamily.class);
        Map<MonitoringMetricFamily, MonitoringReasonCode> fallbackReasons = new EnumMap<>(MonitoringMetricFamily.class);
        MonitoringReasonCode endpointFailure = null;
        MonitoringMetricFamily[] metrics = MonitoringMetricFamily.values();
        for (int index = 0; index < metrics.length; index++) {
            MonitoringMetricFamily metric = metrics[index];
            if (endpointFailure != null) {
                recordPrometheusFailure(states, fallbackReasons, metric, endpointFailure);
                continue;
            }
            if (!budget.hasRemaining()) {
                fallbackReasons.clear();
                markBudgetExceeded(states, metrics, index, true);
                return ordered(states);
            }
            try {
                MonitoringRangeQuery query = queryCatalog.rangeQuery(metric, target, range);
                List<MonitoringSeriesSamples> samples = parser.parseMatrix(
                        prometheusAdapter.rangeQuery(
                                query.query(),
                                start.atZone(clock.getZone()).toInstant(),
                                end.atZone(clock.getZone()).toInstant(),
                                query.step()));
                recordPrometheusSeries(states, fallbackReasons, metric, samples);
            } catch (MonitoringPrometheusParseException exception) {
                recordPrometheusFailure(
                        states,
                        fallbackReasons,
                        metric,
                        MonitoringReasonCode.PROMETHEUS_METRIC_INVALID_RESPONSE);
            } catch (RuntimeException exception) {
                endpointFailure = endpointReason(exception);
                recordPrometheusFailure(states, fallbackReasons, metric, endpointFailure);
            }
        }
        applyFallback(states, fallbackReasons, target, format(end), range.duration(), budget, true);
        return ordered(states);
    }

    private void recordPrometheusSamples(
            Map<MonitoringMetricFamily, MetricState> states,
            Map<MonitoringMetricFamily, MonitoringReasonCode> fallbackReasons,
            MonitoringMetricFamily metric,
            List<MonitoringSample> samples,
            boolean series) {
        if (!samples.isEmpty()) {
            states.put(metric, MetricState.ok(metric, samples, List.of()));
            return;
        }
        if (metric.fallbackCapable()) {
            fallbackReasons.put(metric, MonitoringReasonCode.PROMETHEUS_NO_SAMPLES);
            return;
        }
        states.put(metric, MetricState.noData(metric, MonitoringReasonCode.PROMETHEUS_NO_SAMPLES, series));
    }

    private void recordPrometheusSeries(
            Map<MonitoringMetricFamily, MetricState> states,
            Map<MonitoringMetricFamily, MonitoringReasonCode> fallbackReasons,
            MonitoringMetricFamily metric,
            List<MonitoringSeriesSamples> samples) {
        if (!samples.isEmpty()) {
            states.put(metric, MetricState.ok(metric, List.of(), samples));
            return;
        }
        if (metric.fallbackCapable()) {
            fallbackReasons.put(metric, MonitoringReasonCode.PROMETHEUS_NO_SAMPLES);
            return;
        }
        states.put(metric, MetricState.noData(metric, MonitoringReasonCode.PROMETHEUS_NO_SAMPLES, true));
    }

    private void recordPrometheusFailure(
            Map<MonitoringMetricFamily, MetricState> states,
            Map<MonitoringMetricFamily, MonitoringReasonCode> fallbackReasons,
            MonitoringMetricFamily metric,
            MonitoringReasonCode reasonCode) {
        if (metric.fallbackCapable()) {
            fallbackReasons.put(metric, reasonCode);
        } else {
            states.put(metric, MetricState.failed(metric, reasonCode, false));
        }
    }

    private void applyFallback(
            Map<MonitoringMetricFamily, MetricState> states,
            Map<MonitoringMetricFamily, MonitoringReasonCode> fallbackReasons,
            MonitoringClusterTarget target,
            String sampleAt,
            java.time.Duration qpsWindow,
            MonitoringRequestBudget budget,
            boolean series) {
        if (fallbackReasons.isEmpty()) {
            return;
        }
        if (!budget.hasRemaining()) {
            fallbackReasons.keySet().forEach(metric ->
                    states.put(metric, MetricState.failed(metric, MonitoringReasonCode.REQUEST_BUDGET_EXCEEDED, series)));
            return;
        }
        MonitoringFallbackResult fallback = fallbackReader.collect(target, sampleAt, qpsWindow, budget);
        for (Map.Entry<MonitoringMetricFamily, MonitoringReasonCode> entry : fallbackReasons.entrySet()) {
            MonitoringMetricFamily metric = entry.getKey();
            if (fallback.credentialUnavailable()) {
                states.put(metric, MetricState.failed(metric, MonitoringReasonCode.CREDENTIAL_UNAVAILABLE, series));
                continue;
            }
            if (fallback.collectionFailed()) {
                states.put(metric, MetricState.failed(metric, MonitoringReasonCode.SYSTEM_TABLE_COLLECTION_FAILED, series));
                continue;
            }
            List<MonitoringSample> samples = fallback.samples(metric);
            if (samples.isEmpty()) {
                states.put(metric, MetricState.noData(metric, MonitoringReasonCode.SYSTEM_TABLE_NO_SAMPLES, series));
                continue;
            }
            MonitoringReasonCode reasonCode = fallback.partialReplicaCollection()
                    ? MonitoringReasonCode.PARTIAL_REPLICA_COLLECTION
                    : entry.getValue();
            states.put(metric, MetricState.degraded(metric, reasonCode, samples, seriesFromSamples(samples, series)));
        }
    }

    private List<MonitoringSeriesSamples> seriesFromSamples(
            List<MonitoringSample> samples,
            boolean series) {
        if (!series) {
            return List.of();
        }
        return samples.stream()
                .map(sample -> new MonitoringSeriesSamples(
                        sample.labels(),
                        List.of(new MonitoringPoint(sample.at(), sample.value()))))
                .toList();
    }

    private List<MetricState> preconditionStates(Cluster cluster, boolean series) {
        if (!cluster.monitoringEnabled()) {
            return allMetrics(MonitoringMetricStatus.DISABLED,
                    MonitoringMetricSource.DISABLED,
                    MonitoringReasonCode.MONITORING_DISABLED,
                    series);
        }
        if (cluster.lifecyclePhase() != ClusterLifecyclePhase.RUNNING) {
            return allMetrics(MonitoringMetricStatus.NOT_APPLICABLE,
                    MonitoringMetricSource.NOT_APPLICABLE,
                    MonitoringReasonCode.CLUSTER_NOT_RUNNING,
                    series);
        }
        return List.of();
    }

    private List<MetricState> allMetrics(
            MonitoringMetricStatus status,
            MonitoringMetricSource source,
            MonitoringReasonCode reason,
            boolean series) {
        List<MetricState> states = new ArrayList<>();
        for (MonitoringMetricFamily metric : MonitoringMetricFamily.values()) {
            states.add(new MetricState(metric, status, source, reason, List.of(), List.of()));
        }
        return states;
    }

    private void markBudgetExceeded(
            Map<MonitoringMetricFamily, MetricState> states,
            MonitoringMetricFamily[] metrics,
            int startIndex,
            boolean series) {
        for (int index = startIndex; index < metrics.length; index++) {
            states.put(metrics[index],
                    MetricState.failed(metrics[index], MonitoringReasonCode.REQUEST_BUDGET_EXCEEDED, series));
        }
    }

    private List<MetricState> ordered(Map<MonitoringMetricFamily, MetricState> states) {
        List<MetricState> ordered = new ArrayList<>();
        for (MonitoringMetricFamily metric : MonitoringMetricFamily.values()) {
            ordered.add(states.getOrDefault(
                    metric,
                    MetricState.failed(metric, MonitoringReasonCode.REQUEST_BUDGET_EXCEEDED, false)));
        }
        return List.copyOf(ordered);
    }

    private MonitoringMetricCurrentResponse currentResponse(MetricState state) {
        return new MonitoringMetricCurrentResponse(
                state.metric().name(),
                state.metric().unit(),
                state.status().name(),
                state.source().name(),
                reason(state),
                state.current().stream()
                        .map(sample -> new MonitoringCurrentSampleResponse(
                                sample.labels(),
                                sample.value(),
                                sample.at()))
                        .toList());
    }

    private MonitoringMetricSeriesResponse seriesResponse(MetricState state) {
        return new MonitoringMetricSeriesResponse(
                state.metric().name(),
                state.metric().unit(),
                state.status().name(),
                state.source().name(),
                reason(state),
                state.series().stream()
                        .map(series -> new MonitoringSeriesLineResponse(
                                series.labels(),
                                series.points().stream()
                                        .map(point -> new MonitoringPointResponse(point.at(), point.value()))
                                        .toList()))
                        .toList());
    }

    private String reason(MetricState state) {
        return state.reasonCode() == null ? null : state.reasonCode().name();
    }

    private MonitoringReasonCode endpointReason(RuntimeException exception) {
        if (exception instanceof ExternalSystemException externalSystemException
                && externalSystemException.getType() == ExternalErrorType.INVALID_RESPONSE) {
            return MonitoringReasonCode.PROMETHEUS_ENDPOINT_INVALID_RESPONSE;
        }
        return MonitoringReasonCode.PROMETHEUS_UNAVAILABLE;
    }

    private Cluster activeCluster(String clusterId) {
        return clusterRepository.findActiveById(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND));
    }

    private MonitoringClusterTarget target(Cluster cluster) {
        return new MonitoringClusterTarget(
                cluster.id(),
                cluster.name(),
                cluster.namespace(),
                cluster.chReplicas());
    }

    private MonitoringWindow window(String value) {
        try {
            return MonitoringWindow.parse(value);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR);
        }
    }

    private MonitoringRange range(String value) {
        try {
            return MonitoringRange.parse(value);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private String format(LocalDateTime time) {
        return time.format(FORMATTER);
    }

    private record MetricState(
            MonitoringMetricFamily metric,
            MonitoringMetricStatus status,
            MonitoringMetricSource source,
            MonitoringReasonCode reasonCode,
            List<MonitoringSample> current,
            List<MonitoringSeriesSamples> series) {

        static MetricState ok(
                MonitoringMetricFamily metric,
                List<MonitoringSample> current,
                List<MonitoringSeriesSamples> series) {
            return new MetricState(
                    metric,
                    MonitoringMetricStatus.OK,
                    MonitoringMetricSource.PROMETHEUS,
                    null,
                    current,
                    series);
        }

        static MetricState degraded(
                MonitoringMetricFamily metric,
                MonitoringReasonCode reasonCode,
                List<MonitoringSample> current,
                List<MonitoringSeriesSamples> series) {
            return new MetricState(
                    metric,
                    MonitoringMetricStatus.DEGRADED,
                    MonitoringMetricSource.SYSTEM_TABLE_FALLBACK,
                    reasonCode,
                    current,
                    series);
        }

        static MetricState noData(
                MonitoringMetricFamily metric,
                MonitoringReasonCode reasonCode,
                boolean series) {
            return new MetricState(
                    metric,
                    MonitoringMetricStatus.NO_DATA,
                    MonitoringMetricSource.NO_DATA_YET,
                    reasonCode,
                    List.of(),
                    List.of());
        }

        static MetricState failed(
                MonitoringMetricFamily metric,
                MonitoringReasonCode reasonCode,
                boolean series) {
            return new MetricState(
                    metric,
                    MonitoringMetricStatus.FAILED,
                    MonitoringMetricSource.COLLECTION_FAILED,
                    reasonCode,
                    List.of(),
                    List.of());
        }
    }
}
