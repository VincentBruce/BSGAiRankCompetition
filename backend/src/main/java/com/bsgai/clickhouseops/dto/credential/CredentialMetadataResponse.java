package com.bsgai.clickhouseops.dto.credential;

import com.bsgai.clickhouseops.model.credential.Credential;

public record CredentialMetadataResponse(
        String clusterId,
        String username,
        String status,
        CredentialSecretRefResponse secretRef,
        String lastViewedAt,
        String lastCopiedAt,
        String lastResetAt) {

    public static CredentialMetadataResponse from(Credential credential) {
        return new CredentialMetadataResponse(
                credential.clusterId(),
                credential.username(),
                credential.status().name(),
                new CredentialSecretRefResponse(
                        credential.secretNamespace(),
                        credential.secretName(),
                        credential.secretKey()),
                CredentialReadTime.format(credential.lastViewedAt()),
                CredentialReadTime.format(credential.lastCopiedAt()),
                CredentialReadTime.format(credential.lastResetAt()));
    }
}
