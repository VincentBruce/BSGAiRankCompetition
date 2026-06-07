import { describe, expect, it } from 'vitest';

import {
  deriveCurrentStep,
  displayNullable,
  displayTaskClusterName,
  mapStepStatus,
  mapTaskStatus,
  mapTaskType,
} from './taskDisplay';
import type { TaskStepResponse } from '../../api/taskTypes';

function step(
  seq: number,
  status: string,
  stepCode = `STEP_${seq}`,
): TaskStepResponse {
  return {
    seq,
    stepCode,
    status,
    failureReason: null,
    target: null,
    result: null,
    startedAt: null,
    finishedAt: null,
  };
}

describe('task display mappings', () => {
  it.each([
    ['CREATE', '创建集群', 'neutral'],
    ['DELETE', '删除集群', 'danger'],
    ['HEALTH_DIAGNOSIS', '健康诊断', 'neutral'],
    ['ROLLING_RESTART', '滚动重启', 'warning'],
    ['SCALE_OUT', '副本扩容', 'warning'],
    ['CREDENTIAL_RESET', '重置凭据', 'warning'],
    ['FUTURE_TASK', '未知任务类型', 'neutral'],
  ])('maps task type %s', (value, text, tone) => {
    expect(mapTaskType(value)).toEqual({ text, tone });
  });

  it.each([
    ['PENDING', '待执行', 'neutral'],
    ['RUNNING', '进行中', 'running'],
    ['SUCCEEDED', '成功', 'success'],
    ['FAILED', '失败', 'danger'],
    ['TIMEOUT', '超时', 'danger'],
    ['CANCELLED', '未知任务状态', 'neutral'],
  ])('maps task status %s', (value, text, tone) => {
    expect(mapTaskStatus(value)).toEqual({ text, tone });
  });

  it.each([
    ['PENDING', '待执行', 'neutral'],
    ['RUNNING', '执行中', 'running'],
    ['SUCCEEDED', '完成', 'success'],
    ['FAILED', '失败', 'danger'],
    ['SKIPPED', '跳过', 'neutral'],
    ['TIMEOUT', '超时', 'danger'],
    ['BLOCKED', '未知步骤状态', 'neutral'],
  ])('maps step status %s', (value, text, tone) => {
    expect(mapStepStatus(value)).toEqual({ text, tone });
  });

  it('formats nullable task fields without rendering null or undefined', () => {
    expect(displayTaskClusterName(null)).toBe('未知集群');
    expect(displayNullable(null)).toBe('-');
    expect(displayNullable(undefined)).toBe('-');
    expect(displayNullable('')).toBe('-');
    expect(displayNullable('analytics')).toBe('analytics');
  });

  it('derives current step from steps in backend order', () => {
    expect(
      deriveCurrentStep([
        step(1, 'SUCCEEDED', 'DONE'),
        step(2, 'RUNNING', 'ACTIVE'),
        step(3, 'PENDING', 'NEXT'),
      ]),
    ).toBe('ACTIVE');
    expect(
      deriveCurrentStep([step(1, 'SUCCEEDED', 'DONE'), step(2, 'PENDING', 'NEXT')]),
    ).toBe('NEXT');
    expect(deriveCurrentStep([step(1, 'SUCCEEDED', 'DONE')])).toBe('DONE');
    expect(deriveCurrentStep([])).toBe('-');
  });
});
