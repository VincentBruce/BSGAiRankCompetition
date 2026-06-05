package com.bsgai.clickhouseops.service.cluster.create;

final class ClusterCreateNamePlanner {

    ClusterCreateNamePlan plan(String clusterId, ClusterCreateCommand command) {
        String clusterName = command.name();
        return new ClusterCreateNamePlan(
                clusterId,
                clusterName,
                command.namespace(),
                clusterName + "-keeper",
                clusterName + "-clickhouse",
                clusterName + "-credentials",
                clusterName + "-agent-aes",
                clusterName + "-clickhouse-config-template",
                clusterName + "-keeper");
    }
}
