package com.bsgai.clickhouseops.service.diagnosis;

import com.bsgai.clickhouseops.config.task.TaskRuntimeStartupGate;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRun;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisItemRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.TriggerContext;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class DiagnosisLifecycleReconciler implements SchedulingConfigurer {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final java.time.Duration INTERVAL = java.time.Duration.ofSeconds(30);

    private final DiagnosisRunRepository runRepository;
    private final DiagnosisItemRepository itemRepository;
    private final OperationTaskRepository taskRepository;
    private final DiagnosisVerdictAggregator verdictAggregator;
    private final TaskRuntimeStartupGate startupGate;
    private final Clock clock;

    public DiagnosisLifecycleReconciler(
            DiagnosisRunRepository runRepository,
            DiagnosisItemRepository itemRepository,
            OperationTaskRepository taskRepository,
            DiagnosisVerdictAggregator verdictAggregator,
            TaskRuntimeStartupGate startupGate,
            Clock clock) {
        this.runRepository = runRepository;
        this.itemRepository = itemRepository;
        this.taskRepository = taskRepository;
        this.verdictAggregator = verdictAggregator;
        this.startupGate = startupGate;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
        taskRegistrar.addTriggerTask(this::reconcileIfStartupComplete, this::nextExecution);
    }

    @Order(3)
    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        reconcileIfStartupComplete();
    }

    public void reconcileOnce() {
        LocalDateTime now = LocalDateTime.now(clock);
        for (DiagnosisRun run : runRepository.findActiveRuns()) {
            Optional<OperationTask> task = taskRepository.findById(run.taskId());
            if (task.isEmpty()) {
                mark(run, DiagnosisRunStatus.FAILED, null, reasonSummary("TASK_MISSING"), now);
                continue;
            }
            OperationTask actualTask = task.orElseThrow();
            if (actualTask.status() == OperationTaskStatus.PENDING
                    || actualTask.status() == OperationTaskStatus.RUNNING) {
                continue;
            }
            if (actualTask.status() == OperationTaskStatus.SUCCEEDED) {
                reconcileSucceededTask(run, now);
                continue;
            }
            if (actualTask.status() == OperationTaskStatus.FAILED) {
                mark(run, DiagnosisRunStatus.FAILED, null, countSummary(run.id()), now);
            } else if (actualTask.status() == OperationTaskStatus.TIMEOUT) {
                mark(run, DiagnosisRunStatus.TIMEOUT, null, countSummary(run.id()), now);
            }
        }
    }

    private void reconcileSucceededTask(DiagnosisRun run, LocalDateTime now) {
        List<DiagnosisItem> items = itemRepository.findByDiagnosisId(run.id());
        DiagnosisRunConclusion conclusion = verdictAggregator.fromTaskTerminal(OperationTaskStatus.SUCCEEDED, items);
        mark(run, conclusion.status(), conclusion.verdict(), conclusion.summaryJson(), now);
    }

    private ObjectNode countSummary(String diagnosisId) {
        List<DiagnosisItem> items = itemRepository.findByDiagnosisId(diagnosisId);
        ObjectNode summary = JSON.objectNode();
        summary.put("pass", items.stream().filter(item -> item.status().name().equals("PASS")).count());
        summary.put("warn", items.stream().filter(item -> item.status().name().equals("WARN")).count());
        summary.put("fail", items.stream().filter(item -> item.status().name().equals("FAIL")).count());
        return summary;
    }

    private ObjectNode reasonSummary(String reason) {
        return JSON.objectNode().put("reason", reason);
    }

    private void mark(
            DiagnosisRun run,
            DiagnosisRunStatus status,
            com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict verdict,
            tools.jackson.databind.JsonNode summary,
            LocalDateTime now) {
        runRepository.markTerminal(run.id(), run.status(), status, verdict, summary, now);
    }

    private void reconcileIfStartupComplete() {
        if (startupGate.isReconciled()) {
            reconcileOnce();
        }
    }

    private Instant nextExecution(TriggerContext triggerContext) {
        Instant lastCompletion = triggerContext.lastCompletion();
        Instant baseline = lastCompletion == null ? Instant.now() : lastCompletion;
        return baseline.plus(INTERVAL);
    }
}
