import { useCallback, useEffect, useRef, useState } from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import {
  getDiagnosis,
  listClusterDiagnoses,
  submitDiagnosis,
} from '../../api/diagnosisApi';
import type {
  DiagnosisDetailResponse,
  DiagnosisListResponse,
} from '../../api/diagnosisTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import { DiagnosisDetailPanel } from './DiagnosisDetailPanel';
import { DiagnosisRunList } from './DiagnosisRunList';

type ListState =
  | { status: 'loading' }
  | { status: 'success'; data: DiagnosisListResponse }
  | { status: 'error'; error: ApiClientError };

type DetailState =
  | { status: 'idle' }
  | { status: 'loading' }
  | { status: 'success'; data: DiagnosisDetailResponse }
  | { status: 'error'; error: ApiClientError };

interface ClusterDiagnosisTabProps {
  clusterId: string;
  lifecyclePhase: string;
  onOpenTask?: (taskId: string) => void;
}

const pageSize = 20;

export function ClusterDiagnosisTab({
  clusterId,
  lifecyclePhase,
  onOpenTask,
}: ClusterDiagnosisTabProps) {
  const isMountedRef = useRef(true);
  const detailRequestIdRef = useRef(0);
  const [page, setPage] = useState(1);
  const [reloadKey, setReloadKey] = useState(0);
  const [listState, setListState] = useState<ListState>({ status: 'loading' });
  const [detailState, setDetailState] = useState<DetailState>({ status: 'idle' });
  const [submitError, setSubmitError] = useState<ApiClientError | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    return () => {
      isMountedRef.current = false;
    };
  }, []);

  useEffect(() => {
    let cancelled = false;

    listClusterDiagnoses(clusterId, { page, size: pageSize })
      .then((result) => {
        if (!cancelled) {
          setListState({ status: 'success', data: result.returnMessage });
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) {
          setListState({ status: 'error', error: normalizeApiError(error) });
        }
      });

    return () => {
      cancelled = true;
    };
  }, [clusterId, page, reloadKey]);

  const refreshHistory = useCallback(() => {
    setListState({ status: 'loading' });
    setReloadKey((current) => current + 1);
  }, []);

  const loadDetail = useCallback((diagnosisId: string) => {
    const requestId = detailRequestIdRef.current + 1;
    detailRequestIdRef.current = requestId;
    setDetailState({ status: 'loading' });

    getDiagnosis(diagnosisId)
      .then((result) => {
        if (isMountedRef.current && detailRequestIdRef.current === requestId) {
          setDetailState({ status: 'success', data: result.returnMessage });
        }
      })
      .catch((error: unknown) => {
        if (isMountedRef.current && detailRequestIdRef.current === requestId) {
          setDetailState({ status: 'error', error: normalizeApiError(error) });
        }
      });
  }, []);

  async function handleSubmitDiagnosis() {
    if (onOpenTask === undefined) {
      return;
    }

    setIsSubmitting(true);
    setSubmitError(null);

    try {
      const result = await submitDiagnosis(clusterId);
      if (isMountedRef.current) {
        onOpenTask(result.returnMessage.taskId);
      }
    } catch (error: unknown) {
      if (isMountedRef.current) {
        setSubmitError(normalizeApiError(error));
      }
    } finally {
      if (isMountedRef.current) {
        setIsSubmitting(false);
      }
    }
  }

  const canSubmitDiagnosis = lifecyclePhase === 'RUNNING' && onOpenTask !== undefined;

  return (
    <div className="tab-panel" aria-label="健康诊断 Tab">
      <div className="section-block">
        <div className="section-head">
          <div>
            <p className="eyebrow">Diagnosis</p>
            <h2>健康诊断</h2>
          </div>
          <div className="toolbar-actions">
            <button
              className="btn"
              disabled={isSubmitting}
              onClick={refreshHistory}
              type="button"
            >
              刷新诊断历史
            </button>
            {canSubmitDiagnosis ? (
              <button
                className="btn primary"
                disabled={isSubmitting}
                onClick={handleSubmitDiagnosis}
                type="button"
              >
                发起诊断
              </button>
            ) : null}
          </div>
        </div>
        {submitError !== null ? <AppErrorBanner error={submitError} /> : null}
      </div>

      {listState.status === 'loading' ? (
        <div className="table-card">
          <p className="state-text">正在加载诊断历史</p>
        </div>
      ) : null}

      {listState.status === 'error' ? (
        <AppErrorBanner error={listState.error} />
      ) : null}

      {listState.status === 'success' ? (
        <DiagnosisRunList
          data={listState.data}
          onOpenDetail={loadDetail}
          onOpenTask={onOpenTask}
          onPageChange={(nextPage) => {
            setListState({ status: 'loading' });
            setPage(nextPage);
          }}
          page={page}
        />
      ) : null}

      {detailState.status === 'loading' ? (
        <div className="table-card">
          <p className="state-text">正在加载诊断详情</p>
        </div>
      ) : null}

      {detailState.status === 'error' ? (
        <AppErrorBanner error={detailState.error} />
      ) : null}

      {detailState.status === 'success' ? (
        <DiagnosisDetailPanel detail={detailState.data} />
      ) : null}
    </div>
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
