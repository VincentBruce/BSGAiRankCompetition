import { useEffect, useRef, useState } from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import { submitRollingRestart } from '../../api/rollingRestartApi';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import {
  getRollingRestartPlanLines,
  getRollingRestartSubmitBlocker,
} from './rollingRestartDisplay';

interface ClusterOperationsTabProps {
  clusterId: string;
  lifecyclePhase: string;
  clickHouseReplicas: unknown;
  onOpenTask?: (taskId: string) => void;
}

export function ClusterOperationsTab({
  clusterId,
  lifecyclePhase,
  clickHouseReplicas,
  onOpenTask,
}: ClusterOperationsTabProps) {
  const isMountedRef = useRef(true);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [submitError, setSubmitError] = useState<ApiClientError | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    return () => {
      isMountedRef.current = false;
    };
  }, []);

  const submitBlocker = getRollingRestartSubmitBlocker({
    lifecyclePhase,
    clickHouseReplicas,
    hasTaskHandoff: onOpenTask !== undefined,
    isSubmitting,
  });
  const planLines = getRollingRestartPlanLines(clickHouseReplicas);

  async function handleConfirmSubmit() {
    if (submitBlocker !== null || onOpenTask === undefined) {
      return;
    }

    setIsSubmitting(true);
    setSubmitError(null);

    try {
      const result = await submitRollingRestart(clusterId);
      if (isMountedRef.current) {
        setConfirmOpen(false);
        onOpenTask(result.returnMessage.taskId);
      }
    } catch (error: unknown) {
      if (isMountedRef.current) {
        setConfirmOpen(false);
        setSubmitError(normalizeApiError(error));
      }
    } finally {
      if (isMountedRef.current) {
        setIsSubmitting(false);
      }
    }
  }

  return (
    <div className="tab-panel" aria-label="运维操作 Tab">
      <section className="section-block operation-card">
        <div className="section-head">
          <div>
            <p className="eyebrow">Operations</p>
            <h2>滚动重启</h2>
          </div>
        </div>

        <ul className="operation-facts" aria-label="滚动重启说明">
          <li>仅重启 ClickHouse Unit</li>
          <li>Keeper 不受影响</li>
          <li>按 Unit 顺序逐个执行</li>
          <li>当前 Unit 就绪并通过 SQL 验证后才进入下一个 Unit</li>
          <li>进度在任务详情中查看</li>
        </ul>

        <div className="operation-plan" aria-label="滚动重启计划预览">
          <strong>计划预览</strong>
          <ol>
            {planLines.map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ol>
        </div>

        {submitError !== null ? <AppErrorBanner error={submitError} /> : null}

        <div className="operation-actions">
          <button
            className="btn primary"
            disabled={submitBlocker !== null}
            onClick={() => {
              setSubmitError(null);
              setConfirmOpen(true);
            }}
            type="button"
          >
            启动滚动重启
          </button>
          {submitBlocker !== null ? (
            <span className="field-hint">{submitBlocker}</span>
          ) : null}
        </div>
      </section>

      {confirmOpen ? (
        <RollingRestartConfirmDialog
          isSubmitting={isSubmitting}
          onCancel={() => setConfirmOpen(false)}
          onConfirm={handleConfirmSubmit}
        />
      ) : null}
    </div>
  );
}

function RollingRestartConfirmDialog({
  isSubmitting,
  onCancel,
  onConfirm,
}: {
  isSubmitting: boolean;
  onCancel: () => void;
  onConfirm: () => void;
}) {
  return (
    <div className="modal-backdrop">
      <section
        aria-labelledby="rolling-restart-confirm-title"
        className="modal-card"
        role="dialog"
      >
        <div className="modal-head">
          <div>
            <p className="eyebrow">Confirm Operation</p>
            <h2 id="rolling-restart-confirm-title">确认滚动重启</h2>
          </div>
        </div>

        <ul className="operation-risk-list">
          <li>这是高风险运维操作。</li>
          <li>只重启 ClickHouse Unit，不重启 Keeper。</li>
          <li>将逐个 Unit 执行。</li>
          <li>执行期间可能出现短暂连接波动。</li>
          <li>提交后进入任务详情查看进度。</li>
        </ul>

        <div className="form-actions">
          <button
            className="btn"
            disabled={isSubmitting}
            onClick={onCancel}
            type="button"
          >
            取消
          </button>
          <button
            className="btn primary"
            disabled={isSubmitting}
            onClick={onConfirm}
            type="button"
          >
            确认启动并查看任务
          </button>
        </div>
      </section>
    </div>
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
