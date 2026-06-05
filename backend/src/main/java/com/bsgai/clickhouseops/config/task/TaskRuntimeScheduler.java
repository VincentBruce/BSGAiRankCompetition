package com.bsgai.clickhouseops.config.task;

import com.bsgai.clickhouseops.task.TaskRunner;
import java.time.Instant;
import org.springframework.scheduling.TriggerContext;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Component
public class TaskRuntimeScheduler implements SchedulingConfigurer {

    private final TaskRunner taskRunner;
    private final TaskRuntimeProperties properties;
    private final TaskRuntimeStartupGate startupGate;

    public TaskRuntimeScheduler(
            TaskRunner taskRunner,
            TaskRuntimeProperties properties,
            TaskRuntimeStartupGate startupGate) {
        this.taskRunner = taskRunner;
        this.properties = properties;
        this.startupGate = startupGate;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
        taskRegistrar.addTriggerTask(this::pollIfEnabled, this::nextExecution);
    }

    void pollIfEnabled() {
        if (properties.isEnabled() && startupGate.isReconciled()) {
            taskRunner.pollOnce();
        }
    }

    private Instant nextExecution(TriggerContext triggerContext) {
        Instant lastCompletion = triggerContext.lastCompletion();
        Instant baseline = lastCompletion == null ? Instant.now() : lastCompletion;
        return baseline.plus(properties.getPollInterval());
    }
}
