package com.bsgai.clickhouseops.task;

import com.bsgai.clickhouseops.config.task.TaskRuntimeProperties;
import com.bsgai.clickhouseops.config.task.TaskRuntimeStartupGate;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class OrphanTaskReconciler {

    private final OperationTaskRepository taskRepository;
    private final OperationTaskStepRepository stepRepository;
    private final TaskStateMachine stateMachine;
    private final Clock clock;
    private final TaskRuntimeProperties properties;
    private final TaskRuntimeStartupGate startupGate;

    @Autowired
    public OrphanTaskReconciler(
            OperationTaskRepository taskRepository,
            OperationTaskStepRepository stepRepository,
            TaskStateMachine stateMachine,
            Clock clock,
            TaskRuntimeProperties properties,
            TaskRuntimeStartupGate startupGate) {
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.stateMachine = stateMachine;
        this.clock = clock;
        this.properties = properties;
        this.startupGate = startupGate;
    }

    public OrphanTaskReconciler(
            OperationTaskRepository taskRepository,
            OperationTaskStepRepository stepRepository,
            TaskStateMachine stateMachine,
            Clock clock) {
        this(taskRepository, stepRepository, stateMachine, clock, null, new TaskRuntimeStartupGate());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        if (properties == null || properties.isEnabled()) {
            reconcile();
        }
        startupGate.markReconciled();
    }

    public void reconcile() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<OperationTask> activeTasks = taskRepository.findActiveTasks();
        for (OperationTask task : activeTasks) {
            boolean expired = task.deadline() != null && task.deadline().isBefore(now);
            if (expired) {
                transition(task, OperationTaskStatus.TIMEOUT, TaskFailureSanitizer.TIMEOUT_FAILURE_REASON, now);
            } else {
                transition(task, OperationTaskStatus.FAILED, TaskFailureSanitizer.INTERRUPTED_FAILURE_REASON, now);
            }
        }
    }

    private void transition(
            OperationTask task,
            OperationTaskStatus targetStatus,
            String failureReason,
            LocalDateTime now) {
        stateMachine.validateTaskTransition(task.status(), targetStatus, TaskTransitionSource.ORPHAN_RECONCILIATION);
        if (taskRepository.transitionStatus(task.id(), task.status(), targetStatus, failureReason, now)) {
            stepRepository.finalizeActiveStepsForTerminalTask(task.id(), targetStatus, failureReason, now);
        }
    }
}
