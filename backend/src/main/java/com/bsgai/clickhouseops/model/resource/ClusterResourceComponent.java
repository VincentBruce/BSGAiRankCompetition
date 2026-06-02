package com.bsgai.clickhouseops.model.resource;

import java.util.Arrays;

public enum ClusterResourceComponent {
    CLICKHOUSE("clickhouse"),
    KEEPER("keeper"),
    CLUSTER("cluster");

    private final String databaseValue;

    ClusterResourceComponent(String databaseValue) {
        this.databaseValue = databaseValue;
    }

    public String databaseValue() {
        return databaseValue;
    }

    public static ClusterResourceComponent fromDatabaseValue(String value) {
        if (value == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(component -> component.databaseValue.equals(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown cluster resource component: " + value));
    }
}
