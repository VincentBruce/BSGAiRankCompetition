import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';

import App from './App';
import { listClusters } from './api/clusterApi';

vi.mock('./api/clusterApi', () => ({
  listClusters: vi.fn(),
}));

vi.mock('./api/systemApi', () => ({
  getSystemHealth: vi.fn(async () => ({
    time: '2026-06-06 10:00:00',
    tid: 'tid-999-0123456789abcdef0123456789abcdef',
    returnCode: '0',
    returnMessage: { status: 'UP', service: 'clickhouse-ops-backend' },
  })),
}));

describe('App', () => {
  it('renders the cluster read shell', () => {
    vi.mocked(listClusters).mockResolvedValue({
      time: '2026-06-06 10:00:00',
      tid: 'tid-999-0123456789abcdef0123456789abcdef',
      returnCode: '0',
      returnMessage: { items: [], page: 1, size: 20, total: 0 },
    });

    render(<App />);

    expect(
      screen.getByRole('heading', { name: 'ClickHouse 集群' }),
    ).toBeInTheDocument();
    expect(screen.getByText('ClickHouse 运维控制台')).toBeInTheDocument();
  });
});
