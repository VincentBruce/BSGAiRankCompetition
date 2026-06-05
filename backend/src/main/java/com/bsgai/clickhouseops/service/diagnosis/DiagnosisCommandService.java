package com.bsgai.clickhouseops.service.diagnosis;

import com.bsgai.clickhouseops.dto.diagnosis.SubmitDiagnosisResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRun;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Service
public class DiagnosisCommandService {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final ClusterRepository clusterRepository;
    private final TaskCommandService taskCommandService;
    private final DiagnosisRunRepository runRepository;
    private final Clock clock;

    public DiagnosisCommandService(
            ClusterRepository clusterRepository,
            TaskCommandService taskCommandService,
            DiagnosisRunRepository runRepository,
            Clock clock) {
        this.clusterRepository = clusterRepository;
        this.taskCommandService = taskCommandService;
        this.runRepository = runRepository;
        this.clock = clock;
    }

    @Transactional
    public SubmitDiagnosisResponse submit(String clusterId) {
        Cluster cluster = clusterRepository.findActiveById(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND));
        if (cluster.lifecyclePhase() != ClusterLifecyclePhase.RUNNING) {
            throw new BusinessException(ApiErrorCode.CLUSTER_DIAGNOSIS_STATE_CONFLICT);
        }

        String requestedDiagnosisId = newId();
        OperationTask task = taskCommandService.createTask(
                cluster.id(),
                OperationTaskType.HEALTH_DIAGNOSIS,
                taskParams(requestedDiagnosisId, cluster),
                taskSteps());
        DiagnosisRun run = runRepository.findByTaskId(task.id())
                .orElseGet(() -> insertRunFromTask(cluster.id(), task));
        return new SubmitDiagnosisResponse(run.id(), task.id(), run.status().name());
    }

    private DiagnosisRun insertRunFromTask(String clusterId, OperationTask task) {
        String diagnosisId = requiredText(task.params(), "diagnosisId");
        LocalDateTime now = LocalDateTime.now(clock);
        DiagnosisRun run = new DiagnosisRun(
                diagnosisId,
                clusterId,
                task.id(),
                DiagnosisRunStatus.PENDING,
                null,
                null,
                null,
                null,
                now,
                now);
        runRepository.insert(run);
        return run;
    }

    private ObjectNode taskParams(String diagnosisId, Cluster cluster) {
        return JSON.objectNode()
                .put("diagnosisId", diagnosisId)
                .put("clusterId", cluster.id())
                .put("clusterName", cluster.name())
                .put("namespace", cluster.namespace())
                .put("clickHouseReplicas", cluster.chReplicas())
                .put("keeperReplicas", cluster.keeperReplicas());
    }

    private List<TaskStepPlan> taskSteps() {
        return List.of(
                new TaskStepPlan("MARK_DIAGNOSIS_RUNNING", "diagnosis:status"),
                new TaskStepPlan("CHECK_KUBERNETES", "diagnosis:kubernetes"),
                new TaskStepPlan("CHECK_CLICKHOUSE", "diagnosis:clickhouse"),
                new TaskStepPlan("CHECK_PROMETHEUS", "diagnosis:prometheus"),
                new TaskStepPlan("FINALIZE_DIAGNOSIS", "diagnosis:finalize"));
    }

    private String requiredText(JsonNode params, String field) {
        JsonNode value = params == null ? null : params.get(field);
        if (value == null || value.asText().isBlank()) {
            throw new IllegalStateException("Missing task param: " + field);
        }
        return value.asText();
    }

    private String newId() {
        return UUID.randomUUID().toString();
    }
}
