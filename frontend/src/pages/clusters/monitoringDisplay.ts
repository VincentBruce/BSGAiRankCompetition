import type {
  MonitoringMetric,
  MonitoringSeriesMetric,
  MonitoringSummaryMetric,
} from '../../api/monitoringTypes';
import {
  formatSafeJsonValue,
  sanitizeJsonValue,
} from '../tasks/safeJsonDisplay';

export type DisplayTone = 'success' | 'warning' | 'danger' | 'neutral';

export type MonitoringDisplay = {
  text: string;
  tone: DisplayTone;
};

export type MonitoringMetricDisplay = MonitoringDisplay & {
  summary: string;
};

export type MonitoringLabelDisplay = {
  key: string;
  value: string;
};

export const fixedMonitoringMetricOrder: MonitoringMetric[] = [
  'POD_CPU',
  'POD_MEMORY',
  'QUERY_QPS',
  'ACTIVE_PARTS',
  'REPLICA_STATUS',
  'MUTATION_MERGE',
];

const metricDisplays = new Map<string, MonitoringMetricDisplay>([
  [
    'POD_CPU',
    {
      text: 'Pod CPU',
      summary: 'Pod 维度 CPU 当前值',
      tone: 'neutral',
    },
  ],
  [
    'POD_MEMORY',
    {
      text: 'Pod Memory',
      summary: 'Pod 维度内存当前值',
      tone: 'neutral',
    },
  ],
  [
    'QUERY_QPS',
    {
      text: '查询 QPS',
      summary: '查询吞吐当前值',
      tone: 'neutral',
    },
  ],
  [
    'ACTIVE_PARTS',
    {
      text: 'Active Parts',
      summary: '活跃 part 数',
      tone: 'neutral',
    },
  ],
  [
    'REPLICA_STATUS',
    {
      text: '副本状态',
      summary: '异常副本数',
      tone: 'neutral',
    },
  ],
  [
    'MUTATION_MERGE',
    {
      text: 'Mutation / Merge',
      summary: '未完成 mutation 与运行中 merge',
      tone: 'neutral',
    },
  ],
]);

const statusDisplays = new Map<string, MonitoringDisplay>([
  ['OK', { text: '指标完整', tone: 'success' }],
  ['DEGRADED', { text: '系统表兜底', tone: 'warning' }],
  ['NO_DATA', { text: '暂无数据', tone: 'neutral' }],
  ['FAILED', { text: '采集失败', tone: 'danger' }],
  ['DISABLED', { text: '未启用', tone: 'neutral' }],
  ['NOT_APPLICABLE', { text: '不适用', tone: 'neutral' }],
]);

const sourceDisplays = new Map<string, MonitoringDisplay>([
  ['PROMETHEUS', { text: 'Prometheus', tone: 'success' }],
  ['SYSTEM_TABLE_FALLBACK', { text: '系统表兜底', tone: 'warning' }],
  ['COLLECTION_FAILED', { text: '采集失败', tone: 'danger' }],
  ['NO_DATA_YET', { text: '暂无数据', tone: 'neutral' }],
  ['DISABLED', { text: '未启用', tone: 'neutral' }],
  ['NOT_APPLICABLE', { text: '不适用', tone: 'neutral' }],
]);

const reasonText = new Map<string, string>([
  ['MONITORING_DISABLED', '监控未启用'],
  ['CLUSTER_NOT_RUNNING', '集群未运行'],
  ['PROMETHEUS_UNAVAILABLE', 'Prometheus 不可用'],
  ['PROMETHEUS_ENDPOINT_INVALID_RESPONSE', 'Prometheus 响应不可解析'],
  ['PROMETHEUS_METRIC_INVALID_RESPONSE', '指标响应不可解析'],
  ['PROMETHEUS_NO_SAMPLES', 'Prometheus 暂无样本'],
  ['SYSTEM_TABLE_NO_SAMPLES', '系统表暂无样本'],
  ['SYSTEM_TABLE_COLLECTION_FAILED', '系统表采集失败'],
  ['PARTIAL_REPLICA_COLLECTION', '部分副本采集成功'],
  ['CREDENTIAL_UNAVAILABLE', '凭据不可用'],
  ['REQUEST_BUDGET_EXCEEDED', '采集预算耗尽'],
]);

export function getMonitoringMetricDisplay(
  value: string | null | undefined,
): MonitoringMetricDisplay {
  if (value !== null && value !== undefined) {
    const known = metricDisplays.get(value);
    if (known !== undefined) {
      return known;
    }
  }

  const text = value ?? 'UNKNOWN_METRIC';
  return { text, summary: text, tone: 'neutral' };
}

export function getMonitoringStatusDisplay(
  value: string | null | undefined,
): MonitoringDisplay {
  if (value !== null && value !== undefined) {
    const known = statusDisplays.get(value);
    if (known !== undefined) {
      return known;
    }
  }

  return { text: '状态未知', tone: 'neutral' };
}

export function getMonitoringSourceDisplay(
  value: string | null | undefined,
): MonitoringDisplay {
  if (value !== null && value !== undefined) {
    const known = sourceDisplays.get(value);
    if (known !== undefined) {
      return known;
    }

    return { text: value, tone: 'neutral' };
  }

  return { text: 'UNKNOWN_SOURCE', tone: 'neutral' };
}

export function getMonitoringReasonText(
  value: string | null | undefined,
): string | null {
  if (value === null || value === undefined) {
    return null;
  }

  return reasonText.get(value) ?? value;
}

export function formatMonitoringValue(
  value: unknown,
  unit: string | null | undefined,
): string {
  if (!isFiniteNumber(value)) {
    return '-';
  }

  const normalizedUnit = unit?.trim() ?? '';
  if (normalizedUnit === 'cores') {
    if (Math.abs(value) < 1) {
      return `${formatNumber(value * 1000)} m`;
    }

    return `${formatNumber(value)} cores`;
  }

  if (normalizedUnit === 'bytes') {
    return formatBytes(value);
  }

  if (normalizedUnit === 'qps') {
    return `${formatNumber(value)} qps`;
  }

  if (normalizedUnit === 'count') {
    return formatNumber(value);
  }

  if (normalizedUnit.length > 0) {
    return `${formatNumber(value)} ${normalizedUnit}`;
  }

  return formatNumber(value);
}

export function formatMonitoringLabels(
  labels: Record<string, string> | null | undefined,
): MonitoringLabelDisplay[] {
  if (labels === null || labels === undefined) {
    return [];
  }

  return Object.entries(labels).map(([key, value]) => {
    const sanitized = sanitizeJsonValue({ [key]: value });
    const sanitizedValue =
      sanitized !== null && typeof sanitized === 'object' && !Array.isArray(sanitized)
        ? sanitized[key]
        : null;
    return {
      key,
      value: formatSafeJsonValue(sanitizedValue ?? null),
    };
  });
}

export function mergeMonitoringSummaryMetrics(
  metrics: MonitoringSummaryMetric[],
): MonitoringSummaryMetric[] {
  const byMetric = new Map(metrics.map((metric) => [metric.metric, metric]));
  const fixed = fixedMonitoringMetricOrder.map(
    (metric) => byMetric.get(metric) ?? createMissingSummaryMetric(metric),
  );
  const extras = metrics.filter(
    (metric) =>
      !fixedMonitoringMetricOrder.includes(metric.metric as MonitoringMetric),
  );
  return [...fixed, ...extras];
}

export function mergeMonitoringSeriesMetrics(
  metrics: MonitoringSeriesMetric[],
): MonitoringSeriesMetric[] {
  const byMetric = new Map(metrics.map((metric) => [metric.metric, metric]));
  const fixed = fixedMonitoringMetricOrder.map(
    (metric) => byMetric.get(metric) ?? createMissingSeriesMetric(metric),
  );
  const extras = metrics.filter(
    (metric) =>
      !fixedMonitoringMetricOrder.includes(metric.metric as MonitoringMetric),
  );
  return [...fixed, ...extras];
}

function createMissingSummaryMetric(metric: MonitoringMetric): MonitoringSummaryMetric {
  return {
    metric,
    unit: '',
    status: 'NO_DATA',
    source: 'NO_DATA_YET',
    reasonCode: 'PROMETHEUS_NO_SAMPLES',
    current: [],
  };
}

function createMissingSeriesMetric(metric: MonitoringMetric): MonitoringSeriesMetric {
  return {
    metric,
    unit: '',
    status: 'NO_DATA',
    source: 'NO_DATA_YET',
    reasonCode: 'PROMETHEUS_NO_SAMPLES',
    series: [],
  };
}

function isFiniteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

function formatNumber(value: number): string {
  const rounded = Math.round((value + Number.EPSILON) * 100) / 100;
  return rounded
    .toFixed(2)
    .replace(/\.00$/u, '')
    .replace(/(\.\d)0$/u, '$1');
}

function formatBytes(value: number): string {
  const absValue = Math.abs(value);
  const units = [
    { text: 'GiB', size: 1024 ** 3 },
    { text: 'MiB', size: 1024 ** 2 },
    { text: 'KiB', size: 1024 },
  ];
  const selected = units.find((unit) => absValue >= unit.size);

  if (selected === undefined) {
    return `${formatNumber(value)} B`;
  }

  return `${formatNumber(value / selected.size)} ${selected.text}`;
}
