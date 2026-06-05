package com.bsgai.clickhouseops.task;

final class TaskDeadlineExceededException extends RuntimeException {

    TaskDeadlineExceededException() {
        super("Task deadline exceeded", null, false, false);
    }
}
