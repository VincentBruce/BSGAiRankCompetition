package com.bsgai.clickhouseops.service.monitoring;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseRow;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class MonitoringSystemTableFallbackReader {

    private static final String SNAPSHOT_SQL_TEMPLATE = """
            SELECT 'QUERY_QPS' AS metric, toString(count() / %d) AS value, '' AS dimension
            FROM system.query_log
            WHERE event_time >= now() - INTERVAL %d SECOND
              AND type = 'QueryFinish'
            UNION ALL
            SELECT 'ACTIVE_PARTS' AS metric, toString(count()) AS value, '' AS dimension
            FROM system.parts
            WHERE active = 1
            UNION ALL
            SELECT 'REPLICA_STATUS' AS metric, toString(count()) AS value, '' AS dimension
            FROM system.replicas
            WHERE is_readonly = 1 OR is_session_expired = 1 OR queue_size > 0
            UNION ALL
            SELECT 'MUTATION_MERGE' AS metric, toString(count()) AS value, '' AS dimension
            FROM system.mutations
            WHERE is_done = 0
            UNION ALL
            SELECT 'MUTATION_MERGE' AS metric, toString(count()) AS value, 'merge' AS dimension
            FROM system.merges
            """;

    private final CredentialRepository credentialRepository;
    private final KubernetesAdapter kubernetesAdapter;
    private final ClickHouseSqlExecutor sqlExecutor;
    private final ClusterCreateProperties clusterCreateProperties;
    @SuppressWarnings("unused")
    private final Clock clock;

    public MonitoringSystemTableFallbackReader(
            CredentialRepository credentialRepository,
            KubernetesAdapter kubernetesAdapter,
            ClickHouseSqlExecutor sqlExecutor,
            ClusterCreateProperties clusterCreateProperties,
            Clock clock) {
        this.credentialRepository = credentialRepository;
        this.kubernetesAdapter = kubernetesAdapter;
        this.sqlExecutor = sqlExecutor;
        this.clusterCreateProperties = clusterCreateProperties;
        this.clock = clock;
    }

    MonitoringFallbackResult collect(
            MonitoringClusterTarget target,
            String sampleAt,
            Duration qpsWindow,
            MonitoringRequestBudget budget) {
        Optional<Credential> credential = credentialRepository.findByClusterId(target.clusterId());
        if (credential.isEmpty() || credential.orElseThrow().status() != CredentialStatus.ACTIVE) {
            return MonitoringFallbackResult.forCredentialUnavailable();
        }
        Credential actual = credential.orElseThrow();
        Optional<KubernetesSecretValue> secretValue;
        try {
            secretValue = kubernetesAdapter.readSecretValue(new KubernetesSecretReadRequest(
                    actual.secretNamespace(),
                    actual.secretName(),
                    actual.secretKey(),
                    target.clusterId()));
        } catch (RuntimeException exception) {
            return MonitoringFallbackResult.forCredentialUnavailable();
        }
        if (secretValue.isEmpty() || secretValue.orElseThrow().value() == null || secretValue.orElseThrow().value().isBlank()) {
            return MonitoringFallbackResult.forCredentialUnavailable();
        }

        Map<MonitoringMetricFamily, List<MonitoringSample>> samples = new EnumMap<>(MonitoringMetricFamily.class);
        int attemptedReplicas = 0;
        int successfulReplicas = 0;
        int failedReplicas = 0;
        String runtimeCredential = secretValue.orElseThrow().value();
        for (int replica = 0; replica < target.replicas(); replica++) {
            if (!budget.hasRemaining()) {
                break;
            }
            attemptedReplicas++;
            try {
                List<ClickHouseRow> rows = sqlExecutor.query(
                        connectionTarget(target, replica, actual.username(), runtimeCredential),
                        snapshotSql(qpsWindow));
                successfulReplicas++;
                collectRows(samples, rows, replica, sampleAt);
            } catch (RuntimeException exception) {
                failedReplicas++;
            }
        }

        if (attemptedReplicas == 0 || (successfulReplicas == 0 && failedReplicas > 0)) {
            return MonitoringFallbackResult.forCollectionFailed();
        }
        boolean partial = successfulReplicas > 0 && (failedReplicas > 0 || attemptedReplicas < target.replicas());
        return MonitoringFallbackResult.collected(samples, partial);
    }

    private String snapshotSql(Duration qpsWindow) {
        long seconds = Math.max(1, qpsWindow == null ? 300 : qpsWindow.toSeconds());
        return SNAPSHOT_SQL_TEMPLATE.formatted(seconds, seconds);
    }

    private void collectRows(
            Map<MonitoringMetricFamily, List<MonitoringSample>> samples,
            List<ClickHouseRow> rows,
            int replica,
            String sampleAt) {
        for (ClickHouseRow row : rows) {
            MonitoringMetricFamily metric = metric(row);
            if (metric == null || !metric.fallbackCapable()) {
                continue;
            }
            BigDecimal value = decimal(row.values().get("value"));
            if (value == null) {
                continue;
            }
            samples.computeIfAbsent(metric, ignored -> new ArrayList<>())
                    .add(new MonitoringSample(labels(row, replica), value, sampleAt));
        }
    }

    private MonitoringMetricFamily metric(ClickHouseRow row) {
        Object value = row.values().get("metric");
        if (!(value instanceof String text)) {
            return null;
        }
        try {
            return MonitoringMetricFamily.valueOf(text);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private BigDecimal decimal(Object value) {
        try {
            if (value instanceof Number number) {
                return new BigDecimal(number.toString());
            }
            if (value instanceof String text && !text.isBlank()) {
                return new BigDecimal(text);
            }
        } catch (NumberFormatException exception) {
            return null;
        }
        return null;
    }

    private Map<String, String> labels(ClickHouseRow row, int replica) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("replica", String.valueOf(replica));
        Object dimension = row.values().get("dimension");
        if (dimension instanceof String text && !text.isBlank() && safe(text)) {
            labels.put("dimension", text);
        }
        return Map.copyOf(labels);
    }

    private ClickHouseConnectionTarget connectionTarget(
            MonitoringClusterTarget target,
            int replicaIndex,
            String username,
            String credential) {
        String unitSetName = target.clusterName() + "-clickhouse";
        String unitName = unitSetName + "-" + replicaIndex;
        String headlessService = unitSetName + "-headless-svc";
        String jdbcUrl = clusterCreateProperties.getJdbcUrlTemplate()
                .replace("{unitName}", unitName)
                .replace("{headlessService}", headlessService)
                .replace("{namespace}", target.namespace());
        return new ClickHouseConnectionTarget(jdbcUrl, username, credential);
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
}

record MonitoringFallbackResult(
        Map<MonitoringMetricFamily, List<MonitoringSample>> samples,
        boolean partialReplicaCollection,
        boolean collectionFailed,
        boolean credentialUnavailable) {

    static MonitoringFallbackResult forCredentialUnavailable() {
        return new MonitoringFallbackResult(Map.of(), false, false, true);
    }

    static MonitoringFallbackResult forCollectionFailed() {
        return new MonitoringFallbackResult(Map.of(), false, true, false);
    }

    static MonitoringFallbackResult collected(
            Map<MonitoringMetricFamily, List<MonitoringSample>> samples,
            boolean partialReplicaCollection) {
        Map<MonitoringMetricFamily, List<MonitoringSample>> copy = new EnumMap<>(MonitoringMetricFamily.class);
        samples.forEach((metric, metricSamples) -> copy.put(metric, List.copyOf(metricSamples)));
        return new MonitoringFallbackResult(Map.copyOf(copy), partialReplicaCollection, false, false);
    }

    List<MonitoringSample> samples(MonitoringMetricFamily metric) {
        return samples.getOrDefault(metric, List.of());
    }
}
