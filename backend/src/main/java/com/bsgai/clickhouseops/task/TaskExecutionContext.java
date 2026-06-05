package com.bsgai.clickhouseops.task;

import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import tools.jackson.databind.JsonNode;

public class TaskExecutionContext {

    private final OperationTask task;
    private final OperationTaskStepRepository stepRepository;
    private final TaskStateMachine stateMachine;
    private final Clock clock;

    TaskExecutionContext(
            OperationTask task,
            OperationTaskStepRepository stepRepository,
            TaskStateMachine stateMachine,
            Clock clock) {
        this.task = task;
        this.stepRepository = stepRepository;
        this.stateMachine = stateMachine;
        this.clock = clock;
    }

    public OperationTask task() {
        return task;
    }

    public void startStep(String stepCode) {
        OperationTaskStep step = step(stepCode);
        checkDeadline();
        stateMachine.validateStepTransition(step.status(), OperationTaskStepStatus.RUNNING);
        stepRepository.transitionStatus(step.id(), step.status(), OperationTaskStepStatus.RUNNING, null, null, now());
    }

    public void succeedStep(String stepCode, JsonNode result) {
        OperationTaskStep step = step(stepCode);
        checkDeadline();
        stateMachine.validateStepTransition(step.status(), OperationTaskStepStatus.SUCCEEDED);
        stepRepository.transitionStatus(step.id(), step.status(), OperationTaskStepStatus.SUCCEEDED, null, result, now());
    }

    public void failStep(String stepCode, String failureReason) {
        failStep(stepCode, failureReason, true);
    }

    public void failStepAfterDeadline(String stepCode, String failureReason) {
        failStep(stepCode, failureReason, false);
    }

    private void failStep(String stepCode, String failureReason, boolean checkDeadline) {
        OperationTaskStep step = step(stepCode);
        if (checkDeadline) {
            checkDeadline();
        }
        stateMachine.validateStepTransition(step.status(), OperationTaskStepStatus.FAILED);
        stepRepository.transitionStatus(
                step.id(),
                step.status(),
                OperationTaskStepStatus.FAILED,
                TaskFailureSanitizer.sanitize(failureReason),
                step.resultJson(),
                now());
    }

    void checkDeadline() {
        if (task.deadline() != null && !task.deadline().isAfter(now())) {
            throw new TaskDeadlineExceededException();
        }
    }

    private OperationTaskStep step(String stepCode) {
        return stepRepository.findByTaskIdAndStepCode(task.id(), stepCode)
                .orElseThrow(() -> new IllegalStateException("Unknown task step: " + stepCode));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
