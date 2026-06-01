package com.bsgai.clickhouseops.model;

import java.time.LocalDateTime;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("cluster_resources")
public record ClusterResource(
        @Id String id,
        String clusterId,
        String kind,
        String apiVersion,
        String name,
        String namespace,
        ClusterResourceComponent component,
        LocalDateTime createdAt) {
}
