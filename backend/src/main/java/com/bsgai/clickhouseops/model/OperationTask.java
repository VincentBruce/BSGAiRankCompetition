package com.bsgai.clickhouseops.model;

import java.time.LocalDateTime;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
import tools.jackson.databind.JsonNode;

@Table("operation_tasks")
public record OperationTask(
        @Id String id,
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
