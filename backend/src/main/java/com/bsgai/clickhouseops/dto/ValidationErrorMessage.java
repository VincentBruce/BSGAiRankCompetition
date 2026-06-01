package com.bsgai.clickhouseops.dto;

import java.util.List;

public record ValidationErrorMessage(String message, List<ValidationFieldMessage> fields) {
}
