package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import java.util.Map;

public record ClusterSecretRef(
        String namespace,
        String name,
        ClusterResourceComponent component,
        String type,
        String dataKey,
        Map<String, String> labels) {

    public ClusterSecretRef {
        labels = Map.copyOf(labels);
    }

    @Override
    public String toString() {
        return "ClusterSecretRef[namespace=" + namespace
                + ", name=" + name
                + ", component=" + component.databaseValue()
                + ", type=" + type
                + ", labelKeys=" + labels.keySet()
                + "]";
    }
}
