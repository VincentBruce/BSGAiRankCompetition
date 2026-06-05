package com.bsgai.clickhouseops.dto.cluster.delete;

public record ClusterDeleteResponse(
        String clusterId,
        String taskId,
        String taskStatus) {
}
