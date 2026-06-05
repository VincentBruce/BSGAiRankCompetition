package com.bsgai.clickhouseops.client.kubernetes;

public final class KubernetesLabels {

    public static final String CLUSTER_ID = "clickhouse-ops.upm.io/cluster-id";
    public static final String CLUSTER_NAME = "clickhouse-ops.upm.io/cluster-name";
    public static final String COMPONENT = "clickhouse-ops.upm.io/component";
    public static final String MANAGED_BY = "app.kubernetes.io/managed-by";
    public static final String MANAGED_BY_VALUE = "clickhouse-ops";

    private KubernetesLabels() {
    }
}
