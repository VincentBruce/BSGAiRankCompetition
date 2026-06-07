import type {
  ClusterDetailResponse,
  ClusterListItemResponse,
  DeleteClusterTarget,
} from '../../api/clusterTypes';

const deleteLabelByLifecycle = new Map<string, string>([
  ['RUNNING', '删除'],
  ['CREATE_FAILED', '删除残留'],
  ['DELETE_FAILED', '继续删除'],
]);

export function canDeleteCluster(lifecyclePhase: string | null | undefined): boolean {
  return deleteLabelByLifecycle.has(lifecyclePhase ?? '');
}

export function getDeleteClusterActionLabel(
  lifecyclePhase: string | null | undefined,
): string | null {
  return deleteLabelByLifecycle.get(lifecyclePhase ?? '') ?? null;
}

export function toDeleteTargetFromListItem(
  cluster: ClusterListItemResponse,
): DeleteClusterTarget {
  return {
    id: cluster.id,
    name: cluster.name,
    namespace: cluster.namespace,
    lifecyclePhase: cluster.lifecyclePhase,
    clickHouseReplicas: cluster.clickHouseReplicas,
    keeperReplicas: cluster.keeperReplicas,
  };
}

export function toDeleteTargetFromDetail(
  detail: ClusterDetailResponse,
): DeleteClusterTarget {
  return {
    id: detail.id,
    name: detail.name,
    namespace: detail.namespace,
    lifecyclePhase: detail.lifecyclePhase,
    clickHouseReplicas: detail.spec.clickHouseReplicas,
    keeperReplicas: detail.spec.keeperReplicas,
  };
}
