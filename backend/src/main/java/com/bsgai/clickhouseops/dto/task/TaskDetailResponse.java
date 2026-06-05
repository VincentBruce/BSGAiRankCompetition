package com.bsgai.clickhouseops.dto.task;

import java.util.List;

public record TaskDetailResponse(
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
        String createdAt,
        List<TaskStepResponse> steps) {
}
