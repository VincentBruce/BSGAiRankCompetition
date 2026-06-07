import { fireEvent, render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AppShell } from './AppShell';
import { getSystemHealth } from '../api/systemApi';
import { listClusters } from '../api/clusterApi';
import { getTask, listTasks } from '../api/taskApi';

vi.mock('../api/systemApi', () => ({
  getSystemHealth: vi.fn(),
}));

vi.mock('../api/clusterApi', () => ({
  listClusters: vi.fn(),
}));

vi.mock('../api/taskApi', () => ({
  listTasks: vi.fn(),
  getTask: vi.fn(),
}));

const mockedGetSystemHealth = vi.mocked(getSystemHealth);
const mockedListClusters = vi.mocked(listClusters);
const mockedListTasks = vi.mocked(listTasks);
const mockedGetTask = vi.mocked(getTask);

describe('AppShell', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockedGetSystemHealth.mockResolvedValue({
      time: '2026-06-06 10:00:00',
      tid: 'tid-999-0123456789abcdef0123456789abcdef',
      returnCode: '0',
      returnMessage: {
        status: 'UP',
        service: 'clickhouse-ops-backend',
      },
    });
    mockedListClusters.mockResolvedValue({
      time: '2026-06-06 10:00:00',
      tid: 'tid-999-0123456789abcdef0123456789abcdef',
      returnCode: '0',
      returnMessage: { items: [], page: 1, size: 20, total: 0 },
    });
    mockedListTasks.mockResolvedValue({
      time: '2026-06-07 10:00:00',
      tid: 'tid-999-0123456789abcdef0123456789abcdef',
      returnCode: '0',
      returnMessage: { items: [], page: 1, size: 20, total: 0 },
    });
    mockedGetTask.mockResolvedValue({
      time: '2026-06-07 10:00:00',
      tid: 'tid-999-0123456789abcdef0123456789abcdef',
      returnCode: '0',
      returnMessage: {
        id: 'task-1',
        clusterId: 'cluster-1',
        clusterName: 'ch-prod-olap',
        namespace: 'analytics-prod',
        type: 'HEALTH_DIAGNOSIS',
        status: 'SUCCEEDED',
        failureReason: null,
        deadline: null,
        startedAt: '2026-06-07 10:01:00',
        finishedAt: '2026-06-07 10:02:00',
        createdAt: '2026-06-07 10:00:00',
        steps: [
          {
            seq: 1,
            stepCode: 'CHECK_CLICKHOUSE',
            status: 'SUCCEEDED',
            failureReason: null,
            target: 'clickhouse',
            result: { ready: true },
            startedAt: '2026-06-07 10:01:00',
            finishedAt: '2026-06-07 10:02:00',
          },
        ],
      },
    });
  });

  it('renders exactly the three global navigation entries', () => {
    render(<AppShell />);

    expect(
      screen.getByRole('button', { name: /集群列表/ }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole('button', { name: /任务中心/ }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole('button', { name: /信息来源/ }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole('button', { name: /健康诊断/ }),
    ).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /监控指标/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /凭据/ })).not.toBeInTheDocument();
  });

  it('opens the cluster list page by default', async () => {
    render(<AppShell />);

    expect(
      screen.getByRole('heading', { name: 'ClickHouse 集群' }),
    ).toBeInTheDocument();
    expect(await screen.findByText('暂无集群')).toBeInTheDocument();
  });

  it('uses app-level topbar copy instead of phase-specific text', () => {
    render(<AppShell />);

    expect(screen.getByText('Control Plane')).toBeInTheDocument();
    expect(screen.getByText('ClickHouse 运维控制台')).toBeInTheDocument();
    expect(screen.queryByText('Phase 03.03')).not.toBeInTheDocument();
    expect(screen.queryByText('集群只读前端')).not.toBeInTheDocument();
  });

  it('switches to the task center list', async () => {
    render(<AppShell />);

    fireEvent.click(screen.getByRole('button', { name: /任务中心/ }));

    expect(screen.getByRole('heading', { name: '任务中心' })).toBeInTheDocument();
    expect(await screen.findByText('暂无任务')).toBeInTheDocument();
  });

  it('switches to the information source placeholder', () => {
    render(<AppShell />);

    fireEvent.click(screen.getByRole('button', { name: /信息来源/ }));

    expect(screen.getByRole('heading', { name: '信息来源' })).toBeInTheDocument();
    expect(screen.getByText('信息来源占位')).toBeInTheDocument();
  });

  it('shows connected when the health probe succeeds', async () => {
    render(<AppShell />);

    expect(await screen.findByText('connected')).toBeInTheDocument();
    expect(screen.getByText('clickhouse-ops-backend')).toBeInTheDocument();
  });

  it('shows failed with tid when the health probe fails and keeps the shell visible', async () => {
    mockedGetSystemHealth.mockRejectedValue({
      kind: 'BACKEND_ERROR',
      returnCode: '-620',
      tid: 'tid-999-fedcba9876543210fedcba9876543210',
      message: 'Java 内部系统异常',
      returnMessage: { message: 'Java 内部系统异常' },
    });

    render(<AppShell />);

    expect(await screen.findByText('failed')).toBeInTheDocument();
    expect(
      screen.getByText('tid-999-fedcba9876543210fedcba9876543210'),
    ).toBeInTheDocument();
    expect(
      screen.getByRole('heading', { name: 'ClickHouse 集群' }),
    ).toBeInTheDocument();
  });

  it('renders global error details with returnCode and tid', async () => {
    mockedGetSystemHealth.mockRejectedValue({
      kind: 'BACKEND_ERROR',
      returnCode: '-400002',
      tid: 'tid-999-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
      message: '请求格式错误',
      returnMessage: { message: '请求格式错误' },
    });

    render(<AppShell />);

    expect(await screen.findByRole('alert')).toHaveTextContent('-400002');
    expect(screen.getByRole('alert')).toHaveTextContent(
      'tid-999-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
    );
  });

  it('opens task detail from cluster list recent task without adding write actions', async () => {
    mockedListClusters.mockResolvedValue({
      time: '2026-06-07 10:00:00',
      tid: 'tid-999-0123456789abcdef0123456789abcdef',
      returnCode: '0',
      returnMessage: {
        items: [
          {
            id: 'cluster-1',
            name: 'ch-prod-olap',
            namespace: 'analytics-prod',
            clickHouseReplicas: 2,
            keeperReplicas: 3,
            lifecyclePhase: 'RUNNING',
            readiness: {
              status: 'READY',
              reasonCode: null,
              evidence: null,
            },
            monitoring: { enabled: true, status: 'NOT_CHECKED' },
            lastOperation: {
              taskId: 'task-1',
              type: 'HEALTH_DIAGNOSIS',
              status: 'SUCCEEDED',
              createdAt: '2026-06-07 10:00:00',
            },
            createdAt: '2026-06-07 09:00:00',
          },
        ],
        page: 1,
        size: 20,
        total: 1,
      },
    });
    render(<AppShell />);

    fireEvent.click(await screen.findByRole('button', { name: /查看任务 task-1/ }));

    await screen.findAllByText('CHECK_CLICKHOUSE');
    expect(screen.getByRole('heading', { name: '任务详情' })).toBeInTheDocument();
    expect(mockedGetTask).toHaveBeenCalledWith('task-1');
    expect(screen.getAllByText('CHECK_CLICKHOUSE').length).toBeGreaterThan(0);
    expect(screen.queryByRole('button', { name: /取消/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /重试/ })).not.toBeInTheDocument();
  });
});
