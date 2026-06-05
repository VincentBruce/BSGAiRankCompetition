package com.bsgai.clickhouseops.dto.diagnosis;

public record SubmitDiagnosisResponse(
        String diagnosisId,
        String taskId,
        String status) {
}
