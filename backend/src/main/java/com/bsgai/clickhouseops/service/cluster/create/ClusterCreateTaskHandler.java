package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseExceptionMapper;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesConfigMapApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesConfigMapSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceComponent;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.task.TaskDeadlineExceededException;
import com.bsgai.clickhouseops.task.TaskExecutionContext;
import com.bsgai.clickhouseops.task.TaskHandler;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class ClusterCreateTaskHandler implements TaskHandler {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String SELECT_ONE = "SELECT 1";

    private final ClusterCreatePlanner planner;
    private final KubernetesAdapter kubernetesAdapter;
    private final ClusterSensitiveValueGenerator sensitiveValueGenerator;
    private final ClusterCreateProperties properties;
    private final ClusterRepository clusterRepository;
    private final ClickHouseSqlExecutor clickHouseSqlExecutor;
    private final Clock clock;

    public ClusterCreateTaskHandler(
            ClusterCreatePlanner planner,
            KubernetesAdapter kubernetesAdapter,
            ClusterSensitiveValueGenerator sensitiveValueGenerator,
            ClusterCreateProperties properties,
            ClusterRepository clusterRepository,
            ClickHouseSqlExecutor clickHouseSqlExecutor,
            Clock clock) {
        this.planner = planner;
        this.kubernetesAdapter = kubernetesAdapter;
        this.sensitiveValueGenerator = sensitiveValueGenerator;
        this.properties = properties;
        this.clusterRepository = clusterRepository;
        this.clickHouseSqlExecutor = clickHouseSqlExecutor;
        this.clock = clock;
    }

    @Override
    public OperationTaskType taskType() {
        return OperationTaskType.CREATE;
    }

    @Override
    public void execute(TaskExecutionContext context) {
        ClusterCreateCommand command = commandFromParams(context.task().params());
        ClusterCreatePlan plan = planner.createPlan(command);
        RuntimeValues runtimeValues = writeRuntimeSecrets(context, plan);
        applyUnitSet(context, "CREATE_KEEPER_UNITSET", plan.keeperUnitSetApplyRequest());
        waitReady(context, "WAIT_KEEPER_READY", unitSetRef(plan, plan.keeperUnitSetApplyRequest()), plan.keeperReplicas());
        applyConfigTemplate(context, plan, runtimeValues.password());
        applyUnitSet(context, "CREATE_CLICKHOUSE_UNITSET", plan.clickHouseUnitSetApplyRequest());
        waitReady(context, "WAIT_CLICKHOUSE_READY", unitSetRef(plan, plan.clickHouseUnitSetApplyRequest()), plan.clickHouseReplicas());
        verifyCredential(context, plan, runtimeValues.password());
        markRunning(context, plan.clusterId());
    }

    private RuntimeValues writeRuntimeSecrets(TaskExecutionContext context, ClusterCreatePlan plan) {
        return runStep(context, "WRITE_RUNTIME_SECRETS", () -> {
            String password = sensitiveValueGenerator.generateInitialPassword();
            String aesKey = sensitiveValueGenerator.generateUnitAgentAesKey();
            applySecret(new KubernetesSecretApplyRequest(
                    plan.credentialSecretRef().namespace(),
                    plan.credentialSecretRef().name(),
                    plan.clusterId(),
                    plan.clusterName(),
                    KubernetesResourceComponent.CLUSTER,
                    Map.of(plan.credentialSecretRef().dataKey(), password),
                    Map.of(),
                    Map.of()));
            applySecret(new KubernetesSecretApplyRequest(
                    plan.unitAgentAesSecretRef().namespace(),
                    plan.unitAgentAesSecretRef().name(),
                    plan.clusterId(),
                    plan.clusterName(),
                    KubernetesResourceComponent.CLUSTER,
                    Map.of(plan.unitAgentAesSecretRef().dataKey(), aesKey),
                    Map.of(),
                    Map.of()));
            return new StepValue<>(
                    new RuntimeValues(password, aesKey),
                    JSON.objectNode().put("operationStatus", KubernetesOperationStatus.APPLIED.name()));
        });
    }

    private void applySecret(KubernetesSecretApplyRequest request) {
        KubernetesOperationResult result = kubernetesAdapter.applySecret(request);
        if (result.status() != KubernetesOperationStatus.APPLIED) {
            throw new IllegalStateException("Kubernetes ownership guard refused Secret apply");
        }
    }

    private void applyUnitSet(
            TaskExecutionContext context,
            String stepCode,
            KubernetesUnitSetApplyRequest request) {
        runStep(context, stepCode, () -> {
            KubernetesOperationResult result = kubernetesAdapter.applyUnitSet(request);
            if (result.status() != KubernetesOperationStatus.APPLIED) {
                throw new IllegalStateException("Kubernetes ownership guard refused UnitSet apply");
            }
            return new StepValue<>(
                    null,
                    JSON.objectNode().put("operationStatus", result.status().name()));
        });
    }

    private void applyConfigTemplate(TaskExecutionContext context, ClusterCreatePlan plan, String password) {
        runStep(context, "APPLY_CLICKHOUSE_CONFIG_TEMPLATE", () -> {
            Optional<KubernetesConfigMapSnapshot> source = kubernetesAdapter.readConfigMap(
                    properties.getPackageNamespace(),
                    plan.clickHouseConfigTemplateRef().sourceConfigMapName());
            if (source.isEmpty()) {
                throw new IllegalStateException("ConfigMap source is missing");
            }
            KubernetesConfigMapApplyRequest request = new KubernetesConfigMapApplyRequest(
                    plan.clickHouseConfigTemplateRef().namespace(),
                    plan.clickHouseConfigTemplateRef().name(),
                    plan.clusterId(),
                    plan.clusterName(),
                    KubernetesResourceComponent.CLUSTER,
                    renderConfigTemplate(source.orElseThrow().data(), password),
                    plan.clickHouseConfigTemplateRef().labels(),
                    plan.clickHouseConfigTemplateRef().annotations());
            KubernetesOperationResult result = kubernetesAdapter.applyConfigMap(request);
            if (result.status() != KubernetesOperationStatus.APPLIED) {
                throw new IllegalStateException("Kubernetes ownership guard refused ConfigMap apply");
            }
            return new StepValue<>(
                    null,
                    JSON.objectNode().put("operationStatus", result.status().name()));
        });
    }

    private Map<String, String> renderConfigTemplate(Map<String, String> sourceData, String password) {
        Map<String, String> rendered = new LinkedHashMap<>();
        sourceData.forEach((key, value) -> rendered.put(key, stripUnsupportedSettings(value)));
        rendered.put("users.d/clickhouse-ops-admin.xml", adminUserConfig(sha256Hex(password)));
        return rendered;
    }

    private String stripUnsupportedSettings(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("(?m)^.*max_concurrent_queries.*(?:\\R|$)", "");
    }

    private String adminUserConfig(String passwordHash) {
        return """
                <clickhouse>
                  <users>
                    <default>
                      <networks>
                        <ip>127.0.0.1</ip>
                        <ip>::1</ip>
                      </networks>
                      <no_password/>
                    </default>
                    <admin>
                      <password_sha256_hex>%s</password_sha256_hex>
                      <access_management>1</access_management>
                      <networks>
                        <ip>::/0</ip>
                      </networks>
                    </admin>
                  </users>
                </clickhouse>
                """.formatted(passwordHash);
    }

    private void waitReady(
            TaskExecutionContext context,
            String stepCode,
            KubernetesResourceRef ref,
            int expected) {
        runStep(context, stepCode, () -> {
            while (true) {
                try {
                    Optional<KubernetesUnitSetSnapshot> snapshot = kubernetesAdapter.readUnitSets(List.of(ref)).stream()
                            .filter(unitSet -> ref.name().equals(unitSet.name()))
                            .findFirst();
                    if (snapshot.isPresent()
                            && expected == nullToMinusOne(snapshot.orElseThrow().readyReplicas())
                            && snapshot.orElseThrow().readinessStatus() == ResourceReadinessStatus.READY) {
                        ObjectNode result = JSON.objectNode();
                        result.put("expectedReplicas", expected);
                        result.put("readyReplicas", snapshot.orElseThrow().readyReplicas());
                        return new StepValue<>(null, result);
                    }
                } catch (ExternalSystemException exception) {
                    if (isFatalReadinessFailure(exception)) {
                        throw exception;
                    }
                }
                if (!context.task().deadline().isAfter(LocalDateTime.now(clock))) {
                    throw new TaskDeadlineExceededException();
                }
                sleepPollInterval();
            }
        });
    }

    private boolean isFatalReadinessFailure(ExternalSystemException exception) {
        return exception.getType() == ExternalErrorType.AUTHENTICATION_FAILED
                || exception.getType() == ExternalErrorType.FORBIDDEN
                || exception.getType() == ExternalErrorType.MISCONFIGURED;
    }

    private int nullToMinusOne(Integer value) {
        return value == null ? -1 : value;
    }

    private void sleepPollInterval() {
        try {
            Thread.sleep(properties.getReadyPollInterval().toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Task interrupted before completion");
        }
    }

    private void verifyCredential(TaskExecutionContext context, ClusterCreatePlan plan, String password) {
        runStep(context, "VERIFY_CLICKHOUSE_CREDENTIAL", () -> {
            for (int index = 0; index < plan.clickHouseReplicas(); index++) {
                String unitName = plan.names().clickHouseUnitSetName() + "-" + index;
                ClickHouseConnectionTarget authenticated = connectionTarget(plan, unitName, password);
                executeCredentialQuery(authenticated);
                try {
                    executeCredentialQuery(connectionTarget(plan, unitName, ""));
                    throw new IllegalStateException("Empty credential was accepted");
                } catch (ExternalSystemException exception) {
                    if (exception.getType() != ExternalErrorType.AUTHENTICATION_FAILED) {
                        throw exception;
                    }
                }
            }
            ObjectNode result = JSON.objectNode();
            result.put("credentialVerified", true);
            result.put("emptyCredentialRejected", true);
            result.put("replicaCount", plan.clickHouseReplicas());
            return new StepValue<>(null, result);
        });
    }

    private void executeCredentialQuery(ClickHouseConnectionTarget target) {
        try {
            clickHouseSqlExecutor.query(target, SELECT_ONE);
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw ClickHouseExceptionMapper.map(exception);
        }
    }

    private ClickHouseConnectionTarget connectionTarget(ClusterCreatePlan plan, String unitName, String credential) {
        String headlessService = plan.names().clickHouseUnitSetName() + "-headless-svc";
        String jdbcUrl = properties.getJdbcUrlTemplate()
                .replace("{unitName}", unitName)
                .replace("{headlessService}", headlessService)
                .replace("{namespace}", plan.namespace());
        return new ClickHouseConnectionTarget(jdbcUrl, "admin", credential);
    }

    private void markRunning(TaskExecutionContext context, String clusterId) {
        runStep(context, "MARK_CLUSTER_RUNNING", () -> {
            boolean updated = clusterRepository.updateLifecycle(
                    clusterId,
                    ClusterLifecyclePhase.CREATING,
                    ClusterLifecyclePhase.RUNNING,
                    LocalDateTime.now(clock));
            if (!updated) {
                throw new IllegalStateException("Cluster lifecycle is not CREATING");
            }
            return new StepValue<>(
                    null,
                    JSON.objectNode().put("lifecyclePhase", ClusterLifecyclePhase.RUNNING.name()));
        });
    }

    private <T> T runStep(TaskExecutionContext context, String stepCode, StepAction<T> action) {
        context.startStep(stepCode);
        try {
            StepValue<T> value = action.run();
            context.succeedStep(stepCode, value.result());
            return value.value();
        } catch (RuntimeException exception) {
            markCreateFailed(context.task().clusterId());
            try {
                context.failStep(stepCode, exception.getMessage());
            } catch (RuntimeException ignored) {
                // If the task crossed its deadline while failing the step, the runtime owns finalization.
            }
            throw exception;
        }
    }

    private void markCreateFailed(String clusterId) {
        clusterRepository.updateLifecycle(
                clusterId,
                ClusterLifecyclePhase.CREATING,
                ClusterLifecyclePhase.CREATE_FAILED,
                LocalDateTime.now(clock));
    }

    private KubernetesResourceRef unitSetRef(ClusterCreatePlan plan, KubernetesUnitSetApplyRequest request) {
        return new KubernetesResourceRef(
                plan.clusterId(),
                "UnitSet",
                request.apiVersion(),
                request.name(),
                request.namespace(),
                request.component().sourceValue());
    }

    private ClusterCreateCommand commandFromParams(JsonNode params) {
        return new ClusterCreateCommand(
                text(params, "name"),
                text(params, "namespace"),
                integer(params, "clickHouseReplicas"),
                text(params, "clickHouseCpu"),
                text(params, "clickHouseMemory"),
                text(params, "clickHouseDiskSize"),
                nullableText(params, "storageClass"),
                bool(params, "monitoringEnabled", true));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asText();
    }

    private String nullableText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null ? null : value.asText();
    }

    private int integer(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asInt();
    }

    private boolean bool(JsonNode node, String field, boolean defaultValue) {
        JsonNode value = node.get(field);
        return value == null ? defaultValue : value.asBoolean();
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            char[] hex = new char[hashed.length * 2];
            char[] alphabet = "0123456789abcdef".toCharArray();
            for (int index = 0; index < hashed.length; index++) {
                int unsigned = hashed[index] & 0xff;
                hex[index * 2] = alphabet[unsigned >>> 4];
                hex[index * 2 + 1] = alphabet[unsigned & 0x0f];
            }
            return new String(hex);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable");
        }
    }

    private record RuntimeValues(String password, String aesKey) {
    }

    private record StepValue<T>(T value, JsonNode result) {
    }

    @FunctionalInterface
    private interface StepAction<T> {
        StepValue<T> run();
    }
}
