import type { TaskStepResponse } from '../../api/taskTypes';
import type { DisplayValue } from '../clusters/clusterDisplay';
import { sanitizePlainTextValue } from './safeJsonDisplay';

const taskTypeMap = new Map<string, DisplayValue>([
  ['CREATE', { text: '创建集群', tone: 'neutral' }],
  ['DELETE', { text: '删除集群', tone: 'danger' }],
  ['HEALTH_DIAGNOSIS', { text: '健康诊断', tone: 'neutral' }],
  ['ROLLING_RESTART', { text: '滚动重启', tone: 'warning' }],
  ['SCALE_OUT', { text: '副本扩容', tone: 'warning' }],
  ['CREDENTIAL_RESET', { text: '重置凭据', tone: 'warning' }],
]);

const taskStatusMap = new Map<string, DisplayValue>([
  ['PENDING', { text: '待执行', tone: 'neutral' }],
  ['RUNNING', { text: '进行中', tone: 'running' }],
  ['SUCCEEDED', { text: '成功', tone: 'success' }],
  ['FAILED', { text: '失败', tone: 'danger' }],
  ['TIMEOUT', { text: '超时', tone: 'danger' }],
]);

const stepStatusMap = new Map<string, DisplayValue>([
  ['PENDING', { text: '待执行', tone: 'neutral' }],
  ['RUNNING', { text: '执行中', tone: 'running' }],
  ['SUCCEEDED', { text: '完成', tone: 'success' }],
  ['FAILED', { text: '失败', tone: 'danger' }],
  ['SKIPPED', { text: '跳过', tone: 'neutral' }],
  ['TIMEOUT', { text: '超时', tone: 'danger' }],
]);

export function mapTaskType(value: string | null | undefined): DisplayValue {
  return taskTypeMap.get(value ?? '') ?? { text: '未知任务类型', tone: 'neutral' };
}

export function mapTaskStatus(value: string | null | undefined): DisplayValue {
  return (
    taskStatusMap.get(value ?? '') ?? { text: '未知任务状态', tone: 'neutral' }
  );
}

export function mapStepStatus(value: string | null | undefined): DisplayValue {
  return (
    stepStatusMap.get(value ?? '') ?? { text: '未知步骤状态', tone: 'neutral' }
  );
}

export function displayTaskClusterName(value: string | null | undefined): string {
  return value === null || value === undefined || value === ''
    ? '未知集群'
    : value;
}

export function displayNullable(
  value: string | number | boolean | null | undefined,
): string {
  if (value === null || value === undefined || value === '') {
    return '-';
  }

  if (typeof value === 'string') {
    return sanitizePlainTextValue(value);
  }

  return String(value);
}

export function deriveCurrentStep(steps: TaskStepResponse[]): string {
  const runningStep = steps.find((step) => step.status === 'RUNNING');
  if (runningStep !== undefined) {
    return runningStep.stepCode;
  }

  const pendingStep = steps.find((step) => step.status === 'PENDING');
  if (pendingStep !== undefined) {
    return pendingStep.stepCode;
  }

  return steps.at(-1)?.stepCode ?? '-';
}

export function isActiveTaskStatus(status: string): boolean {
  return status === 'PENDING' || status === 'RUNNING';
}
