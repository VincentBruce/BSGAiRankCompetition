import type { MonitoringSeriesMetric } from '../../api/monitoringTypes';
import {
  formatMonitoringLabels,
  formatMonitoringValue,
  getMonitoringSourceDisplay,
} from './monitoringDisplay';

interface MonitoringTrendProps {
  metric: MonitoringSeriesMetric;
  range: string;
  stepSeconds: number;
  startAt: string;
  endAt: string;
}

type RenderableLine = {
  label: string;
  points: { at: string; value: number }[];
};

export function MonitoringTrend({
  endAt,
  metric,
  range,
  startAt,
  stepSeconds,
}: MonitoringTrendProps) {
  const source = getMonitoringSourceDisplay(metric.source);
  const lines = metric.series
    .map((line) => ({
      label: labelText(line.labels),
      points: line.points.filter((point) => Number.isFinite(point.value)),
    }))
    .filter((line): line is RenderableLine => line.points.length > 0);
  const hasContinuousTrend =
    metric.source === 'PROMETHEUS' &&
    lines.some((line) => line.points.length > 1);

  return (
    <div className="monitoring-trend">
      <div className="monitoring-trend__meta">
        <span>范围 {range}</span>
        <span>步长 {stepSeconds}s</span>
        <span>
          {startAt} - {endAt}
        </span>
      </div>

      {lines.length === 0 ? (
        <p className="state-text">暂无趋势数据</p>
      ) : (
        <div className="monitoring-trend__body">
          {hasContinuousTrend ? (
            <svg
              aria-label={`${metric.metric} 趋势`}
              className="monitoring-trend__svg"
              data-testid="monitoring-trend-svg"
              preserveAspectRatio="none"
              role="img"
              viewBox="0 0 100 36"
            >
              {lines.map((line) =>
                line.points.length > 1 ? (
                  <polyline
                    fill="none"
                    key={line.label}
                    points={toPolylinePoints(line.points)}
                    stroke="currentColor"
                    strokeWidth="2"
                    vectorEffect="non-scaling-stroke"
                  />
                ) : null,
              )}
            </svg>
          ) : (
            <p className="state-text">{source.text} 单点数据</p>
          )}

          <div className="monitoring-point-list" aria-label={`${metric.metric} points`}>
            {lines.map((line) => (
              <div key={line.label}>
                <strong>{line.label}</strong>
                <ul>
                  {line.points.map((point) => (
                    <li key={`${line.label}-${point.at}`}>
                      <span>{point.at}</span>
                      <span>{formatMonitoringValue(point.value, metric.unit)}</span>
                    </li>
                  ))}
                </ul>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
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

function toPolylinePoints(points: { value: number }[]): string {
  const values = points.map((point) => point.value);
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min || 1;
  const denominator = Math.max(points.length - 1, 1);

  return points
    .map((point, index) => {
      const x = (index / denominator) * 100;
      const y = 34 - ((point.value - min) / span) * 32;
      return `${formatSvgNumber(x)},${formatSvgNumber(y)}`;
    })
    .join(' ');
}

function formatSvgNumber(value: number): string {
  return value.toFixed(2).replace(/\.00$/u, '');
}
