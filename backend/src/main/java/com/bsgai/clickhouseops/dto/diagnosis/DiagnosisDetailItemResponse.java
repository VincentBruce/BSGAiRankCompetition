package com.bsgai.clickhouseops.dto.diagnosis;

import tools.jackson.databind.JsonNode;

public record DiagnosisDetailItemResponse(
        int seq,
        String layer,
        String checkKey,
        String status,
        String source,
        String reasonCode,
        JsonNode evidence) {
}
