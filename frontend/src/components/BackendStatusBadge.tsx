export type BackendStatus = 'checking' | 'connected' | 'failed';

interface BackendStatusBadgeProps {
  status: BackendStatus;
  service: string | null;
  tid: string | null;
}

export function BackendStatusBadge({
  status,
  service,
  tid,
}: BackendStatusBadgeProps) {
  const statusClassName = `backend-status backend-status--${status}`;

  return (
    <section className={statusClassName} aria-label="后端连接状态">
      <span className="backend-status__dot" aria-hidden="true" />
      <div>
        <span className="backend-status__label">{status}</span>
        <span className="backend-status__meta">
          {status === 'connected'
            ? (service ?? 'backend')
            : `tid: ${tid ?? '-'}`}
        </span>
      </div>
    </section>
  );
}
