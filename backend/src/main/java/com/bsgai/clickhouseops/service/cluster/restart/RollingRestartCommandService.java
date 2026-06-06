package com.bsgai.clickhouseops.service.cluster.restart;

import com.bsgai.clickhouseops.dto.cluster.restart.RollingRestartResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Service
public class RollingRestartCommandService {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final ClusterRepository clusterRepository;
    private final TaskCommandService taskCommandService;
    private final RollingRestartProperties properties;

    public RollingRestartCommandService(
            ClusterRepository clusterRepository,
            TaskCommandService taskCommandService,
            RollingRestartProperties properties) {
        this.clusterRepository = clusterRepository;
        this.taskCommandService = taskCommandService;
        this.properties = properties;
    }

    @Transactional
    public RollingRestartResponse submit(String clusterId) {
        Cluster cluster = clusterRepository.findActiveById(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND));
        if (cluster.lifecyclePhase() != ClusterLifecyclePhase.RUNNING) {
            throw new BusinessException(ApiErrorCode.CLUSTER_ROLLING_RESTART_STATE_CONFLICT);
        }

        OperationTask task = taskCommandService.createTask(
                cluster.id(),
                OperationTaskType.ROLLING_RESTART,
                taskParams(cluster),
                taskSteps(cluster.chReplicas()),
                properties.getTaskTimeout());
        return new RollingRestartResponse(
                cluster.id(),
                task.id(),
                task.type().name(),
                task.status().name(),
                cluster.chReplicas());
    }

    private ObjectNode taskParams(Cluster cluster) {
        return JSON.objectNode()
                .put("clusterId", cluster.id())
                .put("clusterName", cluster.name())
                .put("namespace", cluster.namespace())
                .put("clickHouseReplicas", cluster.chReplicas());
    }

    private List<TaskStepPlan> taskSteps(int replicas) {
        List<TaskStepPlan> steps = new ArrayList<>();
        steps.add(new TaskStepPlan("PRECHECK_ROLLING_RESTART", "restart:precheck"));
        for (int index = 0; index < replicas; index++) {
            steps.add(new TaskStepPlan("DELETE_CLICKHOUSE_POD_" + index, "clickhouse:" + index));
            steps.add(new TaskStepPlan("WAIT_CLICKHOUSE_UNIT_READY_" + index, "clickhouse:" + index));
            steps.add(new TaskStepPlan("VERIFY_CLICKHOUSE_UNIT_" + index, "clickhouse:" + index));
        }
        return List.copyOf(steps);
    }
}
