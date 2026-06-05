package com.bsgai.clickhouseops.dto.diagnosis;

import java.util.List;

public record DiagnosisListResponse(
        List<DiagnosisListItemResponse> items,
        int page,
        int size,
        long total) {
}
