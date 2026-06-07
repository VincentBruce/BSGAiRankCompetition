import { describe, expect, it, vi } from 'vitest';

import type { ApiClient } from './apiClient';
import type { ApiEnvelope, JsonValue } from './apiEnvelope';
import {
  getDiagnosis,
  listClusterDiagnoses,
  submitDiagnosis,
} from './diagnosisApi';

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

describe('diagnosis api contract', () => {
  it('submits diagnosis through an encoded POST request without body or content type', async () => {
    const { client, request } = captureClient({
      diagnosisId: 'diag-1',
      taskId: 'task-diagnosis-1',
      status: 'PENDING',
    });

    await submitDiagnosis('cluster/with space', client);

    expect(request).toHaveBeenCalledWith(
      '/api/clusters/cluster%2Fwith%20space/diagnoses',
      expect.objectContaining({ method: 'POST' }),
    );
    const init = request.mock.calls[0]?.[1] as RequestInit;
    expect(init.body).toBeUndefined();
    expect(new Headers(init.headers).get('Content-Type')).toBeNull();
  });

  it('lists cluster diagnoses with page and fixed size', async () => {
    const { client, get } = captureClient({
      items: [],
      page: 1,
      size: 20,
      total: 0,
    });

    await listClusterDiagnoses('cluster/one', { page: 0, size: 20 }, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.pathname).toBe('/api/clusters/cluster%2Fone/diagnoses');
    expect(url.searchParams.get('page')).toBe('1');
    expect(url.searchParams.get('size')).toBe('20');
  });

  it('gets diagnosis detail through an encoded id path', async () => {
    const { client, get } = captureClient({
      id: 'diag/one',
      clusterId: 'cluster-1',
      taskId: 'task-1',
      status: 'SUCCEEDED',
      verdict: 'PASS',
      summary: { pass: 6, warn: 0, fail: 0 },
      items: [],
      startedAt: null,
      finishedAt: null,
      createdAt: '2026-06-07 10:00:00',
    });

    await getDiagnosis('diag/one', client);

    expect(get).toHaveBeenCalledWith('/api/diagnoses/diag%2Fone');
  });

  it('returns the backend submit response as the task handoff contract', async () => {
    const { client } = captureClient({
      diagnosisId: 'diag-1',
      taskId: 'task-diagnosis-1',
      status: 'PENDING',
      extra: { accepted: true },
    });

    const result = await submitDiagnosis('cluster-1', client);

    expect(result.returnMessage.diagnosisId).toBe('diag-1');
    expect(result.returnMessage.taskId).toBe('task-diagnosis-1');
    expect(result.returnMessage.status).toBe('PENDING');
  });
});
