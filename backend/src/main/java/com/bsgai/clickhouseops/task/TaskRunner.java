package com.bsgai.clickhouseops.task;

import com.bsgai.clickhouseops.config.task.TaskRuntimeProperties;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class TaskRunner {

    private final OperationTaskRepository taskRepository;
    private final OperationTaskStepRepository stepRepository;
    private final TaskHandlerRegistry handlerRegistry;
    private final TaskStateMachine stateMachine;
    private final TaskRuntimeProperties properties;
    private final Clock clock;
    private final TaskWorkerExecutor workerExecutor;

    public TaskRunner(
            OperationTaskRepository taskRepository,
            OperationTaskStepRepository stepRepository,
            TaskHandlerRegistry handlerRegistry,
            TaskStateMachine stateMachine,
            TaskRuntimeProperties properties,
            Clock clock,
            TaskWorkerExecutor workerExecutor) {
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.handlerRegistry = handlerRegistry;
        this.stateMachine = stateMachine;
        this.properties = properties;
        this.clock = clock;
        this.workerExecutor = workerExecutor;
    }

    public void pollOnce() {
        LocalDateTime now = now();
        timeoutSweep(now);
        for (int workerIndex = 0; workerIndex < properties.getWorkerConcurrency(); workerIndex++) {
            if (!workerExecutor.tryAcquireWorker()) {
                return;
            }
            Optional<OperationTask> task = claimNextPending();
            if (task.isEmpty()) {
                workerExecutor.releaseAcquiredWorker();
                return;
            }
            OperationTask claimedTask = task.orElseThrow();
            workerExecutor.executeWithAcquiredWorker(() -> executeClaimedTask(claimedTask));
        }
    }

    private Optional<OperationTask> claimNextPending() {
        try {
            return taskRepository.claimNextPending(now());
        } catch (RuntimeException exception) {
            workerExecutor.releaseAcquiredWorker();
            throw exception;
        }
    }

    private void timeoutSweep(LocalDateTime now) {
        List<OperationTask> expiredTasks = taskRepository.findExpiredActiveTasks(now);
        for (OperationTask task : expiredTasks) {
            timeoutTask(task, now);
        }
    }

    private void executeClaimedTask(OperationTask task) {
        if (isTerminal(task.status())) {
            return;
        }
        TaskExecutionContext context = new TaskExecutionContext(task, stepRepository, stateMachine, clock);
        try {
            context.checkDeadline();
            TaskHandler handler = handlerRegistry.find(task.type())
                    .orElseThrow(() -> new IllegalStateException(TaskFailureSanitizer.UNSUPPORTED_HANDLER_REASON));
            handler.execute(context);
            if (stepRepository.hasActiveSteps(task.id())) {
                throw new IllegalStateException("Cannot mark task succeeded while active steps remain");
            }
            stateMachine.validateTaskTransition(task.status(), OperationTaskStatus.SUCCEEDED, TaskTransitionSource.RUNTIME);
            taskRepository.transitionStatus(task.id(), task.status(), OperationTaskStatus.SUCCEEDED, null, now());
        } catch (TaskDeadlineExceededException exception) {
            timeoutTask(task, now());
        } catch (IllegalStateException exception) {
            if (TaskFailureSanitizer.UNSUPPORTED_HANDLER_REASON.equals(exception.getMessage())) {
                failTask(task, TaskFailureSanitizer.UNSUPPORTED_HANDLER_REASON, now());
            } else {
                failTask(task, TaskFailureSanitizer.sanitize(exception), now());
            }
        } catch (Exception exception) {
            failTask(task, TaskFailureSanitizer.sanitize(exception), now());
        }
    }

    private void failTask(OperationTask task, String failureReason, LocalDateTime now) {
        OperationTaskStatus target = OperationTaskStatus.FAILED;
        stateMachine.validateTaskTransition(task.status(), target, TaskTransitionSource.RUNTIME);
        if (taskRepository.transitionStatus(task.id(), task.status(), target, failureReason, now)) {
            stepRepository.finalizeActiveStepsForTerminalTask(task.id(), target, failureReason, now);
        }
    }

    private void timeoutTask(OperationTask task, LocalDateTime now) {
        OperationTaskStatus target = OperationTaskStatus.TIMEOUT;
        stateMachine.validateTaskTransition(task.status(), target, TaskTransitionSource.RUNTIME);
        if (taskRepository.transitionStatus(
                task.id(),
                task.status(),
                target,
                TaskFailureSanitizer.TIMEOUT_FAILURE_REASON,
                now)) {
            stepRepository.finalizeActiveStepsForTerminalTask(
                    task.id(),
                    target,
                    TaskFailureSanitizer.TIMEOUT_FAILURE_REASON,
                    now);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private boolean isTerminal(OperationTaskStatus status) {
        return status == OperationTaskStatus.SUCCEEDED
                || status == OperationTaskStatus.FAILED
                || status == OperationTaskStatus.TIMEOUT;
    }
}
