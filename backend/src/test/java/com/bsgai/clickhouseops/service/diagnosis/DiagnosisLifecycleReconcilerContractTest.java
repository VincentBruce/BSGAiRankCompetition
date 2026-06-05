package com.bsgai.clickhouseops.service.diagnosis;

import static org.assertj.core.api.Assertions.assertThat;

import com.bsgai.clickhouseops.config.task.TaskRuntimeStartupGate;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemLayer;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemSource;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRun;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisItemRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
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
import org.springframework.core.annotation.Order;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;

class DiagnosisLifecycleReconcilerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-05T02:30:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 5, 10, 30);

    private final FakeRunRepository runRepository = new FakeRunRepository();
    private final FakeItemRepository itemRepository = new FakeItemRepository();
    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final TaskRuntimeStartupGate startupGate = new TaskRuntimeStartupGate();
    private final DiagnosisLifecycleReconciler reconciler = new DiagnosisLifecycleReconciler(
            runRepository,
            itemRepository,
            taskRepository,
            new DiagnosisVerdictAggregator(),
            startupGate,
            CLOCK);

    @Test
    void startupReconcileRunsAfterOrphanTaskReconcilerOrder() throws NoSuchMethodException {
        Order order = DiagnosisLifecycleReconciler.class
                .getMethod("reconcileOnStartup")
                .getAnnotation(Order.class);

        assertThat(order).isNotNull();
        assertThat(order.value()).isGreaterThan(0);

        startupGate.markReconciled();
        runRepository.activeRuns.add(run("diag-startup", "task-startup", DiagnosisRunStatus.RUNNING));
        taskRepository.byId.put("task-startup", task("task-startup", OperationTaskStatus.FAILED));

        reconciler.reconcileOnStartup();

        assertThat(runRepository.transitions)
                .containsExactly("diag-startup:RUNNING->FAILED:null");
    }

    @Test
    void activeTasksAreSkippedAndMissingTaskMarksRunFailed() {
        startupGate.markReconciled();
        runRepository.activeRuns.add(run("diag-active", "task-active", DiagnosisRunStatus.RUNNING));
        runRepository.activeRuns.add(run("diag-missing-task", "task-missing", DiagnosisRunStatus.PENDING));
        taskRepository.byId.put("task-active", task("task-active", OperationTaskStatus.RUNNING));

        reconciler.reconcileOnce();

        assertThat(runRepository.transitions)
                .containsExactly("diag-missing-task:PENDING->FAILED:null");
        assertThat(runRepository.summaries.get("diag-missing-task").get("reason").asText())
                .isEqualTo("TASK_MISSING");
    }

    @Test
    void succeededTaskWithCompleteItemsFinalizesFromPersistedItems() {
        startupGate.markReconciled();
        runRepository.activeRuns.add(run("diag-succeeded", "task-succeeded", DiagnosisRunStatus.RUNNING));
        taskRepository.byId.put("task-succeeded", task("task-succeeded", OperationTaskStatus.SUCCEEDED));
        itemRepository.byDiagnosisId.put("diag-succeeded", items(DiagnosisItemStatus.WARN));

        reconciler.reconcileOnce();

        assertThat(runRepository.transitions)
                .containsExactly("diag-succeeded:RUNNING->SUCCEEDED:WARN");
        assertThat(runRepository.summaries.get("diag-succeeded").get("warn").asInt()).isEqualTo(6);
    }

    @Test
    void succeededTaskWithIncompleteItemsMarksRunFailedWithReason() {
        startupGate.markReconciled();
        runRepository.activeRuns.add(run("diag-incomplete", "task-incomplete", DiagnosisRunStatus.RUNNING));
        taskRepository.byId.put("task-incomplete", task("task-incomplete", OperationTaskStatus.SUCCEEDED));
        itemRepository.byDiagnosisId.put("diag-incomplete", items(DiagnosisItemStatus.PASS).subList(0, 5));

        reconciler.reconcileOnce();

        assertThat(runRepository.transitions)
                .containsExactly("diag-incomplete:RUNNING->FAILED:null");
        assertThat(runRepository.summaries.get("diag-incomplete").get("reason").asText())
                .isEqualTo("DIAGNOSIS_ITEMS_INCOMPLETE");
    }

    @Test
    void failedAndTimeoutTasksCloseRunsWithoutVerdictAndKeepExistingItems() {
        startupGate.markReconciled();
        runRepository.activeRuns.add(run("diag-failed", "task-failed", DiagnosisRunStatus.RUNNING));
        runRepository.activeRuns.add(run("diag-timeout", "task-timeout", DiagnosisRunStatus.RUNNING));
        taskRepository.byId.put("task-failed", task("task-failed", OperationTaskStatus.FAILED));
        taskRepository.byId.put("task-timeout", task("task-timeout", OperationTaskStatus.TIMEOUT));
        itemRepository.byDiagnosisId.put("diag-failed", items(DiagnosisItemStatus.FAIL).subList(0, 2));

        reconciler.reconcileOnce();

        assertThat(runRepository.transitions)
                .containsExactly(
                        "diag-failed:RUNNING->FAILED:null",
                        "diag-timeout:RUNNING->TIMEOUT:null");
        assertThat(itemRepository.byDiagnosisId.get("diag-failed")).hasSize(2);
    }

    private static DiagnosisRun run(String id, String taskId, DiagnosisRunStatus status) {
        return new DiagnosisRun(
                id,
                "cluster-a",
                taskId,
                status,
                null,
                null,
                status == DiagnosisRunStatus.RUNNING ? NOW.minusMinutes(1) : null,
                null,
                NOW.minusMinutes(2),
                NOW.minusMinutes(2));
    }

    private static OperationTask task(String id, OperationTaskStatus status) {
        return new OperationTask(
                id,
                "cluster-a",
                OperationTaskType.HEALTH_DIAGNOSIS,
                status,
                null,
                JSON.objectNode().put("diagnosisId", "diag-a").put("clusterId", "cluster-a"),
                NOW.plusMinutes(30),
                status == OperationTaskStatus.PENDING ? null : NOW.minusMinutes(1),
                status == OperationTaskStatus.PENDING || status == OperationTaskStatus.RUNNING ? null : NOW,
                NOW.minusMinutes(2));
    }

    private static List<DiagnosisItem> items(DiagnosisItemStatus status) {
        List<String> checkKeys = List.of(
                "K8S_UNITSET_READY",
                "K8S_POD_READY",
                "CLICKHOUSE_LOGIN",
                "CLICKHOUSE_REPLICA_STATUS",
                "KEEPER_UNITSET_READY",
                "PROMETHEUS_AVAILABLE");
        List<DiagnosisItem> items = new ArrayList<>();
        for (int index = 0; index < checkKeys.size(); index++) {
            items.add(new DiagnosisItem(
                    "item-" + index,
                    "diag-a",
                    index + 1,
                    DiagnosisItemLayer.KUBERNETES,
                    checkKeys.get(index),
                    status,
                    DiagnosisItemSource.KUBERNETES,
                    status == DiagnosisItemStatus.PASS ? null : "CHECK_NOT_PASS",
                    JSON.objectNode().put("seq", index + 1),
                    NOW));
        }
        return items;
    }

    private static final class FakeRunRepository extends DiagnosisRunRepository {
        private final List<DiagnosisRun> activeRuns = new ArrayList<>();
        private final List<String> transitions = new ArrayList<>();
        private final Map<String, JsonNode> summaries = new LinkedHashMap<>();

        private FakeRunRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public List<DiagnosisRun> findActiveRuns() {
            return List.copyOf(activeRuns);
        }

        @Override
        public boolean markTerminal(
                String id,
                DiagnosisRunStatus expectedStatus,
                DiagnosisRunStatus targetStatus,
                DiagnosisVerdict verdict,
                JsonNode summaryJson,
                LocalDateTime now) {
            transitions.add(id + ":" + expectedStatus + "->" + targetStatus + ":" + verdict);
            summaries.put(id, summaryJson);
            return true;
        }
    }

    private static final class FakeItemRepository extends DiagnosisItemRepository {
        private final Map<String, List<DiagnosisItem>> byDiagnosisId = new LinkedHashMap<>();

        private FakeItemRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public List<DiagnosisItem> findByDiagnosisId(String diagnosisId) {
            return byDiagnosisId.getOrDefault(diagnosisId, List.of());
        }
    }

    private static final class FakeTaskRepository extends OperationTaskRepository {
        private final Map<String, OperationTask> byId = new LinkedHashMap<>();

        private FakeTaskRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public Optional<OperationTask> findById(String id) {
            return Optional.ofNullable(byId.get(id));
        }
    }
}
