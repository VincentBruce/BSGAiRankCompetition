package com.bsgai.clickhouseops.dto.credential;

import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;
import java.util.List;

public record CredentialAuditListResponse(List<CredentialAuditItemResponse> items) {

    public static CredentialAuditListResponse from(List<CredentialAuditLog> auditLogs) {
        return new CredentialAuditListResponse(auditLogs.stream()
                .map(CredentialAuditItemResponse::from)
                .toList());
    }
}
