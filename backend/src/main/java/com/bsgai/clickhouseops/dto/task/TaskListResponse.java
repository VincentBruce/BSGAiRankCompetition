package com.bsgai.clickhouseops.dto.task;

import java.util.List;

public record TaskListResponse(
        List<TaskListItemResponse> items,
        int page,
        int size,
        long total) {
}
