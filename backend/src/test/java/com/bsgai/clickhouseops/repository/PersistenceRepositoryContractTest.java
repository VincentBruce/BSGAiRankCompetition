package com.bsgai.clickhouseops.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskPage;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import com.bsgai.clickhouseops.support.MySqlContainerSupport;
import com.bsgai.clickhouseops.task.OrphanTaskReconciler;
import com.bsgai.clickhouseops.task.TaskStateMachine;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PersistenceRepositoryContractTest extends MySqlContainerSupport {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    @Autowired
    private ClusterRepository clusterRepository;

    @Autowired
    private ClusterResourceRepository clusterResourceRepository;

    @Autowired
    private OperationTaskRepository operationTaskRepository;

    @Autowired
    private OperationTaskStepRepository operationTaskStepRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void clusterPersistsFieldsAndEnforcesActiveNameAndLifecycleConstraints() {
        Cluster cluster = cluster("cluster-a", "prod", "analytics");

        clusterRepository.insert(cluster);

        assertThat(clusterRepository.findById(cluster.id())).hasValue(cluster);
        assertThat(clusterRepository.findActiveByName(cluster.namespace(), cluster.name())).hasValue(cluster);
        assertThatThrownBy(() -> clusterRepository.insert(cluster("cluster-b", "prod", "analytics")))
                .isInstanceOf(DataAccessException.class);

        LocalDateTime deletedAt = at(10);
        clusterRepository.softDelete(cluster.id(), deletedAt);

        Cluster replacement = cluster("cluster-c", "prod", "analytics");
        clusterRepository.insert(replacement);
        assertThat(clusterRepository.findActiveByName("prod", "analytics")).hasValue(replacement);

        assertThatThrownBy(() -> clusterRepository.insert(cluster("cluster-d", "qa", "bad-replicas", 4, 3)))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> clusterRepository.insert(cluster("cluster-e", "qa", "bad-keeper", 2, 2)))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(this::insertDeletedClusterWithoutDeletedAt)
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void clusterResourcePersistsThroughRepositoryAndRejectsInvalidParents() {
        Cluster cluster = cluster("cluster-resource-parent", "prod", uniqueName("resource-parent"));
        clusterRepository.insert(cluster);

        ClusterResource clickhouse = resource("resource-a", cluster.id(), ClusterResourceComponent.CLICKHOUSE);
        ClusterResource keeper = resource("resource-b", cluster.id(), ClusterResourceComponent.KEEPER);
        ClusterResource clusterLevel = resource("resource-c", cluster.id(), ClusterResourceComponent.CLUSTER);
        ClusterResource componentless = resource("resource-d", cluster.id(), null);

        clusterResourceRepository.insert(clickhouse);
        clusterResourceRepository.insert(keeper);
        clusterResourceRepository.insert(clusterLevel);
        clusterResourceRepository.insert(componentless);

        assertThat(clusterResourceRepository.findByClusterId(cluster.id()))
                .containsExactly(clickhouse, keeper, clusterLevel, componentless);
        assertThatThrownBy(() -> clusterResourceRepository.insert(resource("resource-missing", "missing-cluster", null)))
                .isInstanceOf(RepositoryIntegrityException.class);

        clusterRepository.softDelete(cluster.id(), at(20));
        assertThatThrownBy(() -> clusterResourceRepository.insert(resource("resource-deleted", cluster.id(), null)))
                .isInstanceOf(RepositoryIntegrityException.class);
    }

    @Test
    void operationTaskPersistsJsonAndEnforcesActiveTaskGuard() {
        Cluster cluster = cluster("cluster-task-parent", "prod", uniqueName("task-parent"));
        clusterRepository.insert(cluster);

        OperationTask first = task("task-a", cluster.id(), OperationTaskStatus.PENDING, params(2));
        operationTaskRepository.insert(first);

        assertThat(operationTaskRepository.findById(first.id())).hasValueSatisfying(actual -> {
            assertThat(actual.params()).isEqualTo(params(2));
            assertThat(actual.params().isObject()).isTrue();
        });
        assertThat(operationTaskRepository.findActiveByClusterId(cluster.id())).hasValue(first);
        assertThatThrownBy(() -> operationTaskRepository.insert(task("task-b", cluster.id(), OperationTaskStatus.RUNNING, params(3))))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(operationTaskRepository.transitionStatus(
                first.id(), OperationTaskStatus.PENDING, OperationTaskStatus.FAILED, "create failed", at(30)))
                .isTrue();

        OperationTask second = task("task-c", cluster.id(), OperationTaskStatus.PENDING, params(3));
        operationTaskRepository.insert(second);
        assertThat(operationTaskRepository.findActiveByClusterId(cluster.id())).hasValue(second);

        assertThatThrownBy(() -> operationTaskRepository.insert(task("task-missing", "missing-cluster", OperationTaskStatus.PENDING, params(2))))
                .isInstanceOf(RepositoryIntegrityException.class);

        clusterRepository.softDelete(cluster.id(), at(40));
        assertThatThrownBy(() -> operationTaskRepository.insert(task("task-deleted", cluster.id(), OperationTaskStatus.PENDING, params(2))))
                .isInstanceOf(RepositoryIntegrityException.class);
    }

    @Test
    void operationTaskRepositoryDoesNotExposeUnguardedStatusUpdate() {
        assertThat(OperationTaskRepository.class.getDeclaredMethods())
                .extracting(Method::getName)
                .doesNotContain("updateStatus");
    }

    @Test
    void operationTaskRejectsSensitiveParamsAndFailureReasons() {
        Cluster cluster = cluster("cluster-sensitive-task-parent", "prod", uniqueName("sensitive-task-parent"));
        clusterRepository.insert(cluster);

        assertThatThrownBy(() -> operationTaskRepository.insert(task(
                        "task-sensitive-password",
                        cluster.id(),
                        OperationTaskStatus.PENDING,
                        sensitiveJson("password"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> operationTaskRepository.insert(task(
                        "task-sensitive-secret",
                        cluster.id(),
                        OperationTaskStatus.PENDING,
                        sensitiveJson("secret"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> operationTaskRepository.insert(task(
                        "task-stack-frame",
                        cluster.id(),
                        OperationTaskStatus.FAILED,
                        params(2),
                        "failed\n    at com.example.TaskRunner.run(TaskRunner.java:42)")))
                .isInstanceOf(IllegalArgumentException.class);
        String keyMarker = "BEGIN " + "PRIVATE KEY";
        assertThatThrownBy(() -> operationTaskRepository.insert(task(
                        "task-private-key",
                        cluster.id(),
                        OperationTaskStatus.FAILED,
                        params(2),
                        """
                        -----%s-----
                        raw-key-material
                        -----END PRIVATE KEY-----
                        """.formatted(keyMarker))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void operationTaskStepPersistsJsonOrdersBySequenceAndRejectsInvalidParents() {
        Cluster cluster = cluster("cluster-step-parent", "prod", uniqueName("step-parent"));
        clusterRepository.insert(cluster);
        OperationTask task = task("task-step-parent", cluster.id(), OperationTaskStatus.PENDING, params(2));
        operationTaskRepository.insert(task);

        OperationTaskStep second = step("step-b", task.id(), 2, result("keeper-ready"));
        OperationTaskStep first = step("step-a", task.id(), 1, result("clickhouse-ready"));

        operationTaskStepRepository.insert(second);
        operationTaskStepRepository.insert(first);

        assertThat(operationTaskStepRepository.findByTaskId(task.id()))
                .containsExactly(first, second)
                .allSatisfy(actual -> assertThat(actual.resultJson().isObject()).isTrue());
        assertThatThrownBy(() -> operationTaskStepRepository.insert(step("step-duplicate", task.id(), 1, result("duplicate"))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> operationTaskStepRepository.insert(step("step-missing", "missing-task", 1, result("missing"))))
                .isInstanceOf(RepositoryIntegrityException.class);
    }

    @Test
    void operationTaskStepRejectsSensitiveResultsAndFailureReasons() {
        Cluster cluster = cluster("cluster-sensitive-step-parent", "prod", uniqueName("sensitive-step-parent"));
        clusterRepository.insert(cluster);
        OperationTask task = task("task-sensitive-step-parent", cluster.id(), OperationTaskStatus.PENDING, params(2));
        operationTaskRepository.insert(task);

        assertThatThrownBy(() -> operationTaskStepRepository.insert(
                        step("step-sensitive-token", task.id(), 1, sensitiveJson("token"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> operationTaskStepRepository.insert(
                        step("step-sensitive-kubeconfig", task.id(), 2, sensitiveJson("kubeconfig"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> operationTaskStepRepository.insert(step(
                        "step-stack-frame",
                        task.id(),
                        3,
                        result("failed"),
                        "failed\n    at com.example.StepRunner.run(StepRunner.java:42)")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void schemaUsesGeneratedGuardsDatetimeMillisAndNoPhysicalForeignKeys() {
        assertThat(generatedColumnExtra("clusters", "active_name_guard")).containsIgnoringCase("stored generated");
        assertThat(generatedColumnExtra("operation_tasks", "active_task_guard")).containsIgnoringCase("stored generated");
        assertThat(datetimePrecisions()).containsOnly(3);
        assertThat(foreignKeyCount()).isZero();
    }

    @Test
    void schemaRejectsInvalidEnumValues() {
        assertThatThrownBy(() -> insertClusterWithLifecycle("BROKEN"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertClusterResourceWithComponent("broken"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertOperationTaskWithTypeAndStatus("BROKEN", "PENDING"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertOperationTaskWithTypeAndStatus("CREATE", "BROKEN"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertOperationTaskStepWithStatus("BROKEN"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void clusterReadQueriesPageActiveClustersByKeywordPhaseAndActiveId() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster running = cluster(
                "cluster-read-running-" + suffix,
                "analytics-" + suffix,
                "ch-running-" + suffix,
                2,
                3,
                ClusterLifecyclePhase.RUNNING);
        Cluster failed = cluster(
                "cluster-read-failed-" + suffix,
                "archive-" + suffix,
                "ch-failed-" + suffix,
                2,
                3,
                ClusterLifecyclePhase.CREATE_FAILED);
        Cluster deleted = cluster(
                "cluster-read-deleted-" + suffix,
                "analytics-" + suffix,
                "ch-deleted-" + suffix,
                2,
                3,
                ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(running);
        clusterRepository.insert(failed);
        clusterRepository.insert(deleted);
        clusterRepository.softDelete(deleted.id(), at(50));

        assertThat(clusterRepository.findActivePage(suffix, null, 1, 20).items())
                .extracting(Cluster::id)
                .contains(running.id(), failed.id())
                .doesNotContain(deleted.id());
        assertThat(clusterRepository.findActivePage("archive-" + suffix, null, 1, 20).items())
                .extracting(Cluster::id)
                .containsExactly(failed.id());
        assertThat(clusterRepository.findActivePage(suffix, ClusterLifecyclePhase.RUNNING, 1, 20).items())
                .extracting(Cluster::id)
                .containsExactly(running.id());
        assertThat(clusterRepository.findActiveById(running.id())).hasValue(running);
        assertThat(clusterRepository.findActiveById(deleted.id())).isEmpty();
    }

    @Test
    void clusterExpectedReplicasUpdateIsGuardedByIdLifecycleDeletedAndCurrentReplicaCount() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster runningTwo = cluster(
                "cluster-scale-running-" + suffix,
                "analytics-" + suffix,
                "ch-scale-running-" + suffix,
                2,
                3,
                ClusterLifecyclePhase.RUNNING);
        Cluster runningThree = cluster(
                "cluster-scale-already-three-" + suffix,
                "analytics-" + suffix,
                "ch-scale-already-three-" + suffix,
                3,
                3,
                ClusterLifecyclePhase.RUNNING);
        Cluster failedTwo = cluster(
                "cluster-scale-failed-" + suffix,
                "analytics-" + suffix,
                "ch-scale-failed-" + suffix,
                2,
                3,
                ClusterLifecyclePhase.CREATE_FAILED);
        Cluster deletedTwo = cluster(
                "cluster-scale-deleted-" + suffix,
                "analytics-" + suffix,
                "ch-scale-deleted-" + suffix,
                2,
                3,
                ClusterLifecyclePhase.RUNNING);
        List.of(runningTwo, runningThree, failedTwo, deletedTwo).forEach(clusterRepository::insert);
        clusterRepository.softDelete(deletedTwo.id(), at(70));

        assertThat(clusterRepository.markClickHouseReplicas(
                        runningTwo.id(),
                        ClusterLifecyclePhase.RUNNING,
                        2,
                        3,
                        at(71)))
                .isTrue();
        assertThat(clusterRepository.findActiveById(runningTwo.id()).orElseThrow().chReplicas()).isEqualTo(3);

        assertThat(clusterRepository.markClickHouseReplicas(
                        runningTwo.id(),
                        ClusterLifecyclePhase.RUNNING,
                        2,
                        3,
                        at(72)))
                .isFalse();
        assertThat(clusterRepository.markClickHouseReplicas(
                        runningThree.id(),
                        ClusterLifecyclePhase.RUNNING,
                        2,
                        3,
                        at(73)))
                .isFalse();
        assertThat(clusterRepository.markClickHouseReplicas(
                        failedTwo.id(),
                        ClusterLifecyclePhase.RUNNING,
                        2,
                        3,
                        at(74)))
                .isFalse();
        assertThat(clusterRepository.markClickHouseReplicas(
                        deletedTwo.id(),
                        ClusterLifecyclePhase.RUNNING,
                        2,
                        3,
                        at(75)))
                .isFalse();
    }

    @Test
    void clusterReadRepositoriesReturnTopLevelResourcesAndLatestTaskForCurrentPage() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster cluster = cluster(
                "cluster-read-relations-" + suffix,
                "analytics-" + suffix,
                "ch-relations-" + suffix,
                2,
                3,
                ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(cluster);
        ClusterResource clickhouse = resource(
                "resource-read-clickhouse-" + suffix,
                cluster.id(),
                ClusterResourceComponent.CLICKHOUSE);
        ClusterResource keeper = resource(
                "resource-read-keeper-" + suffix,
                cluster.id(),
                ClusterResourceComponent.KEEPER);
        clusterResourceRepository.insert(clickhouse);
        clusterResourceRepository.insert(keeper);

        OperationTask oldTask = task(
                "task-read-old-" + suffix,
                cluster.id(),
                OperationTaskStatus.SUCCEEDED,
                params(2),
                null,
                OperationTaskType.CREATE,
                at(2));
        OperationTask latestTask = task(
                "task-read-new-" + suffix,
                cluster.id(),
                OperationTaskStatus.FAILED,
                params(3),
                "failed safely",
                OperationTaskType.HEALTH_DIAGNOSIS,
                at(5));
        operationTaskRepository.insert(oldTask);
        operationTaskRepository.insert(latestTask);

        assertThat(clusterResourceRepository.findByClusterIds(List.of(cluster.id())))
                .containsEntry(cluster.id(), List.of(clickhouse, keeper));
        assertThat(operationTaskRepository.findLatestByClusterId(cluster.id())).hasValue(latestTask);
        assertThat(operationTaskRepository.findLatestByClusterIds(List.of(cluster.id())))
                .containsEntry(cluster.id(), latestTask);
    }

    @Test
    void taskPageQuerySortsFiltersAndIncludesDeletedClusterHistory() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster cluster = cluster("cluster-task-page-" + suffix, "analytics-" + suffix, "ch-task-page-" + suffix);
        Cluster otherCluster = cluster("cluster-task-page-other-" + suffix, "analytics-" + suffix, "ch-task-page-other-" + suffix);
        clusterRepository.insert(cluster);
        clusterRepository.insert(otherCluster);
        OperationTask older = task(
                "task-page-old-" + suffix,
                cluster.id(),
                OperationTaskStatus.SUCCEEDED,
                params(2),
                null,
                OperationTaskType.CREATE,
                at(2));
        OperationTask newer = task(
                "task-page-new-" + suffix,
                cluster.id(),
                OperationTaskStatus.FAILED,
                params(2),
                "failed safely",
                OperationTaskType.DELETE,
                at(5));
        OperationTask other = task(
                "task-page-other-" + suffix,
                otherCluster.id(),
                OperationTaskStatus.SUCCEEDED,
                params(2),
                null,
                OperationTaskType.CREATE,
                at(6));
        operationTaskRepository.insert(older);
        operationTaskRepository.insert(newer);
        operationTaskRepository.insert(other);

        OperationTaskPage page = operationTaskRepository.findPage(cluster.id(), null, null, 1, 20);

        assertThat(page.total()).isEqualTo(2);
        assertThat(page.items()).extracting(OperationTask::id).containsExactly(newer.id(), older.id());
        assertThat(operationTaskRepository.findPage(null, OperationTaskType.CREATE, OperationTaskStatus.SUCCEEDED, 1, 20).items())
                .extracting(OperationTask::id)
                .contains(other.id(), older.id());

        clusterRepository.softDelete(cluster.id(), at(60));
        assertThat(operationTaskRepository.findPage(cluster.id(), null, null, 1, 20).items())
                .extracting(OperationTask::id)
                .containsExactly(newer.id(), older.id());
    }

    @Test
    void claimPendingTaskIsAtomicOrderedAndSkipsExpiredActiveTasks() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster expiredCluster = cluster("cluster-claim-expired-" + suffix, "analytics-" + suffix, "ch-claim-expired-" + suffix);
        Cluster firstCluster = cluster("cluster-claim-first-" + suffix, "analytics-" + suffix, "ch-claim-first-" + suffix);
        Cluster secondCluster = cluster("cluster-claim-second-" + suffix, "analytics-" + suffix, "ch-claim-second-" + suffix);
        clusterRepository.insert(expiredCluster);
        clusterRepository.insert(firstCluster);
        clusterRepository.insert(secondCluster);
        OperationTask expired = taskWithDeadline(
                "task-claim-expired-" + suffix,
                expiredCluster.id(),
                OperationTaskStatus.PENDING,
                at(4),
                at(9));
        OperationTask first = taskWithDeadline(
                "task-claim-first-" + suffix,
                firstCluster.id(),
                OperationTaskStatus.PENDING,
                at(5),
                at(20));
        OperationTask second = taskWithDeadline(
                "task-claim-second-" + suffix,
                secondCluster.id(),
                OperationTaskStatus.PENDING,
                at(6),
                at(20));
        operationTaskRepository.insert(expired);
        operationTaskRepository.insert(first);
        operationTaskRepository.insert(second);

        assertThat(operationTaskRepository.claimNextPending(at(10))).hasValueSatisfying(claimed -> {
            assertThat(claimed.id()).isEqualTo(first.id());
            assertThat(claimed.status()).isEqualTo(OperationTaskStatus.RUNNING);
            assertThat(claimed.startedAt()).isEqualTo(at(10));
            assertThat(claimed.failureReason()).isNull();
        });
        assertThat(operationTaskRepository.findById(expired.id())).hasValueSatisfying(task ->
                assertThat(task.status()).isEqualTo(OperationTaskStatus.PENDING));
    }

    @Test
    void taskAndStepTransitionsUseExpectedStatusGuardsAndTimestampRules() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster cluster = cluster("cluster-transition-" + suffix, "analytics-" + suffix, "ch-transition-" + suffix);
        clusterRepository.insert(cluster);
        OperationTask task = taskWithDeadline(
                "task-transition-" + suffix,
                cluster.id(),
                OperationTaskStatus.PENDING,
                at(2),
                at(30));
        operationTaskRepository.insert(task);
        OperationTaskStep step = step("step-transition-" + suffix, task.id(), 1, result("planned"));
        operationTaskStepRepository.insert(step);

        assertThat(operationTaskRepository.transitionStatus(
                        task.id(),
                        OperationTaskStatus.PENDING,
                        OperationTaskStatus.RUNNING,
                        null,
                        at(10)))
                .isTrue();
        assertThat(operationTaskRepository.transitionStatus(
                        task.id(),
                        OperationTaskStatus.PENDING,
                        OperationTaskStatus.FAILED,
                        "must not update",
                        at(11)))
                .isFalse();
        assertThat(operationTaskRepository.findById(task.id())).hasValueSatisfying(actual -> {
            assertThat(actual.status()).isEqualTo(OperationTaskStatus.RUNNING);
            assertThat(actual.startedAt()).isEqualTo(at(10));
            assertThat(actual.finishedAt()).isNull();
        });

        assertThat(operationTaskStepRepository.transitionStatus(
                        step.id(),
                        OperationTaskStepStatus.PENDING,
                        OperationTaskStepStatus.RUNNING,
                        null,
                        null,
                        at(12)))
                .isTrue();
        assertThat(operationTaskStepRepository.transitionStatus(
                        step.id(),
                        OperationTaskStepStatus.PENDING,
                        OperationTaskStepStatus.SKIPPED,
                        null,
                        null,
                        at(13)))
                .isFalse();
        assertThat(operationTaskStepRepository.findByTaskId(task.id()).getFirst()).satisfies(actual -> {
            assertThat(actual.status()).isEqualTo(OperationTaskStepStatus.RUNNING);
            assertThat(actual.startedAt()).isEqualTo(at(12));
            assertThat(actual.finishedAt()).isNull();
        });
    }

    @Test
    void terminalStepFinalizationIsGuardedAndSucceededRejectsActiveSteps() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster failedCluster = cluster("cluster-finalize-failed-" + suffix, "analytics-" + suffix, "ch-finalize-failed-" + suffix);
        Cluster timeoutCluster = cluster("cluster-finalize-timeout-" + suffix, "analytics-" + suffix, "ch-finalize-timeout-" + suffix);
        Cluster succeededCluster = cluster("cluster-finalize-succeeded-" + suffix, "analytics-" + suffix, "ch-finalize-succeeded-" + suffix);
        clusterRepository.insert(failedCluster);
        clusterRepository.insert(timeoutCluster);
        clusterRepository.insert(succeededCluster);

        OperationTask failedTask = taskWithDeadline("task-finalize-failed-" + suffix, failedCluster.id(), OperationTaskStatus.RUNNING, at(2), at(30));
        OperationTask timeoutTask = taskWithDeadline("task-finalize-timeout-" + suffix, timeoutCluster.id(), OperationTaskStatus.RUNNING, at(3), at(30));
        OperationTask succeededTask = taskWithDeadline("task-finalize-succeeded-" + suffix, succeededCluster.id(), OperationTaskStatus.RUNNING, at(4), at(30));
        operationTaskRepository.insert(failedTask);
        operationTaskRepository.insert(timeoutTask);
        operationTaskRepository.insert(succeededTask);
        operationTaskStepRepository.insertAll(List.of(
                runningStep("step-finalize-failed-running-" + suffix, failedTask.id(), 1),
                step("step-finalize-failed-pending-" + suffix, failedTask.id(), 2, result("planned"))));
        operationTaskStepRepository.insertAll(List.of(
                runningStep("step-finalize-timeout-running-" + suffix, timeoutTask.id(), 1),
                step("step-finalize-timeout-pending-" + suffix, timeoutTask.id(), 2, result("planned"))));
        operationTaskStepRepository.insert(step("step-finalize-succeeded-active-" + suffix, succeededTask.id(), 1, result("planned")));

        assertThat(operationTaskStepRepository.finalizeActiveStepsForTerminalTask(
                        failedTask.id(),
                        OperationTaskStatus.FAILED,
                        "task failed",
                        at(20)))
                .isEqualTo(2);
        assertThat(operationTaskStepRepository.findByTaskId(failedTask.id()))
                .extracting(OperationTaskStep::status)
                .containsExactly(OperationTaskStepStatus.FAILED, OperationTaskStepStatus.SKIPPED);

        assertThat(operationTaskStepRepository.finalizeActiveStepsForTerminalTask(
                        timeoutTask.id(),
                        OperationTaskStatus.TIMEOUT,
                        "Task deadline exceeded",
                        at(21)))
                .isEqualTo(2);
        assertThat(operationTaskStepRepository.findByTaskId(timeoutTask.id()))
                .extracting(OperationTaskStep::status)
                .containsExactly(OperationTaskStepStatus.TIMEOUT, OperationTaskStepStatus.SKIPPED);

        assertThat(operationTaskStepRepository.hasActiveSteps(succeededTask.id())).isTrue();
    }

    @Test
    void markPendingStepsSkippedAfterOnlyAffectsLaterPendingSteps() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster cluster = cluster("cluster-skip-after-" + suffix, "analytics-" + suffix, "ch-skip-after-" + suffix);
        clusterRepository.insert(cluster);
        OperationTask task = taskWithDeadline("task-skip-after-" + suffix, cluster.id(), OperationTaskStatus.RUNNING, at(2), at(30));
        operationTaskRepository.insert(task);
        operationTaskStepRepository.insertAll(List.of(
                runningStep("step-skip-current-" + suffix, task.id(), 1),
                step("step-skip-pending-" + suffix, task.id(), 2, result("planned")),
                succeededStep("step-skip-succeeded-" + suffix, task.id(), 3)));

        assertThat(operationTaskStepRepository.markPendingStepsSkippedAfter(task.id(), 1, at(20))).isEqualTo(1);

        assertThat(operationTaskStepRepository.findByTaskId(task.id()))
                .extracting(OperationTaskStep::status)
                .containsExactly(OperationTaskStepStatus.RUNNING, OperationTaskStepStatus.SKIPPED, OperationTaskStepStatus.SUCCEEDED);
    }

    @Test
    void orphanReconcilerCollectsAllActiveStartupTasksWithTerminalStepFinalization() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Cluster pendingExpiredCluster = cluster("cluster-orphan-pending-expired-" + suffix, "analytics-" + suffix, "ch-orphan-pending-expired-" + suffix);
        Cluster runningExpiredCluster = cluster("cluster-orphan-running-expired-" + suffix, "analytics-" + suffix, "ch-orphan-running-expired-" + suffix);
        Cluster pendingCluster = cluster("cluster-orphan-pending-" + suffix, "analytics-" + suffix, "ch-orphan-pending-" + suffix);
        Cluster runningCluster = cluster("cluster-orphan-running-" + suffix, "analytics-" + suffix, "ch-orphan-running-" + suffix);
        List.of(pendingExpiredCluster, runningExpiredCluster, pendingCluster, runningCluster).forEach(clusterRepository::insert);
        OperationTask pendingExpired = taskWithDeadline("task-orphan-pending-expired-" + suffix, pendingExpiredCluster.id(), OperationTaskStatus.PENDING, at(1), at(9));
        OperationTask runningExpired = taskWithDeadline("task-orphan-running-expired-" + suffix, runningExpiredCluster.id(), OperationTaskStatus.RUNNING, at(1), at(9));
        OperationTask pending = taskWithDeadline("task-orphan-pending-" + suffix, pendingCluster.id(), OperationTaskStatus.PENDING, at(1), at(30));
        OperationTask running = taskWithDeadline("task-orphan-running-" + suffix, runningCluster.id(), OperationTaskStatus.RUNNING, at(1), at(30));
        List.of(pendingExpired, runningExpired, pending, running).forEach(operationTaskRepository::insert);
        operationTaskStepRepository.insert(step("step-orphan-pending-expired-" + suffix, pendingExpired.id(), 1, result("planned")));
        operationTaskStepRepository.insert(runningStep("step-orphan-running-expired-" + suffix, runningExpired.id(), 1));
        operationTaskStepRepository.insert(step("step-orphan-pending-" + suffix, pending.id(), 1, result("planned")));
        operationTaskStepRepository.insert(runningStep("step-orphan-running-" + suffix, running.id(), 1));

        Clock clock = Clock.fixed(Instant.parse("2026-06-01T02:30:10Z"), ZoneId.of("Asia/Shanghai"));
        new OrphanTaskReconciler(operationTaskRepository, operationTaskStepRepository, new TaskStateMachine(), clock)
                .reconcile();

        assertThat(operationTaskRepository.findById(pendingExpired.id()).orElseThrow().status()).isEqualTo(OperationTaskStatus.TIMEOUT);
        assertThat(operationTaskRepository.findById(runningExpired.id()).orElseThrow().status()).isEqualTo(OperationTaskStatus.TIMEOUT);
        assertThat(operationTaskRepository.findById(pending.id()).orElseThrow().status()).isEqualTo(OperationTaskStatus.FAILED);
        assertThat(operationTaskRepository.findById(running.id()).orElseThrow().status()).isEqualTo(OperationTaskStatus.FAILED);
        assertThat(operationTaskStepRepository.findByTaskId(pendingExpired.id()).getFirst().status()).isEqualTo(OperationTaskStepStatus.SKIPPED);
        assertThat(operationTaskStepRepository.findByTaskId(runningExpired.id()).getFirst().status()).isEqualTo(OperationTaskStepStatus.TIMEOUT);
        assertThat(operationTaskStepRepository.findByTaskId(pending.id()).getFirst().status()).isEqualTo(OperationTaskStepStatus.SKIPPED);
        assertThat(operationTaskStepRepository.findByTaskId(running.id()).getFirst().status()).isEqualTo(OperationTaskStepStatus.FAILED);
    }

    private Cluster cluster(String id, String namespace, String name) {
        return cluster(id, namespace, name, 2, 3);
    }

    private Cluster cluster(String id, String namespace, String name, int chReplicas, int keeperReplicas) {
        return cluster(id, namespace, name, chReplicas, keeperReplicas, ClusterLifecyclePhase.CREATING);
    }

    private Cluster cluster(
            String id,
            String namespace,
            String name,
            int chReplicas,
            int keeperReplicas,
            ClusterLifecyclePhase lifecyclePhase) {
        return new Cluster(
                id,
                name,
                namespace,
                "26.3.9.8",
                chReplicas,
                keeperReplicas,
                "2",
                "4Gi",
                "100Gi",
                null,
                true,
                lifecyclePhase,
                at(0),
                at(0),
                null);
    }

    private ClusterResource resource(String id, String clusterId, ClusterResourceComponent component) {
        return new ClusterResource(id, clusterId, "UnitSet", "upm.syntropycloud.io/v1alpha2", id, "prod", component, at(1));
    }

    private OperationTask task(String id, String clusterId, OperationTaskStatus status, JsonNode params) {
        return task(id, clusterId, status, params, null);
    }

    private OperationTask task(String id, String clusterId, OperationTaskStatus status, JsonNode params, String failureReason) {
        return task(id, clusterId, status, params, failureReason, OperationTaskType.CREATE, at(2));
    }

    private OperationTask task(
            String id,
            String clusterId,
            OperationTaskStatus status,
            JsonNode params,
            String failureReason,
            OperationTaskType type,
            LocalDateTime createdAt) {
        return new OperationTask(
                id,
                clusterId,
                type,
                status,
                failureReason,
                params,
                at(100),
                null,
                null,
                createdAt);
    }

    private OperationTask taskWithDeadline(
            String id,
            String clusterId,
            OperationTaskStatus status,
            LocalDateTime createdAt,
            LocalDateTime deadline) {
        return new OperationTask(
                id,
                clusterId,
                OperationTaskType.CREATE,
                status,
                null,
                params(2),
                deadline,
                status == OperationTaskStatus.RUNNING ? createdAt.plusSeconds(1) : null,
                null,
                createdAt);
    }

    private OperationTaskStep step(String id, String taskId, int seq, JsonNode resultJson) {
        return step(id, taskId, seq, resultJson, null);
    }

    private OperationTaskStep step(String id, String taskId, int seq, JsonNode resultJson, String failureReason) {
        return new OperationTaskStep(
                id,
                taskId,
                seq,
                "WAIT_READY",
                "Wait ready",
                OperationTaskStepStatus.PENDING,
                failureReason,
                "clickhouse",
                resultJson,
                null,
                null);
    }

    private OperationTaskStep runningStep(String id, String taskId, int seq) {
        return new OperationTaskStep(
                id,
                taskId,
                seq,
                "WAIT_READY",
                "Wait ready",
                OperationTaskStepStatus.RUNNING,
                null,
                "clickhouse",
                result("running"),
                at(10),
                null);
    }

    private OperationTaskStep succeededStep(String id, String taskId, int seq) {
        return new OperationTaskStep(
                id,
                taskId,
                seq,
                "WAIT_READY",
                "Wait ready",
                OperationTaskStepStatus.SUCCEEDED,
                null,
                "clickhouse",
                result("succeeded"),
                at(10),
                at(11));
    }

    private JsonNode params(int replicas) {
        return JSON.objectNode().put("replicas", replicas);
    }

    private JsonNode result(String state) {
        return JSON.objectNode().put("state", state);
    }

    private JsonNode sensitiveJson(String marker) {
        return JSON.objectNode().put(marker, "masked");
    }

    private LocalDateTime at(int seconds) {
        return LocalDateTime.of(2026, 6, 1, 10, 30, 0)
                .plusSeconds(seconds)
                .truncatedTo(ChronoUnit.MILLIS);
    }

    private String uniqueName(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private void insertDeletedClusterWithoutDeletedAt() {
        jdbcTemplate.update(
                """
                insert into clusters (
                    id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                    ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                    lifecycle_phase, created_at, updated_at, deleted_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                "cluster-deleted-invalid",
                uniqueName("deleted-invalid"),
                "prod",
                "26.3.9.8",
                2,
                3,
                "2",
                "4Gi",
                "100Gi",
                null,
                true,
                "DELETED",
                at(0),
                at(0),
                null);
    }

    private void insertClusterWithLifecycle(String lifecyclePhase) {
        jdbcTemplate.update(
                """
                insert into clusters (
                    id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                    ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                    lifecycle_phase, created_at, updated_at, deleted_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                uniqueName("cluster-invalid-lifecycle"),
                uniqueName("invalid-lifecycle"),
                "prod",
                "26.3.9.8",
                2,
                3,
                "2",
                "4Gi",
                "100Gi",
                null,
                true,
                lifecyclePhase,
                at(0),
                at(0),
                null);
    }

    private void insertClusterResourceWithComponent(String component) {
        jdbcTemplate.update(
                """
                insert into cluster_resources (
                    id, cluster_id, kind, api_version, name, namespace, component, created_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                uniqueName("resource-invalid-component"),
                "missing-cluster",
                "UnitSet",
                "upm.syntropycloud.io/v1alpha2",
                uniqueName("resource"),
                "prod",
                component,
                at(1));
    }

    private void insertOperationTaskWithTypeAndStatus(String type, String status) {
        jdbcTemplate.update(
                """
                insert into operation_tasks (
                    id, cluster_id, type, status, failure_reason, params,
                    deadline, started_at, finished_at, created_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                uniqueName("task-invalid-enum"),
                "missing-cluster",
                type,
                status,
                null,
                "{}",
                at(100),
                null,
                null,
                at(2));
    }

    private void insertOperationTaskStepWithStatus(String status) {
        jdbcTemplate.update(
                """
                insert into operation_task_steps (
                    id, task_id, seq, step_code, name, status, failure_reason,
                    target, result_json, started_at, finished_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                uniqueName("step-invalid-status"),
                "missing-task",
                1,
                "WAIT_READY",
                "Wait ready",
                status,
                null,
                "clickhouse",
                "{}",
                null,
                null);
    }

    private String generatedColumnExtra(String tableName, String columnName) {
        return jdbcTemplate.queryForObject(
                """
                select extra
                from information_schema.columns
                where table_schema = database()
                  and table_name = ?
                  and column_name = ?
                """,
                String.class,
                tableName,
                columnName);
    }

    private List<Integer> datetimePrecisions() {
        return jdbcTemplate.queryForList(
                """
                select datetime_precision
                from information_schema.columns
                where table_schema = database()
                  and table_name in ('clusters', 'cluster_resources', 'operation_tasks', 'operation_task_steps')
                  and data_type = 'datetime'
                """,
                Integer.class);
    }

    private Integer foreignKeyCount() {
        return jdbcTemplate.queryForObject(
                """
                select count(*)
                from information_schema.referential_constraints
                where constraint_schema = database()
                """,
                Integer.class);
    }
}
