package com.bsgai.clickhouseops.model.credential;

import java.time.LocalDateTime;

public record CredentialAuditLog(
        String id,
        String clusterId,
        String credentialId,
        CredentialAuditAction action,
        CredentialAuditResult result,
        String actor,
        String message,
        LocalDateTime createdAt) {
}
