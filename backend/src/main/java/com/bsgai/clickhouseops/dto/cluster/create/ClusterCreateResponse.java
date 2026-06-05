package com.bsgai.clickhouseops.dto.cluster.create;

public record ClusterCreateResponse(
        String clusterId,
        String taskId,
        String taskStatus) {
}
