package com.bsgai.clickhouseops.model.task;

import java.time.LocalDateTime;
import tools.jackson.databind.JsonNode;

public record OperationTask(
        String id,
        String clusterId,
        OperationTaskType type,
        OperationTaskStatus status,
        String failureReason,
        JsonNode params,
        LocalDateTime deadline,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt) {
}
