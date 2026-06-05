package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;

final class ClusterSecretReferenceBuilder {

    ClusterSecretRef credentialSecret(ClusterCreateNamePlan names) {
        return secret(names, names.credentialSecretName(), ClusterCreateConstants.PASSWORD_KEY);
    }

    ClusterSecretRef unitAgentAesSecret(ClusterCreateNamePlan names) {
        return secret(names, names.unitAgentAesSecretName(), ClusterCreateConstants.AES_SECRET_KEY);
    }

    private ClusterSecretRef secret(ClusterCreateNamePlan names, String name, String dataKey) {
        return new ClusterSecretRef(
                names.namespace(),
                name,
                ClusterResourceComponent.CLUSTER,
                "Opaque",
                dataKey,
                ClusterCreateLabels.ownership(names.clusterId(), names.clusterName(), ClusterCreateConstants.CLUSTER_COMPONENT));
    }
}
