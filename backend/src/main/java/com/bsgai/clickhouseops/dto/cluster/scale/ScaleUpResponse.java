package com.bsgai.clickhouseops.dto.cluster.scale;

public record ScaleUpResponse(
        String clusterId,
        String taskId,
        String type,
        String taskStatus,
        int fromReplicas,
        int targetReplicas) {
}
