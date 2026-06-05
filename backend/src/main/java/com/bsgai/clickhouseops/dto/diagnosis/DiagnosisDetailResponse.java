package com.bsgai.clickhouseops.dto.diagnosis;

import java.util.List;

public record DiagnosisDetailResponse(
        String id,
        String clusterId,
        String taskId,
        String status,
        String verdict,
        DiagnosisItemCountsResponse summary,
        List<DiagnosisDetailItemResponse> items,
        String startedAt,
        String finishedAt,
        String createdAt) {
}
