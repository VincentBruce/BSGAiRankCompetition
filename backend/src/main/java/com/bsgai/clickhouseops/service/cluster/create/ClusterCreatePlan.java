package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetApplyRequest;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.util.List;

public record ClusterCreatePlan(
        String clusterId,
        String clusterName,
        String namespace,
        String clickHouseVersion,
        int clickHouseReplicas,
        int keeperReplicas,
        ClusterCreateNamePlan names,
        KubernetesUnitSetApplyRequest keeperUnitSetApplyRequest,
        KubernetesUnitSetApplyRequest clickHouseUnitSetApplyRequest,
        ClusterSecretRef credentialSecretRef,
        ClusterSecretRef unitAgentAesSecretRef,
        ClusterConfigTemplateRef clickHouseConfigTemplateRef,
        List<ClusterCreateResourceRef> plannedResourceRefs,
        List<TaskStepPlan> taskStepPlan) {

    public ClusterCreatePlan {
        plannedResourceRefs = List.copyOf(plannedResourceRefs);
        taskStepPlan = List.copyOf(taskStepPlan);
    }
}
