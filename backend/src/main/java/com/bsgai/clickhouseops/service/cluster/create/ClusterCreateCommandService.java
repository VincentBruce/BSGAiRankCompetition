package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.dto.cluster.create.ClusterCreateResponse;
import com.bsgai.clickhouseops.dto.cluster.create.CreateClusterRequest;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Service
public class ClusterCreateCommandService {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final ClusterCreatePlanner planner;
    private final ClusterCreatePreflightService preflightService;
    private final ClusterRepository clusterRepository;
    private final CredentialRepository credentialRepository;
    private final ClusterResourceRepository resourceRepository;
    private final OperationTaskRepository taskRepository;
    private final TaskCommandService taskCommandService;
    private final ClusterCreateProperties properties;
    private final Clock clock;

    @Autowired
    public ClusterCreateCommandService(
            ClusterCreatePlanner planner,
            ClusterCreatePreflightService preflightService,
            ClusterRepository clusterRepository,
            CredentialRepository credentialRepository,
            ClusterResourceRepository resourceRepository,
            OperationTaskRepository taskRepository,
            TaskCommandService taskCommandService,
            ClusterCreateProperties properties,
            Clock clock) {
        this.planner = planner;
        this.preflightService = preflightService;
        this.clusterRepository = clusterRepository;
        this.credentialRepository = credentialRepository;
        this.resourceRepository = resourceRepository;
        this.taskRepository = taskRepository;
        this.taskCommandService = taskCommandService;
        this.properties = properties;
        this.clock = clock;
    }

    public ClusterCreateCommandService(
            ClusterCreatePlanner planner,
            ClusterCreatePreflightService preflightService,
            ClusterRepository clusterRepository,
            ClusterResourceRepository resourceRepository,
            OperationTaskRepository taskRepository,
            TaskCommandService taskCommandService,
            ClusterCreateProperties properties,
            Clock clock) {
        this(
                planner,
                preflightService,
                clusterRepository,
                null,
                resourceRepository,
                taskRepository,
                taskCommandService,
                properties,
                clock);
    }

    @Transactional
    public ClusterCreateResponse create(CreateClusterRequest request) {
        ClusterCreateCommand command = toCommand(request);
        Optional<Cluster> activeCluster = clusterRepository.findActiveByName(command.namespace(), command.name());
        if (activeCluster.isPresent()) {
            return resolveActiveClusterSubmission(activeCluster.orElseThrow());
        }
        ClusterCreatePlan plan = planner.createPlan(command);
        ClusterCreatePreflightResult preflight = preflightService.preflight(command);
        if (preflight.status() != ClusterCreatePreflightStatus.PASSED) {
            throw preflightException(preflight);
        }
        try {
            LocalDateTime now = LocalDateTime.now(clock);
            clusterRepository.insert(cluster(plan, command, now));
            if (credentialRepository != null) {
                credentialRepository.insert(credential(plan, now));
            }
            for (ClusterCreateResourceRef ref : plan.plannedResourceRefs()) {
                resourceRepository.insert(resource(plan.clusterId(), ref, now));
            }
            OperationTask task = taskCommandService.createTask(
                    plan.clusterId(),
                    OperationTaskType.CREATE,
                    taskParams(plan, command),
                    plan.taskStepPlan(),
                    properties.getTaskTimeout());
            return new ClusterCreateResponse(plan.clusterId(), task.id(), task.status().name());
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ApiErrorCode.CLUSTER_NAME_CONFLICT);
        }
    }

    private ClusterCreateResponse resolveActiveClusterSubmission(Cluster activeCluster) {
        Optional<OperationTask> activeTask = taskRepository.findActiveByClusterId(activeCluster.id());
        if (activeTask.isEmpty()) {
            throw new BusinessException(ApiErrorCode.CLUSTER_NAME_CONFLICT);
        }
        OperationTask task = activeTask.orElseThrow();
        if (task.type() != OperationTaskType.CREATE) {
            throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
        }
        return new ClusterCreateResponse(activeCluster.id(), task.id(), task.status().name());
    }

    private ClusterCreateCommand toCommand(CreateClusterRequest request) {
        try {
            return new ClusterCreateCommand(
                    request.name(),
                    request.namespace(),
                    request.clickHouseReplicas(),
                    request.clickHouseCpu(),
                    request.clickHouseMemory(),
                    request.clickHouseDiskSize(),
                    request.storageClass(),
                    request.normalizedMonitoringEnabled());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR);
        }
    }

    private BusinessException preflightException(ClusterCreatePreflightResult preflight) {
        return switch (preflight.failureReason()) {
            case ACTIVE_CLUSTER_EXISTS -> new BusinessException(ApiErrorCode.CLUSTER_NAME_CONFLICT);
            case NAMESPACE_NOT_FOUND -> new BusinessException(ApiErrorCode.KUBERNETES_NAMESPACE_NOT_FOUND);
            case RESIDUAL_RESOURCE_EXISTS -> new BusinessException(
                    ApiErrorCode.CLUSTER_RESIDUAL_RESOURCE_EXISTS,
                    residualPayload(preflight));
            case KUBERNETES_READ_FAILED -> new BusinessException(ApiErrorCode.KUBERNETES_RESOURCE_READ_FAILED);
        };
    }

    private Map<String, Object> residualPayload(ClusterCreatePreflightResult preflight) {
        if (preflight.blocker() == null) {
            return Map.of("message", ApiErrorCode.CLUSTER_RESIDUAL_RESOURCE_EXISTS.fallbackMessage(), "blockers", List.of());
        }
        return Map.of(
                "message", ApiErrorCode.CLUSTER_RESIDUAL_RESOURCE_EXISTS.fallbackMessage(),
                "blockers", List.of(Map.of(
                        "kind", preflight.blocker().kind(),
                        "namespace", preflight.blocker().namespace(),
                        "name", preflight.blocker().name())));
    }

    private Cluster cluster(ClusterCreatePlan plan, ClusterCreateCommand command, LocalDateTime now) {
        return new Cluster(
                plan.clusterId(),
                plan.clusterName(),
                plan.namespace(),
                plan.clickHouseVersion(),
                plan.clickHouseReplicas(),
                plan.keeperReplicas(),
                command.clickHouseCpu(),
                command.clickHouseMemory(),
                command.clickHouseDiskSize(),
                command.storageClass(),
                command.monitoringEnabled(),
                ClusterLifecyclePhase.CREATING,
                now,
                now,
                null);
    }

    private ClusterResource resource(String clusterId, ClusterCreateResourceRef ref, LocalDateTime now) {
        return new ClusterResource(
                UUID.randomUUID().toString(),
                clusterId,
                ref.kind(),
                ref.apiVersion(),
                ref.name(),
                ref.namespace(),
                ref.component(),
                now);
    }

    private Credential credential(ClusterCreatePlan plan, LocalDateTime now) {
        return new Credential(
                UUID.randomUUID().toString(),
                plan.clusterId(),
                "admin",
                plan.credentialSecretRef().namespace(),
                plan.credentialSecretRef().name(),
                plan.credentialSecretRef().dataKey(),
                CredentialStatus.ACTIVE,
                null,
                null,
                null,
                now,
                now);
    }

    private JsonNode taskParams(ClusterCreatePlan plan, ClusterCreateCommand command) {
        ObjectNode params = JSON.objectNode();
        params.put("clusterId", plan.clusterId());
        params.put("name", command.name());
        params.put("namespace", command.namespace());
        params.put("clickHouseReplicas", command.clickHouseReplicas());
        params.put("clickHouseCpu", command.clickHouseCpu());
        params.put("clickHouseMemory", command.clickHouseMemory());
        params.put("clickHouseDiskSize", command.clickHouseDiskSize());
        if (command.storageClass() != null) {
            params.put("storageClass", command.storageClass());
        }
        params.put("monitoringEnabled", command.monitoringEnabled());
        return params;
    }
}
