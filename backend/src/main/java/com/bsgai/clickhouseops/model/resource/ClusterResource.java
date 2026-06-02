package com.bsgai.clickhouseops.model.resource;

import java.time.LocalDateTime;

public record ClusterResource(
        String id,
        String clusterId,
        String kind,
        String apiVersion,
        String name,
        String namespace,
        ClusterResourceComponent component,
        LocalDateTime createdAt) {
}
