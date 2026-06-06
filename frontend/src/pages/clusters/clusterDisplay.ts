import type { JsonValue } from '../../api/apiEnvelope';

export type DisplayTone = 'success' | 'warning' | 'danger' | 'running' | 'neutral';

export interface DisplayValue {
  text: string;
  tone: DisplayTone;
}

const lifecyclePhaseMap = new Map<string, DisplayValue>([
  ['CREATING', { text: '创建中', tone: 'running' }],
  ['RUNNING', { text: '运行中', tone: 'success' }],
  ['DELETING', { text: '删除中', tone: 'running' }],
  ['CREATE_FAILED', { text: '创建失败', tone: 'danger' }],
  ['DELETE_FAILED', { text: '删除失败', tone: 'danger' }],
]);

const readinessMap = new Map<string, DisplayValue>([
  ['READY', { text: '已就绪', tone: 'success' }],
  ['NOT_READY', { text: '未就绪', tone: 'warning' }],
  ['CREATING', { text: '创建中', tone: 'running' }],
  ['DELETING', { text: '删除中', tone: 'running' }],
  ['FAILED', { text: '失败', tone: 'danger' }],
  ['UNKNOWN', { text: '状态未知', tone: 'neutral' }],
]);

const resourceReadinessMap = new Map<string, DisplayValue>([
  ['READY', { text: '已就绪', tone: 'success' }],
  ['NOT_READY', { text: '未就绪', tone: 'warning' }],
  ['UNKNOWN', { text: '状态未知', tone: 'neutral' }],
]);

const monitoringMap = new Map<string, DisplayValue>([
  ['DISABLED', { text: '未启用', tone: 'neutral' }],
  ['NOT_CHECKED', { text: '等待采集', tone: 'neutral' }],
]);

const lastOperationStatusMap = new Map<string, DisplayValue>([
  ['PENDING', { text: '待执行', tone: 'neutral' }],
  ['RUNNING', { text: '进行中', tone: 'running' }],
  ['SUCCEEDED', { text: '成功', tone: 'success' }],
  ['FAILED', { text: '失败', tone: 'danger' }],
  ['TIMEOUT', { text: '超时', tone: 'danger' }],
]);

const sensitiveTextPattern =
  /password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY|stack/iu;

export function mapLifecyclePhase(value: string | null | undefined): DisplayValue {
  return lifecyclePhaseMap.get(value ?? '') ?? { text: '未知状态', tone: 'neutral' };
}

export function mapReadinessStatus(value: string | null | undefined): DisplayValue {
  return readinessMap.get(value ?? '') ?? { text: '状态未知', tone: 'neutral' };
}

export function mapResourceReadinessStatus(
  value: string | null | undefined,
): DisplayValue {
  return (
    resourceReadinessMap.get(value ?? '') ?? { text: '状态未知', tone: 'neutral' }
  );
}

export function mapMonitoringStatus(value: string | null | undefined): DisplayValue {
  return monitoringMap.get(value ?? '') ?? { text: '等待采集', tone: 'neutral' };
}

export function mapLastOperationStatus(
  value: string | null | undefined,
): DisplayValue {
  return (
    lastOperationStatusMap.get(value ?? '') ?? {
      text: '未知任务状态',
      tone: 'neutral',
    }
  );
}

export function rawMachineDisplay(value: string | null | undefined): DisplayValue {
  return { text: displayText(value), tone: 'neutral' };
}

export function displayText(value: string | number | boolean | null | undefined): string {
  if (value === null || value === undefined || value === '') {
    return '-';
  }

  return String(value);
}

export function formatEvidenceCount(
  evidence: Record<string, JsonValue> | null | undefined,
  key: string,
): string {
  const value = evidence?.[key];
  return typeof value === 'number' && Number.isFinite(value) ? String(value) : '-';
}

export function sanitizeDisplayText(value: string | null | undefined): string {
  if (value === null || value === undefined || value === '') {
    return '-';
  }

  return sensitiveTextPattern.test(value) ? '[已脱敏]' : value;
}
