package com.bsgai.clickhouseops.service.credential;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseExceptionMapper;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceComponent;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialAuditAction;
import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;
import com.bsgai.clickhouseops.model.credential.CredentialAuditResult;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.credential.CredentialAuditLogRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.service.cluster.create.ClusterSensitiveValueGenerator;
import com.bsgai.clickhouseops.task.TaskExecutionContext;
import com.bsgai.clickhouseops.task.TaskHandler;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class CredentialResetTaskHandler implements TaskHandler {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String ACTOR = "system-admin";
    private static final String SELECT_ONE = "SELECT 1";

    private final KubernetesAdapter kubernetesAdapter;
    private final ClickHouseSqlExecutor sqlExecutor;
    private final CredentialRepository credentialRepository;
    private final CredentialAuditLogRepository auditLogRepository;
    private final ClusterSensitiveValueGenerator sensitiveValueGenerator;
    private final ClusterCreateProperties properties;
    private final Clock clock;

    public CredentialResetTaskHandler(
            KubernetesAdapter kubernetesAdapter,
            ClickHouseSqlExecutor sqlExecutor,
            CredentialRepository credentialRepository,
            CredentialAuditLogRepository auditLogRepository,
            ClusterSensitiveValueGenerator sensitiveValueGenerator,
            ClusterCreateProperties properties,
            Clock clock) {
        this.kubernetesAdapter = kubernetesAdapter;
        this.sqlExecutor = sqlExecutor;
        this.credentialRepository = credentialRepository;
        this.auditLogRepository = auditLogRepository;
        this.sensitiveValueGenerator = sensitiveValueGenerator;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public OperationTaskType taskType() {
        return OperationTaskType.CREDENTIAL_RESET;
    }

    @Override
    public void execute(TaskExecutionContext context) {
        Params params = params(context.task().params());
        Credential credential = credentialRepository.findByClusterId(params.clusterId())
                .orElseThrow(() -> new IllegalStateException("CREDENTIAL_NOT_FOUND"));
        AuditState auditState = new AuditState();
        try {
            String oldCredential = readCurrentCredential(context, params);
            String newCredential = generateNewCredential(context);
            markResetting(context, credential);

            List<Integer> updatedReplicas = updateClickHouseCredential(
                    context,
                    params,
                    credential,
                    oldCredential,
                    newCredential,
                    auditState);
            updateCredentialSecret(
                    context,
                    params,
                    credential,
                    oldCredential,
                    newCredential,
                    updatedReplicas,
                    auditState);
            verifyNewCredential(context, params, credential, newCredential, auditState);
            writeSuccess(context, credential, auditState);
        } catch (RuntimeException exception) {
            if (!auditState.written) {
                audit(credential, CredentialAuditAction.RESET_FAILED, CredentialAuditResult.FAILED, safeReason(exception));
                auditState.written = true;
            }
            throw exception;
        }
    }

    private String readCurrentCredential(TaskExecutionContext context, Params params) {
        return runStep(context, "READ_CURRENT_CREDENTIAL", () -> {
            KubernetesSecretValue value = kubernetesAdapter.readSecretValue(new KubernetesSecretReadRequest(
                            params.namespace(),
                            params.credentialSecretName(),
                            params.credentialSecretKey(),
                            params.clusterId()))
                    .orElseThrow(() -> new IllegalStateException("CREDENTIAL_NOT_FOUND"));
            return new StepValue<>(
                    value.value(),
                    JSON.objectNode().put("credentialObserved", true));
        });
    }

    private String generateNewCredential(TaskExecutionContext context) {
        return runStep(context, "GENERATE_NEW_CREDENTIAL", () -> new StepValue<>(
                sensitiveValueGenerator.generateInitialPassword(),
                JSON.objectNode().put("credentialGenerated", true)));
    }

    private void markResetting(TaskExecutionContext context, Credential credential) {
        runStep(context, "MARK_CREDENTIAL_RESETTING", () -> {
            boolean updated = credentialRepository.transitionStatus(
                    credential.id(),
                    CredentialStatus.ACTIVE,
                    CredentialStatus.RESETTING,
                    now());
            if (!updated) {
                throw new IllegalStateException("CREDENTIAL_STATE_CONFLICT");
            }
            return new StepValue<>(
                    null,
                    JSON.objectNode().put("credentialStatus", CredentialStatus.RESETTING.name()));
        });
    }

    private List<Integer> updateClickHouseCredential(
            TaskExecutionContext context,
            Params params,
            Credential credential,
            String oldCredential,
            String newCredential,
            AuditState auditState) {
        return runStep(context, "UPDATE_CLICKHOUSE_CREDENTIAL", () -> {
            List<Integer> updatedReplicas = new ArrayList<>();
            for (int replica = 0; replica < params.replicas(); replica++) {
                try {
                    alterCredential(target(params, replica, oldCredential), params.username(), newCredential);
                    updatedReplicas.add(replica);
                } catch (ExternalSystemException exception) {
                    if (exception.getType() == ExternalErrorType.FORBIDDEN) {
                        failActive(credential, CredentialAuditAction.RESET_FAILED, "SQL_CONFIG_USER_READONLY", auditState);
                    }
                    handleSqlMutationFailure(params, credential, oldCredential, newCredential, updatedReplicas, auditState);
                } catch (RuntimeException exception) {
                    handleSqlMutationFailure(params, credential, oldCredential, newCredential, updatedReplicas, auditState);
                }
            }
            ObjectNode result = JSON.objectNode();
            result.put("replicasUpdated", updatedReplicas.size());
            return new StepValue<>(List.copyOf(updatedReplicas), result);
        });
    }

    private void handleSqlMutationFailure(
            Params params,
            Credential credential,
            String oldCredential,
            String newCredential,
            List<Integer> updatedReplicas,
            AuditState auditState) {
        if (updatedReplicas.isEmpty()) {
            failActive(credential, CredentialAuditAction.RESET_FAILED, "SQL_MUTATION_FAILED", auditState);
        }
        boolean rollbackSucceeded = rollback(params, updatedReplicas, newCredential, oldCredential);
        if (rollbackSucceeded) {
            failActive(credential, CredentialAuditAction.RESET_FAILED, "SQL_MUTATION_FAILED", auditState);
        }
        failOutOfSync(credential, "SQL_ROLLBACK_FAILED", auditState);
    }

    private void updateCredentialSecret(
            TaskExecutionContext context,
            Params params,
            Credential credential,
            String oldCredential,
            String newCredential,
            List<Integer> updatedReplicas,
            AuditState auditState) {
        runStep(context, "UPDATE_CREDENTIAL_SECRET", () -> {
            try {
                KubernetesOperationResult result = kubernetesAdapter.applySecret(new KubernetesSecretApplyRequest(
                        params.namespace(),
                        params.credentialSecretName(),
                        params.clusterId(),
                        params.clusterName(),
                        KubernetesResourceComponent.CLUSTER,
                        Map.of(params.credentialSecretKey(), newCredential),
                        Map.of(),
                        Map.of()));
                if (result.status() != KubernetesOperationStatus.APPLIED) {
                    throw new IllegalStateException("K8S_APPLY_FAILED");
                }
            } catch (RuntimeException exception) {
                boolean rollbackSucceeded = rollback(params, updatedReplicas, newCredential, oldCredential);
                if (rollbackSucceeded) {
                    failActive(credential, CredentialAuditAction.RESET_FAILED, "K8S_APPLY_FAILED", auditState);
                }
                failOutOfSync(credential, "K8S_ROLLBACK_FAILED", auditState);
            }
            return new StepValue<>(
                    null,
                    JSON.objectNode().put("operationStatus", KubernetesOperationStatus.APPLIED.name()));
        });
    }

    private void verifyNewCredential(
            TaskExecutionContext context,
            Params params,
            Credential credential,
            String newCredential,
            AuditState auditState) {
        runStep(context, "VERIFY_NEW_CREDENTIAL", () -> {
            for (int replica = 0; replica < params.replicas(); replica++) {
                try {
                    sqlExecutor.query(target(params, replica, newCredential), SELECT_ONE);
                } catch (ExternalSystemException exception) {
                    failOutOfSync(credential, "VERIFY_FAILED", auditState);
                } catch (RuntimeException exception) {
                    throw ClickHouseExceptionMapper.map(exception);
                }
            }
            ObjectNode result = JSON.objectNode();
            result.put("replicasVerified", params.replicas());
            return new StepValue<>(null, result);
        });
    }

    private void writeSuccess(TaskExecutionContext context, Credential credential, AuditState auditState) {
        runStep(context, "WRITE_SUCCESS_AUDIT", () -> {
            boolean updated = credentialRepository.markResetSucceeded(credential.id(), now());
            if (!updated) {
                failOutOfSync(credential, "STATUS_UPDATE_FAILED", auditState);
            }
            audit(credential, CredentialAuditAction.RESET_SUCCEEDED, CredentialAuditResult.SUCCEEDED, null);
            auditState.written = true;
            return new StepValue<>(
                    null,
                    JSON.objectNode().put("credentialStatus", CredentialStatus.ACTIVE.name()));
        });
    }

    private void alterCredential(ClickHouseConnectionTarget target, String username, String credential) {
        String sql = "ALTER USER " + quoteIdentifier(username) + " IDENTIFIED BY '" + quoteLiteral(credential) + "'";
        sqlExecutor.update(target, sql);
    }

    private boolean rollback(Params params, List<Integer> replicas, String currentCredential, String targetCredential) {
        boolean succeeded = true;
        for (Integer replica : replicas) {
            try {
                alterCredential(target(params, replica, currentCredential), params.username(), targetCredential);
            } catch (RuntimeException exception) {
                succeeded = false;
            }
        }
        return succeeded;
    }

    private void failActive(
            Credential credential,
            CredentialAuditAction action,
            String reasonCode,
            AuditState auditState) {
        credentialRepository.transitionStatus(
                credential.id(),
                CredentialStatus.RESETTING,
                CredentialStatus.ACTIVE,
                now());
        audit(credential, action, CredentialAuditResult.FAILED, reasonCode);
        auditState.written = true;
        throw new IllegalStateException(reasonCode);
    }

    private void failOutOfSync(Credential credential, String reasonCode, AuditState auditState) {
        credentialRepository.transitionStatus(
                credential.id(),
                CredentialStatus.RESETTING,
                CredentialStatus.OUT_OF_SYNC,
                now());
        audit(credential, CredentialAuditAction.RESET_OUT_OF_SYNC, CredentialAuditResult.FAILED, reasonCode);
        auditState.written = true;
        throw new IllegalStateException(reasonCode);
    }

    private void audit(
            Credential credential,
            CredentialAuditAction action,
            CredentialAuditResult result,
            String message) {
        auditLogRepository.insert(new CredentialAuditLog(
                UUID.randomUUID().toString(),
                credential.clusterId(),
                credential.id(),
                action,
                result,
                ACTOR,
                message,
                now()));
    }

    private ClickHouseConnectionTarget target(Params params, int replicaIndex, String credential) {
        String unitSetName = params.clusterName() + "-clickhouse";
        String unitName = unitSetName + "-" + replicaIndex;
        String headlessService = unitSetName + "-headless-svc";
        String jdbcUrl = properties.getJdbcUrlTemplate()
                .replace("{unitName}", unitName)
                .replace("{headlessService}", headlessService)
                .replace("{namespace}", params.namespace());
        return new ClickHouseConnectionTarget(jdbcUrl, params.username(), credential);
    }

    private <T> T runStep(TaskExecutionContext context, String stepCode, StepAction<T> action) {
        context.startStep(stepCode);
        try {
            StepValue<T> value = action.run();
            context.succeedStep(stepCode, value.result());
            return value.value();
        } catch (RuntimeException exception) {
            try {
                context.failStepAfterDeadline(stepCode, exception.getMessage());
            } catch (RuntimeException ignored) {
                // Runtime finalization owns the task if state or deadline raced the failure update.
            }
            throw exception;
        }
    }

    private Params params(JsonNode params) {
        return new Params(
                text(params, "clusterId"),
                text(params, "clusterName"),
                text(params, "namespace"),
                text(params, "username"),
                text(params, "credentialSecretName"),
                text(params, "credentialSecretKey"),
                integer(params, "replicas"));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asText();
    }

    private int integer(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asInt();
    }

    private String quoteIdentifier(String identifier) {
        return "`" + identifier.replace("`", "``") + "`";
    }

    private String quoteLiteral(String value) {
        return value.replace("\\", "\\\\").replace("'", "\\'");
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private String safeReason(RuntimeException exception) {
        String message = exception.getMessage();
        if (message != null && message.matches("[A-Z0-9_]{3,64}")) {
            return message;
        }
        return "RESET_FAILED";
    }

    private record Params(
            String clusterId,
            String clusterName,
            String namespace,
            String username,
            String credentialSecretName,
            String credentialSecretKey,
            int replicas) {
    }

    private record StepValue<T>(T value, JsonNode result) {
    }

    private static final class AuditState {
        private boolean written;
    }

    @FunctionalInterface
    private interface StepAction<T> {
        StepValue<T> run();
    }
}
