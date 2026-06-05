package com.bsgai.clickhouseops.service.cluster.create;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.dto.cluster.create.ClusterCreateResponse;
import com.bsgai.clickhouseops.dto.cluster.create.CreateClusterRequest;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class ClusterCreateCommandServiceContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-05T04:00:00Z"),
            ZoneId.of("Asia/Shanghai"));

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeCredentialRepository credentialRepository = new FakeCredentialRepository();
    private final FakeResourceRepository resourceRepository = new FakeResourceRepository();
    private final FakePreflightService preflightService = new FakePreflightService();
    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final FakeTaskCommandService taskCommandService = new FakeTaskCommandService();
    private final ClusterCreateProperties properties = properties();
    private final ClusterCreateCommandService service = new ClusterCreateCommandService(
            new ClusterCreatePlanner(() -> "cluster-create"),
            preflightService,
            clusterRepository,
            credentialRepository,
            resourceRepository,
            taskRepository,
            taskCommandService,
            properties,
            CLOCK);

    @Test
    void createPersistsClusterResourcesAndCreateTaskFromPlanningContract() {
        ClusterCreateResponse response = service.create(request(null));

        assertThat(response).isEqualTo(new ClusterCreateResponse("cluster-create", "task-create", "PENDING"));
        assertThat(clusterRepository.inserted).singleElement().satisfies(cluster -> {
            assertThat(cluster.id()).isEqualTo("cluster-create");
            assertThat(cluster.name()).isEqualTo("ch-prod");
            assertThat(cluster.namespace()).isEqualTo("analytics");
            assertThat(cluster.lifecyclePhase()).isEqualTo(ClusterLifecyclePhase.CREATING);
            assertThat(cluster.chVersion()).isEqualTo("26.3.9.8");
            assertThat(cluster.chReplicas()).isEqualTo(2);
            assertThat(cluster.keeperReplicas()).isEqualTo(3);
            assertThat(cluster.monitoringEnabled()).isTrue();
        });
        assertThat(resourceRepository.inserted)
                .extracting(resource -> resource.kind() + ":" + resource.component().databaseValue() + ":" + resource.name())
                .containsExactly(
                        "UnitSet:keeper:ch-prod-keeper",
                        "UnitSet:clickhouse:ch-prod-clickhouse",
                        "Secret:cluster:ch-prod-credentials",
                        "Secret:cluster:ch-prod-agent-aes",
                        "ConfigMap:cluster:ch-prod-clickhouse-config-template");
        assertThat(credentialRepository.inserted).singleElement().satisfies(credential -> {
            assertThat(credential.clusterId()).isEqualTo("cluster-create");
            assertThat(credential.username()).isEqualTo("admin");
            assertThat(credential.secretNamespace()).isEqualTo("analytics");
            assertThat(credential.secretName()).isEqualTo("ch-prod-credentials");
            assertThat(credential.secretKey()).isEqualTo("password");
            assertThat(credential.status()).isEqualTo(CredentialStatus.ACTIVE);
            assertThat(credential.lastViewedAt()).isNull();
            assertThat(credential.lastCopiedAt()).isNull();
            assertThat(credential.lastResetAt()).isNull();
        });
        assertThat(taskCommandService.lastType).isEqualTo(OperationTaskType.CREATE);
        assertThat(taskCommandService.lastTimeout).isEqualTo(Duration.ofMinutes(60));
        assertThat(taskCommandService.lastSteps)
                .extracting(TaskStepPlan::stepCode)
                .containsExactly(
                        "WRITE_RUNTIME_SECRETS",
                        "CREATE_KEEPER_UNITSET",
                        "WAIT_KEEPER_READY",
                        "APPLY_CLICKHOUSE_CONFIG_TEMPLATE",
                        "CREATE_CLICKHOUSE_UNITSET",
                        "WAIT_CLICKHOUSE_READY",
                        "VERIFY_CLICKHOUSE_CREDENTIAL",
                        "MARK_CLUSTER_RUNNING");
        assertThat(taskCommandService.lastParams.toString())
                .contains("\"clusterId\":\"cluster-create\"")
                .contains("\"monitoringEnabled\":true")
                .doesNotContain("password")
                .doesNotContain("secret")
                .doesNotContain("jdbc")
                .doesNotContain("SQL")
                .doesNotContain("manifest");
    }

    @Test
    void preflightFailuresMapToBusinessErrorsBeforeDbWrites() {
        preflightService.result = ClusterCreatePreflightResult.failed(
                ClusterCreatePreflightFailureReason.NAMESPACE_NOT_FOUND,
                null,
                "Namespace does not exist.");

        assertThatThrownBy(() -> service.create(request(true)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.KUBERNETES_NAMESPACE_NOT_FOUND));

        assertThat(clusterRepository.inserted).isEmpty();
        assertThat(credentialRepository.inserted).isEmpty();
        assertThat(resourceRepository.inserted).isEmpty();
        assertThat(taskCommandService.lastParams).isNull();
    }

    @Test
    void activeNameDbGuardCollisionMapsToClusterNameConflictWithoutLeakingSql() {
        clusterRepository.insertFailure = new DataIntegrityViolationException("Duplicate entry active_cluster_name_guard");

        assertThatThrownBy(() -> service.create(request(false)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.CLUSTER_NAME_CONFLICT));

        assertThat(resourceRepository.inserted).isEmpty();
        assertThat(credentialRepository.inserted).isEmpty();
        assertThat(taskCommandService.lastParams).isNull();
    }

    @Test
    void duplicateActiveCreateReturnsExistingTaskWithoutPreflightOrWrites() {
        clusterRepository.activeByName = Optional.of(activeCluster("cluster-existing", ClusterLifecyclePhase.CREATING));
        taskRepository.activeByClusterId = Optional.of(activeTask("task-existing", "cluster-existing", OperationTaskType.CREATE));

        ClusterCreateResponse response = service.create(request(true));

        assertThat(response).isEqualTo(new ClusterCreateResponse("cluster-existing", "task-existing", "PENDING"));
        assertThat(preflightService.calls).isZero();
        assertThat(clusterRepository.inserted).isEmpty();
        assertThat(credentialRepository.inserted).isEmpty();
        assertThat(resourceRepository.inserted).isEmpty();
        assertThat(taskCommandService.lastParams).isNull();
    }

    @Test
    void activeClusterWithDifferentActiveTaskReturnsActiveTaskConflict() {
        clusterRepository.activeByName = Optional.of(activeCluster("cluster-existing", ClusterLifecyclePhase.CREATING));
        taskRepository.activeByClusterId = Optional.of(activeTask(
                "task-delete",
                "cluster-existing",
                OperationTaskType.DELETE));

        assertThatThrownBy(() -> service.create(request(true)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVE_TASK_CONFLICT));

        assertThat(preflightService.calls).isZero();
        assertThat(clusterRepository.inserted).isEmpty();
        assertThat(credentialRepository.inserted).isEmpty();
        assertThat(resourceRepository.inserted).isEmpty();
        assertThat(taskCommandService.lastParams).isNull();
    }

    private static ClusterCreateProperties properties() {
        ClusterCreateProperties properties = new ClusterCreateProperties();
        properties.setTaskTimeout(Duration.ofMinutes(60));
        properties.setPackageNamespace("upm-system");
        return properties;
    }

    private static CreateClusterRequest request(Boolean monitoringEnabled) {
        return new CreateClusterRequest(
                "ch-prod",
                "analytics",
                2,
                "500m",
                "2Gi",
                "100Gi",
                "standard",
                monitoringEnabled);
    }

    private static Cluster activeCluster(String id, ClusterLifecyclePhase phase) {
        return new Cluster(
                id,
                "ch-prod",
                "analytics",
                "26.3.9.8",
                2,
                3,
                "500m",
                "2Gi",
                "100Gi",
                "standard",
                true,
                phase,
                LocalDateTime.of(2026, 6, 5, 20, 0),
                LocalDateTime.of(2026, 6, 5, 20, 0),
                null);
    }

    private static OperationTask activeTask(String id, String clusterId, OperationTaskType type) {
        return new OperationTask(
                id,
                clusterId,
                type,
                OperationTaskStatus.PENDING,
                null,
                JSON.objectNode(),
                LocalDateTime.of(2026, 6, 5, 21, 0),
                null,
                null,
                LocalDateTime.of(2026, 6, 5, 20, 0));
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private final List<Cluster> inserted = new ArrayList<>();
        private RuntimeException insertFailure;

        private FakeClusterRepository() {
            super(null);
        }

        @Override
        public Optional<Cluster> findActiveByName(String namespace, String name) {
            return activeByName;
        }

        @Override
        public void insert(Cluster cluster) {
            if (insertFailure != null) {
                throw insertFailure;
            }
            inserted.add(cluster);
        }

        private Optional<Cluster> activeByName = Optional.empty();
    }

    private static final class FakeCredentialRepository extends CredentialRepository {
        private final List<Credential> inserted = new ArrayList<>();

        private FakeCredentialRepository() {
            super(null);
        }

        @Override
        public void insert(Credential credential) {
            inserted.add(credential);
        }
    }

    private static final class FakeResourceRepository extends ClusterResourceRepository {
        private final List<ClusterResource> inserted = new ArrayList<>();

        private FakeResourceRepository() {
            super(null);
        }

        @Override
        public void insert(ClusterResource resource) {
            inserted.add(resource);
        }
    }

    private static final class FakePreflightService extends ClusterCreatePreflightService {
        private ClusterCreatePreflightResult result = ClusterCreatePreflightResult.passed();
        private int calls;

        private FakePreflightService() {
            super(null, null, null);
        }

        @Override
        public ClusterCreatePreflightResult preflight(ClusterCreateCommand command) {
            calls++;
            return result;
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
        private Duration lastTimeout;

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
            lastTimeout = timeout;
            return new OperationTask(
                    "task-create",
                    clusterId,
                    type,
                    OperationTaskStatus.PENDING,
                    null,
                    params,
                    LocalDateTime.of(2026, 6, 5, 21, 0),
                    null,
                    null,
                    LocalDateTime.of(2026, 6, 5, 20, 0));
        }

        @Override
        public OperationTask createTask(
                String clusterId,
                OperationTaskType type,
                JsonNode params,
                List<TaskStepPlan> plannedSteps) {
            return createTask(clusterId, type, params, plannedSteps, Duration.ofMinutes(30));
        }
    }
}
