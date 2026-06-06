import type { ComponentType } from 'react';

import { ReferencePlaceholder } from '../pages/ReferencePlaceholder';
import { TaskCenterPlaceholder } from '../pages/TaskCenterPlaceholder';
import { ClustersPage } from '../pages/clusters/ClustersPage';

export type AppRoute = 'clusters' | 'tasks' | 'reference';

export interface AppRouteDefinition {
  key: AppRoute;
  label: string;
  eyebrow: string;
  component: ComponentType;
}

export const appRoutes: AppRouteDefinition[] = [
  {
    key: 'clusters',
    label: '集群列表',
    eyebrow: 'Clusters',
    component: ClustersPage,
  },
  {
    key: 'tasks',
    label: '任务中心',
    eyebrow: 'Tasks',
    component: TaskCenterPlaceholder,
  },
  {
    key: 'reference',
    label: '信息来源',
    eyebrow: 'Reference',
    component: ReferencePlaceholder,
  },
];
