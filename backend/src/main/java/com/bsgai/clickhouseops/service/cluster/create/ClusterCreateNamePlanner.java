package com.bsgai.clickhouseops.service.cluster.create;

public final class ClusterCreateNamePlanner {

    public ClusterCreateNamePlan plan(String clusterId, ClusterCreateCommand command) {
        return plan(clusterId, command.name(), command.namespace());
    }

    public ClusterCreateNamePlan plan(String clusterId, String clusterName, String namespace) {
        return new ClusterCreateNamePlan(
                clusterId,
                clusterName,
                namespace,
                clusterName + "-keeper",
                clusterName + "-clickhouse",
                clusterName + "-credentials",
                clusterName + "-agent-aes",
                clusterName + "-clickhouse-config-template",
                clusterName + "-keeper");
    }
}
