package com.bsgai.clickhouseops.dto.task;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class TaskReadTime {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private TaskReadTime() {
    }

    public static String format(LocalDateTime value) {
        return value == null ? null : FORMATTER.format(value);
    }
}
