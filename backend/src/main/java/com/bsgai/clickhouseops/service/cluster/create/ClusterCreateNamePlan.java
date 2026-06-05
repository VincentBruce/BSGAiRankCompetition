package com.bsgai.clickhouseops.service.cluster.create;

public record ClusterCreateNamePlan(
        String clusterId,
        String clusterName,
        String namespace,
        String keeperUnitSetName,
        String clickHouseUnitSetName,
        String credentialSecretName,
        String unitAgentAesSecretName,
        String clickHouseConfigTemplateName,
        String keeperServiceNameForClickHouse) {
}
