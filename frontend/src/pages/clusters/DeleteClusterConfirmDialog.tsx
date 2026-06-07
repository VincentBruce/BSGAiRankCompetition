import type { FormEvent } from 'react';
import { useEffect, useMemo, useRef, useState } from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import type { DeleteClusterTarget } from '../../api/clusterTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';

interface DeleteClusterConfirmDialogProps {
  target: DeleteClusterTarget;
  onClose: () => void;
  onSubmit: (target: DeleteClusterTarget) => Promise<void>;
}

export function DeleteClusterConfirmDialog({
  onClose,
  onSubmit,
  target,
}: DeleteClusterConfirmDialogProps) {
  const [confirmationName, setConfirmationName] = useState('');
  const [confirmedDataDelete, setConfirmedDataDelete] = useState(false);
  const [submitError, setSubmitError] = useState<ApiClientError | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const mountedRef = useRef(true);

  useEffect(() => {
    return () => {
      mountedRef.current = false;
    };
  }, []);

  const canSubmit = useMemo(
    () =>
      confirmationName.trim() === target.name &&
      confirmedDataDelete &&
      !isSubmitting,
    [confirmationName, confirmedDataDelete, isSubmitting, target.name],
  );

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!canSubmit) {
      return;
    }

    setIsSubmitting(true);
    setSubmitError(null);

    try {
      await onSubmit(target);
      if (mountedRef.current) {
        resetLocalState();
        onClose();
      }
    } catch (error: unknown) {
      if (mountedRef.current) {
        setSubmitError(normalizeApiError(error));
        setIsSubmitting(false);
      }
    }
  }

  function handleClose() {
    if (isSubmitting) {
      return;
    }
    resetLocalState();
    onClose();
  }

  function resetLocalState() {
    setConfirmationName('');
    setConfirmedDataDelete(false);
    setSubmitError(null);
    setIsSubmitting(false);
  }

  return (
    <div className="modal-backdrop" aria-label="删除集群确认弹窗">
      <form
        aria-labelledby="delete-cluster-dialog-title"
        aria-modal="true"
        className="modal-card"
        noValidate
        onSubmit={handleSubmit}
        role="dialog"
      >
        <div className="modal-head">
          <div>
            <p className="eyebrow">Delete Cluster</p>
            <h2 id="delete-cluster-dialog-title">确认删除 ClickHouse 集群</h2>
          </div>
          <button
            className="btn"
            disabled={isSubmitting}
            onClick={handleClose}
            type="button"
          >
            关闭
          </button>
        </div>

        <dl className="delete-summary" aria-label="删除目标摘要">
          <SummaryItem label="集群名称" value={target.name} />
          <SummaryItem label="所属环境" value={target.namespace} />
          <SummaryItem label="当前 lifecycle" value={target.lifecyclePhase} />
          <SummaryItem
            label="ClickHouse 副本数"
            value={target.clickHouseReplicas}
          />
          <SummaryItem label="Keeper 副本数" value={target.keeperReplicas} />
        </dl>

        <div className="risk-list" aria-label="删除风险提示">
          <article>
            <strong>删除顺序</strong>
            <p>先删除 ClickHouse，再删除 Keeper。</p>
          </article>
          <article>
            <strong>PVC 与数据</strong>
            <p>删除会移除 PVC 与数据。</p>
          </article>
          <article>
            <strong>失败处理</strong>
            <p>不提供 force-delete，失败后可再次发起删除并通过任务详情查看原因。</p>
          </article>
        </div>

        <label className="field">
          <span>输入集群名称确认删除</span>
          <input
            autoComplete="off"
            disabled={isSubmitting}
            name="deleteConfirmationName"
            onChange={(event) => setConfirmationName(event.target.value)}
            placeholder={target.name}
            value={confirmationName}
          />
        </label>

        <label className="checkbox-field">
          <input
            checked={confirmedDataDelete}
            disabled={isSubmitting}
            name="confirmPvcDataDelete"
            onChange={(event) => setConfirmedDataDelete(event.target.checked)}
            type="checkbox"
          />
          <span>我确认删除 PVC 与数据</span>
        </label>

        <AppErrorBanner error={submitError} />

        <div className="form-actions">
          <button
            className="btn"
            disabled={isSubmitting}
            onClick={handleClose}
            type="button"
          >
            取消
          </button>
          <button className="btn primary danger-action" disabled={!canSubmit} type="submit">
            确认删除并查看进度
          </button>
        </div>
      </form>
    </div>
  );
}

function SummaryItem({
  label,
  value,
}: {
  label: string;
  value: string | number;
}) {
  return (
    <div>
      <dt>{label}</dt>
      <dd className="mono">{value}</dd>
    </div>
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
