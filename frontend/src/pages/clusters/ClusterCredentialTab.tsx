import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type RefObject,
  type ReactNode,
} from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import {
  copyCredential,
  getCredential,
  listCredentialAudits,
  resetCredential,
  viewCredential,
} from '../../api/credentialApi';
import type {
  CredentialAuditListResponse,
  CredentialMetadataResponse,
} from '../../api/credentialTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import { StatusBadge } from './ClusterListPage';
import { CredentialAuditList } from './CredentialAuditList';
import { CredentialResetConfirmDialog } from './CredentialResetConfirmDialog';
import {
  displayCredentialTime,
  displaySecretRefKey,
  getCredentialStatusDisplay,
  sanitizeCredentialJsonValue,
  sanitizeCredentialPlainText,
} from './credentialDisplay';

type LoadState<T> =
  | { status: 'loading'; data: T | null; error: null }
  | { status: 'success'; data: T; error: null }
  | { status: 'error'; data: T | null; error: ApiClientError };

type CredentialAction = 'idle' | 'view' | 'copy' | 'reset';

const credentialMask = '••••••••••••';
const passwordTtlSeconds = 60;
const credentialStateConflictCode = '-409105';

export function ClusterCredentialTab({
  clusterId,
  lifecyclePhase,
  onOpenTask,
}: {
  clusterId: string;
  lifecyclePhase: string;
  onOpenTask?: (taskId: string) => void;
}) {
  const isMountedRef = useRef(true);
  const metadataRequestIdRef = useRef(0);
  const auditRequestIdRef = useRef(0);
  const viewRequestIdRef = useRef(0);
  const passwordTimeoutRef = useRef<number | null>(null);
  const passwordIntervalRef = useRef<number | null>(null);
  const [metadataState, setMetadataState] = useState<
    LoadState<CredentialMetadataResponse>
  >({ status: 'loading', data: null, error: null });
  const [auditState, setAuditState] = useState<
    LoadState<CredentialAuditListResponse>
  >({ status: 'loading', data: null, error: null });
  const [visiblePassword, setVisiblePassword] = useState<string | null>(null);
  const [remainingSeconds, setRemainingSeconds] = useState<number | null>(null);
  const [activeAction, setActiveAction] = useState<CredentialAction>('idle');
  const [actionError, setActionError] = useState<ApiClientError | null>(null);
  const [localMessage, setLocalMessage] = useState<string | null>(null);
  const [confirmResetOpen, setConfirmResetOpen] = useState(false);

  const clearPassword = useCallback(() => {
    if (passwordTimeoutRef.current !== null) {
      window.clearTimeout(passwordTimeoutRef.current);
      passwordTimeoutRef.current = null;
    }
    if (passwordIntervalRef.current !== null) {
      window.clearInterval(passwordIntervalRef.current);
      passwordIntervalRef.current = null;
    }
    setVisiblePassword(null);
    setRemainingSeconds(null);
  }, []);

  const requestMetadata = useCallback((requestId: number) => {
    getCredential(clusterId)
      .then((result) => {
        if (isCurrentRequest(isMountedRef, metadataRequestIdRef, requestId)) {
          setMetadataState({
            status: 'success',
            data: result.returnMessage,
            error: null,
          });
        }
      })
      .catch((error: unknown) => {
        if (isCurrentRequest(isMountedRef, metadataRequestIdRef, requestId)) {
          setMetadataState((current) => ({
            status: 'error',
            data: current.data,
            error: normalizeCredentialApiError(error),
          }));
        }
      });
  }, [clusterId]);

  const requestAudits = useCallback((requestId: number) => {
    listCredentialAudits(clusterId)
      .then((result) => {
        if (isCurrentRequest(isMountedRef, auditRequestIdRef, requestId)) {
          setAuditState({
            status: 'success',
            data: result.returnMessage,
            error: null,
          });
        }
      })
      .catch((error: unknown) => {
        if (isCurrentRequest(isMountedRef, auditRequestIdRef, requestId)) {
          setAuditState((current) => ({
            status: 'error',
            data: current.data,
            error: normalizeCredentialApiError(error),
          }));
        }
      });
  }, [clusterId]);

  const loadMetadata = useCallback(() => {
    const requestId = metadataRequestIdRef.current + 1;
    metadataRequestIdRef.current = requestId;
    setMetadataState((current) => ({
      status: 'loading',
      data: current.data,
      error: null,
    }));
    requestMetadata(requestId);
  }, [requestMetadata]);

  const loadAudits = useCallback(() => {
    const requestId = auditRequestIdRef.current + 1;
    auditRequestIdRef.current = requestId;
    setAuditState((current) => ({
      status: 'loading',
      data: current.data,
      error: null,
    }));
    requestAudits(requestId);
  }, [requestAudits]);

  const invalidateViewRequests = useCallback(() => {
    viewRequestIdRef.current += 1;
  }, []);

  const refreshCredential = useCallback(() => {
    invalidateViewRequests();
    clearPassword();
    setActionError(null);
    setLocalMessage(null);
    loadMetadata();
    loadAudits();
  }, [clearPassword, invalidateViewRequests, loadAudits, loadMetadata]);

  useEffect(() => {
    isMountedRef.current = true;
    return () => {
      isMountedRef.current = false;
      metadataRequestIdRef.current += 1;
      auditRequestIdRef.current += 1;
      invalidateViewRequests();
      clearPassword();
    };
  }, [clearPassword, invalidateViewRequests]);

  useEffect(() => {
    const metadataRequestId = metadataRequestIdRef.current + 1;
    const auditRequestId = auditRequestIdRef.current + 1;
    metadataRequestIdRef.current = metadataRequestId;
    auditRequestIdRef.current = auditRequestId;
    requestMetadata(metadataRequestId);
    requestAudits(auditRequestId);
  }, [requestAudits, requestMetadata]);

  function revealPassword(password: string) {
    clearPassword();
    setVisiblePassword(password);
    setRemainingSeconds(passwordTtlSeconds);
    passwordTimeoutRef.current = window.setTimeout(() => {
      clearPassword();
    }, passwordTtlSeconds * 1000);
    passwordIntervalRef.current = window.setInterval(() => {
      setRemainingSeconds((current) =>
        current === null ? null : Math.max(0, current - 1),
      );
    }, 1000);
  }

  function handleCredentialStateConflict(error: ApiClientError) {
    if (error.returnCode === credentialStateConflictCode) {
      clearPassword();
      loadMetadata();
    }
  }

  async function handleView() {
    const requestId = viewRequestIdRef.current + 1;
    viewRequestIdRef.current = requestId;
    clearPassword();
    setActiveAction('view');
    setActionError(null);
    setLocalMessage(null);

    try {
      const result = await viewCredential(clusterId);
      if (isCurrentRequest(isMountedRef, viewRequestIdRef, requestId)) {
        revealPassword(result.returnMessage.password);
      }
    } catch (error: unknown) {
      if (isCurrentRequest(isMountedRef, viewRequestIdRef, requestId)) {
        const normalized = normalizeCredentialApiError(error);
        setActionError(normalized);
        handleCredentialStateConflict(normalized);
      }
    } finally {
      if (isCurrentRequest(isMountedRef, viewRequestIdRef, requestId)) {
        setActiveAction('idle');
      }
    }
  }

  async function handleCopy() {
    const clipboard = navigator.clipboard;
    const writeText = clipboard?.writeText;
    if (writeText === undefined) {
      setActionError(null);
      setLocalMessage('浏览器剪贴板不可用');
      return;
    }

    setActiveAction('copy');
    setActionError(null);
    setLocalMessage(null);

    try {
      const result = await copyCredential(clusterId);
      {
        const passwordForClipboard = result.returnMessage.password;
        await writeText.call(clipboard, passwordForClipboard);
      }
      if (isMountedRef.current) {
        setLocalMessage('已复制到剪贴板');
      }
    } catch (error: unknown) {
      if (isMountedRef.current) {
        if (isApiClientError(error)) {
          const normalized = normalizeCredentialApiError(error);
          setActionError(normalized);
          handleCredentialStateConflict(normalized);
        } else {
          setLocalMessage('浏览器剪贴板写入失败');
        }
      }
    } finally {
      if (isMountedRef.current) {
        setActiveAction('idle');
      }
    }
  }

  async function handleResetConfirm() {
    clearPassword();
    setActiveAction('reset');
    setActionError(null);
    setLocalMessage(null);

    try {
      const result = await resetCredential(clusterId);
      if (isMountedRef.current) {
        setConfirmResetOpen(false);
        onOpenTask?.(result.returnMessage.taskId);
      }
    } catch (error: unknown) {
      if (isMountedRef.current) {
        const normalized = normalizeCredentialApiError(error);
        setActionError(normalized);
        handleCredentialStateConflict(normalized);
        setConfirmResetOpen(false);
      }
    } finally {
      if (isMountedRef.current) {
        setActiveAction('idle');
      }
    }
  }

  const credentialStatus = metadataState.data?.status;
  const statusDisplay = getCredentialStatusDisplay(credentialStatus);
  const actionSubmitting = activeAction !== 'idle';
  const metadataReady = metadataState.status === 'success';
  const clusterRunning = lifecyclePhase === 'RUNNING';
  const canUseCredentialActions =
    clusterRunning &&
    metadataReady &&
    statusDisplay.allowsCredentialAction &&
    !actionSubmitting;
  const canReset = canUseCredentialActions && onOpenTask !== undefined;

  return (
    <div className="tab-panel credential-tab" aria-label="凭据 Tab">
      <div className="section-block">
        <div className="section-head credential-head">
          <div>
            <p className="eyebrow">Credential</p>
            <h2>凭据</h2>
          </div>
          <button className="btn" onClick={refreshCredential} type="button">
            刷新凭据
          </button>
        </div>

        {metadataState.status === 'loading' && metadataState.data === null ? (
          <p className="state-text">正在加载凭据 metadata</p>
        ) : null}
        {metadataState.status === 'loading' && metadataState.data !== null ? (
          <p className="state-text">正在刷新凭据 metadata</p>
        ) : null}
        {metadataState.status === 'error' ? (
          <AppErrorBanner error={metadataState.error} />
        ) : null}
        {actionError !== null ? <AppErrorBanner error={actionError} /> : null}
        {localMessage !== null ? (
          <p className="notice" role="alert">
            {localMessage}
          </p>
        ) : null}

        {metadataState.data !== null ? (
          <>
            <CredentialMetadataPanel metadata={metadataState.data} />
            <div className="credential-password-panel">
              <div>
                <span className="label">password</span>
                <div
                  aria-label="password 展示"
                  className="credential-password mono"
                >
                  {visiblePassword ?? credentialMask}
                </div>
                {remainingSeconds !== null ? (
                  <span className="subtle">剩余 {remainingSeconds} 秒</span>
                ) : null}
              </div>
              {visiblePassword !== null ? (
                <button className="btn" onClick={clearPassword} type="button">
                  隐藏
                </button>
              ) : null}
            </div>
            <CredentialActionNotice
              clusterRunning={clusterRunning}
              onOpenTaskAvailable={onOpenTask !== undefined}
              status={credentialStatus}
            />
          </>
        ) : null}

        <div className="toolbar-actions credential-actions">
          <button
            className="btn primary"
            disabled={!canUseCredentialActions}
            onClick={() => void handleView()}
            type="button"
          >
            临时查看
          </button>
          <button
            className="btn"
            disabled={!canUseCredentialActions}
            onClick={() => void handleCopy()}
            type="button"
          >
            复制
          </button>
          <button
            className="btn danger-soft"
            disabled={!canReset}
            onClick={() => setConfirmResetOpen(true)}
            type="button"
          >
            重置
          </button>
        </div>
      </div>

      <div className="section-block">
        <div className="section-head">
          <div>
            <p className="eyebrow">Audit</p>
            <h2>凭据审计</h2>
          </div>
        </div>
        {auditState.status === 'loading' && auditState.data === null ? (
          <p className="state-text">正在加载凭据审计</p>
        ) : null}
        {auditState.status === 'loading' && auditState.data !== null ? (
          <p className="state-text">正在刷新凭据审计</p>
        ) : null}
        {auditState.status === 'error' ? (
          <AppErrorBanner error={auditState.error} />
        ) : null}
        {auditState.data !== null ? (
          <CredentialAuditList items={auditState.data.items} />
        ) : null}
      </div>

      {confirmResetOpen ? (
        <CredentialResetConfirmDialog
          onCancel={() => setConfirmResetOpen(false)}
          onConfirm={() => void handleResetConfirm()}
          submitting={activeAction === 'reset'}
        />
      ) : null}
    </div>
  );
}

function CredentialMetadataPanel({
  metadata,
}: {
  metadata: CredentialMetadataResponse;
}) {
  const statusDisplay = getCredentialStatusDisplay(metadata.status);

  return (
    <div className="summary-grid credential-summary" aria-label="凭据 metadata">
      <SummaryItem label="用户名" value={metadata.username} mono />
      <SummaryItem
        label="凭据状态"
        value={<StatusBadge value={statusDisplay} />}
      />
      <SummaryItem
        label="Secret namespace"
        value={metadata.secretRef.namespace}
        mono
      />
      <SummaryItem label="Secret name" value={metadata.secretRef.name} mono />
      <SummaryItem
        label="Secret key"
        value={displaySecretRefKey(metadata.secretRef.key)}
        mono
      />
      <SummaryItem
        label="lastViewedAt"
        value={displayCredentialTime(metadata.lastViewedAt)}
        mono
      />
      <SummaryItem
        label="lastCopiedAt"
        value={displayCredentialTime(metadata.lastCopiedAt)}
        mono
      />
      <SummaryItem
        label="lastResetAt"
        value={displayCredentialTime(metadata.lastResetAt)}
        mono
      />
    </div>
  );
}

function CredentialActionNotice({
  clusterRunning,
  onOpenTaskAvailable,
  status,
}: {
  clusterRunning: boolean;
  onOpenTaskAvailable: boolean;
  status: string | null | undefined;
}) {
  if (!clusterRunning) {
    return <p className="notice">集群未运行，凭据操作暂不可用</p>;
  }

  if (status === 'RESETTING') {
    return <p className="notice">凭据重置中，暂不可查看、复制或重置</p>;
  }

  if (status === 'OUT_OF_SYNC') {
    return <p className="notice danger-notice">凭据不同步，需要人工介入</p>;
  }

  if (status !== 'ACTIVE') {
    return <p className="notice">未知凭据状态，凭据操作已禁用</p>;
  }

  if (!onOpenTaskAvailable) {
    return <p className="notice">任务详情入口不可用，暂不能提交重置</p>;
  }

  return null;
}

function SummaryItem({
  label,
  mono = false,
  value,
}: {
  label: string;
  mono?: boolean;
  value: string | number | ReactNode;
}) {
  return (
    <div className="summary-item">
      <span className="label">{label}</span>
      <strong className={mono ? 'mono' : undefined}>{value}</strong>
    </div>
  );
}

function isCurrentRequest(
  isMountedRef: RefObject<boolean>,
  requestIdRef: RefObject<number>,
  requestId: number,
): boolean {
  return isMountedRef.current && requestIdRef.current === requestId;
}

function normalizeCredentialApiError(error: unknown): ApiClientError {
  const normalized = isApiClientError(error) ? error : createNetworkError();
  return {
    ...normalized,
    message: sanitizeCredentialPlainText(normalized.message),
    returnMessage: sanitizeCredentialJsonValue(normalized.returnMessage),
  };
}
