package com.bsgai.clickhouseops.client.kubernetes;

import java.util.List;

public record KubernetesClusterResourcesSnapshot(
        List<KubernetesUnitSetSnapshot> unitSets,
        List<KubernetesUnitSnapshot> units,
        List<KubernetesPodSnapshot> pods,
        List<KubernetesServiceSnapshot> services,
        List<KubernetesPvcSnapshot> pvcs,
        List<KubernetesPodTemplateSnapshot> podTemplates,
        int unattributedPvcCount) {

    public static KubernetesClusterResourcesSnapshot empty() {
        return new KubernetesClusterResourcesSnapshot(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), 0);
    }
}
