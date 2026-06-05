package com.bsgai.clickhouseops.task;

import com.bsgai.clickhouseops.model.task.OperationTaskType;

public interface TaskHandler {

    OperationTaskType taskType();

    void execute(TaskExecutionContext context);
}
