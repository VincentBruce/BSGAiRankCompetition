package com.bsgai.clickhouseops.service.monitoring;

import java.time.Duration;
import org.springframework.stereotype.Component;

@Component
public class MonitoringPrometheusQueryCatalog {

    public String summaryQuery(
            MonitoringMetricFamily metric,
            MonitoringClusterTarget target,
            MonitoringWindow window) {
        String selector = selector(target);
        String podSelector = podSelector(target);
        return switch (metric) {
            case POD_CPU -> "sum by (pod) (rate(container_cpu_usage_seconds_total{" + podSelector + "}["
                    + window.value() + "]))";
            case POD_MEMORY -> "sum by (pod) (container_memory_working_set_bytes{" + podSelector + "})";
            case QUERY_QPS -> "sum by (replica) (rate(ClickHouseProfileEvents_Query{" + selector + "}["
                    + window.value() + "]))";
            case ACTIVE_PARTS -> "sum by (replica) (ClickHouseMetrics_PartsActive{" + selector + "})";
            case REPLICA_STATUS -> "sum by (replica) (ClickHouseMetrics_ReadonlyReplica{" + selector + "})";
            case MUTATION_MERGE -> "sum by (replica) (ClickHouseMetrics_MutationsAndMerges{" + selector + "})";
        };
    }

    public MonitoringRangeQuery rangeQuery(
            MonitoringMetricFamily metric,
            MonitoringClusterTarget target,
            MonitoringRange range) {
        String selector = selector(target);
        String podSelector = podSelector(target);
        String query = switch (metric) {
            case POD_CPU -> "sum by (pod) (container_cpu_usage_seconds_total{" + podSelector + "})";
            case POD_MEMORY -> "sum by (pod) (container_memory_working_set_bytes{" + podSelector + "})";
            case QUERY_QPS -> "sum by (replica) (ClickHouseProfileEvents_Query{" + selector + "})";
            case ACTIVE_PARTS -> "sum by (replica) (ClickHouseMetrics_PartsActive{" + selector + "})";
            case REPLICA_STATUS -> "sum by (replica) (ClickHouseMetrics_ReadonlyReplica{" + selector + "})";
            case MUTATION_MERGE -> "sum by (replica) (ClickHouseMetrics_MutationsAndMerges{" + selector + "})";
        };
        return new MonitoringRangeQuery(query, Duration.ofSeconds(range.stepSeconds()));
    }

    private String selector(MonitoringClusterTarget target) {
        return "namespace=\"" + label(target.namespace()) + "\","
                + "cluster_id=\"" + label(target.clusterId()) + "\","
                + "cluster=\"" + label(target.clusterName()) + "\"";
    }

    private String podSelector(MonitoringClusterTarget target) {
        return selector(target)
                + ",pod=~\"" + label(target.clusterName()) + "-clickhouse-[0-9]+\"";
    }

    private String label(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
