package com.bsgai.clickhouseops.common.response;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

final class ResponseTime {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private ResponseTime() {
    }

    static String now() {
        return LocalDateTime.now(ZONE).format(FORMATTER);
    }
}
