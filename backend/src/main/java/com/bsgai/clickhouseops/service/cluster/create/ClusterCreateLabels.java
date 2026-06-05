package com.bsgai.clickhouseops.service.cluster.create;

import java.util.LinkedHashMap;
import java.util.Map;

final class ClusterCreateLabels {

    private ClusterCreateLabels() {
    }

    static Map<String, String> unitSet(
            String clusterId,
            String clusterName,
            String component,
            String serviceType) {
        Map<String, String> labels = new LinkedHashMap<>(ownership(clusterId, clusterName, component));
        labels.put(ClusterCreateConstants.SERVICE_GROUP_NAME_LABEL, clusterName);
        labels.put(ClusterCreateConstants.SERVICE_GROUP_TYPE_LABEL, ClusterCreateConstants.SERVICE_GROUP_TYPE);
        labels.put(ClusterCreateConstants.SERVICE_TYPE_LABEL, serviceType);
        return Map.copyOf(labels);
    }

    static Map<String, String> ownership(String clusterId, String clusterName, String component) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put(ClusterCreateConstants.MANAGED_BY_LABEL, ClusterCreateConstants.MANAGED_BY_VALUE);
        labels.put(ClusterCreateConstants.CLUSTER_ID_LABEL, clusterId);
        labels.put(ClusterCreateConstants.CLUSTER_NAME_LABEL, clusterName);
        labels.put(ClusterCreateConstants.COMPONENT_LABEL, component);
        return Map.copyOf(labels);
    }
}
