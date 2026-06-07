export interface ScaleUpSubmitBlockerArgs {
  lifecyclePhase: string;
  clickHouseReplicas: unknown;
  hasTaskHandoff: boolean;
  isSubmitting: boolean;
}

const scaleUpFlow =
  '流程: 扩容前检查 -> 写入 sentinel -> 提交 UnitSet 扩容 -> 等待 3 副本 Ready -> 验证新副本数据追平 -> 扩容后检查';

export function getScaleUpPlanPreview(clickHouseReplicas: unknown): string[] {
  if (clickHouseReplicas === 2) {
    return ['当前 ClickHouse 副本: 2', '目标 ClickHouse 副本: 3', scaleUpFlow];
  }

  if (clickHouseReplicas === 3) {
    return [
      '当前 ClickHouse 副本: 3',
      '目标 ClickHouse 副本: -',
      '状态: 已是目标副本数',
    ];
  }

  return ['当前 ClickHouse 副本: -', '目标 ClickHouse 副本: -', '状态: -'];
}

export function getScaleUpSubmitBlocker({
  lifecyclePhase,
  clickHouseReplicas,
  hasTaskHandoff,
  isSubmitting,
}: ScaleUpSubmitBlockerArgs): string | null {
  if (isSubmitting) {
    return '提交中';
  }

  if (lifecyclePhase !== 'RUNNING') {
    return '集群未运行';
  }

  if (clickHouseReplicas === 3) {
    return '已是 3 副本';
  }

  if (clickHouseReplicas !== 2) {
    return '仅支持 2 -> 3 扩容';
  }

  if (!hasTaskHandoff) {
    return '任务详情入口不可用';
  }

  return null;
}
