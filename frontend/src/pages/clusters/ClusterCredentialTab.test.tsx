import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { ApiClientError } from '../../api/apiErrors';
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
  CredentialResetResponse,
  CredentialViewResponse,
} from '../../api/credentialTypes';
import { ClusterCredentialTab } from './ClusterCredentialTab';

vi.mock('../../api/credentialApi', () => ({
  getCredential: vi.fn(),
  viewCredential: vi.fn(),
  copyCredential: vi.fn(),
  resetCredential: vi.fn(),
  listCredentialAudits: vi.fn(),
}));

const mockedGetCredential = vi.mocked(getCredential);
const mockedViewCredential = vi.mocked(viewCredential);
const mockedCopyCredential = vi.mocked(copyCredential);
const mockedResetCredential = vi.mocked(resetCredential);
const mockedListCredentialAudits = vi.mocked(listCredentialAudits);

const fakeVisiblePassword = 'fake-runtime-password-for-component-test';
const fakeOlderPassword = 'fake-older-password-for-component-test';

function envelope<T>(returnMessage: T) {
  return {
    time: '2026-06-07 10:00:00',
    tid: 'tid-999-0123456789abcdef0123456789abcdef',
    returnCode: '0',
    returnMessage,
  };
}

function apiError(args: Partial<ApiClientError> = {}): ApiClientError {
  return {
    kind: 'BACKEND_ERROR',
    returnCode: '-404104',
    tid: 'tid-999-fedcba9876543210fedcba9876543210',
    message: '凭据不存在',
    returnMessage: { message: '凭据不存在' },
    ...args,
  };
}

function metadata(
  overrides: Partial<CredentialMetadataResponse> = {},
): CredentialMetadataResponse {
  return {
    clusterId: 'cluster-1',
    username: 'admin',
    status: 'ACTIVE',
    secretRef: {
      namespace: 'analytics-prod',
      name: 'ch-prod-credentials',
      key: 'password',
    },
    lastViewedAt: null,
    lastCopiedAt: '2026-06-07 09:50:00',
    lastResetAt: null,
    ...overrides,
  };
}

function audits(
  overrides: Partial<CredentialAuditListResponse> = {},
): CredentialAuditListResponse {
  return {
    items: [
      {
        id: 'audit-1',
        action: 'VIEW',
        result: 'SUCCEEDED',
        actor: 'system-admin',
        message: 'READ_OK',
        createdAt: '2026-06-07 09:55:00',
      },
    ],
    ...overrides,
  };
}

function credentialView(
  overrides: Partial<CredentialViewResponse> = {},
): CredentialViewResponse {
  return {
    clusterId: 'cluster-1',
    username: 'admin',
    credentialStatus: 'ACTIVE',
    password: fakeVisiblePassword,
    ...overrides,
  };
}

function resetResponse(
  overrides: Partial<CredentialResetResponse> = {},
): CredentialResetResponse {
  return {
    taskId: 'task-reset-1',
    type: 'CREDENTIAL_RESET',
    status: 'PENDING',
    ...overrides,
  };
}

function deferred<T>() {
  let resolve: (value: T) => void = () => undefined;
  let reject: (error: unknown) => void = () => undefined;
  const promise = new Promise<T>((promiseResolve, promiseReject) => {
    resolve = promiseResolve;
    reject = promiseReject;
  });
  return { promise, resolve, reject };
}

function setClipboard(writeText: ReturnType<typeof vi.fn> | undefined) {
  Object.defineProperty(navigator, 'clipboard', {
    configurable: true,
    value: writeText === undefined ? undefined : { writeText },
  });
}

async function renderLoaded(
  props: Partial<{
    lifecyclePhase: string;
    onOpenTask: (taskId: string) => void;
  }> = {},
) {
  const onOpenTask = props.onOpenTask ?? vi.fn();
  render(
    <ClusterCredentialTab
      clusterId="cluster-1"
      lifecyclePhase={props.lifecyclePhase ?? 'RUNNING'}
      onOpenTask={onOpenTask}
    />,
  );
  await screen.findByRole('heading', { name: '凭据' });
  await screen.findByText('admin');
  return { onOpenTask };
}

describe('ClusterCredentialTab', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.useRealTimers();
    setClipboard(undefined);
    mockedGetCredential.mockResolvedValue(envelope(metadata()));
    mockedListCredentialAudits.mockResolvedValue(envelope(audits()));
    mockedViewCredential.mockResolvedValue(envelope(credentialView()));
    mockedCopyCredential.mockResolvedValue(envelope(credentialView()));
    mockedResetCredential.mockResolvedValue(envelope(resetResponse()));
  });

  afterEach(() => {
    vi.useRealTimers();
    setClipboard(undefined);
  });

  it('loads metadata and audits on mount and enables actions for RUNNING ACTIVE credentials', async () => {
    await renderLoaded();

    expect(mockedGetCredential).toHaveBeenCalledWith('cluster-1');
    expect(mockedListCredentialAudits).toHaveBeenCalledWith('cluster-1');
    expect(screen.getByText('可用')).toBeInTheDocument();
    expect(screen.getByText('analytics-prod')).toBeInTheDocument();
    expect(screen.getByText('ch-prod-credentials')).toBeInTheDocument();
    expect(
      within(screen.getByLabelText('凭据 metadata')).getByText('password'),
    ).toBeInTheDocument();
    expect(screen.getByLabelText('password 展示')).toHaveTextContent(
      '••••••••••••',
    );
    expect(screen.getByRole('button', { name: '临时查看' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '复制' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '重置' })).toBeEnabled();

    const auditTable = screen.getByRole('table', { name: '凭据审计列表' });
    expect(within(auditTable).getByText('临时查看')).toBeInTheDocument();
    expect(within(auditTable).getByText('成功')).toBeInTheDocument();
  });

  it('keeps metadata visible when audit loading fails', async () => {
    mockedListCredentialAudits.mockRejectedValue(
      apiError({ returnCode: '-620', message: '系统暂时不可用' }),
    );

    await renderLoaded();

    expect(screen.getByText('admin')).toBeInTheDocument();
    expect(screen.getByText('-620')).toBeInTheDocument();
  });

  it('keeps audits visible when metadata loading fails and disables actions', async () => {
    mockedGetCredential.mockRejectedValue(
      apiError({ returnCode: '-404104', message: '凭据不存在' }),
    );

    render(
      <ClusterCredentialTab
        clusterId="cluster-1"
        lifecyclePhase="RUNNING"
        onOpenTask={vi.fn()}
      />,
    );

    await screen.findByText('READ_OK');
    expect(screen.getByText('-404104')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '临时查看' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '复制' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '重置' })).toBeDisabled();
  });

  it('refreshes metadata and audits and clears a visible password', async () => {
    await renderLoaded();
    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));
    expect(await screen.findByText(fakeVisiblePassword)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '刷新凭据' }));

    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();
    await waitFor(() => expect(mockedGetCredential).toHaveBeenCalledTimes(2));
    expect(mockedListCredentialAudits).toHaveBeenCalledTimes(2);
  });

  it.each([
    ['CREATE_FAILED', 'ACTIVE', '集群未运行，凭据操作暂不可用'],
    ['RUNNING', 'RESETTING', '凭据重置中，暂不可查看、复制或重置'],
    ['RUNNING', 'OUT_OF_SYNC', '凭据不同步，需要人工介入'],
    ['RUNNING', 'UNKNOWN', '未知凭据状态'],
  ])(
    'disables actions for lifecycle %s and credential status %s',
    async (lifecyclePhase, status, message) => {
      mockedGetCredential.mockResolvedValue(envelope(metadata({ status })));

      await renderLoaded({ lifecyclePhase });

      expect(screen.getByText(message)).toBeInTheDocument();
      expect(screen.getByRole('button', { name: '临时查看' })).toBeDisabled();
      expect(screen.getByRole('button', { name: '复制' })).toBeDisabled();
      expect(screen.getByRole('button', { name: '重置' })).toBeDisabled();
      expect(screen.queryByRole('button', { name: /重新重置/u })).not.toBeInTheDocument();
    },
  );

  it('disables only reset when task handoff is unavailable', async () => {
    render(
      <ClusterCredentialTab clusterId="cluster-1" lifecyclePhase="RUNNING" />,
    );
    await screen.findByText('admin');

    expect(screen.getByRole('button', { name: '临时查看' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '复制' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '重置' })).toBeDisabled();
  });

  it('temporarily displays view response password, supports manual hide, and clears after 60 seconds', async () => {
    await renderLoaded();
    vi.useFakeTimers();

    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));
    await act(async () => {
      await Promise.resolve();
    });
    expect(screen.getByText(fakeVisiblePassword)).toBeInTheDocument();
    expect(screen.getByText('剩余 60 秒')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '隐藏' }));
    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));
    await act(async () => {
      await Promise.resolve();
    });
    expect(screen.getByText(fakeVisiblePassword)).toBeInTheDocument();

    act(() => {
      vi.advanceTimersByTime(60_000);
    });

    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();
    expect(screen.getByLabelText('password 展示')).toHaveTextContent(
      '••••••••••••',
    );
  });

  it('clears old password while view is loading and ignores a stale view response after refresh', async () => {
    await renderLoaded();
    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));
    expect(await screen.findByText(fakeVisiblePassword)).toBeInTheDocument();

    const staleView = deferred<ReturnType<typeof envelope<CredentialViewResponse>>>();
    mockedViewCredential.mockReturnValueOnce(staleView.promise);

    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));
    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '刷新凭据' }));
    await act(async () => {
      staleView.resolve(
        envelope(credentialView({ password: fakeOlderPassword })),
      );
      await staleView.promise;
    });

    expect(screen.queryByText(fakeOlderPassword)).not.toBeInTheDocument();
  });

  it('does not update visible password after unmount', async () => {
    const pendingView = deferred<ReturnType<typeof envelope<CredentialViewResponse>>>();
    mockedViewCredential.mockReturnValueOnce(pendingView.promise);

    const { unmount } = render(
      <ClusterCredentialTab
        clusterId="cluster-1"
        lifecyclePhase="RUNNING"
        onOpenTask={vi.fn()}
      />,
    );
    await screen.findByText('admin');
    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));
    unmount();

    await act(async () => {
      pendingView.resolve(envelope(credentialView()));
      await pendingView.promise;
    });

    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();
  });

  it('does not call backend copy when clipboard API is unavailable', async () => {
    await renderLoaded();

    fireEvent.click(screen.getByRole('button', { name: '复制' }));

    expect(mockedCopyCredential).not.toHaveBeenCalled();
    expect(screen.getByText('浏览器剪贴板不可用')).toBeInTheDocument();
  });

  it('copies through a local async variable without displaying the password', async () => {
    const writeText = vi.fn(async () => undefined);
    setClipboard(writeText);
    await renderLoaded();

    fireEvent.click(screen.getByRole('button', { name: '复制' }));

    await waitFor(() =>
      expect(writeText).toHaveBeenCalledWith(fakeVisiblePassword),
    );
    expect(screen.getByText('已复制到剪贴板')).toBeInTheDocument();
    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();
  });

  it('shows a local clipboard error without displaying the password', async () => {
    const writeText = vi.fn(async () => {
      throw new Error('clipboard denied');
    });
    setClipboard(writeText);
    await renderLoaded();

    fireEvent.click(screen.getByRole('button', { name: '复制' }));

    expect(await screen.findByText('浏览器剪贴板写入失败')).toBeInTheDocument();
    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();
  });

  it('does not persist viewed or copied password to browser storage', async () => {
    const writeText = vi.fn(async () => undefined);
    const storageSetItem = vi.spyOn(Storage.prototype, 'setItem');
    setClipboard(writeText);
    await renderLoaded();

    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));
    expect(await screen.findByText(fakeVisiblePassword)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '复制' }));
    await waitFor(() => expect(writeText).toHaveBeenCalled());

    expect(storageSetItem).not.toHaveBeenCalled();
    storageSetItem.mockRestore();
  });

  it('cancels reset without calling backend and submits reset through task handoff after confirmation', async () => {
    const onOpenTask = vi.fn();
    await renderLoaded({ onOpenTask });

    fireEvent.click(screen.getByRole('button', { name: '重置' }));
    expect(screen.getByRole('dialog', { name: '确认重置凭据' })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '取消' }));
    expect(mockedResetCredential).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: '重置' }));
    fireEvent.click(screen.getByRole('button', { name: '确认重置' }));

    await waitFor(() => expect(mockedResetCredential).toHaveBeenCalledWith('cluster-1'));
    expect(onOpenTask).toHaveBeenCalledWith('task-reset-1');
    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();
  });

  it('stays on the credential tab when reset fails', async () => {
    mockedResetCredential.mockRejectedValue(
      apiError({ returnCode: '-409101', message: '存在进行中的任务' }),
    );
    const onOpenTask = vi.fn();
    await renderLoaded({ onOpenTask });

    fireEvent.click(screen.getByRole('button', { name: '重置' }));
    fireEvent.click(screen.getByRole('button', { name: '确认重置' }));

    expect(await screen.findByText('-409101')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '凭据' })).toBeInTheDocument();
    expect(onOpenTask).not.toHaveBeenCalled();
  });

  it('clears password and refreshes metadata after credential state conflict', async () => {
    mockedViewCredential.mockRejectedValue(
      apiError({ returnCode: '-409105', message: '当前状态不允许凭据操作' }),
    );
    await renderLoaded();

    mockedViewCredential.mockResolvedValue(envelope(credentialView()));
    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));
    expect(await screen.findByText(fakeVisiblePassword)).toBeInTheDocument();

    mockedViewCredential.mockRejectedValue(
      apiError({ returnCode: '-409105', message: '当前状态不允许凭据操作' }),
    );
    fireEvent.click(screen.getByRole('button', { name: '临时查看' }));

    await waitFor(() => expect(mockedGetCredential).toHaveBeenCalledTimes(2));
    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();
    expect(screen.getByText('-409105')).toBeInTheDocument();
  });

  it('sanitizes audit and error text before rendering', async () => {
    mockedListCredentialAudits.mockResolvedValue(
      envelope(
        audits({
          items: [
            {
              id: 'audit-sensitive',
              action: 'RESET_FAILED',
              result: 'FAILED',
              actor: 'system-admin',
              message: 'password=fake-runtime-password-for-component-test',
              createdAt: '2026-06-07 09:56:00',
            },
          ],
        }),
      ),
    );
    mockedCopyCredential.mockRejectedValue(
      apiError({
        returnCode: '-502101',
        message: 'Secret data password=fake-runtime-password-for-component-test',
        returnMessage: {
          message: 'Secret data password=fake-runtime-password-for-component-test',
        },
      }),
    );
    const writeText = vi.fn(async () => undefined);
    setClipboard(writeText);

    await renderLoaded();
    expect(screen.getByText('[已脱敏]')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '复制' }));

    expect(await screen.findByText('-502101')).toBeInTheDocument();
    expect(screen.queryByText(fakeVisiblePassword)).not.toBeInTheDocument();
    expect(document.body.textContent).not.toContain(
      'fake-runtime-password-for-component-test',
    );
  });

  it('shows empty audit state', async () => {
    mockedListCredentialAudits.mockResolvedValue(envelope(audits({ items: [] })));

    await renderLoaded();

    expect(screen.getByText('暂无审计记录')).toBeInTheDocument();
  });
});
