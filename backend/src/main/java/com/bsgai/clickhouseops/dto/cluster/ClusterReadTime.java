package com.bsgai.clickhouseops.dto.cluster;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class ClusterReadTime {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private ClusterReadTime() {
    }

    public static String format(LocalDateTime value) {
        return value == null ? null : FORMATTER.format(value);
    }
}
