package com.bsgai.clickhouseops.dto.task;

public record TaskListItemResponse(
        String id,
        String clusterId,
        String clusterName,
        String namespace,
        String type,
        String status,
        String failureReason,
        String deadline,
        String startedAt,
        String finishedAt,
        String createdAt) {
}
