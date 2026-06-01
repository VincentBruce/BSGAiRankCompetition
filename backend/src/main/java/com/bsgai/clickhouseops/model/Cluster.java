package com.bsgai.clickhouseops.model;

import java.time.LocalDateTime;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("clusters")
public record Cluster(
        @Id String id,
        String name,
        String namespace,
        String chVersion,
        int chReplicas,
        int keeperReplicas,
        String chCpu,
        String chMemory,
        String chDiskSize,
        String storageClass,
        boolean monitoringEnabled,
        ClusterLifecyclePhase lifecyclePhase,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime deletedAt) {
}
