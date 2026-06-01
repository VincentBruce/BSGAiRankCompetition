package com.bsgai.clickhouseops.model;

import java.time.LocalDateTime;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
import tools.jackson.databind.JsonNode;

@Table("operation_task_steps")
public record OperationTaskStep(
        @Id String id,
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
