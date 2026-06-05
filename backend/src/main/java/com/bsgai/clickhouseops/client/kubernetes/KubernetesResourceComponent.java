package com.bsgai.clickhouseops.client.kubernetes;

public enum KubernetesResourceComponent {
    CLICKHOUSE("clickhouse"),
    KEEPER("keeper"),
    CLUSTER("cluster");

    private final String sourceValue;

    KubernetesResourceComponent(String sourceValue) {
        this.sourceValue = sourceValue;
    }

    public String sourceValue() {
        return sourceValue;
    }

    boolean isUnitSetComponent() {
        return this == CLICKHOUSE || this == KEEPER;
    }
}
