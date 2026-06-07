import type { JsonValue } from './apiEnvelope';

export type MonitoringWindow = '5m' | '15m';

export type MonitoringRange = '15m' | '1h' | '6h';

export type MonitoringMetric =
  | 'POD_CPU'
  | 'POD_MEMORY'
  | 'QUERY_QPS'
  | 'ACTIVE_PARTS'
  | 'REPLICA_STATUS'
  | 'MUTATION_MERGE';

export type MonitoringStatus =
  | 'OK'
  | 'DEGRADED'
  | 'NO_DATA'
  | 'FAILED'
  | 'DISABLED'
  | 'NOT_APPLICABLE';

export type MonitoringSource =
  | 'PROMETHEUS'
  | 'SYSTEM_TABLE_FALLBACK'
  | 'COLLECTION_FAILED'
  | 'NO_DATA_YET'
  | 'DISABLED'
  | 'NOT_APPLICABLE';

export type MonitoringReasonCode =
  | 'MONITORING_DISABLED'
  | 'CLUSTER_NOT_RUNNING'
  | 'PROMETHEUS_UNAVAILABLE'
  | 'PROMETHEUS_ENDPOINT_INVALID_RESPONSE'
  | 'PROMETHEUS_METRIC_INVALID_RESPONSE'
  | 'PROMETHEUS_NO_SAMPLES'
  | 'SYSTEM_TABLE_NO_SAMPLES'
  | 'SYSTEM_TABLE_COLLECTION_FAILED'
  | 'PARTIAL_REPLICA_COLLECTION'
  | 'CREDENTIAL_UNAVAILABLE'
  | 'REQUEST_BUDGET_EXCEEDED';

export type MonitoringSummaryQuery = {
  window: MonitoringWindow;
};

export type MonitoringSeriesQuery = {
  range: MonitoringRange;
};

export type MonitoringCurrentPoint = {
  labels: Record<string, string>;
  value: number;
  at: string;
  [key: string]: JsonValue;
};

export type MonitoringSummaryMetric = {
  metric: MonitoringMetric | string;
  unit: string;
  status: MonitoringStatus | string;
  source: MonitoringSource | string;
  reasonCode: MonitoringReasonCode | string | null;
  current: MonitoringCurrentPoint[];
  [key: string]: JsonValue;
};

export type MonitoringSummaryResponse = {
  clusterId: string;
  clusterName: string;
  window: MonitoringWindow | string;
  generatedAt: string;
  metrics: MonitoringSummaryMetric[];
  [key: string]: JsonValue;
};

export type MonitoringSeriesPoint = {
  at: string;
  value: number;
  [key: string]: JsonValue;
};

export type MonitoringSeriesLine = {
  labels: Record<string, string>;
  points: MonitoringSeriesPoint[];
  [key: string]: JsonValue;
};

export type MonitoringSeriesMetric = {
  metric: MonitoringMetric | string;
  unit: string;
  status: MonitoringStatus | string;
  source: MonitoringSource | string;
  reasonCode: MonitoringReasonCode | string | null;
  series: MonitoringSeriesLine[];
  [key: string]: JsonValue;
};

export type MonitoringSeriesResponse = {
  clusterId: string;
  clusterName: string;
  range: MonitoringRange | string;
  stepSeconds: number;
  startAt: string;
  endAt: string;
  metrics: MonitoringSeriesMetric[];
  [key: string]: JsonValue;
};
