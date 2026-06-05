package com.bsgai.clickhouseops.task;

public final class TaskDeadlineExceededException extends RuntimeException {

    public TaskDeadlineExceededException() {
        super("Task deadline exceeded", null, false, false);
    }
}
