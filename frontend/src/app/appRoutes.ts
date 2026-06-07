export type AppRoute = 'clusters' | 'tasks' | 'reference';

export interface AppRouteDefinition {
  key: AppRoute;
  label: string;
  eyebrow: string;
}

export const appRoutes: AppRouteDefinition[] = [
  {
    key: 'clusters',
    label: '集群列表',
    eyebrow: 'Clusters',
  },
  {
    key: 'tasks',
    label: '任务中心',
    eyebrow: 'Tasks',
  },
  {
    key: 'reference',
    label: '信息来源',
    eyebrow: 'Reference',
  },
];
