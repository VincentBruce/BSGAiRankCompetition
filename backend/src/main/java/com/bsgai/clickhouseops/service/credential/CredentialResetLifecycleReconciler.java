package com.bsgai.clickhouseops.service.credential;

import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialAuditAction;
import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;
import com.bsgai.clickhouseops.model.credential.CredentialAuditResult;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.credential.CredentialAuditLogRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
public class CredentialResetLifecycleReconciler {

    private static final String ACTOR = "system-admin";

    private final CredentialRepository credentialRepository;
    private final CredentialAuditLogRepository auditLogRepository;
    private final OperationTaskRepository taskRepository;
    private final Clock clock;

    public CredentialResetLifecycleReconciler(
            CredentialRepository credentialRepository,
            CredentialAuditLogRepository auditLogRepository,
            OperationTaskRepository taskRepository,
            Clock clock) {
        this.credentialRepository = credentialRepository;
        this.auditLogRepository = auditLogRepository;
        this.taskRepository = taskRepository;
        this.clock = clock;
    }

    @Order(1)
    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        reconcile();
    }

    public void reconcile() {
        LocalDateTime now = LocalDateTime.now(clock);
        for (Credential credential : credentialRepository.findByStatus(CredentialStatus.RESETTING)) {
            boolean hasActiveResetTask = taskRepository.findActiveByClusterId(credential.clusterId())
                    .filter(task -> task.type() == OperationTaskType.CREDENTIAL_RESET)
                    .isPresent();
            if (hasActiveResetTask) {
                continue;
            }
            if (credentialRepository.transitionStatus(
                    credential.id(),
                    CredentialStatus.RESETTING,
                    CredentialStatus.OUT_OF_SYNC,
                    now)) {
                auditLogRepository.insert(new CredentialAuditLog(
                        UUID.randomUUID().toString(),
                        credential.clusterId(),
                        credential.id(),
                        CredentialAuditAction.RESET_OUT_OF_SYNC,
                        CredentialAuditResult.FAILED,
                        ACTOR,
                        "ORPHAN_RESET_RECONCILED",
                        now));
            }
        }
    }
}
