import type { DisplayValue } from './clusterDisplay';

const runStatusMap = new Map<string, DisplayValue>([
  ['PENDING', { text: '待执行', tone: 'neutral' }],
  ['RUNNING', { text: '进行中', tone: 'running' }],
  ['SUCCEEDED', { text: '完成', tone: 'success' }],
  ['FAILED', { text: '失败', tone: 'danger' }],
  ['TIMEOUT', { text: '超时', tone: 'danger' }],
]);

const verdictMap = new Map<string, DisplayValue>([
  ['PASS', { text: '通过', tone: 'success' }],
  ['WARN', { text: '需关注', tone: 'warning' }],
  ['FAIL', { text: '不通过', tone: 'danger' }],
]);

const layerMap = new Map<string, DisplayValue>([
  ['KUBERNETES', { text: '集群资源', tone: 'neutral' }],
  ['CLICKHOUSE', { text: 'ClickHouse 检查', tone: 'neutral' }],
  ['KEEPER', { text: '协调组件', tone: 'neutral' }],
  ['PROMETHEUS', { text: '监控采集', tone: 'neutral' }],
]);

const checkKeyMap = new Map<string, string>([
  ['K8S_UNITSET_READY', 'UnitSet 就绪'],
  ['K8S_POD_READY', 'Pod 就绪'],
  ['CLICKHOUSE_LOGIN', 'ClickHouse 连通性'],
  ['CLICKHOUSE_REPLICA_STATUS', 'ClickHouse 副本健康'],
  ['KEEPER_UNITSET_READY', 'Keeper 就绪'],
  ['PROMETHEUS_AVAILABLE', 'Prometheus 可用性'],
]);

const sourceMap = new Map<string, string>([
  ['KUBERNETES', 'Kubernetes'],
  ['CLICKHOUSE_SQL', 'ClickHouse SQL'],
  ['CLICKHOUSE_SYSTEM_TABLE', 'ClickHouse system table'],
  ['PROMETHEUS', 'Prometheus'],
  ['COLLECTION_FAILED', '采集失败'],
  ['NO_DATA', '暂无数据'],
]);

export function mapDiagnosisRunStatus(
  value: string | null | undefined,
): DisplayValue {
  return runStatusMap.get(value ?? '') ?? { text: '未知状态', tone: 'neutral' };
}

export function mapDiagnosisVerdict(
  value: string | null | undefined,
): DisplayValue {
  if (value === null || value === undefined || value === '') {
    return { text: '-', tone: 'neutral' };
  }

  return verdictMap.get(value) ?? { text: '未知结论', tone: 'neutral' };
}

export function mapDiagnosisLayer(
  value: string | null | undefined,
): DisplayValue {
  return layerMap.get(value ?? '') ?? { text: displayNullable(value), tone: 'neutral' };
}

export function mapDiagnosisCheckKey(value: string | null | undefined): string {
  return checkKeyMap.get(value ?? '') ?? displayNullable(value);
}

export function mapDiagnosisSource(value: string | null | undefined): string {
  return sourceMap.get(value ?? '') ?? displayNullable(value);
}

export function displayNullable(
  value: string | number | boolean | null | undefined,
): string {
  if (value === null || value === undefined || value === '') {
    return '-';
  }

  return String(value);
}

export function displayCount(value: unknown): string {
  return typeof value === 'number' && Number.isFinite(value) ? String(value) : '-';
}
