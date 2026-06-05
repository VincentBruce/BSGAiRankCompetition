package com.bsgai.clickhouseops.dto.credential;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

final class CredentialReadTime {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private CredentialReadTime() {
    }

    static String format(LocalDateTime value) {
        return value == null ? null : FORMATTER.format(value);
    }
}
