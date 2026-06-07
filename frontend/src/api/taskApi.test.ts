import { describe, expect, it, vi } from 'vitest';

import type { ApiClient } from './apiClient';
import { getTask, listTasks } from './taskApi';
import type { TaskDetailResponse, TaskListResponse } from './taskTypes';

function apiClient(): ApiClient {
  return {
    get: vi.fn(),
    request: vi.fn(),
  };
}

function envelope<T>(returnMessage: T) {
  return {
    time: '2026-06-07 10:00:00',
    tid: 'tid-999-0123456789abcdef0123456789abcdef',
    returnCode: '0',
    returnMessage,
  };
}

describe('taskApi', () => {
  it('serializes task list query with page and fixed size', async () => {
    const client = apiClient();
    vi.mocked(client.get).mockResolvedValue(
      envelope<TaskListResponse>({ items: [], page: 2, size: 20, total: 0 }),
    );

    await listTasks(
      {
        clusterId: 'cluster-1',
        type: 'CREATE',
        status: 'RUNNING',
        page: 2,
        size: 20,
      },
      client,
    );

    const path = vi.mocked(client.get).mock.calls[0][0];
    expect(path).toMatch(/^\/api\/tasks\?/u);
    const params = new URLSearchParams(path.split('?')[1]);
    expect(params.get('page')).toBe('2');
    expect(params.get('size')).toBe('20');
    expect(params.get('clusterId')).toBe('cluster-1');
    expect(params.get('type')).toBe('CREATE');
    expect(params.get('status')).toBe('RUNNING');
  });

  it('omits empty optional filters and clamps page to one', async () => {
    const client = apiClient();
    vi.mocked(client.get).mockResolvedValue(
      envelope<TaskListResponse>({ items: [], page: 1, size: 20, total: 0 }),
    );

    await listTasks(
      {
        clusterId: '',
        type: '',
        status: '',
        page: 0,
        size: 20,
      },
      client,
    );

    const path = vi.mocked(client.get).mock.calls[0][0];
    const params = new URLSearchParams(path.split('?')[1]);
    expect(params.get('page')).toBe('1');
    expect(params.get('size')).toBe('20');
    expect(params.has('clusterId')).toBe(false);
    expect(params.has('type')).toBe(false);
    expect(params.has('status')).toBe(false);
  });

  it('path-encodes task id for detail requests', async () => {
    const client = apiClient();
    vi.mocked(client.get).mockResolvedValue(
      envelope<TaskDetailResponse>({
        id: 'task/with space',
        clusterId: 'cluster-1',
        clusterName: 'ch-prod',
        namespace: 'analytics',
        type: 'CREATE',
        status: 'SUCCEEDED',
        failureReason: null,
        deadline: null,
        startedAt: null,
        finishedAt: null,
        createdAt: '2026-06-07 10:00:00',
        steps: [],
      }),
    );

    await getTask('task/with space', client);

    expect(vi.mocked(client.get)).toHaveBeenCalledWith(
      '/api/tasks/task%2Fwith%20space',
    );
  });

  it('keeps step result as native JSON data', async () => {
    const client = apiClient();
    const result = {
      nested: [{ ready: true }],
      count: 2,
    };
    vi.mocked(client.get).mockResolvedValue(
      envelope<TaskDetailResponse>({
        id: 'task-1',
        clusterId: 'cluster-1',
        clusterName: 'ch-prod',
        namespace: 'analytics',
        type: 'CREATE',
        status: 'SUCCEEDED',
        failureReason: null,
        deadline: null,
        startedAt: null,
        finishedAt: null,
        createdAt: '2026-06-07 10:00:00',
        steps: [
          {
            seq: 1,
            stepCode: 'CREATE_KEEPER_UNITSET',
            status: 'SUCCEEDED',
            failureReason: null,
            target: 'keeper',
            result,
            startedAt: null,
            finishedAt: null,
          },
        ],
      }),
    );

    const response = await getTask('task-1', client);

    expect(response.returnMessage.steps[0].result).toEqual(result);
  });
});
