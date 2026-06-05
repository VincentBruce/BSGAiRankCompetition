package com.bsgai.clickhouseops.repository.task;

import com.bsgai.clickhouseops.model.task.OperationTask;
import java.util.List;

public record OperationTaskPage(List<OperationTask> items, long total) {
}
