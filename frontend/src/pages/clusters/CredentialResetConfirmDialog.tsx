export function CredentialResetConfirmDialog({
  onCancel,
  onConfirm,
  submitting,
}: {
  onCancel: () => void;
  onConfirm: () => void;
  submitting: boolean;
}) {
  return (
    <div className="modal-backdrop">
      <section
        aria-label="确认重置凭据"
        aria-modal="true"
        className="modal-card"
        role="dialog"
      >
        <div>
          <p className="eyebrow">Credential Reset</p>
          <h2>确认重置凭据</h2>
        </div>
        <p className="state-text">
          重置是异步任务。新密码不会在提交响应中展示，进度进入任务详情查看。
        </p>
        <div className="form-actions">
          <button className="btn" disabled={submitting} onClick={onCancel} type="button">
            取消
          </button>
          <button
            className="btn danger-action"
            disabled={submitting}
            onClick={onConfirm}
            type="button"
          >
            确认重置
          </button>
        </div>
      </section>
    </div>
  );
}
