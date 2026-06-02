package com.bsgai.clickhouseops.model.cluster;

import java.time.LocalDateTime;

public record Cluster(
        String id,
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
