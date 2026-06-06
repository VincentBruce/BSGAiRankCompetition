import { describe, expect, it } from 'vitest';

import {
  formatEvidenceCount,
  mapLastOperationStatus,
  mapLifecyclePhase,
  mapMonitoringStatus,
  mapReadinessStatus,
  mapResourceReadinessStatus,
  rawMachineDisplay,
  sanitizeDisplayText,
} from './clusterDisplay';

describe('cluster display mappings', () => {
  it.each([
    ['CREATING', '创建中', 'running'],
    ['RUNNING', '运行中', 'success'],
    ['DELETING', '删除中', 'running'],
    ['CREATE_FAILED', '创建失败', 'danger'],
    ['DELETE_FAILED', '删除失败', 'danger'],
    ['SUSPENDED', '未知状态', 'neutral'],
  ])('maps lifecycle phase %s', (value, text, tone) => {
    expect(mapLifecyclePhase(value)).toEqual({ text, tone });
  });

  it.each([
    ['READY', '已就绪', 'success'],
    ['NOT_READY', '未就绪', 'warning'],
    ['CREATING', '创建中', 'running'],
    ['DELETING', '删除中', 'running'],
    ['FAILED', '失败', 'danger'],
    ['UNKNOWN', '状态未知', 'neutral'],
    ['STALE', '状态未知', 'neutral'],
  ])('maps cluster readiness %s', (value, text, tone) => {
    expect(mapReadinessStatus(value)).toEqual({ text, tone });
  });

  it.each([
    ['READY', '已就绪', 'success'],
    ['NOT_READY', '未就绪', 'warning'],
    ['UNKNOWN', '状态未知', 'neutral'],
    ['WAITING', '状态未知', 'neutral'],
  ])('maps resource readiness %s', (value, text, tone) => {
    expect(mapResourceReadinessStatus(value)).toEqual({ text, tone });
  });

  it.each([
    ['DISABLED', '未启用', 'neutral'],
    ['NOT_CHECKED', '等待采集', 'neutral'],
    ['PARTIAL', '等待采集', 'neutral'],
  ])('maps monitoring status %s', (value, text, tone) => {
    expect(mapMonitoringStatus(value)).toEqual({ text, tone });
  });

  it.each([
    ['PENDING', '待执行', 'neutral'],
    ['RUNNING', '进行中', 'running'],
    ['SUCCEEDED', '成功', 'success'],
    ['FAILED', '失败', 'danger'],
    ['TIMEOUT', '超时', 'danger'],
    ['CANCELLED', '未知任务状态', 'neutral'],
  ])('maps last operation status %s', (value, text, tone) => {
    expect(mapLastOperationStatus(value)).toEqual({ text, tone });
  });

  it('keeps raw machine code display neutral', () => {
    expect(rawMachineDisplay('CrashLoopBackOff')).toEqual({
      text: 'CrashLoopBackOff',
      tone: 'neutral',
    });
    expect(rawMachineDisplay(null)).toEqual({ text: '-', tone: 'neutral' });
  });

  it('formats readiness evidence only when the value is numeric', () => {
    expect(formatEvidenceCount({ clickHouseExpected: 2 }, 'clickHouseExpected')).toBe(
      '2',
    );
    expect(formatEvidenceCount({ clickHouseExpected: '2' }, 'clickHouseExpected')).toBe(
      '-',
    );
    expect(formatEvidenceCount({}, 'clickHouseExpected')).toBe('-');
  });

  it('redacts sensitive display text', () => {
    expect(sanitizeDisplayText('raw token leaked')).toBe('[已脱敏]');
    expect(sanitizeDisplayText('safe normalized event')).toBe(
      'safe normalized event',
    );
  });
});
