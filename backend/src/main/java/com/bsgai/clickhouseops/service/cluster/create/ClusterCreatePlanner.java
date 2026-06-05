package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
public class ClusterCreatePlanner {

    private final Supplier<String> clusterIdSupplier;
    private final ClusterCreateNamePlanner namePlanner = new ClusterCreateNamePlanner();
    private final UnitSetManifestBuilder unitSetManifestBuilder = new UnitSetManifestBuilder();
    private final ClusterSecretReferenceBuilder secretReferenceBuilder = new ClusterSecretReferenceBuilder();
    private final ClusterConfigTemplateReferenceBuilder configTemplateReferenceBuilder =
            new ClusterConfigTemplateReferenceBuilder();

    public ClusterCreatePlanner() {
        this(() -> UUID.randomUUID().toString());
    }

    public ClusterCreatePlanner(Supplier<String> clusterIdSupplier) {
        this.clusterIdSupplier = clusterIdSupplier;
    }

    public ClusterCreatePlan createPlan(ClusterCreateCommand command) {
        String clusterId = clusterIdSupplier.get();
        ClusterCreateNamePlan names = namePlanner.plan(clusterId, command);
        ClusterSecretRef credentialSecret = secretReferenceBuilder.credentialSecret(names);
        ClusterSecretRef unitAgentAesSecret = secretReferenceBuilder.unitAgentAesSecret(names);
        ClusterConfigTemplateRef configTemplate = configTemplateReferenceBuilder.clickHouseConfigTemplate(names);
        return new ClusterCreatePlan(
                clusterId,
                command.name(),
                command.namespace(),
                ClusterCreateConstants.CLICKHOUSE_VERSION,
                command.clickHouseReplicas(),
                ClusterCreateConstants.KEEPER_REPLICAS,
                names,
                unitSetManifestBuilder.keeper(command, names),
                unitSetManifestBuilder.clickHouse(command, names),
                credentialSecret,
                unitAgentAesSecret,
                configTemplate,
                plannedResourceRefs(names),
                taskStepPlan(names));
    }

    private List<ClusterCreateResourceRef> plannedResourceRefs(ClusterCreateNamePlan names) {
        return List.of(
                resource("UnitSet", ClusterCreateConstants.API_VERSION_UNIT_OPERATOR, names.keeperUnitSetName(), names, ClusterResourceComponent.KEEPER),
                resource("UnitSet", ClusterCreateConstants.API_VERSION_UNIT_OPERATOR, names.clickHouseUnitSetName(), names, ClusterResourceComponent.CLICKHOUSE),
                resource("Secret", ClusterCreateConstants.API_VERSION_CORE, names.credentialSecretName(), names, ClusterResourceComponent.CLUSTER),
                resource("Secret", ClusterCreateConstants.API_VERSION_CORE, names.unitAgentAesSecretName(), names, ClusterResourceComponent.CLUSTER),
                resource("ConfigMap", ClusterCreateConstants.API_VERSION_CORE, names.clickHouseConfigTemplateName(), names, ClusterResourceComponent.CLUSTER));
    }

    private ClusterCreateResourceRef resource(
            String kind,
            String apiVersion,
            String name,
            ClusterCreateNamePlan names,
            ClusterResourceComponent component) {
        return new ClusterCreateResourceRef(kind, apiVersion, name, names.namespace(), component);
    }

    private List<TaskStepPlan> taskStepPlan(ClusterCreateNamePlan names) {
        return List.of(
                new TaskStepPlan(
                        "WRITE_RUNTIME_SECRETS",
                        "secret:" + names.credentialSecretName() + ",secret:" + names.unitAgentAesSecretName()),
                new TaskStepPlan("CREATE_KEEPER_UNITSET", "unitset:" + names.keeperUnitSetName()),
                new TaskStepPlan("WAIT_KEEPER_READY", "unitset:" + names.keeperUnitSetName()),
                new TaskStepPlan("APPLY_CLICKHOUSE_CONFIG_TEMPLATE", "configmap:" + names.clickHouseConfigTemplateName()),
                new TaskStepPlan("CREATE_CLICKHOUSE_UNITSET", "unitset:" + names.clickHouseUnitSetName()),
                new TaskStepPlan("WAIT_CLICKHOUSE_READY", "unitset:" + names.clickHouseUnitSetName()),
                new TaskStepPlan("VERIFY_CLICKHOUSE_CREDENTIAL", "clickhouse:" + names.clusterId()),
                new TaskStepPlan("MARK_CLUSTER_RUNNING", "cluster:" + names.clusterId()));
    }
}
