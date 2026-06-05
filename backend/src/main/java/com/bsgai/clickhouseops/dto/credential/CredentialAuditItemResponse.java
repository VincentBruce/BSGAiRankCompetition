package com.bsgai.clickhouseops.dto.credential;

import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;

public record CredentialAuditItemResponse(
        String id,
        String action,
        String result,
        String actor,
        String message,
        String createdAt) {

    public static CredentialAuditItemResponse from(CredentialAuditLog auditLog) {
        return new CredentialAuditItemResponse(
                auditLog.id(),
                auditLog.action().name(),
                auditLog.result().name(),
                auditLog.actor(),
                auditLog.message(),
                CredentialReadTime.format(auditLog.createdAt()));
    }
}
