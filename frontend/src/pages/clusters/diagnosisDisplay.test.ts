import { describe, expect, it } from 'vitest';

import {
  displayCount,
  displayNullable,
  mapDiagnosisCheckKey,
  mapDiagnosisLayer,
  mapDiagnosisRunStatus,
  mapDiagnosisSource,
  mapDiagnosisVerdict,
} from './diagnosisDisplay';

describe('diagnosis display mapping', () => {
  it('maps run status values and falls back for unknown values', () => {
    expect(mapDiagnosisRunStatus('PENDING')).toEqual({
      text: '待执行',
      tone: 'neutral',
    });
    expect(mapDiagnosisRunStatus('RUNNING')).toEqual({
      text: '进行中',
      tone: 'running',
    });
    expect(mapDiagnosisRunStatus('SUCCEEDED')).toEqual({
      text: '完成',
      tone: 'success',
    });
    expect(mapDiagnosisRunStatus('FAILED')).toEqual({
      text: '失败',
      tone: 'danger',
    });
    expect(mapDiagnosisRunStatus('TIMEOUT')).toEqual({
      text: '超时',
      tone: 'danger',
    });
    expect(mapDiagnosisRunStatus('PAUSED')).toEqual({
      text: '未知状态',
      tone: 'neutral',
    });
  });

  it('maps verdict and item status values including null and unknown values', () => {
    expect(mapDiagnosisVerdict('PASS')).toEqual({ text: '通过', tone: 'success' });
    expect(mapDiagnosisVerdict('WARN')).toEqual({ text: '需关注', tone: 'warning' });
    expect(mapDiagnosisVerdict('FAIL')).toEqual({ text: '不通过', tone: 'danger' });
    expect(mapDiagnosisVerdict(null)).toEqual({ text: '-', tone: 'neutral' });
    expect(mapDiagnosisVerdict(undefined)).toEqual({ text: '-', tone: 'neutral' });
    expect(mapDiagnosisVerdict('SKIPPED')).toEqual({
      text: '未知结论',
      tone: 'neutral',
    });
  });

  it('maps layers and keeps unknown layer machine code visible', () => {
    expect(mapDiagnosisLayer('KUBERNETES')).toEqual({
      text: '集群资源',
      tone: 'neutral',
    });
    expect(mapDiagnosisLayer('CLICKHOUSE')).toEqual({
      text: 'ClickHouse 检查',
      tone: 'neutral',
    });
    expect(mapDiagnosisLayer('KEEPER')).toEqual({
      text: '协调组件',
      tone: 'neutral',
    });
    expect(mapDiagnosisLayer('PROMETHEUS')).toEqual({
      text: '监控采集',
      tone: 'neutral',
    });
    expect(mapDiagnosisLayer('NETWORK')).toEqual({
      text: 'NETWORK',
      tone: 'neutral',
    });
  });

  it('maps check keys and keeps unknown check key machine code visible', () => {
    expect(mapDiagnosisCheckKey('K8S_UNITSET_READY')).toBe('UnitSet 就绪');
    expect(mapDiagnosisCheckKey('K8S_POD_READY')).toBe('Pod 就绪');
    expect(mapDiagnosisCheckKey('CLICKHOUSE_LOGIN')).toBe('ClickHouse 连通性');
    expect(mapDiagnosisCheckKey('CLICKHOUSE_REPLICA_STATUS')).toBe(
      'ClickHouse 副本健康',
    );
    expect(mapDiagnosisCheckKey('KEEPER_UNITSET_READY')).toBe('Keeper 就绪');
    expect(mapDiagnosisCheckKey('PROMETHEUS_AVAILABLE')).toBe('Prometheus 可用性');
    expect(mapDiagnosisCheckKey('FUTURE_CHECK')).toBe('FUTURE_CHECK');
  });

  it('maps sources and keeps unknown source machine code visible', () => {
    expect(mapDiagnosisSource('KUBERNETES')).toBe('Kubernetes');
    expect(mapDiagnosisSource('CLICKHOUSE_SQL')).toBe('ClickHouse SQL');
    expect(mapDiagnosisSource('CLICKHOUSE_SYSTEM_TABLE')).toBe(
      'ClickHouse system table',
    );
    expect(mapDiagnosisSource('PROMETHEUS')).toBe('Prometheus');
    expect(mapDiagnosisSource('COLLECTION_FAILED')).toBe('采集失败');
    expect(mapDiagnosisSource('NO_DATA')).toBe('暂无数据');
    expect(mapDiagnosisSource('FUTURE_SOURCE')).toBe('FUTURE_SOURCE');
  });

  it('formats nullable text and numeric counts defensively', () => {
    expect(displayNullable(null)).toBe('-');
    expect(displayNullable(undefined)).toBe('-');
    expect(displayNullable('')).toBe('-');
    expect(displayNullable('READY')).toBe('READY');
    expect(displayCount(3)).toBe('3');
    expect(displayCount(Number.NaN)).toBe('-');
    expect(displayCount('3')).toBe('-');
  });
});
