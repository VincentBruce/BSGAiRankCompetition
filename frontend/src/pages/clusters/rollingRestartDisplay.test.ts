import { describe, expect, it } from 'vitest';

import {
  getRollingRestartPlanLines,
  getRollingRestartSubmitBlocker,
} from './rollingRestartDisplay';

describe('rolling restart display contract', () => {
  it('builds the two replica plan in Unit order', () => {
    expect(getRollingRestartPlanLines(2)).toEqual([
      'Unit 0: 删除 Pod -> 等待 Unit Ready -> SQL 验证',
      'Unit 1: 删除 Pod -> 等待 Unit Ready -> SQL 验证',
    ]);
  });

  it('builds the three replica plan in Unit order', () => {
    expect(getRollingRestartPlanLines(3)).toEqual([
      'Unit 0: 删除 Pod -> 等待 Unit Ready -> SQL 验证',
      'Unit 1: 删除 Pod -> 等待 Unit Ready -> SQL 验证',
      'Unit 2: 删除 Pod -> 等待 Unit Ready -> SQL 验证',
    ]);
  });

  it.each([undefined, null, Number.NaN, 1, 4, '2'])(
    'renders dash for missing or invalid replica count %s',
    (clickHouseReplicas) => {
      expect(getRollingRestartPlanLines(clickHouseReplicas)).toEqual(['-']);
    },
  );

  it('disables submit when replica count is invalid', () => {
    expect(
      getRollingRestartSubmitBlocker({
        lifecyclePhase: 'RUNNING',
        clickHouseReplicas: 4,
        hasTaskHandoff: true,
        isSubmitting: false,
      }),
    ).toBe('仅支持 2 或 3 副本');
  });
});
