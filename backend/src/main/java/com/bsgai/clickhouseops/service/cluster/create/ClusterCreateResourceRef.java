package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;

public record ClusterCreateResourceRef(
        String kind,
        String apiVersion,
        String name,
        String namespace,
        ClusterResourceComponent component) {
}
