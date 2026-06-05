package com.bsgai.clickhouseops.service.cluster.delete;

import com.bsgai.clickhouseops.dto.cluster.delete.ClusterDeleteResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Service
public class ClusterDeleteCommandService {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final ClusterDeletePlanner planner;
    private final ClusterRepository clusterRepository;
    private final OperationTaskRepository taskRepository;
    private final TaskCommandService taskCommandService;
    private final ClusterDeleteProperties properties;
    private final Clock clock;

    public ClusterDeleteCommandService(
            ClusterDeletePlanner planner,
            ClusterRepository clusterRepository,
            OperationTaskRepository taskRepository,
            TaskCommandService taskCommandService,
            ClusterDeleteProperties properties,
            Clock clock) {
        this.planner = planner;
        this.clusterRepository = clusterRepository;
        this.taskRepository = taskRepository;
        this.taskCommandService = taskCommandService;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public ClusterDeleteResponse delete(String clusterId) {
        Cluster cluster = clusterRepository.findActiveById(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND));
        Optional<OperationTask> activeTask = taskRepository.findActiveByClusterId(cluster.id());
        if (activeTask.isPresent()) {
            return resolveActiveTask(cluster, activeTask.orElseThrow());
        }
        if (!isSubmittable(cluster.lifecyclePhase())) {
            throw new BusinessException(ApiErrorCode.CLUSTER_DELETE_STATE_CONFLICT);
        }

        ClusterDeletePlan plan = planner.plan(cluster);
        boolean updated = clusterRepository.updateLifecycle(
                cluster.id(),
                cluster.lifecyclePhase(),
                ClusterLifecyclePhase.DELETING,
                LocalDateTime.now(clock));
        if (!updated) {
            throw new BusinessException(ApiErrorCode.CLUSTER_DELETE_STATE_CONFLICT);
        }
        OperationTask task = taskCommandService.createTask(
                cluster.id(),
                OperationTaskType.DELETE,
                taskParams(plan),
                plan.taskStepPlan(),
                properties.getTaskTimeout());
        return new ClusterDeleteResponse(cluster.id(), task.id(), task.status().name());
    }

    private ClusterDeleteResponse resolveActiveTask(Cluster cluster, OperationTask activeTask) {
        if (cluster.lifecyclePhase() == ClusterLifecyclePhase.CREATING) {
            throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
        }
        if (activeTask.type() != OperationTaskType.DELETE) {
            throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
        }
        if (cluster.lifecyclePhase() == ClusterLifecyclePhase.RUNNING
                || cluster.lifecyclePhase() == ClusterLifecyclePhase.CREATE_FAILED
                || cluster.lifecyclePhase() == ClusterLifecyclePhase.DELETE_FAILED
                || cluster.lifecyclePhase() == ClusterLifecyclePhase.DELETING) {
            return new ClusterDeleteResponse(cluster.id(), activeTask.id(), activeTask.status().name());
        }
        throw new BusinessException(ApiErrorCode.CLUSTER_DELETE_STATE_CONFLICT);
    }

    private boolean isSubmittable(ClusterLifecyclePhase phase) {
        return phase == ClusterLifecyclePhase.RUNNING
                || phase == ClusterLifecyclePhase.CREATE_FAILED
                || phase == ClusterLifecyclePhase.DELETE_FAILED;
    }

    private JsonNode taskParams(ClusterDeletePlan plan) {
        ObjectNode params = JSON.objectNode();
        params.put("clusterId", plan.clusterId());
        params.put("name", plan.clusterName());
        params.put("namespace", plan.namespace());
        params.put("clickHouseVersion", plan.clickHouseVersion());
        params.put("clickHouseReplicas", plan.clickHouseReplicas());
        params.put("keeperReplicas", plan.keeperReplicas());
        return params;
    }
}
