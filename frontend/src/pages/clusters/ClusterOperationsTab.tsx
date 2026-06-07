import { useEffect, useRef, useState } from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import { submitRollingRestart } from '../../api/rollingRestartApi';
import { submitScaleUp } from '../../api/scaleUpApi';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import {
  getRollingRestartPlanLines,
  getRollingRestartSubmitBlocker,
} from './rollingRestartDisplay';
import {
  getScaleUpPlanPreview,
  getScaleUpSubmitBlocker,
} from './scaleUpDisplay';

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
  const [rollingConfirmOpen, setRollingConfirmOpen] = useState(false);
  const [rollingSubmitError, setRollingSubmitError] =
    useState<ApiClientError | null>(null);
  const [isRollingSubmitting, setIsRollingSubmitting] = useState(false);
  const [scaleUpConfirmOpen, setScaleUpConfirmOpen] = useState(false);
  const [scaleUpSubmitError, setScaleUpSubmitError] =
    useState<ApiClientError | null>(null);
  const [isScaleUpSubmitting, setIsScaleUpSubmitting] = useState(false);

  useEffect(() => {
    return () => {
      isMountedRef.current = false;
    };
  }, []);

  const rollingSubmitBlocker = getRollingRestartSubmitBlocker({
    lifecyclePhase,
    clickHouseReplicas,
    hasTaskHandoff: onOpenTask !== undefined,
    isSubmitting: isRollingSubmitting,
  });
  const rollingPlanLines = getRollingRestartPlanLines(clickHouseReplicas);
  const scaleUpSubmitBlocker = getScaleUpSubmitBlocker({
    lifecyclePhase,
    clickHouseReplicas,
    hasTaskHandoff: onOpenTask !== undefined,
    isSubmitting: isScaleUpSubmitting,
  });
  const scaleUpPlanPreview = getScaleUpPlanPreview(clickHouseReplicas);

  async function handleRollingConfirmSubmit() {
    if (rollingSubmitBlocker !== null || onOpenTask === undefined) {
      return;
    }

    setIsRollingSubmitting(true);
    setRollingSubmitError(null);

    try {
      const result = await submitRollingRestart(clusterId);
      if (isMountedRef.current) {
        setRollingConfirmOpen(false);
        onOpenTask(result.returnMessage.taskId);
      }
    } catch (error: unknown) {
      if (isMountedRef.current) {
        setRollingConfirmOpen(false);
        setRollingSubmitError(normalizeApiError(error));
      }
    } finally {
      if (isMountedRef.current) {
        setIsRollingSubmitting(false);
      }
    }
  }

  async function handleScaleUpConfirmSubmit() {
    if (scaleUpSubmitBlocker !== null || onOpenTask === undefined) {
      return;
    }

    setIsScaleUpSubmitting(true);
    setScaleUpSubmitError(null);

    try {
      const result = await submitScaleUp(clusterId);
      if (isMountedRef.current) {
        setScaleUpConfirmOpen(false);
        onOpenTask(result.returnMessage.taskId);
      }
    } catch (error: unknown) {
      if (isMountedRef.current) {
        setScaleUpConfirmOpen(false);
        setScaleUpSubmitError(normalizeApiError(error));
      }
    } finally {
      if (isMountedRef.current) {
        setIsScaleUpSubmitting(false);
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
            {rollingPlanLines.map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ol>
        </div>

        {rollingSubmitError !== null ? (
          <AppErrorBanner error={rollingSubmitError} />
        ) : null}

        <div className="operation-actions">
          <button
            className="btn primary"
            disabled={rollingSubmitBlocker !== null}
            onClick={() => {
              setRollingSubmitError(null);
              setScaleUpConfirmOpen(false);
              setRollingConfirmOpen(true);
            }}
            type="button"
          >
            启动滚动重启
          </button>
          {rollingSubmitBlocker !== null ? (
            <span className="field-hint">{rollingSubmitBlocker}</span>
          ) : null}
        </div>
      </section>

      <section className="section-block operation-card">
        <div className="section-head">
          <div>
            <p className="eyebrow">Operations</p>
            <h2>扩容到 3 副本</h2>
          </div>
        </div>

        <ul className="operation-facts" aria-label="扩容说明">
          <li>只支持 ClickHouse 2 -&gt; 3 副本扩容</li>
          <li>Keeper 固定 3 副本，不在本操作中扩容</li>
          <li>扩容任务会执行扩容前检查</li>
          <li>扩容任务会写入 sentinel 数据并在新副本验证追平</li>
          <li>扩容任务会执行扩容后检查</li>
          <li>进度在任务详情中查看</li>
        </ul>

        <div className="operation-plan" aria-label="扩容计划预览">
          <strong>计划预览</strong>
          <ol>
            {scaleUpPlanPreview.map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ol>
        </div>

        {scaleUpSubmitError !== null ? (
          <AppErrorBanner error={scaleUpSubmitError} />
        ) : null}

        <div className="operation-actions">
          <button
            className="btn primary"
            disabled={scaleUpSubmitBlocker !== null}
            onClick={() => {
              setScaleUpSubmitError(null);
              setRollingConfirmOpen(false);
              setScaleUpConfirmOpen(true);
            }}
            type="button"
          >
            提交扩容
          </button>
          {scaleUpSubmitBlocker !== null ? (
            <span className="field-hint">{scaleUpSubmitBlocker}</span>
          ) : null}
        </div>
      </section>

      {rollingConfirmOpen ? (
        <RollingRestartConfirmDialog
          isSubmitting={isRollingSubmitting}
          onCancel={() => setRollingConfirmOpen(false)}
          onConfirm={handleRollingConfirmSubmit}
        />
      ) : null}

      {scaleUpConfirmOpen ? (
        <ScaleUpConfirmDialog
          isSubmitting={isScaleUpSubmitting}
          onCancel={() => setScaleUpConfirmOpen(false)}
          onConfirm={handleScaleUpConfirmSubmit}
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
        aria-modal="true"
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

function ScaleUpConfirmDialog({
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
        aria-labelledby="scale-up-confirm-title"
        aria-modal="true"
        className="modal-card"
        role="dialog"
      >
        <div className="modal-head">
          <div>
            <p className="eyebrow">Confirm Operation</p>
            <h2 id="scale-up-confirm-title">确认扩容</h2>
          </div>
        </div>

        <ul className="operation-risk-list">
          <li>这是高风险运维操作。</li>
          <li>只支持 ClickHouse 2 -&gt; 3 扩容。</li>
          <li>提交后控制面期望副本会变为 3。</li>
          <li>后续失败不会自动回滚到 2。</li>
          <li>扩容会执行前置检查、sentinel 验证和扩容后检查。</li>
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
            确认扩容并查看任务
          </button>
        </div>
      </section>
    </div>
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
