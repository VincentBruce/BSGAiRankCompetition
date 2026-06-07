import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type RefObject,
} from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import {
  getMonitoringSeries,
  getMonitoringSummary,
} from '../../api/monitoringApi';
import type {
  MonitoringRange,
  MonitoringSeriesMetric,
  MonitoringSeriesResponse,
  MonitoringSummaryResponse,
  MonitoringWindow,
} from '../../api/monitoringTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import { MonitoringMetricCard } from './MonitoringMetricCard';
import {
  mergeMonitoringSeriesMetrics,
  mergeMonitoringSummaryMetrics,
} from './monitoringDisplay';

type LoadState<T> =
  | { status: 'idle'; data: T | null; error: null }
  | { status: 'loading'; data: T | null; error: null }
  | { status: 'success'; data: T; error: null }
  | { status: 'error'; data: T | null; error: ApiClientError };

interface ClusterMonitoringTabProps {
  clusterId: string;
}

const summaryWindows: MonitoringWindow[] = ['5m', '15m'];
const seriesRanges: MonitoringRange[] = ['15m', '1h', '6h'];

export function ClusterMonitoringTab({ clusterId }: ClusterMonitoringTabProps) {
  const isMountedRef = useRef(true);
  const summaryRequestIdRef = useRef(0);
  const seriesRequestIdRef = useRef(0);
  const [windowValue, setWindowValue] = useState<MonitoringWindow>('5m');
  const [rangeValue, setRangeValue] = useState<MonitoringRange>('1h');
  const [summaryState, setSummaryState] = useState<
    LoadState<MonitoringSummaryResponse>
  >({ status: 'loading', data: null, error: null });
  const [seriesState, setSeriesState] = useState<
    LoadState<MonitoringSeriesResponse>
  >({ status: 'loading', data: null, error: null });

  useEffect(() => {
    isMountedRef.current = true;
    return () => {
      isMountedRef.current = false;
    };
  }, []);

  const requestSummary = useCallback(
    (nextWindow: MonitoringWindow, requestId: number) => {
      getMonitoringSummary(clusterId, { window: nextWindow })
        .then((result) => {
          if (isCurrentRequest(isMountedRef, summaryRequestIdRef, requestId)) {
            setSummaryState({
              status: 'success',
              data: result.returnMessage,
              error: null,
            });
          }
        })
        .catch((error: unknown) => {
          if (isCurrentRequest(isMountedRef, summaryRequestIdRef, requestId)) {
            setSummaryState((current) => ({
              status: 'error',
              data: current.data,
              error: normalizeApiError(error),
            }));
          }
        });
    },
    [clusterId],
  );

  const requestSeries = useCallback(
    (nextRange: MonitoringRange, requestId: number) => {
      getMonitoringSeries(clusterId, { range: nextRange })
        .then((result) => {
          if (isCurrentRequest(isMountedRef, seriesRequestIdRef, requestId)) {
            setSeriesState({
              status: 'success',
              data: result.returnMessage,
              error: null,
            });
          }
        })
        .catch((error: unknown) => {
          if (isCurrentRequest(isMountedRef, seriesRequestIdRef, requestId)) {
            setSeriesState((current) => ({
              status: 'error',
              data: current.data,
              error: normalizeApiError(error),
            }));
          }
        });
    },
    [clusterId],
  );

  const loadSummary = useCallback(
    (nextWindow: MonitoringWindow) => {
      const requestId = summaryRequestIdRef.current + 1;
      summaryRequestIdRef.current = requestId;
      setSummaryState((current) => ({
        status: 'loading',
        data: current.data,
        error: null,
      }));
      requestSummary(nextWindow, requestId);
    },
    [requestSummary],
  );

  const loadSeries = useCallback(
    (nextRange: MonitoringRange) => {
      const requestId = seriesRequestIdRef.current + 1;
      seriesRequestIdRef.current = requestId;
      setSeriesState((current) => ({
        status: 'loading',
        data: current.data,
        error: null,
      }));
      requestSeries(nextRange, requestId);
    },
    [requestSeries],
  );

  useEffect(() => {
    const summaryRequestId = summaryRequestIdRef.current + 1;
    const seriesRequestId = seriesRequestIdRef.current + 1;
    summaryRequestIdRef.current = summaryRequestId;
    seriesRequestIdRef.current = seriesRequestId;
    requestSummary('5m', summaryRequestId);
    requestSeries('1h', seriesRequestId);
  }, [clusterId, requestSeries, requestSummary]);

  function handleWindowChange(nextWindow: MonitoringWindow) {
    setWindowValue(nextWindow);
    loadSummary(nextWindow);
  }

  function handleRangeChange(nextRange: MonitoringRange) {
    setRangeValue(nextRange);
    loadSeries(nextRange);
  }

  function handleRefresh() {
    loadSummary(windowValue);
    loadSeries(rangeValue);
  }

  const isLoading =
    summaryState.status === 'loading' || seriesState.status === 'loading';

  return (
    <div className="tab-panel" aria-label="监控指标 Tab">
      <div className="section-block">
        <div className="section-head monitoring-head">
          <div>
            <p className="eyebrow">Monitoring</p>
            <h2>监控指标</h2>
          </div>
          <div className="toolbar-actions monitoring-controls">
            <label>
              摘要窗口
              <select
                aria-label="摘要窗口"
                onChange={(event) =>
                  handleWindowChange(event.target.value as MonitoringWindow)
                }
                value={windowValue}
              >
                {summaryWindows.map((windowOption) => (
                  <option key={windowOption} value={windowOption}>
                    {windowOption}
                  </option>
                ))}
              </select>
            </label>
            <label>
              趋势范围
              <select
                aria-label="趋势范围"
                onChange={(event) =>
                  handleRangeChange(event.target.value as MonitoringRange)
                }
                value={rangeValue}
              >
                {seriesRanges.map((rangeOption) => (
                  <option key={rangeOption} value={rangeOption}>
                    {rangeOption}
                  </option>
                ))}
              </select>
            </label>
            <button
              className="btn"
              disabled={isLoading}
              onClick={handleRefresh}
              type="button"
            >
              刷新监控
            </button>
          </div>
        </div>

        <div className="monitoring-meta" aria-label="监控查询条件">
          <span>窗口 {summaryState.data?.window ?? windowValue}</span>
          <span>范围 {seriesState.data?.range ?? rangeValue}</span>
          <span>生成时间 {summaryState.data?.generatedAt ?? '-'}</span>
        </div>
      </div>

      {summaryState.status === 'loading' && summaryState.data === null ? (
        <div className="table-card">
          <p className="state-text">正在加载监控摘要</p>
        </div>
      ) : null}

      {seriesState.status === 'loading' && seriesState.data === null ? (
        <div className="table-card">
          <p className="state-text">正在加载监控趋势</p>
        </div>
      ) : null}

      {summaryState.status === 'error' ? (
        <AppErrorBanner error={summaryState.error} />
      ) : null}

      {seriesState.status === 'error' ? (
        <AppErrorBanner error={seriesState.error} />
      ) : null}

      {summaryState.data !== null ? (
        <MetricCards summary={summaryState.data} series={seriesState.data} />
      ) : null}

      {summaryState.data === null &&
      seriesState.data !== null &&
      summaryState.status === 'error' ? (
        <SeriesOnlyPanel series={seriesState.data} />
      ) : null}
    </div>
  );
}

function MetricCards({
  series,
  summary,
}: {
  summary: MonitoringSummaryResponse;
  series: MonitoringSeriesResponse | null;
}) {
  const summaryMetrics = mergeMonitoringSummaryMetrics(summary.metrics);
  const seriesMetrics = mergeMonitoringSeriesMetrics(series?.metrics ?? []);
  const seriesByMetric = new Map(seriesMetrics.map((metric) => [metric.metric, metric]));

  return (
    <div className="monitoring-grid">
      {summaryMetrics.map((summaryMetric) => {
        const seriesMetric =
          seriesByMetric.get(summaryMetric.metric) ??
          createEmptySeriesMetric(summaryMetric);

        return (
          <MonitoringMetricCard
            endAt={series?.endAt ?? '-'}
            key={summaryMetric.metric}
            range={series?.range ?? '-'}
            seriesMetric={seriesMetric}
            startAt={series?.startAt ?? '-'}
            stepSeconds={series?.stepSeconds ?? 0}
            summaryMetric={summaryMetric}
          />
        );
      })}
    </div>
  );
}

function SeriesOnlyPanel({ series }: { series: MonitoringSeriesResponse }) {
  const seriesMetrics = mergeMonitoringSeriesMetrics(series.metrics);

  return (
    <div className="monitoring-grid">
      {seriesMetrics.map((seriesMetric) => {
        const summaryMetric = {
          metric: seriesMetric.metric,
          unit: seriesMetric.unit,
          status: seriesMetric.status,
          source: seriesMetric.source,
          reasonCode: seriesMetric.reasonCode,
          current: [],
        };

        return (
          <MonitoringMetricCard
            endAt={series.endAt}
            key={seriesMetric.metric}
            range={series.range}
            seriesMetric={seriesMetric}
            startAt={series.startAt}
            stepSeconds={series.stepSeconds}
            summaryMetric={summaryMetric}
          />
        );
      })}
    </div>
  );
}

function isCurrentRequest(
  isMountedRef: RefObject<boolean>,
  requestIdRef: RefObject<number>,
  requestId: number,
): boolean {
  return isMountedRef.current && requestIdRef.current === requestId;
}

function createEmptySeriesMetric(summaryMetric: {
  metric: string;
  unit: string;
  status: string;
  source: string;
  reasonCode: string | null;
}): MonitoringSeriesMetric {
  return {
    metric: summaryMetric.metric,
    unit: summaryMetric.unit,
    status: summaryMetric.status,
    source: summaryMetric.source,
    reasonCode: summaryMetric.reasonCode,
    series: [],
  };
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
