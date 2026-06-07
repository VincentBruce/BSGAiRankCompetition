import type { ApiClient } from './apiClient';
import { defaultApiClient } from './apiClient';
import type { ApiEnvelope } from './apiEnvelope';
import type {
  TaskDetailResponse,
  TaskListQuery,
  TaskListResponse,
} from './taskTypes';

export function listTasks(
  query: TaskListQuery,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<TaskListResponse>> {
  const params = new URLSearchParams();
  params.set('page', String(Math.max(1, query.page)));
  params.set('size', '20');

  const clusterId = query.clusterId?.trim() ?? '';
  if (clusterId.length > 0) {
    params.set('clusterId', clusterId);
  }

  if (query.type !== undefined && query.type !== '') {
    params.set('type', query.type);
  }

  if (query.status !== undefined && query.status !== '') {
    params.set('status', query.status);
  }

  return client.get<TaskListResponse>(`/api/tasks?${params.toString()}`);
}

export function getTask(
  taskId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<TaskDetailResponse>> {
  return client.get<TaskDetailResponse>(`/api/tasks/${encodePathSegment(taskId)}`);
}

function encodePathSegment(value: string): string {
  return encodeURIComponent(value);
}
