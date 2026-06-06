package com.bsgai.clickhouseops.service.cluster.scale;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseRow;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceComponent;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateCommand;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateNamePlan;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateNamePlanner;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.service.cluster.create.UnitSetManifestBuilder;
import com.bsgai.clickhouseops.service.diagnosis.ClusterHealthChecker;
import com.bsgai.clickhouseops.service.diagnosis.HealthCheckRequest;
import com.bsgai.clickhouseops.service.diagnosis.HealthCheckResult;
import com.bsgai.clickhouseops.service.diagnosis.HealthCheckStatus;
import com.bsgai.clickhouseops.task.TaskDeadlineExceededException;
import com.bsgai.clickhouseops.task.TaskExecutionContext;
import com.bsgai.clickhouseops.task.TaskHandler;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class ScaleUpTaskHandler implements TaskHandler {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final int FROM_REPLICAS = 2;
    private static final int TARGET_REPLICAS = 3;
    private static final int KEEPER_REPLICAS = 3;
    private static final int NEW_REPLICA_INDEX = 2;
    private static final String CLICKHOUSE_COMPONENT = "CLICKHOUSE";
    private static final String SENTINEL_DATABASE = "clickhouse_ops_internal";
    private static final String SENTINEL_TABLE = "scale_sentinel";
    private static final String SELECT_ONE_QUERY = "SELECT 1";
    private static final String TOPOLOGY_QUERY = """
            SELECT count() AS replica_count
            FROM system.clusters
            WHERE cluster = 'upm_cluster'
            """;
    private static final String REPLICA_STATUS_QUERY = """
            SELECT count() AS unhealthy
            FROM system.replicas
            WHERE is_readonly = 1 OR is_session_expired = 1
            """;
    private static final String CREATE_DATABASE_QUERY = "CREATE DATABASE IF NOT EXISTS " + SENTINEL_DATABASE;
    private static final String CREATE_SENTINEL_TABLE_QUERY = """
            CREATE TABLE IF NOT EXISTS clickhouse_ops_internal.scale_sentinel
            (
                cluster_id String,
                sentinel_id String,
                marker String,
                created_at DateTime64(3)
            )
            ENGINE = ReplicatedMergeTree('/clickhouse/tables/{shard}/clickhouse_ops_internal/scale_sentinel', '{replica}')
            ORDER BY (cluster_id, sentinel_id)
            """;

    private static final String CLUSTER_UNAVAILABLE = "SCALE_UP_CLUSTER_UNAVAILABLE";
    private static final String CREDENTIAL_UNAVAILABLE = "SCALE_UP_CREDENTIAL_UNAVAILABLE";
    private static final String PRECHECK_FAILED = "SCALE_UP_PRECHECK_FAILED";
    private static final String POSTCHECK_FAILED = "SCALE_UP_POSTCHECK_FAILED";
    private static final String APPLY_FAILED = "SCALE_UP_APPLY_FAILED";
    private static final String EXPECTED_REPLICA_UPDATE_FAILED = "SCALE_UP_EXPECTED_REPLICA_UPDATE_FAILED";
    private static final String READY_TIMEOUT = "SCALE_UP_READY_TIMEOUT";
    private static final String TOPOLOGY_UNREADY = "SCALE_UP_TOPOLOGY_UNREADY";
    private static final String SENTINEL_NOT_REPLICATED = "SCALE_UP_SENTINEL_NOT_REPLICATED";
    private static final String STEP_TIMEOUT = "SCALE_UP_STEP_TIMEOUT";
    private static final String STEP_FAILED = "SCALE_UP_STEP_FAILED";
    private static final String INTERRUPTED = "SCALE_UP_INTERRUPTED";

    private final ClusterRepository clusterRepository;
    private final ClusterResourceRepository resourceRepository;
    private final CredentialRepository credentialRepository;
    private final KubernetesAdapter kubernetesAdapter;
    private final ClickHouseSqlExecutor sqlExecutor;
    private final ClusterHealthChecker healthChecker;
    private final ScaleUpProperties properties;
    private final ClusterCreateProperties clusterCreateProperties;
    private final Clock clock;
    private final ClusterCreateNamePlanner namePlanner = new ClusterCreateNamePlanner();
    private final UnitSetManifestBuilder unitSetManifestBuilder = new UnitSetManifestBuilder();

    public ScaleUpTaskHandler(
            ClusterRepository clusterRepository,
            ClusterResourceRepository resourceRepository,
            CredentialRepository credentialRepository,
            KubernetesAdapter kubernetesAdapter,
            ClickHouseSqlExecutor sqlExecutor,
            ClusterHealthChecker healthChecker,
            ScaleUpProperties properties,
            ClusterCreateProperties clusterCreateProperties,
            Clock clock) {
        this.clusterRepository = clusterRepository;
        this.resourceRepository = resourceRepository;
        this.credentialRepository = credentialRepository;
        this.kubernetesAdapter = kubernetesAdapter;
        this.sqlExecutor = sqlExecutor;
        this.healthChecker = healthChecker;
        this.properties = properties;
        this.clusterCreateProperties = clusterCreateProperties;
        this.clock = clock;
    }

    @Override
    public OperationTaskType taskType() {
        return OperationTaskType.SCALE_OUT;
    }

    @Override
    public void execute(TaskExecutionContext context) {
        Params params = params(context.task().params());
        ScalePlan plan = precheck(context, params);
        runChecks(context, "RUN_PRE_SCALE_CHECKS", params, FROM_REPLICAS, PRECHECK_FAILED);
        String sentinelId = writePreScaleSentinel(context, params);
        applyScaleOut(context, params, plan);
        markExpectedReplicas(context, params);
        waitReady(context, params, plan);
        verifyTopology(context, params);
        verifySentinelOnNewReplica(context, params, sentinelId);
        runChecks(context, "RUN_POST_SCALE_CHECKS", params, TARGET_REPLICAS, POSTCHECK_FAILED);
        finalizeScaleUp(context);
    }

    private ScalePlan precheck(TaskExecutionContext context, Params params) {
        return runStep(context, "PRECHECK_SCALE_UP", () -> {
            Cluster cluster = clusterRepository.findActiveById(params.clusterId())
                    .orElseThrow(() -> failure(CLUSTER_UNAVAILABLE));
            if (cluster.lifecyclePhase() != ClusterLifecyclePhase.RUNNING
                    || cluster.chReplicas() != FROM_REPLICAS
                    || cluster.keeperReplicas() != KEEPER_REPLICAS
                    || params.fromReplicas() != FROM_REPLICAS
                    || params.targetReplicas() != TARGET_REPLICAS
                    || params.keeperReplicas() != KEEPER_REPLICAS) {
                throw failure(CLUSTER_UNAVAILABLE);
            }
            Credential credential = activeCredential(params);
            readRuntimeCredential(params, credential);
            List<KubernetesResourceRef> refs = resourceRepository.findByClusterId(params.clusterId()).stream()
                    .map(this::toResourceRef)
                    .toList();
            List<KubernetesUnitSetSnapshot> unitSets = kubernetesAdapter.readUnitSets(refs);
            KubernetesClusterResourcesSnapshot resources = kubernetesAdapter.readResources(
                    new KubernetesClusterRef(params.clusterId(), params.clusterName(), params.namespace()),
                    refs);
            validateUnitSet(unitSets, params.clusterName() + "-clickhouse", CLICKHOUSE_COMPONENT, FROM_REPLICAS);
            validateUnitSet(unitSets, params.clusterName() + "-keeper", "KEEPER", KEEPER_REPLICAS);
            validateResourcesReadable(resources);
            ObjectNode result = JSON.objectNode()
                    .put("operationStatus", "PRECHECKED")
                    .put("fromReplicas", FROM_REPLICAS)
                    .put("targetReplicas", TARGET_REPLICAS)
                    .put("expectedReplicas", FROM_REPLICAS)
                    .put("readyReplicas", FROM_REPLICAS);
            return new StepValue<>(new ScalePlan(refs, namePlanner.plan(params.clusterId(), params.clusterName(), params.namespace())), result);
        });
    }

    private void validateUnitSet(
            List<KubernetesUnitSetSnapshot> unitSets,
            String name,
            String component,
            int expectedReplicas) {
        KubernetesUnitSetSnapshot snapshot = unitSets.stream()
                .filter(unitSet -> name.equals(unitSet.name()))
                .filter(unitSet -> component.equals(unitSet.component()))
                .findFirst()
                .orElseThrow(() -> failure(CLUSTER_UNAVAILABLE));
        if (snapshot.desiredReplicas() == null
                || snapshot.readyReplicas() == null
                || snapshot.desiredReplicas() != expectedReplicas
                || snapshot.readyReplicas() != expectedReplicas) {
            throw failure(CLUSTER_UNAVAILABLE);
        }
    }

    private void validateResourcesReadable(KubernetesClusterResourcesSnapshot resources) {
        if (resources == null) {
            throw failure(CLUSTER_UNAVAILABLE);
        }
        long readyUnits = resources.units().stream()
                .filter(unit -> CLICKHOUSE_COMPONENT.equals(unit.component()))
                .filter(unit -> unit.readinessStatus() == ResourceReadinessStatus.READY)
                .count();
        long readyPods = resources.pods().stream()
                .filter(pod -> CLICKHOUSE_COMPONENT.equals(pod.component()))
                .filter(KubernetesPodSnapshot::ready)
                .filter(pod -> !pod.deleting())
                .filter(KubernetesPodSnapshot::ownedByControlPlane)
                .count();
        if (readyUnits < FROM_REPLICAS || readyPods < FROM_REPLICAS) {
            throw failure(CLUSTER_UNAVAILABLE);
        }
    }

    private void runChecks(
            TaskExecutionContext context,
            String stepCode,
            Params params,
            int expectedReplicas,
            String failureReason) {
        runStep(context, stepCode, () -> {
            List<HealthCheckResult> checks = healthChecker.check(new HealthCheckRequest(
                    params.clusterId(),
                    params.clusterName(),
                    params.namespace(),
                    expectedReplicas,
                    params.keeperReplicas()));
            ObjectNode summary = checkSummary(checks);
            if (checks.stream().anyMatch(check -> check.status() == HealthCheckStatus.FAIL)) {
                throw failure(failureReason);
            }
            return new StepValue<>(null, JSON.objectNode().set("checkSummary", summary));
        });
    }

    private ObjectNode checkSummary(List<HealthCheckResult> checks) {
        ObjectNode result = JSON.objectNode();
        result.put("pass", count(checks, HealthCheckStatus.PASS));
        result.put("warn", count(checks, HealthCheckStatus.WARN));
        result.put("fail", count(checks, HealthCheckStatus.FAIL));
        var checkKeys = result.putArray("checkKeys");
        checks.stream().map(HealthCheckResult::checkKey).forEach(checkKeys::add);
        return result;
    }

    private long count(List<HealthCheckResult> checks, HealthCheckStatus status) {
        return checks.stream().filter(check -> check.status() == status).count();
    }

    private String writePreScaleSentinel(TaskExecutionContext context, Params params) {
        return runStep(context, "WRITE_PRE_SCALE_SENTINEL", () -> {
            String sentinelId = UUID.randomUUID().toString();
            Credential credential = activeCredential(params);
            String runtimeCredential = readRuntimeCredential(params, credential);
            for (int replica = 0; replica < FROM_REPLICAS; replica++) {
                sqlExecutor.update(connectionTarget(params, replica, credential.username(), runtimeCredential), CREATE_DATABASE_QUERY);
                sqlExecutor.update(connectionTarget(params, replica, credential.username(), runtimeCredential), CREATE_SENTINEL_TABLE_QUERY);
            }
            sqlExecutor.update(
                    connectionTarget(params, 0, credential.username(), runtimeCredential),
                    sentinelInsertQuery(params.clusterId(), sentinelId));
            ObjectNode result = JSON.objectNode()
                    .put("sentinelId", sentinelId)
                    .put("operationStatus", "WRITTEN");
            return new StepValue<>(sentinelId, result);
        });
    }

    private void applyScaleOut(TaskExecutionContext context, Params params, ScalePlan plan) {
        runStep(context, "APPLY_CLICKHOUSE_SCALE_OUT", () -> {
            KubernetesUnitSetApplyRequest request = unitSetManifestBuilder.clickHouse(
                    new ClusterCreateCommand(
                            params.clusterName(),
                            params.namespace(),
                            TARGET_REPLICAS,
                            params.clickHouseCpu(),
                            params.clickHouseMemory(),
                            params.clickHouseDiskSize(),
                            params.storageClass(),
                            params.monitoringEnabled()),
                    plan.names());
            KubernetesOperationResult result = kubernetesAdapter.applyUnitSet(request);
            if (result.status() != KubernetesOperationStatus.APPLIED) {
                throw failure(APPLY_FAILED);
            }
            ObjectNode stepResult = JSON.objectNode()
                    .put("operationStatus", result.status().name())
                    .put("targetReplicas", TARGET_REPLICAS);
            return new StepValue<>(null, stepResult);
        });
    }

    private void markExpectedReplicas(TaskExecutionContext context, Params params) {
        runStep(context, "MARK_CLUSTER_EXPECTED_REPLICAS", () -> {
            boolean updated = clusterRepository.markClickHouseReplicas(
                    params.clusterId(),
                    ClusterLifecyclePhase.RUNNING,
                    FROM_REPLICAS,
                    TARGET_REPLICAS,
                    now());
            if (!updated) {
                throw failure(EXPECTED_REPLICA_UPDATE_FAILED);
            }
            ObjectNode result = JSON.objectNode()
                    .put("operationStatus", "MARKED")
                    .put("expectedReplicas", TARGET_REPLICAS);
            return new StepValue<>(null, result);
        });
    }

    private void waitReady(TaskExecutionContext context, Params params, ScalePlan plan) {
        runStep(context, "WAIT_CLICKHOUSE_SCALE_READY", () -> {
            while (true) {
                ensureDeadline(context);
                try {
                    Optional<KubernetesUnitSetSnapshot> snapshot = kubernetesAdapter.readUnitSets(plan.refs()).stream()
                            .filter(unitSet -> plan.names().clickHouseUnitSetName().equals(unitSet.name()))
                            .filter(unitSet -> CLICKHOUSE_COMPONENT.equals(unitSet.component()))
                            .findFirst();
                    if (snapshot.isPresent() && scaleReady(snapshot.orElseThrow())) {
                        ObjectNode result = JSON.objectNode()
                                .put("operationStatus", "READY")
                                .put("expectedReplicas", TARGET_REPLICAS)
                                .put("readyReplicas", TARGET_REPLICAS);
                        return new StepValue<>(null, result);
                    }
                } catch (ExternalSystemException exception) {
                    if (isFatalKubernetesFailure(exception)) {
                        throw failure(READY_TIMEOUT);
                    }
                }
                sleepPollInterval();
            }
        });
    }

    private boolean scaleReady(KubernetesUnitSetSnapshot snapshot) {
        return snapshot.desiredReplicas() != null
                && snapshot.readyReplicas() != null
                && snapshot.desiredReplicas() == TARGET_REPLICAS
                && snapshot.readyReplicas() == TARGET_REPLICAS
                && (snapshot.readinessStatus() == null || snapshot.readinessStatus() == ResourceReadinessStatus.READY);
    }

    private void verifyTopology(TaskExecutionContext context, Params params) {
        runStep(context, "VERIFY_CLICKHOUSE_TOPOLOGY", () -> {
            Credential credential = activeCredential(params);
            String runtimeCredential = readRuntimeCredential(params, credential);
            while (true) {
                ensureDeadline(context);
                try {
                    TopologyState state = topologyState(params, credential.username(), runtimeCredential);
                    if (state.ready()) {
                        ObjectNode result = JSON.objectNode()
                                .put("operationStatus", "VERIFIED")
                                .put("replicasChecked", TARGET_REPLICAS)
                                .put("topologyReplicaCount", state.topologyReplicaCount())
                                .put("unhealthyReplicas", state.unhealthyReplicas());
                        return new StepValue<>(null, result);
                    }
                } catch (RuntimeException exception) {
                    if (isFatalClickHouseFailure(exception)) {
                        throw failure(TOPOLOGY_UNREADY);
                    }
                    // Retry until the task deadline; failure detail is intentionally not persisted.
                }
                sleepPollInterval();
            }
        });
    }

    private TopologyState topologyState(Params params, String username, String runtimeCredential) {
        for (int replica = 0; replica < TARGET_REPLICAS; replica++) {
            sqlExecutor.query(connectionTarget(params, replica, username, runtimeCredential), SELECT_ONE_QUERY);
        }
        long topologyReplicaCount = countValue(sqlExecutor.query(
                connectionTarget(params, NEW_REPLICA_INDEX, username, runtimeCredential),
                TOPOLOGY_QUERY), "replica_count");
        long unhealthy = 0;
        for (int replica = 0; replica < TARGET_REPLICAS; replica++) {
            unhealthy += countValue(sqlExecutor.query(
                    connectionTarget(params, replica, username, runtimeCredential),
                    REPLICA_STATUS_QUERY), "unhealthy");
        }
        return new TopologyState(topologyReplicaCount, unhealthy);
    }

    private void verifySentinelOnNewReplica(TaskExecutionContext context, Params params, String sentinelId) {
        runStep(context, "VERIFY_PRE_SCALE_SENTINEL_ON_NEW_REPLICA", () -> {
            Credential credential = activeCredential(params);
            String runtimeCredential = readRuntimeCredential(params, credential);
            for (int replica = 0; replica < TARGET_REPLICAS; replica++) {
                sqlExecutor.update(connectionTarget(params, replica, credential.username(), runtimeCredential), CREATE_DATABASE_QUERY);
                sqlExecutor.update(connectionTarget(params, replica, credential.username(), runtimeCredential), CREATE_SENTINEL_TABLE_QUERY);
            }
            while (true) {
                ensureDeadline(context);
                try {
                    List<ClickHouseRow> rows = sqlExecutor.query(
                            connectionTarget(params, NEW_REPLICA_INDEX, credential.username(), runtimeCredential),
                            sentinelReadQuery(sentinelId));
                    if (sentinelMatched(rows, sentinelId)) {
                        ObjectNode result = JSON.objectNode()
                                .put("sentinelId", sentinelId)
                                .put("operationStatus", "VERIFIED");
                        return new StepValue<>(null, result);
                    }
                } catch (RuntimeException exception) {
                    // Retry until deadline without persisting raw SQL or external detail.
                }
                sleepPollInterval();
            }
        });
    }

    private boolean sentinelMatched(List<ClickHouseRow> rows, String sentinelId) {
        return rows.stream()
                .map(row -> row.values().get("sentinel_id"))
                .anyMatch(value -> sentinelId.equals(String.valueOf(value)));
    }

    private void finalizeScaleUp(TaskExecutionContext context) {
        runStep(context, "FINALIZE_SCALE_UP", () -> {
            ObjectNode result = JSON.objectNode()
                    .put("operationStatus", "SUCCEEDED")
                    .put("expectedReplicas", TARGET_REPLICAS);
            return new StepValue<>(null, result);
        });
    }

    private Credential activeCredential(Params params) {
        Credential credential = credentialRepository.findByClusterId(params.clusterId())
                .orElseThrow(() -> failure(CREDENTIAL_UNAVAILABLE));
        if (credential.status() != CredentialStatus.ACTIVE) {
            throw failure(CREDENTIAL_UNAVAILABLE);
        }
        return credential;
    }

    private String readRuntimeCredential(Params params, Credential credential) {
        try {
            KubernetesSecretValue value = kubernetesAdapter.readSecretValue(new KubernetesSecretReadRequest(
                            credential.secretNamespace(),
                            credential.secretName(),
                            credential.secretKey(),
                            params.clusterId()))
                    .orElseThrow(() -> failure(CREDENTIAL_UNAVAILABLE));
            return value.value();
        } catch (RuntimeException exception) {
            if (exception instanceof IllegalStateException && CREDENTIAL_UNAVAILABLE.equals(exception.getMessage())) {
                throw exception;
            }
            throw failure(CREDENTIAL_UNAVAILABLE);
        }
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

    private String sentinelInsertQuery(String clusterId, String sentinelId) {
        return """
                INSERT INTO clickhouse_ops_internal.scale_sentinel (cluster_id, sentinel_id, marker, created_at)
                VALUES ('%s', '%s', 'scale-up', now64(3))
                """.formatted(sqlLiteral(clusterId), sqlLiteral(sentinelId));
    }

    private String sentinelReadQuery(String sentinelId) {
        return """
                SELECT sentinel_id
                FROM clickhouse_ops_internal.scale_sentinel
                WHERE sentinel_id = '%s'
                LIMIT 1
                """.formatted(sqlLiteral(sentinelId));
    }

    private String sqlLiteral(String value) {
        return value.replace("'", "''");
    }

    private long countValue(List<ClickHouseRow> rows, String key) {
        if (rows.isEmpty()) {
            return 0;
        }
        Object value = rows.getFirst().values().get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && text.matches("\\d+")) {
            return Long.parseLong(text);
        }
        return 0;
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

    private <T> T runStep(TaskExecutionContext context, String stepCode, StepAction<T> action) {
        context.startStep(stepCode);
        try {
            StepValue<T> value = action.run();
            context.succeedStep(stepCode, value.result());
            return value.value();
        } catch (TaskDeadlineExceededException exception) {
            failStep(context, stepCode, STEP_TIMEOUT);
            throw exception;
        } catch (RuntimeException exception) {
            failStep(context, stepCode, safeReason(exception));
            throw exception;
        }
    }

    private void failStep(TaskExecutionContext context, String stepCode, String reason) {
        try {
            context.failStepAfterDeadline(stepCode, reason);
        } catch (RuntimeException ignored) {
            // Runtime finalization owns the task if state or deadline raced this failure update.
        }
    }

    private String safeReason(RuntimeException exception) {
        String message = exception.getMessage();
        return message != null && message.matches("[A-Z0-9_]{3,96}") ? message : STEP_FAILED;
    }

    private void ensureDeadline(TaskExecutionContext context) {
        if (context.task().deadline() != null && !context.task().deadline().isAfter(now())) {
            throw new TaskDeadlineExceededException();
        }
    }

    private void sleepPollInterval() {
        try {
            Thread.sleep(properties.getPollInterval().toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw failure(INTERRUPTED);
        }
    }

    private boolean isFatalKubernetesFailure(ExternalSystemException exception) {
        return isFatalExternalFailure(exception);
    }

    private boolean isFatalClickHouseFailure(RuntimeException exception) {
        return exception instanceof ExternalSystemException externalSystemException
                && externalSystemException.getSystem() == ExternalSystem.CLICKHOUSE
                && isFatalExternalFailure(externalSystemException);
    }

    private boolean isFatalExternalFailure(ExternalSystemException exception) {
        return exception.getType() == ExternalErrorType.AUTHENTICATION_FAILED
                || exception.getType() == ExternalErrorType.FORBIDDEN
                || exception.getType() == ExternalErrorType.MISCONFIGURED;
    }

    private IllegalStateException failure(String reason) {
        return new IllegalStateException(reason);
    }

    private Params params(JsonNode params) {
        return new Params(
                text(params, "clusterId"),
                text(params, "clusterName"),
                text(params, "namespace"),
                integer(params, "fromReplicas"),
                integer(params, "targetReplicas"),
                integer(params, "keeperReplicas"),
                text(params, "clickHouseCpu"),
                text(params, "clickHouseMemory"),
                text(params, "clickHouseDiskSize"),
                nullableText(params, "storageClass"),
                bool(params, "monitoringEnabled"));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asText();
    }

    private String nullableText(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull() || value.asText().isBlank()) {
            return null;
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

    private boolean bool(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asBoolean();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private record Params(
            String clusterId,
            String clusterName,
            String namespace,
            int fromReplicas,
            int targetReplicas,
            int keeperReplicas,
            String clickHouseCpu,
            String clickHouseMemory,
            String clickHouseDiskSize,
            String storageClass,
            boolean monitoringEnabled) {
    }

    private record ScalePlan(List<KubernetesResourceRef> refs, ClusterCreateNamePlan names) {
    }

    private record TopologyState(long topologyReplicaCount, long unhealthyReplicas) {

        boolean ready() {
            return topologyReplicaCount == TARGET_REPLICAS && unhealthyReplicas == 0;
        }
    }

    private record StepValue<T>(T value, JsonNode result) {
    }

    @FunctionalInterface
    private interface StepAction<T> {
        StepValue<T> run();
    }
}
