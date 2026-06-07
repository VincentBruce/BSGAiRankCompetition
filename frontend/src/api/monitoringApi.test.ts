import { describe, expect, it, vi } from 'vitest';

import type { ApiClient } from './apiClient';
import type { ApiEnvelope, JsonValue } from './apiEnvelope';
import {
  getMonitoringSeries,
  getMonitoringSummary,
} from './monitoringApi';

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
} {
  const get = vi.fn();
  const clientGet: ApiClient['get'] = async <T extends JsonValue = JsonValue>(
    path: string,
  ) => {
    get(path);
    return envelope(returnMessage as T);
  };
  const clientRequest: ApiClient['request'] = async <
    T extends JsonValue = JsonValue,
  >() => envelope(returnMessage as T);

  return {
    get,
    client: {
      get: clientGet,
      request: clientRequest,
    },
  };
}

describe('monitoring api contract', () => {
  it('requests summary with encoded cluster id and default window', async () => {
    const { client, get } = captureClient({
      clusterId: 'cluster/with space',
      clusterName: 'ch-prod',
      window: '5m',
      generatedAt: '2026-06-07 10:00:00',
      metrics: [],
    });

    await getMonitoringSummary('cluster/with space', undefined, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.pathname).toBe(
      '/api/clusters/cluster%2Fwith%20space/monitoring/summary',
    );
    expect(url.searchParams.get('window')).toBe('5m');
  });

  it('requests summary with the selected window', async () => {
    const { client, get } = captureClient({
      clusterId: 'cluster-1',
      clusterName: 'ch-prod',
      window: '15m',
      generatedAt: '2026-06-07 10:00:00',
      metrics: [],
    });

    await getMonitoringSummary('cluster-1', { window: '15m' }, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.searchParams.get('window')).toBe('15m');
  });

  it('requests series with encoded cluster id and default range', async () => {
    const { client, get } = captureClient({
      clusterId: 'cluster/with space',
      clusterName: 'ch-prod',
      range: '1h',
      stepSeconds: 60,
      startAt: '2026-06-07 09:00:00',
      endAt: '2026-06-07 10:00:00',
      metrics: [],
    });

    await getMonitoringSeries('cluster/with space', undefined, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.pathname).toBe(
      '/api/clusters/cluster%2Fwith%20space/monitoring/series',
    );
    expect(url.searchParams.get('range')).toBe('1h');
  });

  it('requests series with the selected range', async () => {
    const { client, get } = captureClient({
      clusterId: 'cluster-1',
      clusterName: 'ch-prod',
      range: '6h',
      stepSeconds: 300,
      startAt: '2026-06-07 04:00:00',
      endAt: '2026-06-07 10:00:00',
      metrics: [],
    });

    await getMonitoringSeries('cluster-1', { range: '6h' }, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.searchParams.get('range')).toBe('6h');
  });

  it('returns the parsed envelope and propagates API client errors', async () => {
    const backendError = new Error('backend rejected request');
    const client: ApiClient = {
      get: vi.fn().mockRejectedValue(backendError),
      request: vi.fn(),
    };

    await expect(getMonitoringSummary('cluster-1', undefined, client)).rejects.toBe(
      backendError,
    );
    await expect(getMonitoringSeries('cluster-1', undefined, client)).rejects.toBe(
      backendError,
    );
  });
});
