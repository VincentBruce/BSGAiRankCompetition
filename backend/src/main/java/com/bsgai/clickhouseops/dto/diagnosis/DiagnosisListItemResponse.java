package com.bsgai.clickhouseops.dto.diagnosis;

public record DiagnosisListItemResponse(
        String id,
        String clusterId,
        String taskId,
        String status,
        String verdict,
        DiagnosisItemCountsResponse itemCounts,
        String startedAt,
        String finishedAt,
        String createdAt) {
}
