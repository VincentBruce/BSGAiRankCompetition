package com.bsgai.clickhouseops.client.kubernetes;

import io.fabric8.kubernetes.api.model.Quantity;
import java.util.regex.Pattern;

public final class KubernetesQuantityValidator {

    private static final Pattern QUANTITY_PATTERN =
            Pattern.compile("^[+-]?((\\d+(\\.\\d*)?)|(\\.\\d+))([eE][+-]?\\d+|[numkKMGTEP]i?)?$");

    private KubernetesQuantityValidator() {
    }

    public static boolean isValid(String value) {
        if (value == null || value.isBlank() || !QUANTITY_PATTERN.matcher(value.trim()).matches()) {
            return false;
        }
        try {
            Quantity.parse(value.trim());
            return true;
        } catch (RuntimeException exception) {
            return false;
        }
    }
}
