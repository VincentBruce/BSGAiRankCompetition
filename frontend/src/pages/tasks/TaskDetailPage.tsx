import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ReactNode,
  type RefObject,
} from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import { getTask } from '../../api/taskApi';
import type { TaskDetailResponse } from '../../api/taskTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import { StatusBadge } from '../clusters/ClusterListPage';
import { TaskStepTable } from './TaskStepTable';
import {
  deriveCurrentStep,
  displayNullable,
  displayTaskClusterName,
  isActiveTaskStatus,
  mapTaskStatus,
  mapTaskType,
} from './taskDisplay';

interface TaskDetailPageProps {
  taskId: string;
  onBack: () => void;
}

export function TaskDetailPage({
  onBack,
  taskId,
}: TaskDetailPageProps) {
  const [detail, setDetail] = useState<TaskDetailResponse | null>(null);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ApiClientError | null>(null);
  const isMountedRef = useRef(true);
  const requestIdRef = useRef(0);

  useEffect(() => {
    isMountedRef.current = true;
    return () => {
      isMountedRef.current = false;
      requestIdRef.current += 1;
    };
  }, []);

  const refreshDetail = useCallback(() => {
    const requestId = requestIdRef.current + 1;
    requestIdRef.current = requestId;
    setRefreshing(true);
    getTask(taskId)
      .then((result) => {
        if (isCurrentRequest(isMountedRef, requestIdRef, requestId)) {
          setDetail(result.returnMessage);
          setError(null);
        }
      })
      .catch((nextError: unknown) => {
        if (isCurrentRequest(isMountedRef, requestIdRef, requestId)) {
          setError(normalizeApiError(nextError));
        }
      })
      .finally(() => {
        if (isCurrentRequest(isMountedRef, requestIdRef, requestId)) {
          setRefreshing(false);
        }
      });
  }, [taskId]);

  useEffect(() => {
    const requestId = requestIdRef.current + 1;
    requestIdRef.current = requestId;

    getTask(taskId)
      .then((result) => {
        if (isCurrentRequest(isMountedRef, requestIdRef, requestId)) {
          setDetail(result.returnMessage);
          setError(null);
        }
      })
      .catch((nextError: unknown) => {
        if (isCurrentRequest(isMountedRef, requestIdRef, requestId)) {
          setError(normalizeApiError(nextError));
        }
      })
      .finally(() => {
        if (isCurrentRequest(isMountedRef, requestIdRef, requestId)) {
          setRefreshing(false);
        }
      });

    return () => {
      requestIdRef.current += 1;
    };
  }, [taskId]);

  useEffect(() => {
    if (detail === null || !isActiveTaskStatus(detail.status)) {
      return undefined;
    }

    const intervalId = window.setInterval(() => {
      refreshDetail();
    }, 3000);

    return () => {
      window.clearInterval(intervalId);
    };
  }, [detail, refreshDetail]);

  if (detail === null && error === null) {
    return (
      <section className="page-panel task-page">
        <button className="btn" onClick={onBack} type="button">
          返回列表
        </button>
        <h1>任务详情</h1>
        <p className="state-text">正在加载任务详情</p>
      </section>
    );
  }

  if (detail === null) {
    return (
      <section className="page-panel task-page">
        <button className="btn" onClick={onBack} type="button">
          返回列表
        </button>
        <h1>任务详情</h1>
        {error !== null ? <AppErrorBanner error={error} /> : null}
      </section>
    );
  }

  return (
    <section className="page-panel task-page" aria-label="任务详情页面">
      <div className="detail-head">
        <button className="btn" onClick={onBack} type="button">
          返回列表
        </button>
        <div>
          <p className="eyebrow">Task Detail</p>
          <h1>任务详情</h1>
        </div>
        <button className="btn" onClick={refreshDetail} type="button">
          刷新详情
        </button>
      </div>

      {refreshing ? <p className="state-text">正在刷新任务详情</p> : null}
      {error !== null ? <AppErrorBanner error={error} /> : null}

      <div className="summary-grid" aria-label="任务详情概要">
        <SummaryItem label="任务 ID" value={detail.id} mono />
        <SummaryItem
          label="类型"
          value={<StatusBadge value={mapTaskType(detail.type)} />}
        />
        <SummaryItem
          label="集群"
          value={displayTaskClusterName(detail.clusterName)}
        />
        <SummaryItem label="命名空间" value={displayNullable(detail.namespace)} mono />
        <SummaryItem
          label="状态"
          value={<StatusBadge value={mapTaskStatus(detail.status)} />}
        />
        <SummaryItem label="当前步骤" value={deriveCurrentStep(detail.steps)} mono />
        <SummaryItem label="deadline" value={displayNullable(detail.deadline)} mono />
        <SummaryItem label="startedAt" value={displayNullable(detail.startedAt)} mono />
        <SummaryItem label="finishedAt" value={displayNullable(detail.finishedAt)} mono />
        <SummaryItem label="createdAt" value={detail.createdAt} mono />
        <SummaryItem
          label="failureReason"
          value={displayNullable(detail.failureReason)}
        />
      </div>

      <TaskStepTable steps={detail.steps} />
    </section>
  );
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

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}

function isCurrentRequest(
  isMountedRef: RefObject<boolean>,
  requestIdRef: RefObject<number>,
  requestId: number,
): boolean {
  return isMountedRef.current && requestIdRef.current === requestId;
}
