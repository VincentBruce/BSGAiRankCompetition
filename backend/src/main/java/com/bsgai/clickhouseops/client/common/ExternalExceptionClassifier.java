package com.bsgai.clickhouseops.client.common;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.sql.SQLTimeoutException;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.concurrent.TimeoutException;
import org.springframework.web.client.ResourceAccessException;

public final class ExternalExceptionClassifier {

    private ExternalExceptionClassifier() {
    }

    public static boolean isTimeout(Throwable exception) {
        return hasCause(exception, SocketTimeoutException.class)
                || hasCause(exception, SQLTimeoutException.class)
                || hasCause(exception, TimeoutException.class)
                || messageContains(exception, "timed out")
                || messageContains(exception, "timeout");
    }

    public static boolean isUnavailable(Throwable exception) {
        return hasCause(exception, ConnectException.class)
                || hasCause(exception, UnknownHostException.class)
                || hasCause(exception, NoRouteToHostException.class)
                || hasCause(exception, SocketException.class)
                || (exception instanceof ResourceAccessException && !isTimeout(exception));
    }

    public static boolean isInvalidConfiguration(Throwable exception) {
        return hasCause(exception, IllegalArgumentException.class)
                || hasCause(exception, DateTimeParseException.class)
                || messageContains(exception, "configuration")
                || messageContains(exception, "config");
    }

    public static boolean messageContains(Throwable exception, String marker) {
        String message = exception == null ? null : exception.getMessage();
        return message != null && message.toLowerCase(Locale.ROOT).contains(marker);
    }

    public static <T extends Throwable> boolean hasCause(Throwable exception, Class<T> type) {
        Throwable current = exception;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
