package com.bsgai.clickhouseops.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.config.task.TaskRuntimeProperties;
import com.bsgai.clickhouseops.config.task.TaskRuntimeStartupGate;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskStepStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;

@ExtendWith(OutputCaptureExtension.class)
class TaskRunnerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-06-01T02:30:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 1, 10, 30);

    private final FakeTaskRepository taskRepository = new FakeTaskRepository();
    private final FakeStepRepository stepRepository = new FakeStepRepository();
    private final TaskRuntimeProperties properties = runtimeProperties();
    private Clock clock = CLOCK;

    @Test
    void successfulHandlerCompletesStepsBeforeTaskSucceeded() {
        OperationTask task = task("task-success", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTask = task;
        stepRepository.stepsByTask.put(task.id(), List.of(step("step-a", task.id(), 1, "CREATE_KEEPER_UNITSET")));

        TaskRunner runner = runner(new SuccessHandler());
        runner.pollOnce();

        assertThat(taskRepository.timeoutSweepCount).isEqualTo(1);
        assertThat(stepRepository.step("step-a").status()).isEqualTo(OperationTaskStepStatus.SUCCEEDED);
        assertThat(taskRepository.task(task.id()).status()).isEqualTo(OperationTaskStatus.SUCCEEDED);
    }

    @Test
    void failingHandlerFailsCurrentStepSkipsRemainingAndFailsTaskWithSanitizedReason() {
        OperationTask task = task("task-failed", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTask = task;
        stepRepository.stepsByTask.put(
                task.id(),
                List.of(
                        step("step-a", task.id(), 1, "CREATE_KEEPER_UNITSET"),
                        step("step-b", task.id(), 2, "CREATE_CH_UNITSET")));

        TaskRunner runner = runner(context -> {
            context.startStep("CREATE_KEEPER_UNITSET");
            throw new IllegalStateException("boom password=raw\n    at com.example.Bad.run(Bad.java:1)");
        });
        runner.pollOnce();

        assertThat(stepRepository.step("step-a").status()).isEqualTo(OperationTaskStepStatus.FAILED);
        assertThat(stepRepository.step("step-b").status()).isEqualTo(OperationTaskStepStatus.SKIPPED);
        assertThat(taskRepository.task(task.id()).status()).isEqualTo(OperationTaskStatus.FAILED);
        assertThat(taskRepository.task(task.id()).failureReason())
                .doesNotContain("password")
                .doesNotContain("com.example")
                .hasSizeLessThanOrEqualTo(1024);
    }

    @Test
    void failureReasonRedactsJdbcUrlsAndSqlText() {
        OperationTask task = task("task-sensitive-failed", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTask = task;
        stepRepository.stepsByTask.put(task.id(), List.of(step("step-sensitive", task.id(), 1, "VERIFY")));

        TaskRunner runner = runner(context -> {
            context.startStep("VERIFY");
            throw new IllegalStateException(
                    "failed jdbc:clickhouse://clickhouse-0.service.ns.svc.cluster.local:8123/default while executing SQL [SELECT 1]");
        });
        runner.pollOnce();

        assertThat(taskRepository.task(task.id()).failureReason())
                .doesNotContain("jdbc:clickhouse")
                .doesNotContain("clickhouse-0.service")
                .doesNotContain("SELECT 1")
                .isEqualTo(TaskFailureSanitizer.GENERIC_FAILURE_REASON);
    }

    @Test
    void failureReasonRedactsPrivateKeyMarkers() {
        OperationTask task = task("task-private-key-failed", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTask = task;
        stepRepository.stepsByTask.put(task.id(), List.of(step("step-private-key", task.id(), 1, "VERIFY")));
        String keyMarker = "BEGIN " + "PRIVATE KEY";

        TaskRunner runner = runner(context -> {
            context.startStep("VERIFY");
            throw new IllegalStateException("""
                    -----%s-----
                    raw-key-material
                    -----END PRIVATE KEY-----
                    """.formatted(keyMarker));
        });
        runner.pollOnce();

        assertThat(taskRepository.task(task.id()).failureReason())
                .doesNotContain(keyMarker)
                .doesNotContain("raw-key-material")
                .isEqualTo(TaskFailureSanitizer.GENERIC_FAILURE_REASON);
    }

    @Test
    void timeoutSweepRunsBeforeClaimAndCollectsExpiredPendingTask() {
        OperationTask expired = task("task-expired", OperationTaskStatus.PENDING, NOW.minusSeconds(1));
        taskRepository.activeTasks.add(expired);
        stepRepository.stepsByTask.put(expired.id(), List.of(step("step-a", expired.id(), 1, "WAIT")));

        TaskRunner runner = runner(new SuccessHandler());
        runner.pollOnce();

        assertThat(taskRepository.task(expired.id()).status()).isEqualTo(OperationTaskStatus.TIMEOUT);
        assertThat(stepRepository.step("step-a").status()).isEqualTo(OperationTaskStepStatus.SKIPPED);
    }

    @Test
    void pollReturnsWhileHandlerContinuesInWorker() throws Exception {
        properties.setWorkerConcurrency(1);
        OperationTask task = task("task-async-worker", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTasks.add(task);
        stepRepository.stepsByTask.put(task.id(), List.of(step("step-a", task.id(), 1, "WAIT")));
        CountDownLatch handlerStarted = new CountDownLatch(1);
        CountDownLatch releaseHandler = new CountDownLatch(1);
        AtomicBoolean handlerFinished = new AtomicBoolean(false);
        BoundedTaskWorkerExecutor workerExecutor = new BoundedTaskWorkerExecutor(properties);
        ExecutorService pollExecutor = Executors.newSingleThreadExecutor();

        TaskRunner runner = runner(workerExecutor, context -> {
            context.startStep("WAIT");
            handlerStarted.countDown();
            awaitLatch(releaseHandler);
            context.succeedStep("WAIT", JSON.objectNode().put("ready", true));
            handlerFinished.set(true);
        });
        Future<?> poll = pollExecutor.submit(runner::pollOnce);

        try {
            assertThat(handlerStarted.await(1, TimeUnit.SECONDS)).isTrue();
            poll.get(200, TimeUnit.MILLISECONDS);
            assertThat(handlerFinished).isFalse();
        } finally {
            releaseHandler.countDown();
            poll.get(1, TimeUnit.SECONDS);
            awaitTaskStatus(task.id(), OperationTaskStatus.SUCCEEDED);
            pollExecutor.shutdownNow();
            workerExecutor.shutdownNow();
        }
    }

    @Test
    void workerConcurrencyRunsHandlersConcurrently() throws Exception {
        properties.setWorkerConcurrency(2);
        OperationTask first = task("task-concurrent-a", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        OperationTask second = task("task-concurrent-b", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTasks.addAll(List.of(first, second));
        stepRepository.stepsByTask.put(first.id(), List.of(step("step-a", first.id(), 1, "WAIT")));
        stepRepository.stepsByTask.put(second.id(), List.of(step("step-b", second.id(), 1, "WAIT")));
        CountDownLatch handlersStarted = new CountDownLatch(2);
        CountDownLatch releaseHandlers = new CountDownLatch(1);
        AtomicInteger activeHandlers = new AtomicInteger();
        AtomicInteger maxActiveHandlers = new AtomicInteger();
        BoundedTaskWorkerExecutor workerExecutor = new BoundedTaskWorkerExecutor(properties);

        TaskRunner runner = runner(workerExecutor, context -> {
            int active = activeHandlers.incrementAndGet();
            maxActiveHandlers.accumulateAndGet(active, Math::max);
            context.startStep("WAIT");
            handlersStarted.countDown();
            awaitLatch(releaseHandlers);
            activeHandlers.decrementAndGet();
            context.succeedStep("WAIT", JSON.objectNode().put("ready", true));
        });
        try {
            runner.pollOnce();

            assertThat(handlersStarted.await(1, TimeUnit.SECONDS)).isTrue();
            assertThat(maxActiveHandlers).hasValue(2);
        } finally {
            releaseHandlers.countDown();
            awaitTaskStatus(first.id(), OperationTaskStatus.SUCCEEDED);
            awaitTaskStatus(second.id(), OperationTaskStatus.SUCCEEDED);
            workerExecutor.shutdownNow();
        }
    }

    @Test
    void fullWorkerPoolDoesNotClaimAdditionalPendingTasks() throws Exception {
        properties.setWorkerConcurrency(1);
        OperationTask first = task("task-worker-full-a", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        OperationTask second = task("task-worker-full-b", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTasks.addAll(List.of(first, second));
        stepRepository.stepsByTask.put(first.id(), List.of(step("step-a", first.id(), 1, "WAIT")));
        stepRepository.stepsByTask.put(second.id(), List.of(step("step-b", second.id(), 1, "WAIT")));
        CountDownLatch handlerStarted = new CountDownLatch(1);
        CountDownLatch releaseHandler = new CountDownLatch(1);
        BoundedTaskWorkerExecutor workerExecutor = new BoundedTaskWorkerExecutor(properties);

        TaskRunner runner = runner(workerExecutor, context -> {
            context.startStep("WAIT");
            handlerStarted.countDown();
            awaitLatch(releaseHandler);
            context.succeedStep("WAIT", JSON.objectNode().put("ready", true));
        });
        try {
            runner.pollOnce();
            assertThat(handlerStarted.await(1, TimeUnit.SECONDS)).isTrue();

            runner.pollOnce();

            assertThat(taskRepository.task(first.id()).status()).isEqualTo(OperationTaskStatus.RUNNING);
            assertThat(taskRepository.task(second.id()).status()).isEqualTo(OperationTaskStatus.PENDING);
        } finally {
            releaseHandler.countDown();
            awaitTaskStatus(first.id(), OperationTaskStatus.SUCCEEDED);
            workerExecutor.shutdownNow();
        }
    }

    @Test
    void timeoutSweepRunsWhileWorkerHandlerIsBlocked() throws Exception {
        MutableClock mutableClock = new MutableClock(Instant.parse("2026-06-01T02:30:00Z"), ZoneId.of("Asia/Shanghai"));
        clock = mutableClock;
        properties.setWorkerConcurrency(1);
        OperationTask task = task("task-blocked-timeout", OperationTaskStatus.PENDING, NOW.plusSeconds(1));
        taskRepository.claimableTasks.add(task);
        stepRepository.stepsByTask.put(task.id(), List.of(step("step-a", task.id(), 1, "WAIT")));
        CountDownLatch handlerStarted = new CountDownLatch(1);
        CountDownLatch releaseHandler = new CountDownLatch(1);
        BoundedTaskWorkerExecutor workerExecutor = new BoundedTaskWorkerExecutor(properties);

        TaskRunner runner = runner(workerExecutor, context -> {
            context.startStep("WAIT");
            handlerStarted.countDown();
            awaitLatch(releaseHandler);
            context.succeedStep("WAIT", JSON.objectNode().put("ready", true));
        });
        try {
            runner.pollOnce();
            assertThat(handlerStarted.await(1, TimeUnit.SECONDS)).isTrue();

            mutableClock.advance(Duration.ofSeconds(2));
            runner.pollOnce();

            assertThat(taskRepository.task(task.id()).status()).isEqualTo(OperationTaskStatus.TIMEOUT);
            assertThat(stepRepository.step("step-a").status()).isEqualTo(OperationTaskStepStatus.TIMEOUT);
        } finally {
            releaseHandler.countDown();
            awaitTaskStatus(task.id(), OperationTaskStatus.TIMEOUT);
            workerExecutor.shutdownNow();
        }
    }

    @Test
    void timeoutSweepUsesRuntimeTransitionSourceForPendingTask() {
        OperationTask expired = task("task-pending-timeout-source", OperationTaskStatus.PENDING, NOW.minusSeconds(1));
        taskRepository.activeTasks.add(expired);
        stepRepository.stepsByTask.put(expired.id(), List.of(step("step-a", expired.id(), 1, "WAIT")));
        RecordingStateMachine stateMachine = new RecordingStateMachine();

        TaskRunner runner = runner(stateMachine, new SuccessHandler());
        runner.pollOnce();

        assertThat(stateMachine.taskTransitionSources).contains(TaskTransitionSource.RUNTIME);
        assertThat(stateMachine.taskTransitionSources).doesNotContain(TaskTransitionSource.ORPHAN_RECONCILIATION);
    }

    @Test
    void failedTaskDoesNotFinalizeStepsWhenGuardedTaskTransitionLosesRace() {
        OperationTask task = task("task-failed-race", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTask = task;
        taskRepository.blockedTransitionTarget = OperationTaskStatus.FAILED;
        stepRepository.stepsByTask.put(task.id(), List.of(step("step-a", task.id(), 1, "WAIT")));

        TaskRunner runner = runner(context -> {
            context.startStep("WAIT");
            throw new IllegalStateException("boom");
        });
        runner.pollOnce();

        assertThat(stepRepository.finalizeCount).isZero();
        assertThat(stepRepository.step("step-a").status()).isEqualTo(OperationTaskStepStatus.RUNNING);
    }

    @Test
    void timeoutTaskDoesNotFinalizeStepsWhenGuardedTaskTransitionLosesRace() {
        OperationTask expired = task("task-timeout-race", OperationTaskStatus.PENDING, NOW.minusSeconds(1));
        taskRepository.activeTasks.add(expired);
        taskRepository.blockedTransitionTarget = OperationTaskStatus.TIMEOUT;
        stepRepository.stepsByTask.put(expired.id(), List.of(step("step-a", expired.id(), 1, "WAIT")));

        TaskRunner runner = runner(new SuccessHandler());
        runner.pollOnce();

        assertThat(stepRepository.finalizeCount).isZero();
        assertThat(stepRepository.step("step-a").status()).isEqualTo(OperationTaskStepStatus.PENDING);
    }

    @Test
    void deadlineBoundaryBeforeStepUpdateTurnsRunningTaskTimeoutWithoutInterruptingJavaHandler() {
        MutableClock mutableClock = new MutableClock(Instant.parse("2026-06-01T02:30:00Z"), ZoneId.of("Asia/Shanghai"));
        clock = mutableClock;
        OperationTask task = task("task-timeout", OperationTaskStatus.PENDING, NOW.plusSeconds(5));
        taskRepository.claimableTask = task;
        stepRepository.stepsByTask.put(
                task.id(),
                List.of(
                        step("step-a", task.id(), 1, "WAIT_READY"),
                        step("step-b", task.id(), 2, "VERIFY")));
        AtomicInteger invoked = new AtomicInteger();

        TaskRunner runner = runner(context -> {
            invoked.incrementAndGet();
            context.startStep("WAIT_READY");
            mutableClock.advance(Duration.ofSeconds(6));
            context.succeedStep("WAIT_READY", JSON.objectNode().put("ready", true));
        });
        runner.pollOnce();

        assertThat(invoked).hasValue(1);
        assertThat(taskRepository.task(task.id()).status()).isEqualTo(OperationTaskStatus.TIMEOUT);
        assertThat(stepRepository.step("step-a").status()).isEqualTo(OperationTaskStepStatus.TIMEOUT);
        assertThat(stepRepository.step("step-b").status()).isEqualTo(OperationTaskStepStatus.SKIPPED);
    }

    @Test
    void unsupportedHandlerTypeFailsTaskWithControlledReason() {
        OperationTask task = task("task-unsupported", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.claimableTask = task;
        stepRepository.stepsByTask.put(task.id(), List.of(step("step-a", task.id(), 1, "WAIT")));

        TaskRunner runner = runner();
        runner.pollOnce();

        assertThat(taskRepository.task(task.id()).status()).isEqualTo(OperationTaskStatus.FAILED);
        assertThat(taskRepository.task(task.id()).failureReason()).isEqualTo("Unsupported task handler");
        assertThat(stepRepository.step("step-a").status()).isEqualTo(OperationTaskStepStatus.SKIPPED);
    }

    @Test
    void orphanReconcilerCollectsPendingAndRunningBeforePolling() {
        OperationTask pending = task("task-pending", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        OperationTask running = task("task-running", OperationTaskStatus.RUNNING, NOW.plusMinutes(5));
        OperationTask expired = task("task-expired", OperationTaskStatus.RUNNING, NOW.minusSeconds(1));
        taskRepository.activeTasks.addAll(List.of(pending, running, expired));
        stepRepository.stepsByTask.put(pending.id(), List.of(step("step-pending", pending.id(), 1, "WAIT")));
        stepRepository.stepsByTask.put(running.id(), List.of(runningStep("step-running", running.id(), 1, "WAIT")));
        stepRepository.stepsByTask.put(expired.id(), List.of(runningStep("step-expired", expired.id(), 1, "WAIT")));

        new OrphanTaskReconciler(taskRepository, stepRepository, new TaskStateMachine(), CLOCK).reconcile();

        assertThat(taskRepository.task(pending.id()).status()).isEqualTo(OperationTaskStatus.FAILED);
        assertThat(taskRepository.task(running.id()).status()).isEqualTo(OperationTaskStatus.FAILED);
        assertThat(taskRepository.task(expired.id()).status()).isEqualTo(OperationTaskStatus.TIMEOUT);
        assertThat(stepRepository.step("step-pending").status()).isEqualTo(OperationTaskStepStatus.SKIPPED);
        assertThat(stepRepository.step("step-running").status()).isEqualTo(OperationTaskStepStatus.FAILED);
        assertThat(stepRepository.step("step-expired").status()).isEqualTo(OperationTaskStepStatus.TIMEOUT);
    }

    @Test
    void orphanReconcilerDoesNotFinalizeStepsWhenGuardedTaskTransitionLosesRace() {
        OperationTask pending = task("task-orphan-race", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.activeTasks.add(pending);
        taskRepository.blockedTransitionTarget = OperationTaskStatus.FAILED;
        stepRepository.stepsByTask.put(pending.id(), List.of(step("step-pending", pending.id(), 1, "WAIT")));

        new OrphanTaskReconciler(taskRepository, stepRepository, new TaskStateMachine(), CLOCK).reconcile();

        assertThat(stepRepository.finalizeCount).isZero();
        assertThat(stepRepository.step("step-pending").status()).isEqualTo(OperationTaskStepStatus.PENDING);
    }

    @Test
    void orphanStartupReconciliationMarksStartupGateAfterSuccessfulReconcile() {
        OperationTask pending = task("task-orphan-startup", OperationTaskStatus.PENDING, NOW.plusMinutes(5));
        taskRepository.activeTasks.add(pending);
        stepRepository.stepsByTask.put(pending.id(), List.of(step("step-pending", pending.id(), 1, "WAIT")));
        TaskRuntimeStartupGate startupGate = new TaskRuntimeStartupGate();

        new OrphanTaskReconciler(
                        taskRepository,
                        stepRepository,
                        new TaskStateMachine(),
                        CLOCK,
                        runtimeProperties(),
                        startupGate)
                .reconcileOnStartup();

        assertThat(startupGate.isReconciled()).isTrue();
        assertThat(taskRepository.task(pending.id()).status()).isEqualTo(OperationTaskStatus.FAILED);
    }

    @Test
    void orphanStartupReconciliationFailureKeepsGateClosedAndLogs(CapturedOutput output) {
        RuntimeException failure = new IllegalStateException("database unavailable");
        taskRepository.findActiveTasksFailure = failure;
        TaskRuntimeStartupGate startupGate = new TaskRuntimeStartupGate();
        OrphanTaskReconciler reconciler = new OrphanTaskReconciler(
                taskRepository,
                stepRepository,
                new TaskStateMachine(),
                CLOCK,
                runtimeProperties(),
                startupGate);

        assertThatThrownBy(reconciler::reconcileOnStartup).isSameAs(failure);

        assertThat(startupGate.isReconciled()).isFalse();
        assertThat(output).contains("Task runtime startup reconciliation failed; polling remains disabled");
    }

    private TaskRunner runner(TaskHandler... handlers) {
        return runner(new TaskStateMachine(), new DirectTaskWorkerExecutor(), handlers);
    }

    private TaskRunner runner(TaskStateMachine stateMachine, TaskHandler... handlers) {
        return runner(stateMachine, new DirectTaskWorkerExecutor(), handlers);
    }

    private TaskRunner runner(TaskWorkerExecutor workerExecutor, TaskHandler... handlers) {
        return runner(new TaskStateMachine(), workerExecutor, handlers);
    }

    private TaskRunner runner(TaskWorkerExecutor workerExecutor, HandlerBody body) {
        return runner(workerExecutor, runnerHandler(body));
    }

    private TaskRunner runner(
            TaskStateMachine stateMachine,
            TaskWorkerExecutor workerExecutor,
            TaskHandler... handlers) {
        return new TaskRunner(
                taskRepository,
                stepRepository,
                new TaskHandlerRegistry(List.of(handlers)),
                stateMachine,
                properties,
                clock,
                workerExecutor);
    }

    private static TaskRuntimeProperties runtimeProperties() {
        TaskRuntimeProperties properties = new TaskRuntimeProperties();
        properties.setWorkerConcurrency(2);
        properties.setDefaultTimeout(Duration.ofMinutes(30));
        return properties;
    }

    private static OperationTask task(String id, OperationTaskStatus status, LocalDateTime deadline) {
        return new OperationTask(
                id,
                "cluster-a",
                OperationTaskType.CREATE,
                status,
                null,
                JSON.objectNode(),
                deadline,
                status == OperationTaskStatus.RUNNING ? NOW.minusMinutes(1) : null,
                null,
                NOW.minusMinutes(2));
    }

    private static OperationTaskStep step(String id, String taskId, int seq, String stepCode) {
        return new OperationTaskStep(
                id,
                taskId,
                seq,
                stepCode,
                stepCode,
                OperationTaskStepStatus.PENDING,
                null,
                null,
                null,
                null,
                null);
    }

    private static OperationTaskStep runningStep(String id, String taskId, int seq, String stepCode) {
        return new OperationTaskStep(
                id,
                taskId,
                seq,
                stepCode,
                stepCode,
                OperationTaskStepStatus.RUNNING,
                null,
                null,
                null,
                NOW.minusMinutes(1),
                null);
    }

    private interface HandlerBody {
        void execute(TaskExecutionContext context);
    }

    private static final class SuccessHandler implements TaskHandler {
        @Override
        public OperationTaskType taskType() {
            return OperationTaskType.CREATE;
        }

        @Override
        public void execute(TaskExecutionContext context) {
            context.startStep("CREATE_KEEPER_UNITSET");
            context.succeedStep("CREATE_KEEPER_UNITSET", JSON.objectNode().put("ready", true));
        }
    }

    private static TaskHandler runnerHandler(HandlerBody body) {
        return new TaskHandler() {
            @Override
            public OperationTaskType taskType() {
                return OperationTaskType.CREATE;
            }

            @Override
            public void execute(TaskExecutionContext context) {
                body.execute(context);
            }
        };
    }

    private TaskRunner runner(HandlerBody body) {
        return runner(runnerHandler(body));
    }

    private void awaitTaskStatus(String taskId, OperationTaskStatus status) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            OperationTask task = taskRepository.task(taskId);
            if (task != null && task.status() == status) {
                return;
            }
            Thread.sleep(10);
        }
        assertThat(taskRepository.task(taskId).status()).isEqualTo(status);
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for test latch");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for test latch", exception);
        }
    }

    private static final class DirectTaskWorkerExecutor implements TaskWorkerExecutor {
        private int acquiredWorkers;

        @Override
        public boolean tryAcquireWorker() {
            acquiredWorkers++;
            return true;
        }

        @Override
        public void executeWithAcquiredWorker(Runnable task) {
            try {
                task.run();
            } finally {
                releaseAcquiredWorker();
            }
        }

        @Override
        public void releaseAcquiredWorker() {
            acquiredWorkers--;
        }
    }

    private static final class FakeTaskRepository extends OperationTaskRepository {
        private final Map<String, OperationTask> tasks = new LinkedHashMap<>();
        private final List<OperationTask> activeTasks = new ArrayList<>();
        private final List<OperationTask> claimableTasks = new ArrayList<>();
        private OperationTask claimableTask;
        private int timeoutSweepCount;
        private int claimAttempts;
        private OperationTaskStatus blockedTransitionTarget;
        private RuntimeException findActiveTasksFailure;

        FakeTaskRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public synchronized List<OperationTask> findExpiredActiveTasks(LocalDateTime now) {
            timeoutSweepCount++;
            List<OperationTask> expired = new ArrayList<>();
            for (OperationTask task : activeSnapshot()) {
                tasks.put(task.id(), task);
                if (task.deadline() != null && task.deadline().isBefore(now)) {
                    expired.add(task);
                }
            }
            return expired;
        }

        @Override
        public synchronized Optional<OperationTask> claimNextPending(LocalDateTime now) {
            claimAttempts++;
            if (claimableTask != null) {
                claimableTasks.add(claimableTask);
                claimableTask = null;
            }
            for (int index = 0; index < claimableTasks.size(); index++) {
                OperationTask candidate = claimableTasks.get(index);
                if (candidate.deadline() != null && !candidate.deadline().isAfter(now)) {
                    continue;
                }
                claimableTasks.remove(index);
                OperationTask running = withStatus(candidate, OperationTaskStatus.RUNNING, null, now, null);
                tasks.put(running.id(), running);
                addOrReplaceActiveTask(running);
                return Optional.of(running);
            }
            return Optional.empty();
        }

        @Override
        public synchronized List<OperationTask> findActiveTasks() {
            if (findActiveTasksFailure != null) {
                throw findActiveTasksFailure;
            }
            activeTasks.forEach(task -> tasks.put(task.id(), task));
            return activeSnapshot();
        }

        @Override
        public synchronized boolean transitionStatus(
                String id,
                OperationTaskStatus expectedStatus,
                OperationTaskStatus targetStatus,
                String failureReason,
                LocalDateTime now) {
            if (targetStatus == blockedTransitionTarget) {
                return false;
            }
            OperationTask task = tasks.get(id);
            if (task == null && claimableTask != null && claimableTask.id().equals(id)) {
                task = claimableTask;
            }
            if (task == null) {
                task = claimableTasks.stream()
                        .filter(candidate -> candidate.id().equals(id))
                        .findFirst()
                        .orElse(null);
            }
            if (task == null || task.status() != expectedStatus) {
                return false;
            }
            OperationTask updated = withStatus(
                    task,
                    targetStatus,
                    failureReason,
                    targetStatus == OperationTaskStatus.RUNNING ? now : task.startedAt(),
                    now);
            tasks.put(id, updated);
            if (isActive(updated.status())) {
                addOrReplaceActiveTask(updated);
            } else {
                activeTasks.removeIf(activeTask -> activeTask.id().equals(id));
            }
            return true;
        }

        private synchronized OperationTask task(String id) {
            OperationTask task = tasks.get(id);
            if (task != null) {
                return task;
            }
            if (claimableTask != null && claimableTask.id().equals(id)) {
                return claimableTask;
            }
            return claimableTasks.stream()
                    .filter(candidate -> candidate.id().equals(id))
                    .findFirst()
                    .orElse(null);
        }

        private List<OperationTask> activeSnapshot() {
            Map<String, OperationTask> snapshot = new LinkedHashMap<>();
            for (OperationTask task : activeTasks) {
                snapshot.put(task.id(), task);
            }
            for (OperationTask task : tasks.values()) {
                if (isActive(task.status())) {
                    snapshot.put(task.id(), task);
                }
            }
            return List.copyOf(snapshot.values());
        }

        private void addOrReplaceActiveTask(OperationTask task) {
            activeTasks.removeIf(activeTask -> activeTask.id().equals(task.id()));
            activeTasks.add(task);
        }

        private boolean isActive(OperationTaskStatus status) {
            return status == OperationTaskStatus.PENDING || status == OperationTaskStatus.RUNNING;
        }

        private OperationTask withStatus(
                OperationTask task,
                OperationTaskStatus status,
                String failureReason,
                LocalDateTime startedAt,
                LocalDateTime finishedAt) {
            return new OperationTask(
                    task.id(),
                    task.clusterId(),
                    task.type(),
                    status,
                    failureReason,
                    task.params(),
                    task.deadline(),
                    startedAt,
                    status == OperationTaskStatus.SUCCEEDED
                            || status == OperationTaskStatus.FAILED
                            || status == OperationTaskStatus.TIMEOUT ? finishedAt : task.finishedAt(),
                    task.createdAt());
        }
    }

    private static final class FakeStepRepository extends OperationTaskStepRepository {
        private final Map<String, List<OperationTaskStep>> stepsByTask = new LinkedHashMap<>();
        private int finalizeCount;

        FakeStepRepository() {
            super(null, new ObjectMapper());
        }

        @Override
        public synchronized List<OperationTaskStep> findByTaskId(String taskId) {
            return stepsByTask.getOrDefault(taskId, List.of());
        }

        @Override
        public synchronized Optional<OperationTaskStep> findByTaskIdAndStepCode(String taskId, String stepCode) {
            return findByTaskId(taskId).stream().filter(step -> step.stepCode().equals(stepCode)).findFirst();
        }

        @Override
        public synchronized boolean transitionStatus(
                String id,
                OperationTaskStepStatus expectedStatus,
                OperationTaskStepStatus targetStatus,
                String failureReason,
                tools.jackson.databind.JsonNode resultJson,
                LocalDateTime now) {
            OperationTaskStep step = step(id);
            if (step == null || step.status() != expectedStatus) {
                return false;
            }
            replace(new OperationTaskStep(
                    step.id(),
                    step.taskId(),
                    step.seq(),
                    step.stepCode(),
                    step.name(),
                    targetStatus,
                    failureReason,
                    step.target(),
                    resultJson,
                    targetStatus == OperationTaskStepStatus.RUNNING ? now : step.startedAt(),
                    targetStatus == OperationTaskStepStatus.RUNNING ? null : now));
            return true;
        }

        @Override
        public synchronized int finalizeActiveStepsForTerminalTask(
                String taskId,
                OperationTaskStatus terminalStatus,
                String failureReason,
                LocalDateTime now) {
            finalizeCount++;
            int updated = 0;
            for (OperationTaskStep step : new ArrayList<>(findByTaskId(taskId))) {
                if (step.status() == OperationTaskStepStatus.PENDING) {
                    replace(new OperationTaskStep(
                            step.id(), step.taskId(), step.seq(), step.stepCode(), step.name(),
                            OperationTaskStepStatus.SKIPPED, null, step.target(), step.resultJson(), null, now));
                    updated++;
                }
                if (step.status() == OperationTaskStepStatus.RUNNING) {
                    OperationTaskStepStatus status = terminalStatus == OperationTaskStatus.TIMEOUT
                            ? OperationTaskStepStatus.TIMEOUT
                            : OperationTaskStepStatus.FAILED;
                    replace(new OperationTaskStep(
                            step.id(), step.taskId(), step.seq(), step.stepCode(), step.name(),
                            status, failureReason, step.target(), step.resultJson(), step.startedAt(), now));
                    updated++;
                }
            }
            return updated;
        }

        @Override
        public synchronized boolean hasActiveSteps(String taskId) {
            return findByTaskId(taskId).stream()
                    .anyMatch(step -> step.status() == OperationTaskStepStatus.PENDING
                            || step.status() == OperationTaskStepStatus.RUNNING);
        }

        private synchronized OperationTaskStep step(String id) {
            return stepsByTask.values().stream()
                    .flatMap(List::stream)
                    .filter(step -> step.id().equals(id))
                    .findFirst()
                    .orElse(null);
        }

        private synchronized void replace(OperationTaskStep replacement) {
            List<OperationTaskStep> steps = new ArrayList<>(stepsByTask.get(replacement.taskId()));
            for (int i = 0; i < steps.size(); i++) {
                if (steps.get(i).id().equals(replacement.id())) {
                    steps.set(i, replacement);
                    stepsByTask.put(replacement.taskId(), steps);
                    return;
                }
            }
        }
    }

    private static final class RecordingStateMachine extends TaskStateMachine {
        private final List<TaskTransitionSource> taskTransitionSources = new ArrayList<>();

        @Override
        public void validateTaskTransition(
                OperationTaskStatus from,
                OperationTaskStatus to,
                TaskTransitionSource source) {
            taskTransitionSources.add(source);
            super.validateTaskTransition(from, to, source);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant instant;
        private final ZoneId zone;

        private MutableClock(Instant instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
