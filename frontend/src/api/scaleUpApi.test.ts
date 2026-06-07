import { describe, expect, it, vi } from 'vitest';

import { createApiClient } from './apiClient';
import { submitScaleUp } from './scaleUpApi';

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

describe('scale-up api contract', () => {
  it('posts an encoded scale-up request without body or content type', async () => {
    const fetchImpl = vi.fn(async () =>
      jsonResponse('0', {
        clusterId: 'cluster/with space',
        taskId: 'task-scale-up-1',
        type: 'SCALE_OUT',
        taskStatus: 'PENDING',
        fromReplicas: 2,
        targetReplicas: 3,
      }),
    );
    const client = createApiClient({ fetchImpl });

    await submitScaleUp('cluster/with space', client);

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    const [input, init] = fetchImpl.mock.calls[0] as unknown as [
      RequestInfo | URL,
      RequestInit,
    ];
    expect(input).toBe('/api/clusters/cluster%2Fwith%20space/scale-up');
    expect(init.method).toBe('POST');
    expect(init.body).toBeUndefined();
    expect(new Headers(init.headers).get('Content-Type')).toBeNull();
  });

  it('unwraps the backend success envelope including scale-up task facts', async () => {
    const fetchImpl = vi.fn(async () =>
      jsonResponse('0', {
        clusterId: 'cluster-1',
        taskId: 'task-scale-up-1',
        type: 'SCALE_OUT',
        taskStatus: 'RUNNING',
        fromReplicas: 2,
        targetReplicas: 3,
        extra: { acceptedExistingActiveTask: true },
      }),
    );
    const client = createApiClient({ fetchImpl });

    const result = await submitScaleUp('cluster-1', client);

    expect(result.returnMessage).toMatchObject({
      clusterId: 'cluster-1',
      taskId: 'task-scale-up-1',
      type: 'SCALE_OUT',
      taskStatus: 'RUNNING',
      fromReplicas: 2,
      targetReplicas: 3,
    });
  });

  it.each(['-404101', '-409108', '-409101', '-400001', '-620'])(
    'preserves known submit API error %s returnCode and tid',
    async (returnCode) => {
      const fetchImpl = vi.fn(async () =>
        jsonResponse(
          returnCode,
          { message: '扩容请求未被接受' },
          returnCode === '-620' ? 500 : 409,
        ),
      );
      const client = createApiClient({ fetchImpl });

      await expect(submitScaleUp('cluster-1', client)).rejects.toMatchObject({
        kind: 'BACKEND_ERROR',
        returnCode,
        tid,
        message: '扩容请求未被接受',
      });
    },
  );
});
