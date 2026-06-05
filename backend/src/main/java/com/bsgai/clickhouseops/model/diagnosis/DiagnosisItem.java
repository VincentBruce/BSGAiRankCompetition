package com.bsgai.clickhouseops.model.diagnosis;

import java.time.LocalDateTime;
import tools.jackson.databind.JsonNode;

public record DiagnosisItem(
        String id,
        String diagnosisId,
        int seq,
        DiagnosisItemLayer layer,
        String checkKey,
        DiagnosisItemStatus status,
        DiagnosisItemSource source,
        String reasonCode,
        JsonNode evidenceJson,
        LocalDateTime createdAt) {
}
