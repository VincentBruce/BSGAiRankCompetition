package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import java.util.Map;

public record ClusterConfigTemplateRef(
        String namespace,
        String name,
        ClusterResourceComponent component,
        String sourcePackageNamespaceProperty,
        String defaultSourcePackageNamespace,
        String sourceConfigMapName,
        Map<String, String> labels,
        Map<String, String> annotations) {

    public ClusterConfigTemplateRef {
        labels = Map.copyOf(labels);
        annotations = Map.copyOf(annotations);
    }
}
