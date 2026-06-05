package com.bsgai.clickhouseops.dto.credential;

public record CredentialSecretRefResponse(
        String namespace,
        String name,
        String key) {
}
