import type { JsonValue } from './apiEnvelope';

export type OperationTaskType =
  | 'CREATE'
  | 'DELETE'
  | 'HEALTH_DIAGNOSIS'
  | 'ROLLING_RESTART'
  | 'SCALE_OUT'
  | 'CREDENTIAL_RESET';

export type OperationTaskTypeFilter = OperationTaskType | '';

export type OperationTaskStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'TIMEOUT';

export type OperationTaskStatusFilter = OperationTaskStatus | '';

export type OperationTaskStepStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'SKIPPED'
  | 'TIMEOUT';

export interface TaskListQuery {
  clusterId?: string;
  type?: OperationTaskTypeFilter;
  status?: OperationTaskStatusFilter;
  page: number;
  size: 20;
}

export interface TaskListItemResponse {
  id: string;
  clusterId: string;
  clusterName: string | null;
  namespace: string | null;
  type: OperationTaskType | string;
  status: OperationTaskStatus | string;
  failureReason: string | null;
  deadline: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
  [key: string]: JsonValue;
}

export interface TaskListResponse {
  items: TaskListItemResponse[];
  page: number;
  size: number;
  total: number;
  [key: string]: JsonValue;
}

export interface TaskStepResponse {
  seq: number;
  stepCode: string;
  status: OperationTaskStepStatus | string;
  failureReason: string | null;
  target: string | null;
  result: JsonValue;
  startedAt: string | null;
  finishedAt: string | null;
  [key: string]: JsonValue;
}

export interface TaskDetailResponse extends TaskListItemResponse {
  steps: TaskStepResponse[];
}
