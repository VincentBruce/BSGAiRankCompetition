package com.bsgai.clickhouseops.model.credential;

import java.time.LocalDateTime;

public record Credential(
        String id,
        String clusterId,
        String username,
        String secretNamespace,
        String secretName,
        String secretKey,
        CredentialStatus status,
        LocalDateTime lastViewedAt,
        LocalDateTime lastCopiedAt,
        LocalDateTime lastResetAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
