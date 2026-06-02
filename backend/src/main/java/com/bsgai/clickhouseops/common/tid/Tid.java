package com.bsgai.clickhouseops.common.tid;

import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;

public final class Tid {

    public static final String HEADER_NAME = "X-Tid";
    public static final String MDC_KEY = "tid";

    private static final Pattern TID_PATTERN = Pattern.compile("^tid-999-[0-9a-f]{32}$");
    private static final String PREFIX = "tid-999-";

    private Tid() {
    }

    static String resolve(String candidate) {
        if (candidate != null && TID_PATTERN.matcher(candidate).matches()) {
            return candidate;
        }
        return generate();
    }

    public static String current() {
        String tid = MDC.get(MDC_KEY);
        return tid == null ? generate() : tid;
    }

    private static String generate() {
        return PREFIX + UUID.randomUUID().toString().replace("-", "");
    }
}
