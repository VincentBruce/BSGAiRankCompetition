package com.bsgai.clickhouseops.dto.credential;

public record CredentialViewResponse(
        String clusterId,
        String username,
        String credentialStatus,
        String password) {
}
