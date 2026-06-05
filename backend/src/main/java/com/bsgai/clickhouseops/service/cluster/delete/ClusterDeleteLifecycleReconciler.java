package com.bsgai.clickhouseops.service.cluster.delete;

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
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.TriggerContext;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Component
public class ClusterDeleteLifecycleReconciler implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(ClusterDeleteLifecycleReconciler.class);

    private final ClusterRepository clusterRepository;
    private final OperationTaskRepository taskRepository;
    private final ClusterDeleteProperties properties;
    private final TaskRuntimeStartupGate startupGate;
    private final Clock clock;

    public ClusterDeleteLifecycleReconciler(
            ClusterRepository clusterRepository,
            OperationTaskRepository taskRepository,
            ClusterDeleteProperties properties,
            TaskRuntimeStartupGate startupGate,
            Clock clock) {
        this.clusterRepository = clusterRepository;
        this.taskRepository = taskRepository;
        this.properties = properties;
        this.startupGate = startupGate;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
        taskRegistrar.addTriggerTask(this::reconcileIfStartupComplete, this::nextExecution);
    }

    @Order(2)
    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        reconcileIfStartupComplete();
    }

    public void reconcileOnce() {
        LocalDateTime now = LocalDateTime.now(clock);
        for (Cluster cluster : clusterRepository.findByLifecycle(ClusterLifecyclePhase.DELETING)) {
            Optional<OperationTask> latestTask = taskRepository.findLatestByClusterId(cluster.id());
            if (latestTask.isEmpty()) {
                log.warn("Deleting cluster has no DELETE task; clusterId={}", cluster.id());
                continue;
            }
            OperationTask task = latestTask.orElseThrow();
            if (task.type() != OperationTaskType.DELETE) {
                continue;
            }
            if (task.status() == OperationTaskStatus.FAILED || task.status() == OperationTaskStatus.TIMEOUT) {
                clusterRepository.updateLifecycle(
                        cluster.id(),
                        ClusterLifecyclePhase.DELETING,
                        ClusterLifecyclePhase.DELETE_FAILED,
                        now);
            }
        }
    }

    private void reconcileIfStartupComplete() {
        if (startupGate.isReconciled()) {
            reconcileOnce();
        }
    }

    private Instant nextExecution(TriggerContext triggerContext) {
        Instant lastCompletion = triggerContext.lastCompletion();
        Instant baseline = lastCompletion == null ? Instant.now() : lastCompletion;
        return baseline.plus(properties.getLifecycleReconcileInterval());
    }
}
