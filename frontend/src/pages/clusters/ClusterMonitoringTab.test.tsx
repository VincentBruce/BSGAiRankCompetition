import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { StrictMode } from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import type { ApiClientError } from '../../api/apiErrors';
import {
  getMonitoringSeries,
  getMonitoringSummary,
} from '../../api/monitoringApi';
import type {
  MonitoringSeriesResponse,
  MonitoringSummaryResponse,
} from '../../api/monitoringTypes';
import { ClusterMonitoringTab } from './ClusterMonitoringTab';

vi.mock('../../api/monitoringApi', () => ({
  getMonitoringSummary: vi.fn(),
  getMonitoringSeries: vi.fn(),
}));

const mockedGetMonitoringSummary = vi.mocked(getMonitoringSummary);
const mockedGetMonitoringSeries = vi.mocked(getMonitoringSeries);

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
    returnCode: '-400001',
    tid: 'tid-999-fedcba9876543210fedcba9876543210',
    message: '监控请求参数无效',
    returnMessage: { message: '监控请求参数无效' },
    ...args,
  };
}

function summary(
  overrides: Partial<MonitoringSummaryResponse> = {},
): MonitoringSummaryResponse {
  return {
    clusterId: 'cluster-1',
    clusterName: 'ch-prod-olap',
    window: '5m',
    generatedAt: '2026-06-07 10:00:00',
    metrics: [
      {
        metric: 'POD_CPU',
        unit: 'cores',
        status: 'OK',
        source: 'PROMETHEUS',
        reasonCode: null,
        current: [
          {
            labels: { pod: 'clickhouse-0' },
            value: 0.42,
            at: '2026-06-07 09:59:50',
          },
        ],
      },
      {
        metric: 'QUERY_QPS',
        unit: 'qps',
        status: 'DEGRADED',
        source: 'SYSTEM_TABLE_FALLBACK',
        reasonCode: 'PROMETHEUS_UNAVAILABLE',
        current: [
          {
            labels: { replica: '0' },
            value: 3.2,
            at: '2026-06-07 10:00:00',
          },
        ],
      },
    ],
    ...overrides,
  };
}

function series(
  overrides: Partial<MonitoringSeriesResponse> = {},
): MonitoringSeriesResponse {
  return {
    clusterId: 'cluster-1',
    clusterName: 'ch-prod-olap',
    range: '1h',
    stepSeconds: 60,
    startAt: '2026-06-07 09:00:00',
    endAt: '2026-06-07 10:00:00',
    metrics: [
      {
        metric: 'POD_CPU',
        unit: 'cores',
        status: 'OK',
        source: 'PROMETHEUS',
        reasonCode: null,
        series: [
          {
            labels: { pod: 'clickhouse-0' },
            points: [
              { at: '2026-06-07 09:59:00', value: 0.3 },
              { at: '2026-06-07 10:00:00', value: 0.42 },
            ],
          },
        ],
      },
      {
        metric: 'QUERY_QPS',
        unit: 'qps',
        status: 'DEGRADED',
        source: 'SYSTEM_TABLE_FALLBACK',
        reasonCode: 'PROMETHEUS_UNAVAILABLE',
        series: [
          {
            labels: { replica: '0' },
            points: [{ at: '2026-06-07 10:00:00', value: 3.2 }],
          },
        ],
      },
    ],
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

describe('ClusterMonitoringTab', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockedGetMonitoringSummary.mockResolvedValue(envelope(summary()));
    mockedGetMonitoringSeries.mockResolvedValue(envelope(series()));
  });

  it('loads summary and series when the monitoring tab mounts', async () => {
    render(<ClusterMonitoringTab clusterId="cluster-1" />);

    expect(mockedGetMonitoringSummary).toHaveBeenCalledWith('cluster-1', {
      window: '5m',
    });
    expect(mockedGetMonitoringSeries).toHaveBeenCalledWith('cluster-1', {
      range: '1h',
    });
    expect(await screen.findByRole('heading', { name: '监控指标' })).toBeInTheDocument();
    expect(screen.getAllByText('2026-06-07 10:00:00').length).toBeGreaterThan(0);
    expect(screen.getAllByText('420 m').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Prometheus').length).toBeGreaterThan(0);
    expect(screen.getAllByText('指标完整').length).toBeGreaterThan(0);
  });

  it('loads monitoring data after StrictMode effect replay', async () => {
    render(
      <StrictMode>
        <ClusterMonitoringTab clusterId="cluster-1" />
      </StrictMode>,
    );

    expect((await screen.findAllByText('420 m')).length).toBeGreaterThan(0);
    expect(screen.getByLabelText('Pod CPU 指标卡片')).toBeInTheDocument();
  });

  it('changes summary window without reloading series', async () => {
    render(<ClusterMonitoringTab clusterId="cluster-1" />);
    await screen.findAllByText('420 m');

    fireEvent.change(screen.getByLabelText('摘要窗口'), {
      target: { value: '15m' },
    });

    await waitFor(() =>
      expect(mockedGetMonitoringSummary).toHaveBeenLastCalledWith('cluster-1', {
        window: '15m',
      }),
    );
    expect(mockedGetMonitoringSummary).toHaveBeenCalledTimes(2);
    expect(mockedGetMonitoringSeries).toHaveBeenCalledTimes(1);
  });

  it('changes series range without reloading summary', async () => {
    render(<ClusterMonitoringTab clusterId="cluster-1" />);
    await screen.findAllByText('420 m');

    fireEvent.change(screen.getByLabelText('趋势范围'), {
      target: { value: '6h' },
    });

    await waitFor(() =>
      expect(mockedGetMonitoringSeries).toHaveBeenLastCalledWith('cluster-1', {
        range: '6h',
      }),
    );
    expect(mockedGetMonitoringSummary).toHaveBeenCalledTimes(1);
    expect(mockedGetMonitoringSeries).toHaveBeenCalledTimes(2);
  });

  it('refreshes summary and series with the current options', async () => {
    render(<ClusterMonitoringTab clusterId="cluster-1" />);
    await screen.findAllByText('420 m');

    fireEvent.change(screen.getByLabelText('摘要窗口'), {
      target: { value: '15m' },
    });
    fireEvent.change(screen.getByLabelText('趋势范围'), {
      target: { value: '15m' },
    });
    await waitFor(() =>
      expect(mockedGetMonitoringSeries).toHaveBeenLastCalledWith('cluster-1', {
        range: '15m',
      }),
    );

    fireEvent.click(screen.getByRole('button', { name: '刷新监控' }));

    await waitFor(() => {
      expect(mockedGetMonitoringSummary).toHaveBeenLastCalledWith('cluster-1', {
        window: '15m',
      });
      expect(mockedGetMonitoringSeries).toHaveBeenLastCalledWith('cluster-1', {
        range: '15m',
      });
    });
  });

  it('ignores stale series responses after a quick range switch', async () => {
    const firstSeries = deferred<ReturnType<typeof envelope<MonitoringSeriesResponse>>>();
    const latestSeries = deferred<ReturnType<typeof envelope<MonitoringSeriesResponse>>>();
    mockedGetMonitoringSeries
      .mockReturnValueOnce(firstSeries.promise)
      .mockReturnValueOnce(latestSeries.promise);

    render(<ClusterMonitoringTab clusterId="cluster-1" />);
    await screen.findByText('420 m');

    fireEvent.change(screen.getByLabelText('趋势范围'), {
      target: { value: '15m' },
    });

    await act(async () => {
      latestSeries.resolve(
        envelope(
          series({
            range: '15m',
            startAt: '2026-06-07 09:45:00',
            metrics: [
              {
                metric: 'POD_CPU',
                unit: 'cores',
                status: 'OK',
                source: 'PROMETHEUS',
                reasonCode: null,
                series: [
                  {
                    labels: { pod: 'clickhouse-1' },
                    points: [
                      { at: '2026-06-07 09:59:30', value: 0.9 },
                      { at: '2026-06-07 10:00:00', value: 0.95 },
                    ],
                  },
                ],
              },
            ],
          }),
        ),
      );
    });

    expect((await screen.findAllByText('范围 15m')).length).toBeGreaterThan(0);
    expect(screen.getByText('950 m')).toBeInTheDocument();

    await act(async () => {
      firstSeries.resolve(envelope(series({ range: '1h' })));
    });

    expect(screen.queryByText('范围 1h')).not.toBeInTheDocument();
    expect(screen.getAllByText('范围 15m').length).toBeGreaterThan(0);
  });

  it('ignores stale summary responses after a quick window switch', async () => {
    const firstSummary = deferred<ReturnType<typeof envelope<MonitoringSummaryResponse>>>();
    const latestSummary = deferred<ReturnType<typeof envelope<MonitoringSummaryResponse>>>();
    mockedGetMonitoringSummary
      .mockReturnValueOnce(firstSummary.promise)
      .mockReturnValueOnce(latestSummary.promise);

    render(<ClusterMonitoringTab clusterId="cluster-1" />);
    await screen.findByText('范围 1h');

    fireEvent.change(screen.getByLabelText('摘要窗口'), {
      target: { value: '15m' },
    });

    await act(async () => {
      latestSummary.resolve(
        envelope(
          summary({
            window: '15m',
            generatedAt: '2026-06-07 10:01:00',
            metrics: [
              {
                metric: 'POD_CPU',
                unit: 'cores',
                status: 'OK',
                source: 'PROMETHEUS',
                reasonCode: null,
                current: [
                  {
                    labels: { pod: 'clickhouse-1' },
                    value: 0.95,
                    at: '2026-06-07 10:01:00',
                  },
                ],
              },
            ],
          }),
        ),
      );
    });

    expect(await screen.findByText('窗口 15m')).toBeInTheDocument();
    expect(screen.getByText('950 m')).toBeInTheDocument();

    await act(async () => {
      firstSummary.resolve(envelope(summary({ window: '5m' })));
    });

    expect(screen.queryByText('窗口 5m')).not.toBeInTheDocument();
    expect(screen.getByText('窗口 15m')).toBeInTheDocument();
  });

  it('does not update state after the monitoring tab unmounts', async () => {
    const pendingSummary = deferred<ReturnType<typeof envelope<MonitoringSummaryResponse>>>();
    const pendingSeries = deferred<ReturnType<typeof envelope<MonitoringSeriesResponse>>>();
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    mockedGetMonitoringSummary.mockReturnValueOnce(pendingSummary.promise);
    mockedGetMonitoringSeries.mockReturnValueOnce(pendingSeries.promise);

    const { unmount } = render(<ClusterMonitoringTab clusterId="cluster-1" />);
    unmount();

    await act(async () => {
      pendingSummary.resolve(envelope(summary()));
      pendingSeries.resolve(envelope(series()));
    });

    expect(consoleError).not.toHaveBeenCalled();
    consoleError.mockRestore();
  });

  it('keeps summary visible when series fails', async () => {
    mockedGetMonitoringSeries.mockRejectedValue(
      apiError({
        returnCode: '-620',
        message: 'unexpected internal error',
      }),
    );

    render(<ClusterMonitoringTab clusterId="cluster-1" />);

    expect(await screen.findByText('420 m')).toBeInTheDocument();
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-620');
  });

  it('keeps series visible when summary fails', async () => {
    mockedGetMonitoringSummary.mockRejectedValue(
      apiError({
        returnCode: '-400001',
        message: 'invalid monitoring window',
      }),
    );

    render(<ClusterMonitoringTab clusterId="cluster-1" />);

    expect(await screen.findByText('范围 1h')).toBeInTheDocument();
    expect(screen.getByTestId('monitoring-trend-svg')).toBeInTheDocument();
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-400001');
  });

  it('shows status, source, reason, and sanitized labels per metric', async () => {
    const privateKeyMarker = ['BEGIN', 'PRIVATE', 'KEY'].join(' ');
    mockedGetMonitoringSummary.mockResolvedValue(
      envelope(
        summary({
          metrics: [
            {
              metric: 'QUERY_QPS',
              unit: 'qps',
              status: 'DEGRADED',
              source: 'SYSTEM_TABLE_FALLBACK',
              reasonCode: 'PROMETHEUS_UNAVAILABLE',
              current: [
                {
                  labels: {
                    replica: '0',
                    password: 'generated value',
                    token: `prefix ${privateKeyMarker}`,
                    table: 'system.replicas',
                  },
                  value: 3.2,
                  at: '2026-06-07 10:00:00',
                },
              ],
            },
          ],
        }),
      ),
    );

    render(<ClusterMonitoringTab clusterId="cluster-1" />);

    const card = await screen.findByLabelText('查询 QPS 指标卡片');
    expect(within(card).getAllByText('系统表兜底').length).toBeGreaterThan(0);
    expect(within(card).getByText('Prometheus 不可用')).toBeInTheDocument();
    expect(within(card).getAllByText('[已脱敏]')).toHaveLength(2);
    expect(within(card).getByText('system.replicas')).toBeInTheDocument();
    expect(card).not.toHaveTextContent('generated value');
  });

  it('does not show system-table fallback for failed Pod CPU or draw fake trends for empty states', async () => {
    mockedGetMonitoringSummary.mockResolvedValue(
      envelope(
        summary({
          metrics: [
            {
              metric: 'POD_CPU',
              unit: 'cores',
              status: 'FAILED',
              source: 'COLLECTION_FAILED',
              reasonCode: 'PROMETHEUS_UNAVAILABLE',
              current: [],
            },
            {
              metric: 'POD_MEMORY',
              unit: 'bytes',
              status: 'NO_DATA',
              source: 'NO_DATA_YET',
              reasonCode: 'PROMETHEUS_NO_SAMPLES',
              current: [],
            },
            {
              metric: 'ACTIVE_PARTS',
              unit: 'count',
              status: 'DISABLED',
              source: 'DISABLED',
              reasonCode: 'MONITORING_DISABLED',
              current: [],
            },
            {
              metric: 'REPLICA_STATUS',
              unit: 'count',
              status: 'NOT_APPLICABLE',
              source: 'NOT_APPLICABLE',
              reasonCode: 'CLUSTER_NOT_RUNNING',
              current: [],
            },
          ],
        }),
      ),
    );
    mockedGetMonitoringSeries.mockResolvedValue(
      envelope(
        series({
          metrics: [
            {
              metric: 'POD_CPU',
              unit: 'cores',
              status: 'FAILED',
              source: 'COLLECTION_FAILED',
              reasonCode: 'PROMETHEUS_UNAVAILABLE',
              series: [],
            },
            {
              metric: 'POD_MEMORY',
              unit: 'bytes',
              status: 'NO_DATA',
              source: 'NO_DATA_YET',
              reasonCode: 'PROMETHEUS_NO_SAMPLES',
              series: [],
            },
            {
              metric: 'ACTIVE_PARTS',
              unit: 'count',
              status: 'DISABLED',
              source: 'DISABLED',
              reasonCode: 'MONITORING_DISABLED',
              series: [],
            },
            {
              metric: 'REPLICA_STATUS',
              unit: 'count',
              status: 'NOT_APPLICABLE',
              source: 'NOT_APPLICABLE',
              reasonCode: 'CLUSTER_NOT_RUNNING',
              series: [],
            },
          ],
        }),
      ),
    );

    render(<ClusterMonitoringTab clusterId="cluster-1" />);

    const podCpuCard = await screen.findByLabelText('Pod CPU 指标卡片');
    expect(within(podCpuCard).getAllByText('采集失败').length).toBeGreaterThan(0);
    expect(podCpuCard).not.toHaveTextContent('系统表兜底');
    expect(within(podCpuCard).queryByTestId('monitoring-trend-svg')).not.toBeInTheDocument();
    expect(screen.getAllByText('暂无趋势数据').length).toBeGreaterThanOrEqual(3);
  });
});
