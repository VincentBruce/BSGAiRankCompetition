import type { ApiClientError } from '../api/apiErrors';

const errorTitleByCode = new Map<string, string>([
  ['-400001', '请求参数需要调整'],
  ['-400002', '请求格式需要调整'],
  ['-404001', '接口不存在'],
  ['-405001', '请求方法不支持'],
  ['-415001', '媒体类型不支持'],
  ['-620', '系统暂时不可用'],
]);

const unsafeTextPattern =
  /password|secret|token|kubeconfig|stack|rawBody|BEGIN PRIVATE KEY|jdbc:|select\s+/iu;

interface AppErrorBannerProps {
  error: ApiClientError | null;
}

export function AppErrorBanner({ error }: AppErrorBannerProps) {
  if (error === null) {
    return null;
  }

  const title =
    (error.returnCode !== null && errorTitleByCode.get(error.returnCode)) ??
    titleByKind(error.kind);
  const safeMessage = isSafeText(error.message) ? error.message : null;

  return (
    <section className="error-banner" role="alert">
      <div className="error-banner__content">
        <strong>{title}</strong>
        {safeMessage !== null ? <p>{safeMessage}</p> : null}
      </div>
      <dl className="error-banner__meta" aria-label="错误追踪信息">
        <div>
          <dt>returnCode</dt>
          <dd>{error.returnCode ?? '-'}</dd>
        </div>
        <div>
          <dt>tid</dt>
          <dd>{error.tid ?? '-'}</dd>
        </div>
      </dl>
    </section>
  );
}

function titleByKind(kind: ApiClientError['kind']): string {
  if (kind === 'NETWORK_ERROR') {
    return '后端连接失败';
  }

  if (kind === 'INVALID_RESPONSE') {
    return '后端响应格式无效';
  }

  return '请求失败';
}

function isSafeText(value: string): boolean {
  return !unsafeTextPattern.test(value);
}
