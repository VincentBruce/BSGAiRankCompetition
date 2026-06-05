package com.bsgai.clickhouseops.service.cluster.delete;

import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateNamePlan;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateNamePlanner;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ClusterDeletePlanner {

    private final ClusterCreateNamePlanner namePlanner = new ClusterCreateNamePlanner();

    public ClusterDeletePlan plan(Cluster cluster) {
        return plan(
                cluster.id(),
                cluster.name(),
                cluster.namespace(),
                cluster.chVersion(),
                cluster.chReplicas(),
                cluster.keeperReplicas());
    }

    public ClusterDeletePlan plan(
            String clusterId,
            String clusterName,
            String namespace,
            String clickHouseVersion,
            int clickHouseReplicas,
            int keeperReplicas) {
        ClusterCreateNamePlan names = namePlanner.plan(clusterId, clusterName, namespace);
        return new ClusterDeletePlan(
                clusterId,
                clusterName,
                namespace,
                clickHouseVersion,
                clickHouseReplicas,
                keeperReplicas,
                names,
                taskStepPlan(names));
    }

    private List<TaskStepPlan> taskStepPlan(ClusterCreateNamePlan names) {
        return List.of(
                new TaskStepPlan("DELETE_CLICKHOUSE_UNITSET", "unitset:" + names.clickHouseUnitSetName()),
                new TaskStepPlan("WAIT_CLICKHOUSE_RESOURCES_DELETED", "component:clickhouse"),
                new TaskStepPlan("DELETE_CLICKHOUSE_CONFIG_TEMPLATE", "configmap:" + names.clickHouseConfigTemplateName()),
                new TaskStepPlan("DELETE_CREDENTIAL_SECRET", "secret:" + names.credentialSecretName()),
                new TaskStepPlan("DELETE_KEEPER_UNITSET", "unitset:" + names.keeperUnitSetName()),
                new TaskStepPlan("WAIT_KEEPER_RESOURCES_DELETED", "component:keeper"),
                new TaskStepPlan("DELETE_UNIT_AGENT_AES_SECRET", "secret:" + names.unitAgentAesSecretName()),
                new TaskStepPlan("MARK_CLUSTER_DELETED", "cluster:" + names.clusterId()));
    }
}
