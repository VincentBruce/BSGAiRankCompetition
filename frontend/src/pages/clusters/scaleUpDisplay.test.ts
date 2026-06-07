import { describe, expect, it } from 'vitest';

import {
  getScaleUpPlanPreview,
  getScaleUpSubmitBlocker,
} from './scaleUpDisplay';

describe('scale-up display contract', () => {
  it('builds the fixed 2 to 3 replica plan preview', () => {
    expect(getScaleUpPlanPreview(2)).toEqual([
      '当前 ClickHouse 副本: 2',
      '目标 ClickHouse 副本: 3',
      '流程: 扩容前检查 -> 写入 sentinel -> 提交 UnitSet 扩容 -> 等待 3 副本 Ready -> 验证新副本数据追平 -> 扩容后检查',
    ]);
  });

  it('builds the already-at-target plan preview for 3 replicas', () => {
    expect(getScaleUpPlanPreview(3)).toEqual([
      '当前 ClickHouse 副本: 3',
      '目标 ClickHouse 副本: -',
      '状态: 已是目标副本数',
    ]);
  });

  it.each([undefined, null, Number.NaN, 1, 4, '2'])(
    'renders dash for missing or invalid replica count %s',
    (clickHouseReplicas) => {
      expect(getScaleUpPlanPreview(clickHouseReplicas)).toEqual([
        '当前 ClickHouse 副本: -',
        '目标 ClickHouse 副本: -',
        '状态: -',
      ]);
    },
  );

  it('disables submit when replica count is invalid', () => {
    expect(
      getScaleUpSubmitBlocker({
        lifecyclePhase: 'RUNNING',
        clickHouseReplicas: 4,
        hasTaskHandoff: true,
        isSubmitting: false,
      }),
    ).toBe('仅支持 2 -> 3 扩容');
  });

  it('maps the already-at-target disabled reason before generic invalid replicas', () => {
    expect(
      getScaleUpSubmitBlocker({
        lifecyclePhase: 'RUNNING',
        clickHouseReplicas: 3,
        hasTaskHandoff: true,
        isSubmitting: false,
      }),
    ).toBe('已是 3 副本');
  });

  it.each([
    {
      args: {
        lifecyclePhase: 'STOPPED',
        clickHouseReplicas: 3,
        hasTaskHandoff: false,
        isSubmitting: true,
      },
      expected: '提交中',
    },
    {
      args: {
        lifecyclePhase: 'STOPPED',
        clickHouseReplicas: 3,
        hasTaskHandoff: false,
        isSubmitting: false,
      },
      expected: '集群未运行',
    },
    {
      args: {
        lifecyclePhase: 'RUNNING',
        clickHouseReplicas: 3,
        hasTaskHandoff: false,
        isSubmitting: false,
      },
      expected: '已是 3 副本',
    },
    {
      args: {
        lifecyclePhase: 'RUNNING',
        clickHouseReplicas: 2,
        hasTaskHandoff: false,
        isSubmitting: false,
      },
      expected: '任务详情入口不可用',
    },
  ])(
    'resolves disabled reason in isSubmitting -> lifecycle -> replica state -> task handoff order',
    ({ args, expected }) => {
      expect(getScaleUpSubmitBlocker(args)).toBe(expected);
    },
  );
});
