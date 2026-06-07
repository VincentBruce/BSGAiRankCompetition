export interface RollingRestartSubmitBlockerArgs {
  lifecyclePhase: string;
  clickHouseReplicas: unknown;
  hasTaskHandoff: boolean;
  isSubmitting: boolean;
}

export function getRollingRestartPlanLines(
  clickHouseReplicas: unknown,
): string[] {
  if (!isSupportedRollingRestartReplicaCount(clickHouseReplicas)) {
    return ['-'];
  }

  return Array.from({ length: clickHouseReplicas }, (_, unitIndex) => (
    `Unit ${unitIndex}: 删除 Pod -> 等待 Unit Ready -> SQL 验证`
  ));
}

export function getRollingRestartSubmitBlocker({
  lifecyclePhase,
  clickHouseReplicas,
  hasTaskHandoff,
  isSubmitting,
}: RollingRestartSubmitBlockerArgs): string | null {
  if (isSubmitting) {
    return '提交中';
  }

  if (lifecyclePhase !== 'RUNNING') {
    return '集群未运行';
  }

  if (!isSupportedRollingRestartReplicaCount(clickHouseReplicas)) {
    return '仅支持 2 或 3 副本';
  }

  if (!hasTaskHandoff) {
    return '任务详情入口不可用';
  }

  return null;
}

export function isSupportedRollingRestartReplicaCount(
  value: unknown,
): value is 2 | 3 {
  return value === 2 || value === 3;
}
