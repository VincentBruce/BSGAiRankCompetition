package com.bsgai.clickhouseops.dto.diagnosis;

public record DiagnosisItemCountsResponse(
        long pass,
        long warn,
        long fail) {
}
