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
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemLayer;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemSource;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisItemRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.task.TaskDeadlineExceededException;
import com.bsgai.clickhouseops.task.TaskExecutionContext;
import com.bsgai.clickhouseops.task.TaskHandler;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class DiagnosisTaskHandler implements TaskHandler {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String DIAGNOSIS_STEP_FAILED = "DIAGNOSIS_STEP_FAILED";
    private static final String LOGIN_QUERY = "SELECT 1";
    private static final String REPLICA_STATUS_QUERY = """
            SELECT count() AS unhealthy
            FROM system.replicas
            WHERE is_readonly = 1 OR is_session_expired = 1
            """;

    private final DiagnosisRunRepository runRepository;
    private final DiagnosisItemRepository itemRepository;
    private final ClusterResourceRepository resourceRepository;
    private final CredentialRepository credentialRepository;
    private final KubernetesAdapter kubernetesAdapter;
    private final ClickHouseSqlExecutor sqlExecutor;
    private final PrometheusAdapter prometheusAdapter;
    private final DiagnosisVerdictAggregator verdictAggregator;
    private final ClusterCreateProperties clusterCreateProperties;
    private final Clock clock;

    public DiagnosisTaskHandler(
            DiagnosisRunRepository runRepository,
            DiagnosisItemRepository itemRepository,
            ClusterResourceRepository resourceRepository,
            CredentialRepository credentialRepository,
            KubernetesAdapter kubernetesAdapter,
            ClickHouseSqlExecutor sqlExecutor,
            PrometheusAdapter prometheusAdapter,
            DiagnosisVerdictAggregator verdictAggregator,
            ClusterCreateProperties clusterCreateProperties,
            Clock clock) {
        this.runRepository = runRepository;
        this.itemRepository = itemRepository;
        this.resourceRepository = resourceRepository;
        this.credentialRepository = credentialRepository;
        this.kubernetesAdapter = kubernetesAdapter;
        this.sqlExecutor = sqlExecutor;
        this.prometheusAdapter = prometheusAdapter;
        this.verdictAggregator = verdictAggregator;
        this.clusterCreateProperties = clusterCreateProperties;
        this.clock = clock;
    }

    @Override
    public OperationTaskType taskType() {
        return OperationTaskType.HEALTH_DIAGNOSIS;
    }

    @Override
    public void execute(TaskExecutionContext context) {
        Params params = params(context.task().params());
        try {
            runStep(context, "MARK_DIAGNOSIS_RUNNING", () -> {
                runRepository.markRunning(params.diagnosisId(), now());
                return JSON.objectNode().put("status", DiagnosisRunStatus.RUNNING.name());
            });
            runStep(context, "CHECK_KUBERNETES", () -> persistItems(checkKubernetes(params)));
            runStep(context, "CHECK_CLICKHOUSE", () -> persistItems(checkClickHouse(params)));
            runStep(context, "CHECK_PROMETHEUS", () -> persistItems(List.of(checkPrometheus(params.diagnosisId()))));
            runStep(context, "FINALIZE_DIAGNOSIS", () -> finalizeDiagnosis(params.diagnosisId()));
        } catch (TaskDeadlineExceededException exception) {
            markTerminalFromActive(params.diagnosisId(), DiagnosisRunStatus.TIMEOUT, null, timeoutSummary());
            throw exception;
        } catch (RuntimeException exception) {
            markTerminalFromActive(params.diagnosisId(), DiagnosisRunStatus.FAILED, null, failureSummary());
            throw exception;
        }
    }

    private JsonNode persistItems(List<DiagnosisItem> items) {
        itemRepository.insertAll(items);
        return stepResult(items);
    }

    private JsonNode finalizeDiagnosis(String diagnosisId) {
        List<DiagnosisItem> items = itemRepository.findByDiagnosisId(diagnosisId);
        DiagnosisRunConclusion conclusion = verdictAggregator.fromTaskTerminal(OperationTaskStatus.SUCCEEDED, items);
        markTerminalFromActive(diagnosisId, conclusion.status(), conclusion.verdict(), conclusion.summaryJson());
        return conclusion.summaryJson();
    }

    private List<DiagnosisItem> checkKubernetes(Params params) {
        List<ClusterResource> resources = resourceRepository.findByClusterId(params.clusterId());
        List<KubernetesResourceRef> refs = resources.stream().map(this::toResourceRef).toList();
        KubernetesClusterRef clusterRef = new KubernetesClusterRef(params.clusterId(), params.clusterName(), params.namespace());

        KubernetesReadinessSnapshot readiness = null;
        boolean readinessFailed = false;
        try {
            readiness = kubernetesAdapter.readReadiness(List.of(clusterRef), Map.of(params.clusterId(), refs))
                    .get(params.clusterId());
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
                unitSetReadyItem(params, readiness, readinessFailed),
                podReadyItem(params, resourcesSnapshot, resourcesFailed),
                keeperReadyItem(params, readiness, readinessFailed));
    }

    private DiagnosisItem unitSetReadyItem(
            Params params,
            KubernetesReadinessSnapshot readiness,
            boolean failed) {
        ObjectNode evidence = JSON.objectNode()
                .put("expectedClickHouseUnits", params.clickHouseReplicas());
        if (readiness != null && readiness.clickHouseReady() != null) {
            evidence.put("readyClickHouseUnits", readiness.clickHouseReady());
        } else {
            evidence.putNull("readyClickHouseUnits");
        }
        if (failed || readiness == null || !readiness.statusReadable() || readiness.clickHouseReady() == null) {
            return item(
                    params.diagnosisId(),
                    1,
                    DiagnosisItemLayer.KUBERNETES,
                    "K8S_UNITSET_READY",
                    DiagnosisItemStatus.FAIL,
                    DiagnosisItemSource.COLLECTION_FAILED,
                    "K8S_STATUS_UNREADABLE",
                    evidence);
        }
        boolean ready = Objects.equals(readiness.clickHouseReady(), params.clickHouseReplicas());
        return item(
                params.diagnosisId(),
                1,
                DiagnosisItemLayer.KUBERNETES,
                "K8S_UNITSET_READY",
                ready ? DiagnosisItemStatus.PASS : DiagnosisItemStatus.FAIL,
                DiagnosisItemSource.KUBERNETES,
                ready ? null : "EXPECTED_REPLICAS_NOT_READY",
                evidence);
    }

    private DiagnosisItem podReadyItem(
            Params params,
            KubernetesClusterResourcesSnapshot snapshot,
            boolean failed) {
        if (failed) {
            return item(
                    params.diagnosisId(),
                    2,
                    DiagnosisItemLayer.KUBERNETES,
                    "K8S_POD_READY",
                    DiagnosisItemStatus.FAIL,
                    DiagnosisItemSource.COLLECTION_FAILED,
                    "K8S_READ_FAILED",
                    JSON.objectNode().put("readyClickHousePods", 0).put("notReadyClickHousePods", 0));
        }
        List<KubernetesPodSnapshot> pods = snapshot.pods().stream()
                .filter(pod -> "CLICKHOUSE".equals(pod.component()))
                .toList();
        if (pods.isEmpty()) {
            return item(
                    params.diagnosisId(),
                    2,
                    DiagnosisItemLayer.KUBERNETES,
                    "K8S_POD_READY",
                    DiagnosisItemStatus.WARN,
                    DiagnosisItemSource.NO_DATA,
                    "POD_LIST_EMPTY",
                    JSON.objectNode().put("readyClickHousePods", 0).put("notReadyClickHousePods", 0));
        }
        long ready = pods.stream().filter(KubernetesPodSnapshot::ready).count();
        long notReady = pods.size() - ready;
        ObjectNode evidence = JSON.objectNode()
                .put("readyClickHousePods", ready)
                .put("notReadyClickHousePods", notReady);
        return item(
                params.diagnosisId(),
                2,
                DiagnosisItemLayer.KUBERNETES,
                "K8S_POD_READY",
                notReady == 0 ? DiagnosisItemStatus.PASS : DiagnosisItemStatus.FAIL,
                DiagnosisItemSource.KUBERNETES,
                notReady == 0 ? null : "POD_NOT_READY",
                evidence);
    }

    private DiagnosisItem keeperReadyItem(
            Params params,
            KubernetesReadinessSnapshot readiness,
            boolean failed) {
        ObjectNode evidence = JSON.objectNode()
                .put("expectedKeeperUnits", params.keeperReplicas());
        if (readiness != null && readiness.keeperReady() != null) {
            evidence.put("readyKeeperUnits", readiness.keeperReady());
        } else {
            evidence.putNull("readyKeeperUnits");
        }
        if (params.keeperReplicas() != 3) {
            return item(
                    params.diagnosisId(),
                    5,
                    DiagnosisItemLayer.KEEPER,
                    "KEEPER_UNITSET_READY",
                    DiagnosisItemStatus.FAIL,
                    DiagnosisItemSource.KUBERNETES,
                    "KEEPER_EXPECTED_REPLICA_INVALID",
                    evidence);
        }
        if (failed || readiness == null || !readiness.statusReadable() || readiness.keeperReady() == null) {
            return item(
                    params.diagnosisId(),
                    5,
                    DiagnosisItemLayer.KEEPER,
                    "KEEPER_UNITSET_READY",
                    DiagnosisItemStatus.FAIL,
                    DiagnosisItemSource.COLLECTION_FAILED,
                    "K8S_STATUS_UNREADABLE",
                    evidence);
        }
        boolean ready = Objects.equals(readiness.keeperReady(), params.keeperReplicas());
        return item(
                params.diagnosisId(),
                5,
                DiagnosisItemLayer.KEEPER,
                "KEEPER_UNITSET_READY",
                ready ? DiagnosisItemStatus.PASS : DiagnosisItemStatus.FAIL,
                DiagnosisItemSource.KUBERNETES,
                ready ? null : "EXPECTED_REPLICAS_NOT_READY",
                evidence);
    }

    private List<DiagnosisItem> checkClickHouse(Params params) {
        Optional<Credential> credential = credentialRepository.findByClusterId(params.clusterId());
        if (credential.isEmpty() || credential.orElseThrow().status() == CredentialStatus.OUT_OF_SYNC) {
            return clickHouseUnavailable(params, DiagnosisItemStatus.FAIL, "CREDENTIAL_UNAVAILABLE");
        }
        Credential actual = credential.orElseThrow();
        if (actual.status() == CredentialStatus.RESETTING) {
            return clickHouseUnavailable(params, DiagnosisItemStatus.WARN, "CREDENTIAL_RESET_IN_PROGRESS");
        }

        Optional<KubernetesSecretValue> secretValue;
        try {
            secretValue = kubernetesAdapter.readSecretValue(new KubernetesSecretReadRequest(
                    actual.secretNamespace(),
                    actual.secretName(),
                    actual.secretKey(),
                    params.clusterId()));
        } catch (RuntimeException exception) {
            return clickHouseUnavailable(params, DiagnosisItemStatus.FAIL, "CREDENTIAL_SECRET_READ_FAILED");
        }
        if (secretValue.isEmpty()) {
            return clickHouseUnavailable(params, DiagnosisItemStatus.FAIL, "CREDENTIAL_SECRET_NOT_FOUND");
        }
        String runtimeCredential = secretValue.orElseThrow().value();
        boolean loginSucceeded = loginAllReplicas(params, actual.username(), runtimeCredential);
        DiagnosisItem login = item(
                params.diagnosisId(),
                3,
                DiagnosisItemLayer.CLICKHOUSE,
                "CLICKHOUSE_LOGIN",
                loginSucceeded ? DiagnosisItemStatus.PASS : DiagnosisItemStatus.FAIL,
                loginSucceeded ? DiagnosisItemSource.CLICKHOUSE_SQL : DiagnosisItemSource.COLLECTION_FAILED,
                loginSucceeded ? null : "CLICKHOUSE_LOGIN_FAILED",
                JSON.objectNode()
                        .put("replicasChecked", params.clickHouseReplicas())
                        .put("replicasSucceeded", loginSucceeded ? params.clickHouseReplicas() : 0));
        DiagnosisItem replicaStatus = loginSucceeded
                ? replicaStatusItem(params, actual.username(), runtimeCredential)
                : replicaStatusUnavailable(params, "CLICKHOUSE_LOGIN_UNAVAILABLE");
        return List.of(login, replicaStatus);
    }

    private List<DiagnosisItem> clickHouseUnavailable(
            Params params,
            DiagnosisItemStatus loginStatus,
            String reasonCode) {
        return List.of(
                item(
                        params.diagnosisId(),
                        3,
                        DiagnosisItemLayer.CLICKHOUSE,
                        "CLICKHOUSE_LOGIN",
                        loginStatus,
                        DiagnosisItemSource.COLLECTION_FAILED,
                        reasonCode,
                        JSON.objectNode().put("replicasChecked", 0).put("replicasSucceeded", 0)),
                replicaStatusUnavailable(params, "CLICKHOUSE_LOGIN_UNAVAILABLE"));
    }

    private DiagnosisItem replicaStatusUnavailable(Params params, String reasonCode) {
        return item(
                params.diagnosisId(),
                4,
                DiagnosisItemLayer.CLICKHOUSE,
                "CLICKHOUSE_REPLICA_STATUS",
                DiagnosisItemStatus.WARN,
                DiagnosisItemSource.COLLECTION_FAILED,
                reasonCode,
                JSON.objectNode().put("replicasChecked", 0).put("unhealthyReplicas", 0));
    }

    private boolean loginAllReplicas(Params params, String username, String credential) {
        for (int replica = 0; replica < params.clickHouseReplicas(); replica++) {
            try {
                sqlExecutor.query(connectionTarget(params, replica, username, credential), LOGIN_QUERY);
            } catch (RuntimeException exception) {
                return false;
            }
        }
        return true;
    }

    private DiagnosisItem replicaStatusItem(Params params, String username, String credential) {
        long unhealthy = 0;
        try {
            for (int replica = 0; replica < params.clickHouseReplicas(); replica++) {
                List<ClickHouseRow> rows = sqlExecutor.query(
                        connectionTarget(params, replica, username, credential),
                        REPLICA_STATUS_QUERY);
                unhealthy += unhealthyCount(rows);
            }
        } catch (RuntimeException exception) {
            return item(
                    params.diagnosisId(),
                    4,
                    DiagnosisItemLayer.CLICKHOUSE,
                    "CLICKHOUSE_REPLICA_STATUS",
                    DiagnosisItemStatus.WARN,
                    DiagnosisItemSource.COLLECTION_FAILED,
                    "CLICKHOUSE_REPLICA_QUERY_FAILED",
                    JSON.objectNode().put("replicasChecked", params.clickHouseReplicas()));
        }
        return item(
                params.diagnosisId(),
                4,
                DiagnosisItemLayer.CLICKHOUSE,
                "CLICKHOUSE_REPLICA_STATUS",
                unhealthy == 0 ? DiagnosisItemStatus.PASS : DiagnosisItemStatus.FAIL,
                DiagnosisItemSource.CLICKHOUSE_SYSTEM_TABLE,
                unhealthy == 0 ? null : "CLICKHOUSE_REPLICA_UNHEALTHY",
                JSON.objectNode()
                        .put("replicasChecked", params.clickHouseReplicas())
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

    private DiagnosisItem checkPrometheus(String diagnosisId) {
        try {
            PrometheusQueryResponse response = prometheusAdapter.instantQuery("up");
            JsonNode body = response == null ? null : response.body();
            JsonNode result = body == null ? null : body.path("data").path("result");
            if (body == null || result == null || !result.isArray() || !"success".equals(body.path("status").asText())) {
                return prometheusWarn(
                        diagnosisId,
                        DiagnosisItemSource.COLLECTION_FAILED,
                        "PROMETHEUS_RESPONSE_UNREADABLE",
                        0);
            }
            if (result.isEmpty()) {
                return prometheusWarn(diagnosisId, DiagnosisItemSource.NO_DATA, "PROMETHEUS_NO_DATA", 0);
            }
            return item(
                    diagnosisId,
                    6,
                    DiagnosisItemLayer.PROMETHEUS,
                    "PROMETHEUS_AVAILABLE",
                    DiagnosisItemStatus.PASS,
                    DiagnosisItemSource.PROMETHEUS,
                    null,
                    JSON.objectNode().put("resultCount", result.size()));
        } catch (RuntimeException exception) {
            return prometheusWarn(diagnosisId, DiagnosisItemSource.COLLECTION_FAILED, "PROMETHEUS_COLLECTION_FAILED", 0);
        }
    }

    private DiagnosisItem prometheusWarn(
            String diagnosisId,
            DiagnosisItemSource source,
            String reasonCode,
            int resultCount) {
        return item(
                diagnosisId,
                6,
                DiagnosisItemLayer.PROMETHEUS,
                "PROMETHEUS_AVAILABLE",
                DiagnosisItemStatus.WARN,
                source,
                reasonCode,
                JSON.objectNode().put("resultCount", resultCount));
    }

    private ClickHouseConnectionTarget connectionTarget(
            Params params,
            int replicaIndex,
            String username,
            String credential) {
        String unitSetName = params.clusterName() + "-clickhouse";
        String unitName = unitSetName + "-" + replicaIndex;
        String headlessService = unitSetName + "-headless-svc";
        String jdbcUrl = clusterCreateProperties.getJdbcUrlTemplate()
                .replace("{unitName}", unitName)
                .replace("{headlessService}", headlessService)
                .replace("{namespace}", params.namespace());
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

    private DiagnosisItem item(
            String diagnosisId,
            int seq,
            DiagnosisItemLayer layer,
            String checkKey,
            DiagnosisItemStatus status,
            DiagnosisItemSource source,
            String reasonCode,
            JsonNode evidence) {
        return new DiagnosisItem(
                newId(),
                diagnosisId,
                seq,
                layer,
                checkKey,
                status,
                source,
                reasonCode,
                evidence,
                now());
    }

    private JsonNode stepResult(List<DiagnosisItem> items) {
        ObjectNode result = JSON.objectNode();
        result.put("pass", count(items, DiagnosisItemStatus.PASS));
        result.put("warn", count(items, DiagnosisItemStatus.WARN));
        result.put("fail", count(items, DiagnosisItemStatus.FAIL));
        var checks = result.putArray("checkKeys");
        items.stream().map(DiagnosisItem::checkKey).forEach(checks::add);
        return result;
    }

    private long count(List<DiagnosisItem> items, DiagnosisItemStatus status) {
        return items.stream().filter(item -> item.status() == status).count();
    }

    private void markTerminalFromActive(
            String diagnosisId,
            DiagnosisRunStatus targetStatus,
            com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict verdict,
            JsonNode summaryJson) {
        if (runRepository.markTerminal(diagnosisId, DiagnosisRunStatus.RUNNING, targetStatus, verdict, summaryJson, now())) {
            return;
        }
        runRepository.markTerminal(diagnosisId, DiagnosisRunStatus.PENDING, targetStatus, verdict, summaryJson, now());
    }

    private ObjectNode failureSummary() {
        return JSON.objectNode().put("reason", "DIAGNOSIS_HANDLER_FAILED");
    }

    private ObjectNode timeoutSummary() {
        return JSON.objectNode().put("reason", "DIAGNOSIS_TASK_TIMEOUT");
    }

    private JsonNode runStep(TaskExecutionContext context, String stepCode, StepAction action) {
        context.startStep(stepCode);
        try {
            JsonNode result = action.run();
            context.succeedStep(stepCode, result);
            return result;
        } catch (RuntimeException exception) {
            try {
                context.failStepAfterDeadline(stepCode, DIAGNOSIS_STEP_FAILED);
            } catch (RuntimeException ignored) {
                // Runtime finalization owns the task if state or deadline raced this failure update.
            }
            throw exception;
        }
    }

    private Params params(JsonNode params) {
        return new Params(
                text(params, "diagnosisId"),
                text(params, "clusterId"),
                text(params, "clusterName"),
                text(params, "namespace"),
                integer(params, "clickHouseReplicas"),
                integer(params, "keeperReplicas"));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asText();
    }

    private int integer(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asInt();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private String newId() {
        return UUID.randomUUID().toString();
    }

    private record Params(
            String diagnosisId,
            String clusterId,
            String clusterName,
            String namespace,
            int clickHouseReplicas,
            int keeperReplicas) {
    }

    @FunctionalInterface
    private interface StepAction {
        JsonNode run();
    }
}
