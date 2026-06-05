package com.bsgai.clickhouseops.service.cluster.delete;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationResult;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesOperationStatus;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodTemplateSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPvcSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesServiceSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.task.TaskExecutionContext;
import com.bsgai.clickhouseops.task.TaskHandler;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class ClusterDeleteTaskHandler implements TaskHandler {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final ClusterDeletePlanner planner;
    private final KubernetesAdapter kubernetesAdapter;
    private final ClusterRepository clusterRepository;
    private final ClusterDeleteProperties properties;
    private final Clock clock;

    public ClusterDeleteTaskHandler(
            ClusterDeletePlanner planner,
            KubernetesAdapter kubernetesAdapter,
            ClusterRepository clusterRepository,
            ClusterDeleteProperties properties,
            Clock clock) {
        this.planner = planner;
        this.kubernetesAdapter = kubernetesAdapter;
        this.clusterRepository = clusterRepository;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public OperationTaskType taskType() {
        return OperationTaskType.DELETE;
    }

    @Override
    public void execute(TaskExecutionContext context) {
        ClusterDeletePlan plan = planFromParams(context.task().params());
        deleteUnitSet(context, "DELETE_CLICKHOUSE_UNITSET", plan.clickHouseUnitSetDeleteRequest());
        waitResourcesDeleted(context, "WAIT_CLICKHOUSE_RESOURCES_DELETED", "CLICKHOUSE", plan, plan.clickHouseTopLevelRefs());
        deleteConfigMap(context, "DELETE_CLICKHOUSE_CONFIG_TEMPLATE", plan.clickHouseConfigTemplateDeleteRequest());
        deleteSecret(context, "DELETE_CREDENTIAL_SECRET", plan.credentialSecretDeleteRequest());
        deleteUnitSet(context, "DELETE_KEEPER_UNITSET", plan.keeperUnitSetDeleteRequest());
        waitResourcesDeleted(context, "WAIT_KEEPER_RESOURCES_DELETED", "KEEPER", plan, plan.keeperTopLevelRefs());
        deleteSecret(context, "DELETE_UNIT_AGENT_AES_SECRET", plan.unitAgentAesSecretDeleteRequest());
        markDeleted(context, plan.clusterId());
    }

    private void deleteUnitSet(
            TaskExecutionContext context,
            String stepCode,
            com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetDeleteRequest request) {
        runStep(context, stepCode, () -> deleteResult(kubernetesAdapter.deleteUnitSet(request), "UnitSet"));
    }

    private void deleteConfigMap(
            TaskExecutionContext context,
            String stepCode,
            com.bsgai.clickhouseops.client.kubernetes.KubernetesConfigMapDeleteRequest request) {
        runStep(context, stepCode, () -> deleteResult(kubernetesAdapter.deleteConfigMap(request), "ConfigMap"));
    }

    private void deleteSecret(
            TaskExecutionContext context,
            String stepCode,
            com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretDeleteRequest request) {
        runStep(context, stepCode, () -> deleteResult(kubernetesAdapter.deleteSecret(request), "Secret"));
    }

    private StepValue<Void> deleteResult(KubernetesOperationResult result, String kind) {
        if (result.status() == KubernetesOperationStatus.OWNERSHIP_MISMATCH) {
            throw new IllegalStateException("Kubernetes ownership guard refused " + kind + " delete");
        }
        ObjectNode stepResult = JSON.objectNode();
        stepResult.put("operationStatus", result.status().name());
        stepResult.put("kind", result.kind());
        stepResult.put("namespace", result.namespace());
        stepResult.put("name", result.name());
        return new StepValue<>(null, stepResult);
    }

    private void waitResourcesDeleted(
            TaskExecutionContext context,
            String stepCode,
            String component,
            ClusterDeletePlan plan,
            List<com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef> topLevelRefs) {
        runStep(context, stepCode, () -> {
            List<ResidualResource> lastResiduals = List.of();
            while (true) {
                try {
                    KubernetesClusterResourcesSnapshot snapshot = kubernetesAdapter.readResources(plan.clusterRef(), topLevelRefs);
                    lastResiduals = residuals(snapshot, component);
                    if (lastResiduals.isEmpty()) {
                        ObjectNode result = JSON.objectNode();
                        result.put("component", component);
                        result.put("residualResourceCount", 0);
                        return new StepValue<>(null, result);
                    }
                } catch (ExternalSystemException exception) {
                    if (isFatalDiscoveryFailure(exception)) {
                        throw exception;
                    }
                }
                if (!context.task().deadline().isAfter(LocalDateTime.now(clock))) {
                    String summary = lastResiduals.isEmpty()
                            ? "Kubernetes residual discovery did not complete before deadline"
                            : residualSummary(lastResiduals);
                    throw new IllegalStateException("Residual Kubernetes resources remain: " + summary);
                }
                sleepPollInterval();
            }
        });
    }

    private boolean isFatalDiscoveryFailure(ExternalSystemException exception) {
        return exception.getType() == ExternalErrorType.AUTHENTICATION_FAILED
                || exception.getType() == ExternalErrorType.FORBIDDEN
                || exception.getType() == ExternalErrorType.MISCONFIGURED;
    }

    private List<ResidualResource> residuals(KubernetesClusterResourcesSnapshot snapshot, String component) {
        List<ResidualResource> result = new ArrayList<>();
        snapshot.unitSets().stream()
                .filter(unitSet -> component.equals(unitSet.component()))
                .map(unitSet -> residual("UnitSet", unitSet.namespace(), unitSet.name(), unitSet.component()))
                .forEach(result::add);
        snapshot.units().stream()
                .filter(unit -> component.equals(unit.component()))
                .map(unit -> residual("Unit", unit.namespace(), unit.name(), unit.component()))
                .forEach(result::add);
        snapshot.pods().stream()
                .filter(pod -> component.equals(pod.component()))
                .map(this::residual)
                .forEach(result::add);
        snapshot.services().stream()
                .filter(service -> component.equals(service.component()))
                .map(this::residual)
                .forEach(result::add);
        snapshot.pvcs().stream()
                .filter(pvc -> component.equals(pvc.component()))
                .map(this::residual)
                .forEach(result::add);
        snapshot.podTemplates().stream()
                .filter(template -> component.equals(template.component()))
                .map(this::residual)
                .forEach(result::add);
        LinkedHashMap<String, ResidualResource> unique = new LinkedHashMap<>();
        for (ResidualResource residual : result) {
            unique.putIfAbsent(residual.identity(), residual);
        }
        return List.copyOf(unique.values());
    }

    private ResidualResource residual(KubernetesPodSnapshot pod) {
        return residual("Pod", pod.namespace(), pod.name(), pod.component());
    }

    private ResidualResource residual(KubernetesServiceSnapshot service) {
        return residual("Service", service.namespace(), service.name(), service.component());
    }

    private ResidualResource residual(KubernetesPvcSnapshot pvc) {
        return residual("PersistentVolumeClaim", pvc.namespace(), pvc.name(), pvc.component());
    }

    private ResidualResource residual(KubernetesPodTemplateSnapshot template) {
        return residual("PodTemplate", template.namespace(), template.name(), template.component());
    }

    private ResidualResource residual(String kind, String namespace, String name, String component) {
        return new ResidualResource(kind, namespace, name, component);
    }

    private String residualSummary(List<ResidualResource> residuals) {
        return residuals.stream()
                .map(resource -> resource.kind()
                        + " " + resource.namespace() + "/" + resource.name()
                        + " component=" + resource.component())
                .sorted()
                .limit(20)
                .reduce((left, right) -> left + "; " + right)
                .orElse("none");
    }

    private void sleepPollInterval() {
        try {
            Thread.sleep(properties.getResidualPollInterval().toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Task interrupted before completion");
        }
    }

    private void markDeleted(TaskExecutionContext context, String clusterId) {
        runStep(context, "MARK_CLUSTER_DELETED", () -> {
            boolean deleted = clusterRepository.softDelete(
                    clusterId,
                    ClusterLifecyclePhase.DELETING,
                    LocalDateTime.now(clock));
            if (!deleted) {
                throw new IllegalStateException("Cluster lifecycle is not DELETING");
            }
            return new StepValue<>(
                    null,
                    JSON.objectNode().put("lifecyclePhase", ClusterLifecyclePhase.DELETED.name()));
        });
    }

    private void markDeleteFailed(String clusterId) {
        clusterRepository.updateLifecycle(
                clusterId,
                ClusterLifecyclePhase.DELETING,
                ClusterLifecyclePhase.DELETE_FAILED,
                LocalDateTime.now(clock));
    }

    private void runStep(TaskExecutionContext context, String stepCode, StepAction action) {
        context.startStep(stepCode);
        try {
            StepValue<?> value = action.run();
            context.succeedStep(stepCode, value.result());
        } catch (RuntimeException exception) {
            markDeleteFailed(context.task().clusterId());
            try {
                context.failStepAfterDeadline(stepCode, exception.getMessage());
            } catch (RuntimeException ignored) {
                // Runtime finalization owns the task if the deadline or state transition raced the failure update.
            }
            throw exception;
        }
    }

    private ClusterDeletePlan planFromParams(JsonNode params) {
        return planner.plan(
                text(params, "clusterId"),
                text(params, "name"),
                text(params, "namespace"),
                text(params, "clickHouseVersion"),
                integer(params, "clickHouseReplicas"),
                integer(params, "keeperReplicas"));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asText();
    }

    private int integer(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asInt();
    }

    private interface StepAction {
        StepValue<?> run();
    }

    private record StepValue<T>(T value, JsonNode result) {
    }

    private record ResidualResource(String kind, String namespace, String name, String component) {
        String identity() {
            return kind + "\n" + namespace + "\n" + name;
        }
    }
}
