package com.bsgai.clickhouseops.task;

import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import java.time.LocalDateTime;
import org.springframework.stereotype.Component;

@Component
public class TaskStateMachine {

    public void validateTaskTransition(
            OperationTaskStatus from,
            OperationTaskStatus to,
            TaskTransitionSource source) {
        if (!isAllowedTaskTransition(from, to, source)) {
            throw new IllegalStateException("Illegal task status transition: " + from + " -> " + to);
        }
    }

    public void validateStepTransition(OperationTaskStepStatus from, OperationTaskStepStatus to) {
        if (!isAllowedStepTransition(from, to)) {
            throw new IllegalStateException("Illegal task step status transition: " + from + " -> " + to);
        }
    }

    public TaskTransitionEffect taskTransitionEffect(
            OperationTaskStatus from,
            OperationTaskStatus to,
            TaskTransitionSource source,
            LocalDateTime currentStartedAt,
            LocalDateTime currentFinishedAt,
            LocalDateTime now) {
        validateTaskTransition(from, to, source);
        LocalDateTime startedAt = currentStartedAt;
        LocalDateTime finishedAt = currentFinishedAt;
        if (to == OperationTaskStatus.RUNNING && startedAt == null) {
            startedAt = now;
        }
        if (isTerminal(to) && finishedAt == null) {
            finishedAt = now;
        }
        return new TaskTransitionEffect(startedAt, finishedAt);
    }

    public TaskTransitionEffect stepTransitionEffect(
            OperationTaskStepStatus from,
            OperationTaskStepStatus to,
            LocalDateTime currentStartedAt,
            LocalDateTime currentFinishedAt,
            LocalDateTime now) {
        validateStepTransition(from, to);
        LocalDateTime startedAt = currentStartedAt;
        LocalDateTime finishedAt = currentFinishedAt;
        if (to == OperationTaskStepStatus.RUNNING && startedAt == null) {
            startedAt = now;
        }
        if (isTerminal(to) && finishedAt == null) {
            finishedAt = now;
        }
        return new TaskTransitionEffect(startedAt, finishedAt);
    }

    private boolean isAllowedTaskTransition(
            OperationTaskStatus from,
            OperationTaskStatus to,
            TaskTransitionSource source) {
        if (from == OperationTaskStatus.PENDING && to == OperationTaskStatus.RUNNING) {
            return true;
        }
        if (from == OperationTaskStatus.PENDING && to == OperationTaskStatus.TIMEOUT) {
            return true;
        }
        if (from == OperationTaskStatus.PENDING
                && to == OperationTaskStatus.FAILED
                && source == TaskTransitionSource.ORPHAN_RECONCILIATION) {
            return true;
        }
        return from == OperationTaskStatus.RUNNING
                && (to == OperationTaskStatus.SUCCEEDED
                        || to == OperationTaskStatus.FAILED
                        || to == OperationTaskStatus.TIMEOUT);
    }

    private boolean isAllowedStepTransition(OperationTaskStepStatus from, OperationTaskStepStatus to) {
        if (from == OperationTaskStepStatus.PENDING) {
            return to == OperationTaskStepStatus.RUNNING
                    || to == OperationTaskStepStatus.SKIPPED
                    || to == OperationTaskStepStatus.TIMEOUT;
        }
        return from == OperationTaskStepStatus.RUNNING
                && (to == OperationTaskStepStatus.SUCCEEDED
                        || to == OperationTaskStepStatus.FAILED
                        || to == OperationTaskStepStatus.TIMEOUT);
    }

    private boolean isTerminal(OperationTaskStatus status) {
        return status == OperationTaskStatus.SUCCEEDED
                || status == OperationTaskStatus.FAILED
                || status == OperationTaskStatus.TIMEOUT;
    }

    private boolean isTerminal(OperationTaskStepStatus status) {
        return status == OperationTaskStepStatus.SUCCEEDED
                || status == OperationTaskStepStatus.FAILED
                || status == OperationTaskStepStatus.TIMEOUT
                || status == OperationTaskStepStatus.SKIPPED;
    }
}
