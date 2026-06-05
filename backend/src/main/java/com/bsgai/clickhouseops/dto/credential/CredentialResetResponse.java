package com.bsgai.clickhouseops.dto.credential;

import com.bsgai.clickhouseops.model.task.OperationTask;

public record CredentialResetResponse(
        String taskId,
        String type,
        String status) {

    public static CredentialResetResponse from(OperationTask task) {
        return new CredentialResetResponse(task.id(), task.type().name(), task.status().name());
    }
}
