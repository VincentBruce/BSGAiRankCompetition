package com.bsgai.clickhouseops.model;

import java.time.LocalDateTime;
import tools.jackson.databind.JsonNode;

public record OperationTaskStep(
        String id,
        String taskId,
        int seq,
        String stepCode,
        String name,
        OperationTaskStepStatus status,
        String failureReason,
        String target,
        JsonNode resultJson,
        LocalDateTime startedAt,
        LocalDateTime finishedAt) {
}
