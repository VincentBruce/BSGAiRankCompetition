import type {
  MonitoringSeriesMetric,
  MonitoringSummaryMetric,
} from '../../api/monitoringTypes';
import { MonitoringTrend } from './MonitoringTrend';
import {
  formatMonitoringLabels,
  formatMonitoringValue,
  getMonitoringMetricDisplay,
  getMonitoringReasonText,
  getMonitoringSourceDisplay,
  getMonitoringStatusDisplay,
} from './monitoringDisplay';

interface MonitoringMetricCardProps {
  summaryMetric: MonitoringSummaryMetric;
  seriesMetric: MonitoringSeriesMetric;
  range: string;
  stepSeconds: number;
  startAt: string;
  endAt: string;
}

export function MonitoringMetricCard({
  endAt,
  range,
  seriesMetric,
  startAt,
  stepSeconds,
  summaryMetric,
}: MonitoringMetricCardProps) {
  const metricDisplay = getMonitoringMetricDisplay(summaryMetric.metric);
  const statusDisplay = getMonitoringStatusDisplay(summaryMetric.status);
  const sourceDisplay = getMonitoringSourceDisplay(summaryMetric.source);
  const reason = getMonitoringReasonText(summaryMetric.reasonCode);
  const latestPoint = latestCurrentPoint(summaryMetric);
  const currentSummary = summarizeCurrent(summaryMetric);
  const labels = latestPoint
    ? formatMonitoringLabels(latestPoint.labels)
    : [];

  return (
    <article
      aria-label={`${metricDisplay.text} 指标卡片`}
      className="monitoring-card"
    >
      <div className="monitoring-card__head">
        <div>
          <p className="eyebrow">{summaryMetric.metric}</p>
          <h3>{metricDisplay.text}</h3>
        </div>
        <div className="status-stack" aria-label={`${metricDisplay.text} 状态`}>
          <Badge display={statusDisplay} />
          <Badge display={sourceDisplay} />
        </div>
      </div>

      <dl className="monitoring-card__summary">
        <div>
          <dt>当前值</dt>
          <dd>{currentSummary}</dd>
        </div>
        <div>
          <dt>采样时间</dt>
          <dd>{latestPoint?.at ?? '-'}</dd>
        </div>
        <div>
          <dt>说明</dt>
          <dd>{metricDisplay.summary}</dd>
        </div>
        {reason !== null ? (
          <div>
            <dt>原因</dt>
            <dd>{reason}</dd>
          </div>
        ) : null}
      </dl>

      {labels.length > 0 ? (
        <div className="monitoring-labels" aria-label={`${metricDisplay.text} labels`}>
          {labels.map((label) => (
            <span key={label.key}>
              <strong>{label.key}</strong>
              {label.value}
            </span>
          ))}
        </div>
      ) : (
        <p className="state-text">labels -</p>
      )}

      {summaryMetric.current.length > 1 ? (
        <div className="monitoring-current-list" aria-label={`${metricDisplay.text} 明细`}>
          {summaryMetric.current.map((point, index) => (
            <div key={`${point.at}-${index}`}>
              <span>{formatMonitoringValue(point.value, summaryMetric.unit)}</span>
              <span>{point.at}</span>
              <span>{labelText(point.labels)}</span>
            </div>
          ))}
        </div>
      ) : null}

      <MonitoringTrend
        endAt={endAt}
        metric={seriesMetric}
        range={range}
        startAt={startAt}
        stepSeconds={stepSeconds}
      />
    </article>
  );
}

function Badge({ display }: { display: { text: string; tone: string } }) {
  return (
    <span className={`status-badge status-badge--${display.tone}`}>
      {display.text}
    </span>
  );
}

function summarizeCurrent(metric: MonitoringSummaryMetric): string {
  const finitePoints = metric.current.filter((point) =>
    Number.isFinite(point.value),
  );

  if (finitePoints.length === 0) {
    return '-';
  }

  if (metric.metric === 'REPLICA_STATUS') {
    const total = finitePoints.reduce((sum, point) => sum + point.value, 0);
    return total === 0
      ? '健康'
      : `${formatMonitoringValue(total, metric.unit)} 异常副本`;
  }

  if (finitePoints.length === 1) {
    return formatMonitoringValue(finitePoints[0]?.value, metric.unit);
  }

  const total = finitePoints.reduce((sum, point) => sum + point.value, 0);
  return `总计 ${formatMonitoringValue(total, metric.unit)} / ${finitePoints.length} 个样本`;
}

function latestCurrentPoint(metric: MonitoringSummaryMetric) {
  const finitePoints = metric.current.filter((point) =>
    Number.isFinite(point.value),
  );
  return finitePoints.at(-1) ?? null;
}

function labelText(labels: Record<string, string>): string {
  const displayLabels = formatMonitoringLabels(labels);
  if (displayLabels.length === 0) {
    return '-';
  }

  return displayLabels
    .map((label) => `${label.key}=${label.value}`)
    .join(', ');
}
