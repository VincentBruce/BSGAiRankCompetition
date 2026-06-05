package com.bsgai.clickhouseops.config.task;

import static org.assertj.core.api.Assertions.assertThat;

import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import com.bsgai.clickhouseops.task.TaskHandlerRegistry;
import com.bsgai.clickhouseops.task.TaskRunner;
import com.bsgai.clickhouseops.task.TaskStateMachine;
import com.bsgai.clickhouseops.task.TaskWorkerExecutor;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class TaskRuntimeSchedulerContractTest {

    @Test
    void schedulerSkipsPollingUntilStartupReconciliationCompletes() {
        TaskRuntimeProperties properties = enabledProperties();
        TaskRuntimeStartupGate startupGate = new TaskRuntimeStartupGate();
        CountingTaskRunner taskRunner = new CountingTaskRunner(properties);
        TaskRuntimeScheduler scheduler = new TaskRuntimeScheduler(taskRunner, properties, startupGate);

        scheduler.pollIfEnabled();
        assertThat(taskRunner.pollCount).isZero();

        startupGate.markReconciled();
        scheduler.pollIfEnabled();
        assertThat(taskRunner.pollCount).isEqualTo(1);
    }

    @Test
    void schedulerSkipsPollingWhenRuntimeDisabledEvenAfterStartupReconciliation() {
        TaskRuntimeProperties properties = enabledProperties();
        properties.setEnabled(false);
        TaskRuntimeStartupGate startupGate = new TaskRuntimeStartupGate();
        startupGate.markReconciled();
        CountingTaskRunner taskRunner = new CountingTaskRunner(properties);
        TaskRuntimeScheduler scheduler = new TaskRuntimeScheduler(taskRunner, properties, startupGate);

        scheduler.pollIfEnabled();

        assertThat(taskRunner.pollCount).isZero();
    }

    private static TaskRuntimeProperties enabledProperties() {
        TaskRuntimeProperties properties = new TaskRuntimeProperties();
        properties.setEnabled(true);
        properties.setPollInterval(Duration.ofSeconds(1));
        properties.setWorkerConcurrency(1);
        return properties;
    }

    private static final class CountingTaskRunner extends TaskRunner {
        private int pollCount;

        private CountingTaskRunner(TaskRuntimeProperties properties) {
            super(
                    new OperationTaskRepository(null, new ObjectMapper()),
                    new OperationTaskStepRepository(null, new ObjectMapper()),
                    new TaskHandlerRegistry(List.of()),
                    new TaskStateMachine(),
                    properties,
                    Clock.systemUTC(),
                    new NoopTaskWorkerExecutor());
        }

        @Override
        public void pollOnce() {
            pollCount++;
        }
    }

    private static final class NoopTaskWorkerExecutor implements TaskWorkerExecutor {
        @Override
        public boolean tryAcquireWorker() {
            return false;
        }

        @Override
        public void executeWithAcquiredWorker(Runnable task) {
        }

        @Override
        public void releaseAcquiredWorker() {
        }
    }
}
