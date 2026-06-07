import { describe, expect, it } from 'vitest';

import {
  fixedMonitoringMetricOrder,
  formatMonitoringLabels,
  formatMonitoringValue,
  getMonitoringMetricDisplay,
  getMonitoringReasonText,
  getMonitoringSourceDisplay,
  getMonitoringStatusDisplay,
  mergeMonitoringSummaryMetrics,
} from './monitoringDisplay';

describe('monitoring display mapping', () => {
  it('maps the fixed six monitoring metrics in display order', () => {
    expect(fixedMonitoringMetricOrder).toEqual([
      'POD_CPU',
      'POD_MEMORY',
      'QUERY_QPS',
      'ACTIVE_PARTS',
      'REPLICA_STATUS',
      'MUTATION_MERGE',
    ]);
    expect(getMonitoringMetricDisplay('POD_CPU')).toMatchObject({
      text: 'Pod CPU',
      summary: 'Pod 维度 CPU 当前值',
      tone: 'neutral',
    });
    expect(getMonitoringMetricDisplay('POD_MEMORY').text).toBe('Pod Memory');
    expect(getMonitoringMetricDisplay('QUERY_QPS').text).toBe('查询 QPS');
    expect(getMonitoringMetricDisplay('ACTIVE_PARTS').text).toBe('Active Parts');
    expect(getMonitoringMetricDisplay('REPLICA_STATUS').text).toBe('副本状态');
    expect(getMonitoringMetricDisplay('MUTATION_MERGE').text).toBe(
      'Mutation / Merge',
    );
  });

  it('uses neutral machine-code fallback for unknown metrics', () => {
    expect(getMonitoringMetricDisplay('CUSTOM_METRIC')).toEqual({
      text: 'CUSTOM_METRIC',
      summary: 'CUSTOM_METRIC',
      tone: 'neutral',
    });
  });

  it('maps statuses and falls back safely for unknown statuses', () => {
    expect(getMonitoringStatusDisplay('OK')).toEqual({
      text: '指标完整',
      tone: 'success',
    });
    expect(getMonitoringStatusDisplay('DEGRADED')).toEqual({
      text: '系统表兜底',
      tone: 'warning',
    });
    expect(getMonitoringStatusDisplay('NO_DATA').text).toBe('暂无数据');
    expect(getMonitoringStatusDisplay('FAILED')).toEqual({
      text: '采集失败',
      tone: 'danger',
    });
    expect(getMonitoringStatusDisplay('DISABLED').text).toBe('未启用');
    expect(getMonitoringStatusDisplay('NOT_APPLICABLE').text).toBe('不适用');
    expect(getMonitoringStatusDisplay('SOMETHING_NEW')).toEqual({
      text: '状态未知',
      tone: 'neutral',
    });
  });

  it('maps sources and falls back safely for unknown sources', () => {
    expect(getMonitoringSourceDisplay('PROMETHEUS')).toEqual({
      text: 'Prometheus',
      tone: 'success',
    });
    expect(getMonitoringSourceDisplay('SYSTEM_TABLE_FALLBACK')).toEqual({
      text: '系统表兜底',
      tone: 'warning',
    });
    expect(getMonitoringSourceDisplay('COLLECTION_FAILED')).toEqual({
      text: '采集失败',
      tone: 'danger',
    });
    expect(getMonitoringSourceDisplay('NO_DATA_YET').text).toBe('暂无数据');
    expect(getMonitoringSourceDisplay('DISABLED').text).toBe('未启用');
    expect(getMonitoringSourceDisplay('NOT_APPLICABLE').text).toBe('不适用');
    expect(getMonitoringSourceDisplay('VENDOR_X')).toEqual({
      text: 'VENDOR_X',
      tone: 'neutral',
    });
  });

  it('maps reason codes and hides null reason', () => {
    expect(getMonitoringReasonText(null)).toBeNull();
    expect(getMonitoringReasonText(undefined)).toBeNull();
    expect(getMonitoringReasonText('MONITORING_DISABLED')).toBe('监控未启用');
    expect(getMonitoringReasonText('CLUSTER_NOT_RUNNING')).toBe('集群未运行');
    expect(getMonitoringReasonText('PROMETHEUS_UNAVAILABLE')).toBe(
      'Prometheus 不可用',
    );
    expect(getMonitoringReasonText('PROMETHEUS_ENDPOINT_INVALID_RESPONSE')).toBe(
      'Prometheus 响应不可解析',
    );
    expect(getMonitoringReasonText('PROMETHEUS_METRIC_INVALID_RESPONSE')).toBe(
      '指标响应不可解析',
    );
    expect(getMonitoringReasonText('PROMETHEUS_NO_SAMPLES')).toBe(
      'Prometheus 暂无样本',
    );
    expect(getMonitoringReasonText('SYSTEM_TABLE_NO_SAMPLES')).toBe(
      '系统表暂无样本',
    );
    expect(getMonitoringReasonText('SYSTEM_TABLE_COLLECTION_FAILED')).toBe(
      '系统表采集失败',
    );
    expect(getMonitoringReasonText('PARTIAL_REPLICA_COLLECTION')).toBe(
      '部分副本采集成功',
    );
    expect(getMonitoringReasonText('CREDENTIAL_UNAVAILABLE')).toBe('凭据不可用');
    expect(getMonitoringReasonText('REQUEST_BUDGET_EXCEEDED')).toBe(
      '采集预算耗尽',
    );
    expect(getMonitoringReasonText('VENDOR_REASON')).toBe('VENDOR_REASON');
  });

  it('formats metric values by unit without inventing missing values', () => {
    expect(formatMonitoringValue(0.42, 'cores')).toBe('420 m');
    expect(formatMonitoringValue(1.234, 'cores')).toBe('1.23 cores');
    expect(formatMonitoringValue(1_572_864, 'bytes')).toBe('1.5 MiB');
    expect(formatMonitoringValue(3.215, 'qps')).toBe('3.22 qps');
    expect(formatMonitoringValue(7, 'count')).toBe('7');
    expect(formatMonitoringValue(7.25, 'count')).toBe('7.25');
    expect(formatMonitoringValue(8.5, 'rows')).toBe('8.5 rows');
    expect(formatMonitoringValue(null, 'count')).toBe('-');
    expect(formatMonitoringValue(Number.NaN, 'qps')).toBe('-');
    expect(formatMonitoringValue(Number.POSITIVE_INFINITY, 'bytes')).toBe('-');
  });

  it('redacts sensitive labels through safeJsonDisplay without SQL-like over-redaction', () => {
    const privateKeyMarker = ['BEGIN', 'PRIVATE', 'KEY'].join(' ');

    expect(
      formatMonitoringLabels({
        pod: 'clickhouse-0',
        password: 'generated value',
        tokenRef: 'bearer value',
        kubeconfig_path: '/tmp/config',
        stackTrace: 'RuntimeException',
        note: `prefix ${privateKeyMarker} suffix`,
        table: 'system.replicas',
        query: 'select count() from system.parts',
        reason: 'PROMETHEUS_NO_SAMPLES',
      }),
    ).toEqual([
      { key: 'pod', value: 'clickhouse-0' },
      { key: 'password', value: '[已脱敏]' },
      { key: 'tokenRef', value: '[已脱敏]' },
      { key: 'kubeconfig_path', value: '[已脱敏]' },
      { key: 'stackTrace', value: '[已脱敏]' },
      { key: 'note', value: '[已脱敏]' },
      { key: 'table', value: 'system.replicas' },
      { key: 'query', value: 'select count() from system.parts' },
      { key: 'reason', value: 'PROMETHEUS_NO_SAMPLES' },
    ]);
  });

  it('adds NO_DATA fallback rows when the backend omits a fixed metric', () => {
    const merged = mergeMonitoringSummaryMetrics([
      {
        metric: 'POD_CPU',
        unit: 'cores',
        status: 'OK',
        source: 'PROMETHEUS',
        reasonCode: null,
        current: [],
      },
    ]);

    expect(merged).toHaveLength(6);
    expect(merged[0]?.metric).toBe('POD_CPU');
    expect(merged[1]).toMatchObject({
      metric: 'POD_MEMORY',
      unit: '',
      status: 'NO_DATA',
      source: 'NO_DATA_YET',
      reasonCode: 'PROMETHEUS_NO_SAMPLES',
      current: [],
    });
  });
});
