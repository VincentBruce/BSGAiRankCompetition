package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceComponent;
import java.util.ArrayList;
import java.util.List;

final class ClusterCreateResidualResourcePlanner {

    List<KubernetesResourceRef> resourceRefs(ClusterCreatePlan plan) {
        List<KubernetesResourceRef> refs = new ArrayList<>();
        ClusterCreateNamePlan names = plan.names();
        addTopLevelRefs(refs, plan);
        addUnitSetDerivedRefs(refs, names, names.keeperUnitSetName(), plan.keeperReplicas(), KubernetesResourceComponent.KEEPER);
        addUnitSetDerivedRefs(refs, names, names.clickHouseUnitSetName(), plan.clickHouseReplicas(), KubernetesResourceComponent.CLICKHOUSE);
        if (plan.clickHouseUnitSetApplyRequest().spec().containsKey("podMonitor")) {
            refs.add(ref(
                    names,
                    "PodMonitor",
                    ClusterCreateConstants.API_VERSION_POD_MONITOR,
                    names.clickHouseUnitSetName() + "-exporter-podmon",
                    KubernetesResourceComponent.CLICKHOUSE));
        }
        return List.copyOf(refs);
    }

    private void addTopLevelRefs(List<KubernetesResourceRef> refs, ClusterCreatePlan plan) {
        ClusterCreateNamePlan names = plan.names();
        refs.add(ref(names, "UnitSet", ClusterCreateConstants.API_VERSION_UNIT_OPERATOR, names.keeperUnitSetName(), KubernetesResourceComponent.KEEPER));
        refs.add(ref(names, "UnitSet", ClusterCreateConstants.API_VERSION_UNIT_OPERATOR, names.clickHouseUnitSetName(), KubernetesResourceComponent.CLICKHOUSE));
        refs.add(ref(names, "Secret", ClusterCreateConstants.API_VERSION_CORE, names.credentialSecretName(), KubernetesResourceComponent.CLUSTER));
        refs.add(ref(names, "Secret", ClusterCreateConstants.API_VERSION_CORE, names.unitAgentAesSecretName(), KubernetesResourceComponent.CLUSTER));
        refs.add(ref(names, "ConfigMap", ClusterCreateConstants.API_VERSION_CORE, names.clickHouseConfigTemplateName(), KubernetesResourceComponent.CLUSTER));
    }

    private void addUnitSetDerivedRefs(
            List<KubernetesResourceRef> refs,
            ClusterCreateNamePlan names,
            String unitSetName,
            int units,
            KubernetesResourceComponent component) {
        refs.add(ref(names, "Service", ClusterCreateConstants.API_VERSION_CORE, unitSetName + "-svc", component));
        refs.add(ref(names, "Service", ClusterCreateConstants.API_VERSION_CORE, unitSetName + "-headless-svc", component));
        refs.add(ref(names, "ConfigMap", ClusterCreateConstants.API_VERSION_CORE, unitSetName + "-config-template", component));
        refs.add(ref(names, "PodTemplate", ClusterCreateConstants.API_VERSION_CORE, unitSetName + "-podtemplate", component));
        for (int ordinal = 0; ordinal < units; ordinal++) {
            String unitName = unitSetName + "-" + ordinal;
            refs.add(ref(names, "Unit", ClusterCreateConstants.API_VERSION_UNIT_OPERATOR, unitName, component));
            refs.add(ref(names, "Pod", ClusterCreateConstants.API_VERSION_CORE, unitName, component));
            refs.add(ref(names, "PersistentVolumeClaim", ClusterCreateConstants.API_VERSION_CORE, unitName + "-data", component));
            refs.add(ref(names, "Service", ClusterCreateConstants.API_VERSION_CORE, unitName + "-svc", component));
            refs.add(ref(names, "ConfigMap", ClusterCreateConstants.API_VERSION_CORE, unitName + "-config-value", component));
        }
    }

    private KubernetesResourceRef ref(
            ClusterCreateNamePlan names,
            String kind,
            String apiVersion,
            String name,
            KubernetesResourceComponent component) {
        return new KubernetesResourceRef(names.clusterId(), kind, apiVersion, name, names.namespace(), component.sourceValue());
    }
}
