package com.bsgai.clickhouseops.service.cluster.restart;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseRow;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodDeleteRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSnapshot;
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
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateNamePlan;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateNamePlanner;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.task.TaskDeadlineExceededException;
import com.bsgai.clickhouseops.task.TaskExecutionContext;
import com.bsgai.clickhouseops.task.TaskHandler;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class RollingRestartTaskHandler implements TaskHandler {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String CLICKHOUSE_COMPONENT = "CLICKHOUSE";
    private static final String SELECT_ONE_QUERY = "SELECT 1";
    private static final String REPLICA_STATUS_QUERY = """
            SELECT count() AS unhealthy
            FROM system.replicas
            WHERE is_readonly = 1 OR is_session_expired = 1
            """;
    private static final String CLUSTER_UNAVAILABLE = "ROLLING_RESTART_CLUSTER_UNAVAILABLE";
    private static final String CREDENTIAL_UNAVAILABLE = "ROLLING_RESTART_CREDENTIAL_UNAVAILABLE";
    private static final String TARGET_UNRESOLVED = "ROLLING_RESTART_TARGET_UNRESOLVED";
    private static final String POD_OWNERSHIP_MISMATCH = "ROLLING_RESTART_POD_OWNERSHIP_MISMATCH";
    private static final String POD_DELETE_FAILED = "ROLLING_RESTART_POD_DELETE_FAILED";
    private static final String SQL_VERIFY_FAILED = "ROLLING_RESTART_SQL_VERIFY_FAILED";
    private static final String KUBERNETES_FATAL = "ROLLING_RESTART_KUBERNETES_FATAL";
    private static final String STEP_TIMEOUT = "ROLLING_RESTART_STEP_TIMEOUT";
    private static final String INTERRUPTED = "ROLLING_RESTART_INTERRUPTED";

    private final ClusterRepository clusterRepository;
    private final ClusterResourceRepository resourceRepository;
    private final CredentialRepository credentialRepository;
    private final KubernetesAdapter kubernetesAdapter;
    private final ClickHouseSqlExecutor sqlExecutor;
    private final RollingRestartProperties properties;
    private final ClusterCreateNamePlanner namePlanner = new ClusterCreateNamePlanner();
    private final ClusterCreateProperties clusterCreateProperties;
    private final Clock clock;

    public RollingRestartTaskHandler(
            ClusterRepository clusterRepository,
            ClusterResourceRepository resourceRepository,
            CredentialRepository credentialRepository,
            KubernetesAdapter kubernetesAdapter,
            ClickHouseSqlExecutor sqlExecutor,
            RollingRestartProperties properties,
            ClusterCreateProperties clusterCreateProperties,
            Clock clock) {
        this.clusterRepository = clusterRepository;
        this.resourceRepository = resourceRepository;
        this.credentialRepository = credentialRepository;
        this.kubernetesAdapter = kubernetesAdapter;
        this.sqlExecutor = sqlExecutor;
        this.properties = properties;
        this.clusterCreateProperties = clusterCreateProperties;
        this.clock = clock;
    }

    @Override
    public OperationTaskType taskType() {
        return OperationTaskType.ROLLING_RESTART;
    }

    @Override
    public void execute(TaskExecutionContext context) {
        Params params = params(context.task().params());
        RestartPlan plan = precheck(context, params);
        for (RestartTarget target : plan.targets()) {
            deletePod(context, params, target);
            waitReady(context, params, plan, target);
            verifyClickHouse(context, params, target.unitIndex());
        }
    }

    private RestartPlan precheck(TaskExecutionContext context, Params params) {
        return runStep(context, "PRECHECK_ROLLING_RESTART", () -> {
            Cluster cluster = clusterRepository.findActiveById(params.clusterId())
                    .orElseThrow(() -> failure(CLUSTER_UNAVAILABLE));
            if (cluster.lifecyclePhase() != ClusterLifecyclePhase.RUNNING) {
                throw failure(CLUSTER_UNAVAILABLE);
            }
            Credential credential = activeCredential(params);
            readRuntimeCredential(params, credential);
            List<KubernetesResourceRef> refs = resourceRepository.findByClusterId(params.clusterId()).stream()
                    .map(this::toResourceRef)
                    .toList();
            KubernetesClusterRef clusterRef = new KubernetesClusterRef(params.clusterId(), params.clusterName(), params.namespace());
            KubernetesClusterResourcesSnapshot snapshot = kubernetesAdapter.readResources(clusterRef, refs);
            ClusterCreateNamePlan names = namePlanner.plan(params.clusterId(), params.clusterName(), params.namespace());
            List<RestartTarget> targets = new ArrayList<>();
            for (int index = 0; index < params.clickHouseReplicas(); index++) {
                targets.add(resolveRequiredTarget(names.clickHouseUnitSetName(), snapshot, index));
            }
            ObjectNode result = JSON.objectNode();
            result.put("operationStatus", "PRECHECKED");
            result.put("expectedReplicas", params.clickHouseReplicas());
            result.put("replicasChecked", targets.size());
            return new StepValue<>(new RestartPlan(clusterRef, refs, names.clickHouseUnitSetName(), List.copyOf(targets)), result);
        });
    }

    private void deletePod(TaskExecutionContext context, Params params, RestartTarget target) {
        runStep(context, "DELETE_CLICKHOUSE_POD_" + target.unitIndex(), () -> {
            KubernetesOperationResult result = kubernetesAdapter.deletePod(new KubernetesPodDeleteRequest(
                    params.namespace(),
                    target.podName(),
                    params.clusterId()));
            if (result.status() != KubernetesOperationStatus.DELETED) {
                throw failure(POD_DELETE_FAILED);
            }
            ObjectNode stepResult = JSON.objectNode();
            stepResult.put("unitIndex", target.unitIndex());
            stepResult.put("podName", target.podName());
            stepResult.put("operationStatus", result.status().name());
            return new StepValue<>(null, stepResult);
        });
    }

    private void waitReady(
            TaskExecutionContext context,
            Params params,
            RestartPlan plan,
            RestartTarget target) {
        runStep(context, "WAIT_CLICKHOUSE_UNIT_READY_" + target.unitIndex(), () -> {
            while (true) {
                ensureDeadline(context);
                try {
                    List<KubernetesUnitSetSnapshot> unitSets = kubernetesAdapter.readUnitSets(plan.refs());
                    KubernetesUnitSetSnapshot unitSet = clickHouseUnitSet(unitSets, plan.clickHouseUnitSetName()).orElse(null);
                    KubernetesClusterResourcesSnapshot snapshot = kubernetesAdapter.readResources(plan.clusterRef(), plan.refs());
                    Optional<RestartTargetState> state = resolveTargetState(
                            plan.clickHouseUnitSetName(),
                            snapshot,
                            target.unitIndex());
                    if (unitSetReady(unitSet, params.clickHouseReplicas())
                            && state.isPresent()
                            && state.orElseThrow().readyAfterDelete(target.preDeleteUid())) {
                        ObjectNode result = JSON.objectNode();
                        result.put("unitIndex", target.unitIndex());
                        result.put("podName", state.orElseThrow().podName());
                        result.put("operationStatus", "READY");
                        result.put("expectedReplicas", params.clickHouseReplicas());
                        result.put("readyReplicas", unitSet.readyReplicas());
                        return new StepValue<>(null, result);
                    }
                } catch (ExternalSystemException exception) {
                    if (isFatalKubernetesFailure(exception)) {
                        throw failure(KUBERNETES_FATAL);
                    }
                }
                sleepPollInterval();
            }
        });
    }

    private void verifyClickHouse(TaskExecutionContext context, Params params, int unitIndex) {
        runStep(context, "VERIFY_CLICKHOUSE_UNIT_" + unitIndex, () -> {
            Credential credential = activeCredential(params);
            String runtimeCredential = readRuntimeCredential(params, credential);
            for (int replica = 0; replica < params.clickHouseReplicas(); replica++) {
                try {
                    sqlExecutor.query(connectionTarget(params, replica, credential.username(), runtimeCredential), SELECT_ONE_QUERY);
                    List<ClickHouseRow> rows = sqlExecutor.query(
                            connectionTarget(params, replica, credential.username(), runtimeCredential),
                            REPLICA_STATUS_QUERY);
                    if (unhealthyCount(rows) != 0) {
                        throw failure(SQL_VERIFY_FAILED);
                    }
                } catch (RuntimeException exception) {
                    throw failure(SQL_VERIFY_FAILED);
                }
            }
            ObjectNode result = JSON.objectNode();
            result.put("unitIndex", unitIndex);
            result.put("operationStatus", "VERIFIED");
            result.put("replicasChecked", params.clickHouseReplicas());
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

    private RestartTarget resolveRequiredTarget(
            String clickHouseUnitSetName,
            KubernetesClusterResourcesSnapshot snapshot,
            int unitIndex) {
        RestartTargetState state = resolveTargetState(clickHouseUnitSetName, snapshot, unitIndex)
                .orElseThrow(() -> failure(TARGET_UNRESOLVED));
        if (state.uid() == null || state.uid().isBlank()) {
            throw failure(TARGET_UNRESOLVED);
        }
        if (!state.ownedByControlPlane()) {
            throw failure(POD_OWNERSHIP_MISMATCH);
        }
        if (!CLICKHOUSE_COMPONENT.equals(state.component())) {
            throw failure(TARGET_UNRESOLVED);
        }
        return new RestartTarget(unitIndex, state.podName(), state.uid());
    }

    private Optional<RestartTargetState> resolveTargetState(
            String clickHouseUnitSetName,
            KubernetesClusterResourcesSnapshot snapshot,
            int unitIndex) {
        String unitName = clickHouseUnitSetName + "-" + unitIndex;
        List<KubernetesUnitSnapshot> units = snapshot.units().stream()
                .filter(unit -> unitName.equals(unit.name()))
                .toList();
        if (units.size() != 1) {
            return Optional.empty();
        }
        KubernetesUnitSnapshot unit = units.getFirst();
        if (!CLICKHOUSE_COMPONENT.equals(unit.component())) {
            return Optional.empty();
        }
        String podName = unit.podName() == null || unit.podName().isBlank() ? unitName : unit.podName();
        List<KubernetesPodSnapshot> pods = snapshot.pods().stream()
                .filter(pod -> podName.equals(pod.name()))
                .toList();
        if (pods.size() != 1) {
            return Optional.empty();
        }
        KubernetesPodSnapshot pod = pods.getFirst();
        return Optional.of(new RestartTargetState(
                unit.readinessStatus() == ResourceReadinessStatus.READY,
                pod.component(),
                pod.name(),
                pod.uid(),
                pod.deleting(),
                pod.ready(),
                pod.ownedByControlPlane()));
    }

    private Optional<KubernetesUnitSetSnapshot> clickHouseUnitSet(
            List<KubernetesUnitSetSnapshot> unitSets,
            String clickHouseUnitSetName) {
        return unitSets.stream()
                .filter(unitSet -> clickHouseUnitSetName.equals(unitSet.name()))
                .filter(unitSet -> CLICKHOUSE_COMPONENT.equals(unitSet.component()))
                .findFirst();
    }

    private boolean unitSetReady(KubernetesUnitSetSnapshot unitSet, int expectedReplicas) {
        return unitSet != null
                && unitSet.desiredReplicas() != null
                && unitSet.readyReplicas() != null
                && unitSet.desiredReplicas() == expectedReplicas
                && unitSet.readyReplicas() == expectedReplicas;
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
        return message != null && message.matches("[A-Z0-9_]{3,96}") ? message : "ROLLING_RESTART_STEP_FAILED";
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
                integer(params, "clickHouseReplicas"));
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

    private record Params(String clusterId, String clusterName, String namespace, int clickHouseReplicas) {
    }

    private record RestartPlan(
            KubernetesClusterRef clusterRef,
            List<KubernetesResourceRef> refs,
            String clickHouseUnitSetName,
            List<RestartTarget> targets) {
    }

    private record RestartTarget(int unitIndex, String podName, String preDeleteUid) {
    }

    private record RestartTargetState(
            boolean unitReady,
            String component,
            String podName,
            String uid,
            boolean deleting,
            boolean podReady,
            boolean ownedByControlPlane) {

        boolean readyAfterDelete(String preDeleteUid) {
            return unitReady
                    && podReady
                    && !deleting
                    && uid != null
                    && !uid.equals(preDeleteUid)
                    && ownedByControlPlane;
        }
    }

    private record StepValue<T>(T value, JsonNode result) {
    }

    @FunctionalInterface
    private interface StepAction<T> {
        StepValue<T> run();
    }
}
