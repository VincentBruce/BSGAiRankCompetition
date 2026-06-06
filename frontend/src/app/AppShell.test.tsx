import { fireEvent, render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AppShell } from './AppShell';
import { getSystemHealth } from '../api/systemApi';
import { listClusters } from '../api/clusterApi';

vi.mock('../api/systemApi', () => ({
  getSystemHealth: vi.fn(),
}));

vi.mock('../api/clusterApi', () => ({
  listClusters: vi.fn(),
}));

const mockedGetSystemHealth = vi.mocked(getSystemHealth);
const mockedListClusters = vi.mocked(listClusters);

describe('AppShell', () => {
  beforeEach(() => {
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

  it('switches to the task center placeholder', () => {
    render(<AppShell />);

    fireEvent.click(screen.getByRole('button', { name: /任务中心/ }));

    expect(screen.getByRole('heading', { name: '任务中心' })).toBeInTheDocument();
    expect(screen.getByText('任务中心占位')).toBeInTheDocument();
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
});
