package com.bsgai.clickhouseops.service.cluster.scale;

import com.bsgai.clickhouseops.dto.cluster.scale.ScaleUpResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Service
public class ScaleUpCommandService {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final int FROM_REPLICAS = 2;
    private static final int TARGET_REPLICAS = 3;
    private static final int KEEPER_REPLICAS = 3;

    private final ClusterRepository clusterRepository;
    private final OperationTaskRepository taskRepository;
    private final TaskCommandService taskCommandService;
    private final ScaleUpProperties properties;

    public ScaleUpCommandService(
            ClusterRepository clusterRepository,
            OperationTaskRepository taskRepository,
            TaskCommandService taskCommandService,
            ScaleUpProperties properties) {
        this.clusterRepository = clusterRepository;
        this.taskRepository = taskRepository;
        this.taskCommandService = taskCommandService;
        this.properties = properties;
    }

    @Transactional
    public ScaleUpResponse submit(String clusterId) {
        Cluster cluster = clusterRepository.findActiveById(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND));
        if (cluster.lifecyclePhase() != ClusterLifecyclePhase.RUNNING) {
            throw new BusinessException(ApiErrorCode.CLUSTER_SCALE_UP_STATE_CONFLICT);
        }
        OperationTask activeTask = taskRepository.findActiveByClusterId(cluster.id()).orElse(null);
        if (activeTask != null) {
            if (activeTask.type() == OperationTaskType.SCALE_OUT) {
                return response(activeTask, activeTask.params());
            }
            throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
        }
        if (cluster.chReplicas() != FROM_REPLICAS || cluster.keeperReplicas() != KEEPER_REPLICAS) {
            throw new BusinessException(ApiErrorCode.CLUSTER_SCALE_UP_STATE_CONFLICT);
        }

        ObjectNode params = taskParams(cluster);
        OperationTask task = taskCommandService.createTask(
                cluster.id(),
                OperationTaskType.SCALE_OUT,
                params,
                taskSteps(cluster),
                properties.getTaskTimeout());
        return response(task, params);
    }

    private ScaleUpResponse response(OperationTask task, JsonNode params) {
        return new ScaleUpResponse(
                task.clusterId(),
                task.id(),
                task.type().name(),
                task.status().name(),
                integer(params, "fromReplicas"),
                integer(params, "targetReplicas"));
    }

    private ObjectNode taskParams(Cluster cluster) {
        ObjectNode params = JSON.objectNode()
                .put("clusterId", cluster.id())
                .put("clusterName", cluster.name())
                .put("namespace", cluster.namespace())
                .put("fromReplicas", cluster.chReplicas())
                .put("targetReplicas", TARGET_REPLICAS)
                .put("keeperReplicas", cluster.keeperReplicas())
                .put("clickHouseCpu", cluster.chCpu())
                .put("clickHouseMemory", cluster.chMemory())
                .put("clickHouseDiskSize", cluster.chDiskSize())
                .put("monitoringEnabled", cluster.monitoringEnabled());
        if (cluster.storageClass() == null) {
            params.putNull("storageClass");
        } else {
            params.put("storageClass", cluster.storageClass());
        }
        return params;
    }

    private List<TaskStepPlan> taskSteps(Cluster cluster) {
        String clickHouseUnitSet = "unitset:" + cluster.name() + "-clickhouse";
        return List.of(
                new TaskStepPlan("PRECHECK_SCALE_UP", "scale:precheck"),
                new TaskStepPlan("RUN_PRE_SCALE_CHECKS", "scale:precheck"),
                new TaskStepPlan("WRITE_PRE_SCALE_SENTINEL", "clickhouse:sentinel"),
                new TaskStepPlan("APPLY_CLICKHOUSE_SCALE_OUT", clickHouseUnitSet),
                new TaskStepPlan("MARK_CLUSTER_EXPECTED_REPLICAS", "cluster:" + cluster.id()),
                new TaskStepPlan("WAIT_CLICKHOUSE_SCALE_READY", clickHouseUnitSet),
                new TaskStepPlan("VERIFY_CLICKHOUSE_TOPOLOGY", "clickhouse:topology"),
                new TaskStepPlan("VERIFY_PRE_SCALE_SENTINEL_ON_NEW_REPLICA", "clickhouse:2"),
                new TaskStepPlan("RUN_POST_SCALE_CHECKS", "scale:postcheck"),
                new TaskStepPlan("FINALIZE_SCALE_UP", "scale:finalize"));
    }

    private int integer(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null) {
            throw new BusinessException(ApiErrorCode.CLUSTER_SCALE_UP_STATE_CONFLICT);
        }
        return value.asInt();
    }
}
