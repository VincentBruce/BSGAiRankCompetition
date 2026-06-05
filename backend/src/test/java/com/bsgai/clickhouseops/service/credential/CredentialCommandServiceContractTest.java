package com.bsgai.clickhouseops.service.credential;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.dto.credential.CredentialResetResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialViewResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialAuditAction;
import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;
import com.bsgai.clickhouseops.model.credential.CredentialAuditResult;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialAuditLogRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class CredentialCommandServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-05T02:30:00Z"),
            ZoneId.of("Asia/Shanghai"));

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeCredentialRepository credentialRepository = new FakeCredentialRepository();
    private final FakeAuditRepository auditRepository = new FakeAuditRepository();
    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final FakeTaskCommandService taskCommandService = new FakeTaskCommandService();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter();
    private final CredentialCommandService service = new CredentialCommandService(
            clusterRepository,
            credentialRepository,
            auditRepository,
            taskRepository,
            taskCommandService,
            kubernetesAdapter,
            new CredentialResetPlanner(clusterCreateProperties()),
            CLOCK);

    @Test
    void viewReadsSecretOnlyForRunningActiveCredentialAndWritesSuccessAuditAndTimestamp() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        credentialRepository.byClusterId = Optional.of(credential(CredentialStatus.ACTIVE));
        kubernetesAdapter.value = Optional.of(new KubernetesSecretValue("runtime-password", "rv-1"));

        CredentialViewResponse response = service.view("cluster-a");

        assertThat(response).isEqualTo(new CredentialViewResponse("cluster-a", "admin", "ACTIVE", "runtime-password"));
        assertThat(kubernetesAdapter.lastReadRequest)
                .isEqualTo(new KubernetesSecretReadRequest("analytics", "ch-a-credentials", "password", "cluster-a"));
        assertThat(credentialRepository.lastViewedUpdates).containsExactly("credential-a");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.VIEW,
                        CredentialAuditResult.SUCCEEDED));
        assertThat(auditRepository.logs.toString()).doesNotContain("runtime-password");
    }

    @Test
    void copyUsesCopyAuditAndLastCopiedAtWhileSharingViewResponseContract() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        credentialRepository.byClusterId = Optional.of(credential(CredentialStatus.ACTIVE));
        kubernetesAdapter.value = Optional.of(new KubernetesSecretValue("runtime-password", "rv-1"));

        CredentialViewResponse response = service.copy("cluster-a");

        assertThat(response.password()).isEqualTo("runtime-password");
        assertThat(credentialRepository.lastCopiedUpdates).containsExactly("credential-a");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.COPY,
                        CredentialAuditResult.SUCCEEDED));
    }

    @Test
    void viewFailureWritesFailureAuditWithoutLeakingRawExternalMessage() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        credentialRepository.byClusterId = Optional.of(credential(CredentialStatus.ACTIVE));
        kubernetesAdapter.failure = ExternalSystemException.of(
                ExternalSystem.KUBERNETES,
                ExternalErrorType.FORBIDDEN,
                "forbidden Secret data password=runtime-password");

        assertThatThrownBy(() -> service.view("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.KUBERNETES_RESOURCE_READ_FAILED));

        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.VIEW,
                        CredentialAuditResult.FAILED,
                        "K8S_READ_FAILED"));
        assertThat(auditRepository.logs.toString())
                .doesNotContain("runtime-password")
                .doesNotContain("Secret data");
    }

    @Test
    void stateConflictsAndMissingCredentialUseConfirmedErrorCodesAndFailureAudit() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.CREATING));

        assertThatThrownBy(() -> service.view("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CREDENTIAL_STATE_CONFLICT));
        assertThat(auditRepository.logs).extracting(CredentialAuditLog::result)
                .containsExactly(CredentialAuditResult.FAILED);

        auditRepository.logs.clear();
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        credentialRepository.byClusterId = Optional.empty();

        assertThatThrownBy(() -> service.view("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CREDENTIAL_NOT_FOUND));
        assertThat(auditRepository.logs).extracting(CredentialAuditLog::message)
                .containsExactly("CREDENTIAL_NOT_FOUND");
    }

    @Test
    void outOfSyncAndActiveResetTaskRejectViewCopyReset() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        credentialRepository.byClusterId = Optional.of(credential(CredentialStatus.OUT_OF_SYNC));

        assertThatThrownBy(() -> service.view("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CREDENTIAL_STATE_CONFLICT));
        assertThatThrownBy(() -> service.reset("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CREDENTIAL_STATE_CONFLICT));

        credentialRepository.byClusterId = Optional.of(credential(CredentialStatus.ACTIVE));
        taskRepository.activeByClusterId = Optional.of(task("task-reset", OperationTaskType.CREDENTIAL_RESET));
        assertThatThrownBy(() -> service.copy("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CREDENTIAL_STATE_CONFLICT));
    }

    @Test
    void resetSubmitsCredentialResetTaskWithSafeParamsAndSameTypeIdempotency() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        credentialRepository.byClusterId = Optional.of(credential(CredentialStatus.ACTIVE));

        CredentialResetResponse response = service.reset("cluster-a");

        assertThat(response).isEqualTo(new CredentialResetResponse("task-created", "CREDENTIAL_RESET", "PENDING"));
        assertThat(taskCommandService.lastType).isEqualTo(OperationTaskType.CREDENTIAL_RESET);
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::stepCode)
                .containsExactly(
                        "READ_CURRENT_CREDENTIAL",
                        "GENERATE_NEW_CREDENTIAL",
                        "MARK_CREDENTIAL_RESETTING",
                        "UPDATE_CLICKHOUSE_CREDENTIAL",
                        "UPDATE_CREDENTIAL_SECRET",
                        "VERIFY_NEW_CREDENTIAL",
                        "WRITE_SUCCESS_AUDIT");
        assertThat(taskCommandService.lastParams.toString())
                .contains("\"clusterId\":\"cluster-a\"")
                .contains("\"clusterName\":\"ch-a\"")
                .contains("\"namespace\":\"analytics\"")
                .contains("\"username\":\"admin\"")
                .contains("\"credentialSecretName\":\"ch-a-credentials\"")
                .contains("\"credentialSecretKey\":\"password\"")
                .contains("\"replicas\":2")
                .doesNotContain("old-runtime-password")
                .doesNotContain("new-runtime-password")
                .doesNotContain("passwordHash")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("ALTER USER");
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_REQUESTED,
                        CredentialAuditResult.SUCCEEDED));

        taskRepository.activeByClusterId = Optional.of(task("task-existing", OperationTaskType.CREDENTIAL_RESET));
        CredentialResetResponse existing = service.reset("cluster-a");
        assertThat(existing.taskId()).isEqualTo("task-existing");
    }

    @Test
    void activeDifferentTypeTaskRejectsResetWith409101AndFailureAudit() {
        clusterRepository.activeById = Optional.of(cluster(ClusterLifecyclePhase.RUNNING));
        credentialRepository.byClusterId = Optional.of(credential(CredentialStatus.ACTIVE));
        taskRepository.activeByClusterId = Optional.of(task("task-delete", OperationTaskType.DELETE));

        assertThatThrownBy(() -> service.reset("cluster-a"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVE_TASK_CONFLICT));

        assertThat(taskCommandService.lastParams).isNull();
        assertThat(auditRepository.logs)
                .extracting(CredentialAuditLog::action, CredentialAuditLog::result, CredentialAuditLog::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        CredentialAuditAction.RESET_REQUESTED,
                        CredentialAuditResult.FAILED,
                        "ACTIVE_TASK_CONFLICT"));
    }

    private ClusterCreateProperties clusterCreateProperties() {
        ClusterCreateProperties properties = new ClusterCreateProperties();
        properties.setJdbcUrlTemplate("jdbc:clickhouse://{unitName}.{headlessService}.{namespace}:8123/default");
        return properties;
    }

    private Cluster cluster(ClusterLifecyclePhase phase) {
        return new Cluster(
                "cluster-a",
                "ch-a",
                "analytics",
                "26.3.9.8",
                2,
                3,
                "2",
                "4Gi",
                "100Gi",
                null,
                true,
                phase,
                LocalDateTime.of(2026, 6, 5, 10, 0),
                LocalDateTime.of(2026, 6, 5, 10, 0),
                null);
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
                LocalDateTime.of(2026, 6, 5, 10, 0),
                LocalDateTime.of(2026, 6, 5, 10, 0));
    }

    private OperationTask task(String id, OperationTaskType type) {
        return new OperationTask(
                id,
                "cluster-a",
                type,
                OperationTaskStatus.PENDING,
                null,
                JSON.objectNode(),
                LocalDateTime.of(2026, 6, 5, 11, 0),
                null,
                null,
                LocalDateTime.of(2026, 6, 5, 10, 0));
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private Optional<Cluster> activeById = Optional.empty();

        private FakeClusterRepository() {
            super(null);
        }

        @Override
        public Optional<Cluster> findActiveById(String id) {
            return activeById;
        }
    }

    private static final class FakeCredentialRepository extends CredentialRepository {
        private Optional<Credential> byClusterId = Optional.empty();
        private final List<String> lastViewedUpdates = new ArrayList<>();
        private final List<String> lastCopiedUpdates = new ArrayList<>();

        private FakeCredentialRepository() {
            super(null);
        }

        @Override
        public Optional<Credential> findByClusterId(String clusterId) {
            return byClusterId;
        }

        @Override
        public boolean updateLastViewedAt(String id, LocalDateTime now) {
            lastViewedUpdates.add(id);
            return true;
        }

        @Override
        public boolean updateLastCopiedAt(String id, LocalDateTime now) {
            lastCopiedUpdates.add(id);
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

    private static final class FakeTaskRepository extends OperationTaskRepository {
        private Optional<OperationTask> activeByClusterId = Optional.empty();

        private FakeTaskRepository() {
            super(null, null);
        }

        @Override
        public Optional<OperationTask> findActiveByClusterId(String clusterId) {
            return activeByClusterId;
        }
    }

    private static final class FakeTaskCommandService extends TaskCommandService {
        private OperationTaskType lastType;
        private JsonNode lastParams;
        private List<TaskStepPlan> lastSteps = List.of();

        private FakeTaskCommandService() {
            super(null, null, null, null, null);
        }

        @Override
        public OperationTask createTask(
                String clusterId,
                OperationTaskType type,
                JsonNode params,
                List<TaskStepPlan> plannedSteps,
                Duration timeout) {
            lastType = type;
            lastParams = params;
            lastSteps = List.copyOf(plannedSteps);
            return new OperationTask(
                    "task-created",
                    clusterId,
                    type,
                    OperationTaskStatus.PENDING,
                    null,
                    params,
                    LocalDateTime.of(2026, 6, 5, 11, 0),
                    null,
                    null,
                    LocalDateTime.of(2026, 6, 5, 10, 0));
        }
    }

    private static final class FakeKubernetesAdapter implements KubernetesAdapter {
        private Optional<KubernetesSecretValue> value = Optional.empty();
        private RuntimeException failure;
        private KubernetesSecretReadRequest lastReadRequest;

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public Optional<KubernetesSecretValue> readSecretValue(KubernetesSecretReadRequest request) {
            lastReadRequest = request;
            if (failure != null) {
                throw failure;
            }
            return value;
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
}
