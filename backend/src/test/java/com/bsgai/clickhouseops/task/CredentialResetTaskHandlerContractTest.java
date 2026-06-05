package com.bsgai.clickhouseops.task;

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
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretApplyRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialAuditAction;
import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;
import com.bsgai.clickhouseops.model.credential.CredentialAuditResult;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.credential.CredentialAuditLogRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.service.cluster.create.ClusterSensitiveValueGenerator;
import com.bsgai.clickhouseops.service.credential.CredentialResetLifecycleReconciler;
import com.bsgai.clickhouseops.service.credential.CredentialResetTaskHandler;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class CredentialResetTaskHandlerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 5, 10, 30);

    private final FixedGenerator generator = new FixedGenerator("new-runtime-password");
    private final FakeCredentialRepository credentialRepository = new FakeCredentialRepository();
    private final FakeAuditRepository auditRepository = new FakeAuditRepository();
    private final FakeOperationTaskRepository taskRepository = new FakeOperationTaskRepository();
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter();
    private final FakeClickHouseSqlExecutor sqlExecutor = new FakeClickHouseSqlExecutor();
    private final Clock clock = Clock.fixed(Instant.parse("2026-06-05T02:30:00Z"), ZoneId.of("Asia/Shanghai"));
    private final CredentialResetTaskHandler handler = new CredentialResetTaskHandler(
            kubernetesAdapter,
            sqlExecutor,
            credentialRepository,
            auditRepository,
            generator,
            clusterCreateProperties(),
            clock);

    @Test
    void successPathUpdatesSqlBeforeSecretVerifiesNewCredentialAndWritesSuccessAudit() {
        handler.execute(context(task("task-success")));

        assertThat(sqlExecutor.calls)
                .containsExactly(
                        "update:old-runtime-password:ALTER_USER",
                        "update:old-runtime-password:ALTER_USER",
                        "query:new-runtime-password:SELECT 1",
                        "query:new-runtime-password:SELECT 1");
        assertThat(kubernetesAdapter.calls)
                .containsExactly("readSecret:ch-a-credentials", "applySecret:ch-a-credentials");
        assertThat(kubernetesAdapter.appliedSecretValue()).isEqualTo("new-runtime-password");
        assertThat(credentialRepository.transitions)
                .containsExactly("ACTIVE->RESETTING", "RESETTING->ACTIVE");
        assertThat(credentialRepository.lastResetUpdates).containsExactly("credential-a");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_SUCCEEDED,
                        CredentialAuditResult.SUCCEEDED));
        assertThat(serializedSteps())
                .contains("replicasUpdated")
                .contains("replicasVerified")
                .doesNotContain("old-runtime-password")
                .doesNotContain("new-runtime-password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("ALTER USER");
    }

    @Test
    void firstSqlFailureDoesNotWriteSecretAndReturnsCredentialToActiveWithFailedAudit() {
        sqlExecutor.failUpdateAtCall = 1;

        assertThatThrownBy(() -> handler.execute(context(task("task-sql-first-fail"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SQL_MUTATION_FAILED");

        assertThat(kubernetesAdapter.calls).containsExactly("readSecret:ch-a-credentials");
        assertThat(credentialRepository.transitions)
                .containsExactly("ACTIVE->RESETTING", "RESETTING->ACTIVE");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_FAILED,
                        CredentialAuditResult.FAILED,
                        "SQL_MUTATION_FAILED"));
    }

    @Test
    void sqlConfigUserReadonlyFailsSafelyWithoutSecretWriteOrOutOfSync() {
        sqlExecutor.updateFailure = ExternalSystemException.of(
                ExternalSystem.CLICKHOUSE,
                ExternalErrorType.FORBIDDEN,
                "configuration user cannot be modified");

        assertThatThrownBy(() -> handler.execute(context(task("task-readonly"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SQL_CONFIG_USER_READONLY");

        assertThat(kubernetesAdapter.calls).containsExactly("readSecret:ch-a-credentials");
        assertThat(credentialRepository.transitions)
                .containsExactly("ACTIVE->RESETTING", "RESETTING->ACTIVE");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_FAILED,
                        "SQL_CONFIG_USER_READONLY"));
    }

    @Test
    void partialSqlFailureWithRollbackFailureMarksOutOfSyncAndNeverWritesSecret() {
        sqlExecutor.failUpdateAtCall = 2;
        sqlExecutor.failRollback = true;

        assertThatThrownBy(() -> handler.execute(context(task("task-rollback-fail"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SQL_ROLLBACK_FAILED");

        assertThat(kubernetesAdapter.calls).containsExactly("readSecret:ch-a-credentials");
        assertThat(credentialRepository.transitions)
                .containsExactly("ACTIVE->RESETTING", "RESETTING->OUT_OF_SYNC");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_OUT_OF_SYNC,
                        CredentialAuditResult.FAILED,
                        "SQL_ROLLBACK_FAILED"));
    }

    @Test
    void secretApplyFailureRollsBackSqlAndLeavesCredentialActiveWhenRollbackSucceeds() {
        kubernetesAdapter.applyFailure = ExternalSystemException.of(
                ExternalSystem.KUBERNETES,
                ExternalErrorType.FORBIDDEN,
                "apply failed");

        assertThatThrownBy(() -> handler.execute(context(task("task-secret-apply-fail"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("K8S_APPLY_FAILED");

        assertThat(sqlExecutor.calls)
                .containsExactly(
                        "update:old-runtime-password:ALTER_USER",
                        "update:old-runtime-password:ALTER_USER",
                        "update:new-runtime-password:ALTER_USER",
                        "update:new-runtime-password:ALTER_USER");
        assertThat(credentialRepository.transitions)
                .containsExactly("ACTIVE->RESETTING", "RESETTING->ACTIVE");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_FAILED,
                        "K8S_APPLY_FAILED"));
    }

    @Test
    void verifyFailureMarksOutOfSyncAfterSecretWasWritten() {
        sqlExecutor.failQueryAtCall = 1;

        assertThatThrownBy(() -> handler.execute(context(task("task-verify-fail"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("VERIFY_FAILED");

        assertThat(kubernetesAdapter.calls)
                .containsExactly("readSecret:ch-a-credentials", "applySecret:ch-a-credentials");
        assertThat(credentialRepository.transitions)
                .containsExactly("ACTIVE->RESETTING", "RESETTING->OUT_OF_SYNC");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_OUT_OF_SYNC,
                        "VERIFY_FAILED"));
    }

    @Test
    void unexpectedVerifyRuntimeFailureStillMarksOutOfSyncAfterSecretWasWritten() {
        sqlExecutor.queryFailure = new IllegalArgumentException(
                "driver leaked password=runtime-password jdbc:clickhouse://admin:raw@host/default");

        assertThatThrownBy(() -> handler.execute(context(task("task-verify-runtime-fail"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("VERIFY_FAILED");

        assertThat(kubernetesAdapter.calls)
                .containsExactly("readSecret:ch-a-credentials", "applySecret:ch-a-credentials");
        assertThat(credentialRepository.transitions)
                .containsExactly("ACTIVE->RESETTING", "RESETTING->OUT_OF_SYNC");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_OUT_OF_SYNC,
                        CredentialAuditResult.FAILED,
                        "VERIFY_FAILED"));
        assertThat(serializedSteps())
                .doesNotContain("runtime-password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("admin:raw");
    }

    @Test
    void lifecycleReconcilerMovesOrphanResettingCredentialToOutOfSyncAfterOrphanTasksAreClosed() {
        credentialRepository.resettingCredentials = List.of(credential(CredentialStatus.RESETTING));
        taskRepository.activeByClusterId = Optional.empty();

        new CredentialResetLifecycleReconciler(
                        credentialRepository,
                        auditRepository,
                        taskRepository,
                        clock)
                .reconcile();

        assertThat(credentialRepository.transitions).containsExactly("RESETTING->OUT_OF_SYNC");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_OUT_OF_SYNC,
                        CredentialAuditResult.FAILED,
                        "ORPHAN_RESET_RECONCILED"));
    }

    private TaskExecutionContext context(OperationTask task) {
        stepRepository.stepsByTask.put(task.id(), steps(task.id()));
        return new TaskExecutionContext(task, stepRepository, new TaskStateMachine(), clock);
    }

    private OperationTask task(String taskId) {
        return new OperationTask(
                taskId,
                "cluster-a",
                OperationTaskType.CREDENTIAL_RESET,
                OperationTaskStatus.RUNNING,
                null,
                JSON.objectNode()
                        .put("clusterId", "cluster-a")
                        .put("clusterName", "ch-a")
                        .put("namespace", "analytics")
                        .put("username", "admin")
                        .put("credentialSecretName", "ch-a-credentials")
                        .put("credentialSecretKey", "password")
                        .put("replicas", 2),
                NOW.plusMinutes(10),
                NOW.minusMinutes(1),
                null,
                NOW.minusMinutes(2));
    }

    private List<OperationTaskStep> steps(String taskId) {
        List<String> codes = List.of(
                "READ_CURRENT_CREDENTIAL",
                "GENERATE_NEW_CREDENTIAL",
                "MARK_CREDENTIAL_RESETTING",
                "UPDATE_CLICKHOUSE_CREDENTIAL",
                "UPDATE_CREDENTIAL_SECRET",
                "VERIFY_NEW_CREDENTIAL",
                "WRITE_SUCCESS_AUDIT");
        List<OperationTaskStep> steps = new ArrayList<>();
        for (int index = 0; index < codes.size(); index++) {
            steps.add(new OperationTaskStep(
                    "step-" + index,
                    taskId,
                    index + 1,
                    codes.get(index),
                    codes.get(index),
                    OperationTaskStepStatus.PENDING,
                    null,
                    null,
                    null,
                    null,
                    null));
        }
        return steps;
    }

    private ClusterCreateProperties clusterCreateProperties() {
        ClusterCreateProperties properties = new ClusterCreateProperties();
        properties.setJdbcUrlTemplate("jdbc:clickhouse://{unitName}.{headlessService}.{namespace}:8123/default");
        return properties;
    }

    private String serializedSteps() {
        return stepRepository.stepsByTask.values().toString();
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
                NOW.minusHours(1),
                NOW.minusHours(1));
    }

    private static final class FixedGenerator extends ClusterSensitiveValueGenerator {
        private final String value;

        private FixedGenerator(String value) {
            this.value = value;
        }

        @Override
        public String generateInitialPassword() {
            return value;
        }
    }

    private final class FakeCredentialRepository extends CredentialRepository {
        private final List<String> transitions = new ArrayList<>();
        private final List<String> lastResetUpdates = new ArrayList<>();
        private List<Credential> resettingCredentials = List.of();

        private FakeCredentialRepository() {
            super(null);
        }

        @Override
        public Optional<Credential> findByClusterId(String clusterId) {
            return Optional.of(credential(CredentialStatus.ACTIVE));
        }

        @Override
        public List<Credential> findByStatus(CredentialStatus status) {
            return resettingCredentials;
        }

        @Override
        public boolean transitionStatus(
                String id,
                CredentialStatus expectedStatus,
                CredentialStatus targetStatus,
                LocalDateTime now) {
            transitions.add(expectedStatus + "->" + targetStatus);
            return true;
        }

        @Override
        public boolean markResetSucceeded(String id, LocalDateTime now) {
            lastResetUpdates.add(id);
            transitions.add("RESETTING->ACTIVE");
            return true;
        }
    }

    private static final class FakeAuditRepository extends CredentialAuditLogRepository {
        private final List<CredentialAuditLog> logs = new ArrayList<>();

        private FakeAuditRepository() {
            super(null);
        }

        @Override
        public void insert(CredentialAuditLog log) {
            logs.add(log);
        }
    }

    private static final class FakeOperationTaskRepository extends OperationTaskRepository {
        private Optional<OperationTask> activeByClusterId = Optional.empty();

        private FakeOperationTaskRepository() {
            super(null, null);
        }

        @Override
        public Optional<OperationTask> findActiveByClusterId(String clusterId) {
            return activeByClusterId;
        }
    }

    private final class FakeKubernetesAdapter implements KubernetesAdapter {
        private final List<String> calls = new ArrayList<>();
        private RuntimeException applyFailure;
        private KubernetesSecretApplyRequest lastApplyRequest;

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public Optional<KubernetesSecretValue> readSecretValue(KubernetesSecretReadRequest request) {
            calls.add("readSecret:" + request.name());
            return Optional.of(new KubernetesSecretValue("old-runtime-password", "rv-1"));
        }

        @Override
        public KubernetesOperationResult applySecret(KubernetesSecretApplyRequest request) {
            calls.add("applySecret:" + request.name());
            if (applyFailure != null) {
                throw applyFailure;
            }
            lastApplyRequest = request;
            return new KubernetesOperationResult(KubernetesOperationStatus.APPLIED, "Secret", request.namespace(), request.name());
        }

        private String appliedSecretValue() {
            return lastApplyRequest.stringData().get("password");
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
        public void close() {
        }
    }

    private static final class FakeClickHouseSqlExecutor implements ClickHouseSqlExecutor {
        private final List<String> calls = new ArrayList<>();
        private RuntimeException updateFailure;
        private RuntimeException queryFailure;
        private int failUpdateAtCall = -1;
        private int failQueryAtCall = -1;
        private boolean failRollback;
        private int updateCalls;
        private int queryCalls;

        @Override
        public List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText) {
            queryCalls++;
            calls.add("query:" + target.credential() + ":" + normalize(requestText));
            if (queryFailure != null) {
                throw queryFailure;
            }
            if (queryCalls == failQueryAtCall) {
                throw ExternalSystemException.of(ExternalSystem.CLICKHOUSE, ExternalErrorType.UNKNOWN, "verify failed");
            }
            return List.of(new ClickHouseRow(Map.of("1", 1)));
        }

        @Override
        public int update(ClickHouseConnectionTarget target, String requestText) {
            updateCalls++;
            calls.add("update:" + target.credential() + ":" + normalize(requestText));
            if (updateFailure != null) {
                throw updateFailure;
            }
            if (updateCalls == failUpdateAtCall) {
                throw ExternalSystemException.of(ExternalSystem.CLICKHOUSE, ExternalErrorType.UNKNOWN, "sql failed");
            }
            if (failRollback && "new-runtime-password".equals(target.credential())) {
                throw ExternalSystemException.of(ExternalSystem.CLICKHOUSE, ExternalErrorType.UNKNOWN, "rollback failed");
            }
            return 1;
        }

        private static String normalize(String requestText) {
            if (requestText.startsWith("ALTER USER")) {
                return "ALTER_USER";
            }
            return requestText;
        }
    }

    private static final class FakeStepRepository extends OperationTaskStepRepository {
        private final Map<String, List<OperationTaskStep>> stepsByTask = new LinkedHashMap<>();

        private FakeStepRepository() {
            super(null, null);
        }

        @Override
        public Optional<OperationTaskStep> findByTaskIdAndStepCode(String taskId, String stepCode) {
            return stepsByTask.getOrDefault(taskId, List.of()).stream()
                    .filter(step -> step.stepCode().equals(stepCode))
                    .findFirst();
        }

        @Override
        public boolean transitionStatus(
                String id,
                OperationTaskStepStatus expectedStatus,
                OperationTaskStepStatus targetStatus,
                String failureReason,
                JsonNode resultJson,
                LocalDateTime now) {
            for (Map.Entry<String, List<OperationTaskStep>> entry : stepsByTask.entrySet()) {
                List<OperationTaskStep> steps = new ArrayList<>(entry.getValue());
                for (int index = 0; index < steps.size(); index++) {
                    OperationTaskStep step = steps.get(index);
                    if (step.id().equals(id) && step.status() == expectedStatus) {
                        steps.set(index, new OperationTaskStep(
                                step.id(),
                                step.taskId(),
                                step.seq(),
                                step.stepCode(),
                                step.name(),
                                targetStatus,
                                failureReason,
                                step.target(),
                                resultJson,
                                targetStatus == OperationTaskStepStatus.RUNNING ? now : step.startedAt(),
                                targetStatus == OperationTaskStepStatus.RUNNING ? null : now));
                        stepsByTask.put(entry.getKey(), steps);
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
