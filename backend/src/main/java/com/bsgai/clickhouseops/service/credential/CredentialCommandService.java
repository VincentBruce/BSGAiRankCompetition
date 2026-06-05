package com.bsgai.clickhouseops.service.credential;

import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.dto.credential.CredentialAuditListResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialMetadataResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialResetResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialViewResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialAuditAction;
import com.bsgai.clickhouseops.model.credential.CredentialAuditLog;
import com.bsgai.clickhouseops.model.credential.CredentialAuditResult;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialAuditLogRepository;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class CredentialCommandService {

    private static final String ACTOR = "system-admin";
    private static final Duration RESET_TASK_TIMEOUT = Duration.ofMinutes(30);

    private final ClusterRepository clusterRepository;
    private final CredentialRepository credentialRepository;
    private final CredentialAuditLogRepository auditLogRepository;
    private final OperationTaskRepository taskRepository;
    private final TaskCommandService taskCommandService;
    private final KubernetesAdapter kubernetesAdapter;
    private final CredentialResetPlanner resetPlanner;
    private final Clock clock;

    public CredentialCommandService(
            ClusterRepository clusterRepository,
            CredentialRepository credentialRepository,
            CredentialAuditLogRepository auditLogRepository,
            OperationTaskRepository taskRepository,
            TaskCommandService taskCommandService,
            KubernetesAdapter kubernetesAdapter,
            CredentialResetPlanner resetPlanner,
            Clock clock) {
        this.clusterRepository = clusterRepository;
        this.credentialRepository = credentialRepository;
        this.auditLogRepository = auditLogRepository;
        this.taskRepository = taskRepository;
        this.taskCommandService = taskCommandService;
        this.kubernetesAdapter = kubernetesAdapter;
        this.resetPlanner = resetPlanner;
        this.clock = clock;
    }

    public CredentialMetadataResponse getCredential(String clusterId) {
        requireExistingActiveCluster(clusterId);
        Credential credential = credentialByClusterId(clusterId);
        return CredentialMetadataResponse.from(credential);
    }

    public CredentialViewResponse view(String clusterId) {
        return readCredentialValue(clusterId, CredentialAuditAction.VIEW);
    }

    public CredentialViewResponse copy(String clusterId) {
        return readCredentialValue(clusterId, CredentialAuditAction.COPY);
    }

    public CredentialResetResponse reset(String clusterId) {
        Cluster cluster = null;
        Credential credential = null;
        try {
            cluster = requireExistingActiveCluster(clusterId);
            requireRunning(cluster);
            credential = credentialByClusterId(clusterId);
            requireActiveCredential(credential);

            Optional<OperationTask> activeTask = taskRepository.findActiveByClusterId(cluster.id());
            if (activeTask.isPresent()) {
                OperationTask task = activeTask.orElseThrow();
                if (task.type() == OperationTaskType.CREDENTIAL_RESET) {
                    audit(clusterId, credential.id(), CredentialAuditAction.RESET_REQUESTED, CredentialAuditResult.SUCCEEDED, null);
                    return CredentialResetResponse.from(task);
                }
                audit(clusterId, credential.id(), CredentialAuditAction.RESET_REQUESTED, CredentialAuditResult.FAILED, "ACTIVE_TASK_CONFLICT");
                throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
            }

            OperationTask task = taskCommandService.createTask(
                    cluster.id(),
                    OperationTaskType.CREDENTIAL_RESET,
                    resetPlanner.taskParams(cluster, credential),
                    resetPlanner.taskSteps(),
                    RESET_TASK_TIMEOUT);
            audit(clusterId, credential.id(), CredentialAuditAction.RESET_REQUESTED, CredentialAuditResult.SUCCEEDED, null);
            return CredentialResetResponse.from(task);
        } catch (BusinessException exception) {
            if (exception.errorCode() != ApiErrorCode.ACTIVE_TASK_CONFLICT || credential == null) {
                audit(clusterId, credential == null ? null : credential.id(),
                        CredentialAuditAction.RESET_REQUESTED,
                        CredentialAuditResult.FAILED,
                        reasonCode(exception.errorCode()));
            }
            throw exception;
        } catch (RuntimeException exception) {
            audit(clusterId, credential == null ? null : credential.id(),
                    CredentialAuditAction.RESET_REQUESTED,
                    CredentialAuditResult.FAILED,
                    "RESET_REQUEST_FAILED");
            throw exception;
        }
    }

    public CredentialAuditListResponse listAudits(String clusterId) {
        requireExistingActiveCluster(clusterId);
        return CredentialAuditListResponse.from(auditLogRepository.findByClusterId(clusterId));
    }

    private CredentialViewResponse readCredentialValue(String clusterId, CredentialAuditAction action) {
        Credential credential = null;
        try {
            Cluster cluster = requireExistingActiveCluster(clusterId);
            requireRunning(cluster);
            credential = credentialByClusterId(clusterId);
            requireActiveCredential(credential);
            rejectActiveResetTask(clusterId);

            KubernetesSecretValue value = kubernetesAdapter.readSecretValue(new KubernetesSecretReadRequest(
                            credential.secretNamespace(),
                            credential.secretName(),
                            credential.secretKey(),
                            clusterId))
                    .orElseThrow(() -> new BusinessException(ApiErrorCode.CREDENTIAL_NOT_FOUND));
            if (action == CredentialAuditAction.VIEW) {
                credentialRepository.updateLastViewedAt(credential.id(), now());
            } else {
                credentialRepository.updateLastCopiedAt(credential.id(), now());
            }
            audit(clusterId, credential.id(), action, CredentialAuditResult.SUCCEEDED, null);
            return new CredentialViewResponse(clusterId, credential.username(), credential.status().name(), value.value());
        } catch (ExternalSystemException exception) {
            audit(clusterId, credential == null ? null : credential.id(), action, CredentialAuditResult.FAILED, "K8S_READ_FAILED");
            throw new BusinessException(ApiErrorCode.KUBERNETES_RESOURCE_READ_FAILED);
        } catch (BusinessException exception) {
            audit(clusterId, credential == null ? null : credential.id(), action, CredentialAuditResult.FAILED, reasonCode(exception.errorCode()));
            throw exception;
        }
    }

    private Cluster requireExistingActiveCluster(String clusterId) {
        return clusterRepository.findActiveById(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND));
    }

    private void requireRunning(Cluster cluster) {
        if (cluster.lifecyclePhase() != ClusterLifecyclePhase.RUNNING) {
            throw new BusinessException(ApiErrorCode.CREDENTIAL_STATE_CONFLICT);
        }
    }

    private Credential credentialByClusterId(String clusterId) {
        return credentialRepository.findByClusterId(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CREDENTIAL_NOT_FOUND));
    }

    private void requireActiveCredential(Credential credential) {
        if (credential.status() != CredentialStatus.ACTIVE) {
            throw new BusinessException(ApiErrorCode.CREDENTIAL_STATE_CONFLICT);
        }
    }

    private void rejectActiveResetTask(String clusterId) {
        Optional<OperationTask> activeTask = taskRepository.findActiveByClusterId(clusterId);
        if (activeTask.isPresent() && activeTask.orElseThrow().type() == OperationTaskType.CREDENTIAL_RESET) {
            throw new BusinessException(ApiErrorCode.CREDENTIAL_STATE_CONFLICT);
        }
    }

    private void audit(
            String clusterId,
            String credentialId,
            CredentialAuditAction action,
            CredentialAuditResult result,
            String message) {
        auditLogRepository.insert(new CredentialAuditLog(
                UUID.randomUUID().toString(),
                clusterId,
                credentialId,
                action,
                result,
                ACTOR,
                message,
                now()));
    }

    private String reasonCode(ApiErrorCode errorCode) {
        return switch (errorCode) {
            case CLUSTER_NOT_FOUND -> "CLUSTER_NOT_FOUND";
            case CREDENTIAL_NOT_FOUND -> "CREDENTIAL_NOT_FOUND";
            case CREDENTIAL_STATE_CONFLICT -> "CREDENTIAL_STATE_CONFLICT";
            case ACTIVE_TASK_CONFLICT -> "ACTIVE_TASK_CONFLICT";
            case KUBERNETES_RESOURCE_READ_FAILED -> "K8S_READ_FAILED";
            default -> "CREDENTIAL_OPERATION_FAILED";
        };
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
