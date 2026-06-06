package com.bsgai.clickhouseops.service.diagnosis;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseRow;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.prometheus.PrometheusAdapter;
import com.bsgai.clickhouseops.client.prometheus.PrometheusQueryResponse;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class DefaultClusterHealthChecker implements ClusterHealthChecker {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String LOGIN_QUERY = "SELECT 1";
    private static final String REPLICA_STATUS_QUERY = """
            SELECT count() AS unhealthy
            FROM system.replicas
            WHERE is_readonly = 1 OR is_session_expired = 1
            """;

    private final ClusterResourceRepository resourceRepository;
    private final CredentialRepository credentialRepository;
    private final KubernetesAdapter kubernetesAdapter;
    private final ClickHouseSqlExecutor sqlExecutor;
    private final PrometheusAdapter prometheusAdapter;
    private final ClusterCreateProperties clusterCreateProperties;

    public DefaultClusterHealthChecker(
            ClusterResourceRepository resourceRepository,
            CredentialRepository credentialRepository,
            KubernetesAdapter kubernetesAdapter,
            ClickHouseSqlExecutor sqlExecutor,
            PrometheusAdapter prometheusAdapter,
            ClusterCreateProperties clusterCreateProperties) {
        this.resourceRepository = resourceRepository;
        this.credentialRepository = credentialRepository;
        this.kubernetesAdapter = kubernetesAdapter;
        this.sqlExecutor = sqlExecutor;
        this.prometheusAdapter = prometheusAdapter;
        this.clusterCreateProperties = clusterCreateProperties;
    }

    @Override
    public List<HealthCheckResult> check(HealthCheckRequest request) {
        List<HealthCheckResult> kubernetes = checkKubernetes(request);
        List<HealthCheckResult> clickHouse = checkClickHouse(request);
        HealthCheckResult prometheus = checkPrometheus();
        return List.of(
                result(kubernetes, "K8S_UNITSET_READY"),
                result(kubernetes, "K8S_POD_READY"),
                result(clickHouse, "CLICKHOUSE_LOGIN"),
                result(clickHouse, "CLICKHOUSE_REPLICA_STATUS"),
                result(kubernetes, "KEEPER_UNITSET_READY"),
                prometheus);
    }

    private List<HealthCheckResult> checkKubernetes(HealthCheckRequest request) {
        List<ClusterResource> resources = resourceRepository.findByClusterId(request.clusterId());
        List<KubernetesResourceRef> refs = resources.stream().map(this::toResourceRef).toList();
        KubernetesClusterRef clusterRef = new KubernetesClusterRef(request.clusterId(), request.clusterName(), request.namespace());

        KubernetesReadinessSnapshot readiness = null;
        boolean readinessFailed = false;
        try {
            readiness = kubernetesAdapter.readReadiness(List.of(clusterRef), Map.of(request.clusterId(), refs))
                    .get(request.clusterId());
        } catch (RuntimeException exception) {
            readinessFailed = true;
        }

        KubernetesClusterResourcesSnapshot resourcesSnapshot = KubernetesClusterResourcesSnapshot.empty();
        boolean resourcesFailed = false;
        try {
            resourcesSnapshot = kubernetesAdapter.readResources(clusterRef, refs);
        } catch (RuntimeException exception) {
            resourcesFailed = true;
        }

        return List.of(
                unitSetReadyItem(request, readiness, readinessFailed),
                podReadyItem(resourcesSnapshot, resourcesFailed),
                keeperReadyItem(request, readiness, readinessFailed));
    }

    private HealthCheckResult unitSetReadyItem(
            HealthCheckRequest request,
            KubernetesReadinessSnapshot readiness,
            boolean failed) {
        ObjectNode evidence = JSON.objectNode()
                .put("expectedClickHouseUnits", request.expectedClickHouseReplicas());
        if (readiness != null && readiness.clickHouseReady() != null) {
            evidence.put("readyClickHouseUnits", readiness.clickHouseReady());
        } else {
            evidence.putNull("readyClickHouseUnits");
        }
        if (failed || readiness == null || !readiness.statusReadable() || readiness.clickHouseReady() == null) {
            return result(
                    "K8S_UNITSET_READY",
                    HealthCheckStatus.FAIL,
                    HealthCheckSource.COLLECTION_FAILED,
                    "K8S_STATUS_UNREADABLE",
                    evidence);
        }
        boolean ready = Objects.equals(readiness.clickHouseReady(), request.expectedClickHouseReplicas());
        return result(
                "K8S_UNITSET_READY",
                ready ? HealthCheckStatus.PASS : HealthCheckStatus.FAIL,
                HealthCheckSource.KUBERNETES,
                ready ? null : "EXPECTED_REPLICAS_NOT_READY",
                evidence);
    }

    private HealthCheckResult podReadyItem(
            KubernetesClusterResourcesSnapshot snapshot,
            boolean failed) {
        if (failed) {
            return result(
                    "K8S_POD_READY",
                    HealthCheckStatus.FAIL,
                    HealthCheckSource.COLLECTION_FAILED,
                    "K8S_READ_FAILED",
                    JSON.objectNode().put("readyClickHousePods", 0).put("notReadyClickHousePods", 0));
        }
        List<KubernetesPodSnapshot> pods = snapshot.pods().stream()
                .filter(pod -> "CLICKHOUSE".equals(pod.component()))
                .toList();
        if (pods.isEmpty()) {
            return result(
                    "K8S_POD_READY",
                    HealthCheckStatus.WARN,
                    HealthCheckSource.NO_DATA,
                    "POD_LIST_EMPTY",
                    JSON.objectNode().put("readyClickHousePods", 0).put("notReadyClickHousePods", 0));
        }
        long ready = pods.stream().filter(KubernetesPodSnapshot::ready).count();
        long notReady = pods.size() - ready;
        ObjectNode evidence = JSON.objectNode()
                .put("readyClickHousePods", ready)
                .put("notReadyClickHousePods", notReady);
        return result(
                "K8S_POD_READY",
                notReady == 0 ? HealthCheckStatus.PASS : HealthCheckStatus.FAIL,
                HealthCheckSource.KUBERNETES,
                notReady == 0 ? null : "POD_NOT_READY",
                evidence);
    }

    private HealthCheckResult keeperReadyItem(
            HealthCheckRequest request,
            KubernetesReadinessSnapshot readiness,
            boolean failed) {
        ObjectNode evidence = JSON.objectNode()
                .put("expectedKeeperUnits", request.keeperReplicas());
        if (readiness != null && readiness.keeperReady() != null) {
            evidence.put("readyKeeperUnits", readiness.keeperReady());
        } else {
            evidence.putNull("readyKeeperUnits");
        }
        if (request.keeperReplicas() != 3) {
            return result(
                    "KEEPER_UNITSET_READY",
                    HealthCheckStatus.FAIL,
                    HealthCheckSource.KUBERNETES,
                    "KEEPER_EXPECTED_REPLICA_INVALID",
                    evidence);
        }
        if (failed || readiness == null || !readiness.statusReadable() || readiness.keeperReady() == null) {
            return result(
                    "KEEPER_UNITSET_READY",
                    HealthCheckStatus.FAIL,
                    HealthCheckSource.COLLECTION_FAILED,
                    "K8S_STATUS_UNREADABLE",
                    evidence);
        }
        boolean ready = Objects.equals(readiness.keeperReady(), request.keeperReplicas());
        return result(
                "KEEPER_UNITSET_READY",
                ready ? HealthCheckStatus.PASS : HealthCheckStatus.FAIL,
                HealthCheckSource.KUBERNETES,
                ready ? null : "EXPECTED_REPLICAS_NOT_READY",
                evidence);
    }

    private List<HealthCheckResult> checkClickHouse(HealthCheckRequest request) {
        Optional<Credential> credential = credentialRepository.findByClusterId(request.clusterId());
        if (credential.isEmpty() || credential.orElseThrow().status() == CredentialStatus.OUT_OF_SYNC) {
            return clickHouseUnavailable(HealthCheckStatus.FAIL, "CREDENTIAL_UNAVAILABLE");
        }
        Credential actual = credential.orElseThrow();
        if (actual.status() == CredentialStatus.RESETTING) {
            return clickHouseUnavailable(HealthCheckStatus.WARN, "CREDENTIAL_RESET_IN_PROGRESS");
        }

        Optional<KubernetesSecretValue> secretValue;
        try {
            secretValue = kubernetesAdapter.readSecretValue(new KubernetesSecretReadRequest(
                    actual.secretNamespace(),
                    actual.secretName(),
                    actual.secretKey(),
                    request.clusterId()));
        } catch (RuntimeException exception) {
            return clickHouseUnavailable(HealthCheckStatus.FAIL, "CREDENTIAL_SECRET_READ_FAILED");
        }
        if (secretValue.isEmpty()) {
            return clickHouseUnavailable(HealthCheckStatus.FAIL, "CREDENTIAL_SECRET_NOT_FOUND");
        }
        String runtimeCredential = secretValue.orElseThrow().value();
        boolean loginSucceeded = loginAllReplicas(request, actual.username(), runtimeCredential);
        HealthCheckResult login = result(
                "CLICKHOUSE_LOGIN",
                loginSucceeded ? HealthCheckStatus.PASS : HealthCheckStatus.FAIL,
                loginSucceeded ? HealthCheckSource.CLICKHOUSE_SQL : HealthCheckSource.COLLECTION_FAILED,
                loginSucceeded ? null : "CLICKHOUSE_LOGIN_FAILED",
                JSON.objectNode()
                        .put("replicasChecked", request.expectedClickHouseReplicas())
                        .put("replicasSucceeded", loginSucceeded ? request.expectedClickHouseReplicas() : 0));
        HealthCheckResult replicaStatus = loginSucceeded
                ? replicaStatusItem(request, actual.username(), runtimeCredential)
                : replicaStatusUnavailable("CLICKHOUSE_LOGIN_UNAVAILABLE");
        return List.of(login, replicaStatus);
    }

    private List<HealthCheckResult> clickHouseUnavailable(
            HealthCheckStatus loginStatus,
            String reasonCode) {
        return List.of(
                result(
                        "CLICKHOUSE_LOGIN",
                        loginStatus,
                        HealthCheckSource.COLLECTION_FAILED,
                        reasonCode,
                        JSON.objectNode().put("replicasChecked", 0).put("replicasSucceeded", 0)),
                replicaStatusUnavailable("CLICKHOUSE_LOGIN_UNAVAILABLE"));
    }

    private HealthCheckResult replicaStatusUnavailable(String reasonCode) {
        return result(
                "CLICKHOUSE_REPLICA_STATUS",
                HealthCheckStatus.WARN,
                HealthCheckSource.COLLECTION_FAILED,
                reasonCode,
                JSON.objectNode().put("replicasChecked", 0).put("unhealthyReplicas", 0));
    }

    private boolean loginAllReplicas(HealthCheckRequest request, String username, String credential) {
        for (int replica = 0; replica < request.expectedClickHouseReplicas(); replica++) {
            try {
                sqlExecutor.query(connectionTarget(request, replica, username, credential), LOGIN_QUERY);
            } catch (RuntimeException exception) {
                return false;
            }
        }
        return true;
    }

    private HealthCheckResult replicaStatusItem(HealthCheckRequest request, String username, String credential) {
        long unhealthy = 0;
        try {
            for (int replica = 0; replica < request.expectedClickHouseReplicas(); replica++) {
                List<ClickHouseRow> rows = sqlExecutor.query(
                        connectionTarget(request, replica, username, credential),
                        REPLICA_STATUS_QUERY);
                unhealthy += unhealthyCount(rows);
            }
        } catch (RuntimeException exception) {
            return result(
                    "CLICKHOUSE_REPLICA_STATUS",
                    HealthCheckStatus.WARN,
                    HealthCheckSource.COLLECTION_FAILED,
                    "CLICKHOUSE_REPLICA_QUERY_FAILED",
                    JSON.objectNode().put("replicasChecked", request.expectedClickHouseReplicas()));
        }
        return result(
                "CLICKHOUSE_REPLICA_STATUS",
                unhealthy == 0 ? HealthCheckStatus.PASS : HealthCheckStatus.FAIL,
                HealthCheckSource.CLICKHOUSE_SYSTEM_TABLE,
                unhealthy == 0 ? null : "CLICKHOUSE_REPLICA_UNHEALTHY",
                JSON.objectNode()
                        .put("replicasChecked", request.expectedClickHouseReplicas())
                        .put("unhealthyReplicas", unhealthy));
    }

    private long unhealthyCount(List<ClickHouseRow> rows) {
        if (rows.isEmpty()) {
            return 0;
        }
        Object value = rows.getFirst().values().get("unhealthy");
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && text.matches("\\d+")) {
            return Long.parseLong(text);
        }
        return 0;
    }

    private HealthCheckResult checkPrometheus() {
        try {
            PrometheusQueryResponse response = prometheusAdapter.instantQuery("up");
            JsonNode body = response == null ? null : response.body();
            JsonNode prometheusResult = body == null ? null : body.path("data").path("result");
            if (body == null || prometheusResult == null || !prometheusResult.isArray() || !"success".equals(body.path("status").asText())) {
                return prometheusWarn(HealthCheckSource.COLLECTION_FAILED, "PROMETHEUS_RESPONSE_UNREADABLE", 0);
            }
            if (prometheusResult.isEmpty()) {
                return prometheusWarn(HealthCheckSource.NO_DATA, "PROMETHEUS_NO_DATA", 0);
            }
            return result(
                    "PROMETHEUS_AVAILABLE",
                    HealthCheckStatus.PASS,
                    HealthCheckSource.PROMETHEUS,
                    null,
                    JSON.objectNode().put("resultCount", prometheusResult.size()));
        } catch (RuntimeException exception) {
            return prometheusWarn(HealthCheckSource.COLLECTION_FAILED, "PROMETHEUS_COLLECTION_FAILED", 0);
        }
    }

    private HealthCheckResult prometheusWarn(HealthCheckSource source, String reasonCode, int resultCount) {
        return result(
                "PROMETHEUS_AVAILABLE",
                HealthCheckStatus.WARN,
                source,
                reasonCode,
                JSON.objectNode().put("resultCount", resultCount));
    }

    private ClickHouseConnectionTarget connectionTarget(
            HealthCheckRequest request,
            int replicaIndex,
            String username,
            String credential) {
        String unitSetName = request.clusterName() + "-clickhouse";
        String unitName = unitSetName + "-" + replicaIndex;
        String headlessService = unitSetName + "-headless-svc";
        String jdbcUrl = clusterCreateProperties.getJdbcUrlTemplate()
                .replace("{unitName}", unitName)
                .replace("{headlessService}", headlessService)
                .replace("{namespace}", request.namespace());
        return new ClickHouseConnectionTarget(jdbcUrl, username, credential);
    }

    private KubernetesResourceRef toResourceRef(ClusterResource resource) {
        return new KubernetesResourceRef(
                resource.clusterId(),
                resource.kind(),
                resource.apiVersion(),
                resource.name(),
                resource.namespace(),
                resource.component() == null ? null : resource.component().databaseValue());
    }

    private HealthCheckResult result(List<HealthCheckResult> results, String checkKey) {
        return results.stream()
                .filter(result -> checkKey.equals(result.checkKey()))
                .findFirst()
                .orElseThrow();
    }

    private HealthCheckResult result(
            String checkKey,
            HealthCheckStatus status,
            HealthCheckSource source,
            String reasonCode,
            JsonNode evidence) {
        return new HealthCheckResult(checkKey, status, source, reasonCode, evidence);
    }
}
