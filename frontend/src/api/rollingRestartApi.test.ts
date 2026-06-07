import { describe, expect, it, vi } from 'vitest';

import { createApiClient } from './apiClient';
import { submitRollingRestart } from './rollingRestartApi';

const tid = 'tid-999-0123456789abcdef0123456789abcdef';

function jsonResponse(returnCode: string, returnMessage: unknown, status = 200) {
  return new Response(
    JSON.stringify({
      time: '2026-06-07 10:00:00',
      tid,
      returnCode,
      returnMessage,
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        'X-Tid': tid,
      },
      status,
    },
  );
}

describe('rolling restart api contract', () => {
  it('posts an encoded rolling restart request without body or content type', async () => {
    const fetchImpl = vi.fn(async () =>
      jsonResponse('0', {
        clusterId: 'cluster/with space',
        taskId: 'task-restart-1',
        type: 'ROLLING_RESTART',
        taskStatus: 'PENDING',
        unitCount: 2,
      }),
    );
    const client = createApiClient({ fetchImpl });

    await submitRollingRestart('cluster/with space', client);

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    const [input, init] = fetchImpl.mock.calls[0] as unknown as [
      RequestInfo | URL,
      RequestInit,
    ];
    expect(input).toBe(
      '/api/clusters/cluster%2Fwith%20space/rolling-restarts',
    );
    expect(init.method).toBe('POST');
    expect(init.body).toBeUndefined();
    expect(new Headers(init.headers).get('Content-Type')).toBeNull();
  });

  it('unwraps the backend success envelope including unitCount', async () => {
    const fetchImpl = vi.fn(async () =>
      jsonResponse('0', {
        clusterId: 'cluster-1',
        taskId: 'task-restart-1',
        type: 'ROLLING_RESTART',
        taskStatus: 'RUNNING',
        unitCount: 3,
        extra: { acceptedExistingActiveTask: true },
      }),
    );
    const client = createApiClient({ fetchImpl });

    const result = await submitRollingRestart('cluster-1', client);

    expect(result.returnMessage).toMatchObject({
      clusterId: 'cluster-1',
      taskId: 'task-restart-1',
      type: 'ROLLING_RESTART',
      taskStatus: 'RUNNING',
      unitCount: 3,
    });
  });

  it.each(['-404101', '-409107', '-409101', '-400001', '-620'])(
    'preserves known submit API error %s returnCode and tid',
    async (returnCode) => {
      const fetchImpl = vi.fn(async () =>
        jsonResponse(
          returnCode,
          { message: '滚动重启请求未被接受' },
          returnCode === '-620' ? 500 : 409,
        ),
      );
      const client = createApiClient({ fetchImpl });

      await expect(submitRollingRestart('cluster-1', client)).rejects.toMatchObject({
        kind: 'BACKEND_ERROR',
        returnCode,
        tid,
        message: '滚动重启请求未被接受',
      });
    },
  );
});
