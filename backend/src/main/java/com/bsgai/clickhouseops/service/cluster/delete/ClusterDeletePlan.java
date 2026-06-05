package com.bsgai.clickhouseops.service.cluster.delete;

import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesConfigMapDeleteRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretDeleteRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetDeleteRequest;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateNamePlan;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.util.List;

public record ClusterDeletePlan(
        String clusterId,
        String clusterName,
        String namespace,
        String clickHouseVersion,
        int clickHouseReplicas,
        int keeperReplicas,
        ClusterCreateNamePlan names,
        List<TaskStepPlan> taskStepPlan) {

    static final String API_VERSION_UNIT_OPERATOR = "upm.syntropycloud.io/v1alpha2";

    public ClusterDeletePlan {
        taskStepPlan = List.copyOf(taskStepPlan);
    }

    KubernetesUnitSetDeleteRequest clickHouseUnitSetDeleteRequest() {
        return new KubernetesUnitSetDeleteRequest(
                API_VERSION_UNIT_OPERATOR,
                namespace,
                names.clickHouseUnitSetName(),
                clusterId);
    }

    KubernetesUnitSetDeleteRequest keeperUnitSetDeleteRequest() {
        return new KubernetesUnitSetDeleteRequest(
                API_VERSION_UNIT_OPERATOR,
                namespace,
                names.keeperUnitSetName(),
                clusterId);
    }

    KubernetesConfigMapDeleteRequest clickHouseConfigTemplateDeleteRequest() {
        return new KubernetesConfigMapDeleteRequest(namespace, names.clickHouseConfigTemplateName(), clusterId);
    }

    KubernetesSecretDeleteRequest credentialSecretDeleteRequest() {
        return new KubernetesSecretDeleteRequest(namespace, names.credentialSecretName(), clusterId);
    }

    KubernetesSecretDeleteRequest unitAgentAesSecretDeleteRequest() {
        return new KubernetesSecretDeleteRequest(namespace, names.unitAgentAesSecretName(), clusterId);
    }

    KubernetesClusterRef clusterRef() {
        return new KubernetesClusterRef(clusterId, clusterName, namespace);
    }

    List<KubernetesResourceRef> clickHouseTopLevelRefs() {
        return List.of(unitSetRef(names.clickHouseUnitSetName(), "clickhouse"));
    }

    List<KubernetesResourceRef> keeperTopLevelRefs() {
        return List.of(unitSetRef(names.keeperUnitSetName(), "keeper"));
    }

    private KubernetesResourceRef unitSetRef(String name, String component) {
        return new KubernetesResourceRef(
                clusterId,
                "UnitSet",
                API_VERSION_UNIT_OPERATOR,
                name,
                namespace,
                component);
    }
}
