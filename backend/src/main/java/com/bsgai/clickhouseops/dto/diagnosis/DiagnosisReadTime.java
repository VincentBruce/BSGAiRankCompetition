package com.bsgai.clickhouseops.dto.diagnosis;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class DiagnosisReadTime {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private DiagnosisReadTime() {
    }

    public static String format(LocalDateTime value) {
        return value == null ? null : FORMATTER.format(value);
    }
}
