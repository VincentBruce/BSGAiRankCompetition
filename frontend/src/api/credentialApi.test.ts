import { describe, expect, it, vi } from 'vitest';

import type { ApiClient } from './apiClient';
import type { ApiEnvelope, JsonValue } from './apiEnvelope';
import {
  copyCredential,
  getCredential,
  listCredentialAudits,
  resetCredential,
  viewCredential,
} from './credentialApi';

function envelope<T extends JsonValue>(returnMessage: T): ApiEnvelope<T> {
  return {
    time: '2026-06-07 10:00:00',
    tid: 'tid-999-0123456789abcdef0123456789abcdef',
    returnCode: '0',
    returnMessage,
  };
}

function captureClient(returnMessage: JsonValue = {}): {
  client: ApiClient;
  get: ReturnType<typeof vi.fn>;
  request: ReturnType<typeof vi.fn>;
} {
  const get = vi.fn();
  const request = vi.fn();
  const clientGet: ApiClient['get'] = async <T extends JsonValue = JsonValue>(
    path: string,
  ) => {
    get(path);
    return envelope(returnMessage as T);
  };
  const clientRequest: ApiClient['request'] = async <
    T extends JsonValue = JsonValue,
  >(
    path: string,
    init?: RequestInit,
  ) => {
    request(path, init);
    return envelope(returnMessage as T);
  };

  return {
    get,
    request,
    client: {
      get: clientGet,
      request: clientRequest,
    },
  };
}

describe('credential api contract', () => {
  it('loads credential metadata through the 02.07 backend endpoint', async () => {
    const { client, get } = captureClient({
      clusterId: 'cluster-1',
      username: 'admin',
      status: 'ACTIVE',
      secretRef: {
        namespace: 'analytics-prod',
        name: 'ch-prod-credentials',
        key: 'password',
      },
      lastViewedAt: null,
      lastCopiedAt: null,
      lastResetAt: null,
    });

    const result = await getCredential('cluster/with space', client);

    expect(get).toHaveBeenCalledWith(
      '/api/clusters/cluster%2Fwith%20space/credential',
    );
    expect(result.returnMessage.secretRef.key).toBe('password');
  });

  it('posts view, copy, and reset without request bodies or content type', async () => {
    const { client, request } = captureClient({
      clusterId: 'cluster-1',
      username: 'admin',
      credentialStatus: 'ACTIVE',
      password: 'fake-runtime-password-for-api-test',
    });

    await viewCredential('cluster/with space', client);
    await copyCredential('cluster/with space', client);
    await resetCredential('cluster/with space', client);

    expect(request).toHaveBeenNthCalledWith(
      1,
      '/api/clusters/cluster%2Fwith%20space/credential/view',
      { method: 'POST' },
    );
    expect(request).toHaveBeenNthCalledWith(
      2,
      '/api/clusters/cluster%2Fwith%20space/credential/copy',
      { method: 'POST' },
    );
    expect(request).toHaveBeenNthCalledWith(
      3,
      '/api/clusters/cluster%2Fwith%20space/credential/reset',
      { method: 'POST' },
    );
    for (const call of request.mock.calls) {
      const init = call[1] as RequestInit;
      expect(init.body).toBeUndefined();
      expect(new Headers(init.headers).get('Content-Type')).toBeNull();
    }
  });

  it('loads credential audits through the backend endpoint in backend order', async () => {
    const { client, get } = captureClient({
      items: [
        {
          id: 'audit-1',
          action: 'VIEW',
          result: 'SUCCEEDED',
          actor: 'system-admin',
          message: null,
          createdAt: '2026-06-07 10:00:00',
        },
      ],
    });

    const result = await listCredentialAudits('cluster/with space', client);

    expect(get).toHaveBeenCalledWith(
      '/api/clusters/cluster%2Fwith%20space/credential/audits',
    );
    expect(result.returnMessage.items[0]?.action).toBe('VIEW');
  });

  it('propagates backend errors from the shared api client', async () => {
    const expectedError = new Error('backend rejected credential state');
    const client: ApiClient = {
      get: vi.fn(async () => {
        throw expectedError;
      }),
      request: vi.fn(async () => {
        throw expectedError;
      }),
    };

    await expect(getCredential('cluster-1', client)).rejects.toBe(expectedError);
    await expect(viewCredential('cluster-1', client)).rejects.toBe(expectedError);
    await expect(copyCredential('cluster-1', client)).rejects.toBe(expectedError);
    await expect(resetCredential('cluster-1', client)).rejects.toBe(expectedError);
    await expect(listCredentialAudits('cluster-1', client)).rejects.toBe(
      expectedError,
    );
  });

  it('keeps reset response as task handoff data without credential material', async () => {
    const { client } = captureClient({
      taskId: 'task-reset-1',
      type: 'CREDENTIAL_RESET',
      status: 'PENDING',
      accepted: true,
    });

    const result = await resetCredential('cluster-1', client);

    expect(result.returnMessage.taskId).toBe('task-reset-1');
    expect(JSON.stringify(result.returnMessage)).not.toMatch(
      /fake-runtime-password-for-api-test|Secret data|jdbc:/u,
    );
  });
});
