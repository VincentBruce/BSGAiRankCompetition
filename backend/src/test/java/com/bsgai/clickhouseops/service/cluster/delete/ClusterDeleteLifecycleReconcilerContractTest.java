package com.bsgai.clickhouseops.service.cluster.delete;

import static org.assertj.core.api.Assertions.assertThat;

import com.bsgai.clickhouseops.config.task.TaskRuntimeStartupGate;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.Order;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;

class ClusterDeleteLifecycleReconcilerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-05T04:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 5, 12, 0);

    private final FakeClusterRepository clusterRepository = new FakeClusterRepository();
    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final TaskRuntimeStartupGate startupGate = new TaskRuntimeStartupGate();
    private final ClusterDeleteLifecycleReconciler reconciler = new ClusterDeleteLifecycleReconciler(
            clusterRepository,
            taskRepository,
            new ClusterDeleteProperties(),
            startupGate,
            CLOCK);

    @Test
    void reconcilesDeletingClustersWithTerminalDeleteTasksToDeleteFailed() {
        startupGate.markReconciled();
        clusterRepository.deleting.add(cluster("cluster-failed", ClusterLifecyclePhase.DELETING));
        clusterRepository.deleting.add(cluster("cluster-timeout", ClusterLifecyclePhase.DELETING));
        taskRepository.latestByCluster.put(
                "cluster-failed",
                task("task-failed", "cluster-failed", OperationTaskStatus.FAILED, OperationTaskType.DELETE));
        taskRepository.latestByCluster.put(
                "cluster-timeout",
                task("task-timeout", "cluster-timeout", OperationTaskStatus.TIMEOUT, OperationTaskType.DELETE));

        reconciler.reconcileOnce();

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly(
                        "cluster-failed:DELETING->DELETE_FAILED",
                        "cluster-timeout:DELETING->DELETE_FAILED");
    }

    @Test
    void startupReconcileRunsAfterOrphanTaskReconcilerOrder() throws NoSuchMethodException {
        Order order = ClusterDeleteLifecycleReconciler.class
                .getMethod("reconcileOnStartup")
                .getAnnotation(Order.class);

        assertThat(order).isNotNull();
        assertThat(order.value()).isGreaterThan(0);

        startupGate.markReconciled();
        clusterRepository.deleting.add(cluster("cluster-startup", ClusterLifecyclePhase.DELETING));
        taskRepository.latestByCluster.put(
                "cluster-startup",
                task("task-startup", "cluster-startup", OperationTaskStatus.FAILED, OperationTaskType.DELETE));

        reconciler.reconcileOnStartup();

        assertThat(clusterRepository.lifecycleUpdates)
                .containsExactly("cluster-startup:DELETING->DELETE_FAILED");
    }

    @Test
    void activeOrNonDeleteTasksAndOtherLifecyclesAreNotCollected() {
        startupGate.markReconciled();
        clusterRepository.deleting.add(cluster("cluster-pending", ClusterLifecyclePhase.DELETING));
        clusterRepository.deleting.add(cluster("cluster-create-task", ClusterLifecyclePhase.DELETING));
        clusterRepository.other.add(cluster("cluster-running", ClusterLifecyclePhase.RUNNING));
        clusterRepository.other.add(cluster("cluster-create-failed", ClusterLifecyclePhase.CREATE_FAILED));
        clusterRepository.other.add(cluster("cluster-deleted", ClusterLifecyclePhase.DELETED));
        taskRepository.latestByCluster.put(
                "cluster-pending",
                task("task-pending", "cluster-pending", OperationTaskStatus.PENDING, OperationTaskType.DELETE));
        taskRepository.latestByCluster.put(
                "cluster-create-task",
                task("task-create", "cluster-create-task", OperationTaskStatus.FAILED, OperationTaskType.CREATE));

        reconciler.reconcileOnce();

        assertThat(clusterRepository.lifecycleUpdates).isEmpty();
    }

    private static Cluster cluster(String id, ClusterLifecyclePhase phase) {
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
                null,
                true,
                phase,
                NOW,
                NOW,
                phase == ClusterLifecyclePhase.DELETED ? NOW : null);
    }

    private static OperationTask task(
            String id,
            String clusterId,
            OperationTaskStatus status,
            OperationTaskType type) {
        return new OperationTask(
                id,
                clusterId,
                type,
                status,
                null,
                JSON.objectNode(),
                NOW.plusMinutes(10),
                null,
                status == OperationTaskStatus.FAILED || status == OperationTaskStatus.TIMEOUT ? NOW : null,
                NOW.minusMinutes(1));
    }

    private static final class FakeClusterRepository extends ClusterRepository {
        private final List<Cluster> deleting = new ArrayList<>();
        private final List<Cluster> other = new ArrayList<>();
        private final List<String> lifecycleUpdates = new ArrayList<>();

        private FakeClusterRepository() {
            super(null);
        }

        @Override
        public List<Cluster> findByLifecycle(ClusterLifecyclePhase lifecyclePhase) {
            return lifecyclePhase == ClusterLifecyclePhase.DELETING ? List.copyOf(deleting) : List.copyOf(other);
        }

        @Override
        public boolean updateLifecycle(
                String id,
                ClusterLifecyclePhase expectedPhase,
                ClusterLifecyclePhase targetPhase,
                LocalDateTime updatedAt) {
            lifecycleUpdates.add(id + ":" + expectedPhase + "->" + targetPhase);
            return true;
        }
    }

    private static final class FakeTaskRepository extends OperationTaskRepository {
        private final Map<String, OperationTask> latestByCluster = new HashMap<>();

        private FakeTaskRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public Optional<OperationTask> findLatestByClusterId(String clusterId) {
            return Optional.ofNullable(latestByCluster.get(clusterId));
        }
    }
}
