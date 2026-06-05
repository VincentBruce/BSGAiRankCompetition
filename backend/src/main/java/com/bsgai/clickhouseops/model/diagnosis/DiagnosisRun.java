package com.bsgai.clickhouseops.model.diagnosis;

import java.time.LocalDateTime;
import tools.jackson.databind.JsonNode;

public record DiagnosisRun(
        String id,
        String clusterId,
        String taskId,
        DiagnosisRunStatus status,
        DiagnosisVerdict verdict,
        JsonNode summaryJson,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
