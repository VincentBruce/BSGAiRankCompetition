package com.bsgai.clickhouseops.service.diagnosis;

import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict;
import tools.jackson.databind.JsonNode;

public record DiagnosisRunConclusion(
        DiagnosisRunStatus status,
        DiagnosisVerdict verdict,
        JsonNode summaryJson) {
}
