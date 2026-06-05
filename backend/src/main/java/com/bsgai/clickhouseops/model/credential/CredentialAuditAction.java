package com.bsgai.clickhouseops.model.credential;

public enum CredentialAuditAction {
    VIEW,
    COPY,
    RESET_REQUESTED,
    RESET_SUCCEEDED,
    RESET_FAILED,
    RESET_OUT_OF_SYNC
}
