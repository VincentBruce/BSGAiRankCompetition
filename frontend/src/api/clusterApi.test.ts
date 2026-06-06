import { describe, expect, it, vi } from 'vitest';

import type { ApiClient } from './apiClient';
import type { ApiEnvelope, JsonValue } from './apiEnvelope';
import {
  getCluster,
  getClusterEvents,
  getClusterResources,
  listClusters,
} from './clusterApi';

function envelope<T extends JsonValue>(returnMessage: T): ApiEnvelope<T> {
  return {
    time: '2026-06-06 10:00:00',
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

  return {
    get,
    client: {
      get: clientGet,
      request: vi.fn(),
    },
  };
}

describe('cluster api contract', () => {
  it('serializes list query with page and fixed size', async () => {
    const { client, get } = captureClient({ items: [], page: 2, size: 20, total: 0 });

    await listClusters({ page: 2, size: 20 }, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.pathname).toBe('/api/clusters');
    expect(url.searchParams.get('page')).toBe('2');
    expect(url.searchParams.get('size')).toBe('20');
  });

  it('does not send empty keyword or empty phase', async () => {
    const { client, get } = captureClient({ items: [], page: 1, size: 20, total: 0 });

    await listClusters({ keyword: '', phase: '', page: 1, size: 20 }, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.searchParams.has('keyword')).toBe(false);
    expect(url.searchParams.has('phase')).toBe(false);
  });

  it('sends keyword and phase only after the caller requests them', async () => {
    const { client, get } = captureClient({ items: [], page: 1, size: 20, total: 0 });

    await listClusters(
      { keyword: 'analytics prod', phase: 'RUNNING', page: 1, size: 20 },
      client,
    );

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.searchParams.get('keyword')).toBe('analytics prod');
    expect(url.searchParams.get('phase')).toBe('RUNNING');
  });

  it('clamps list page to one', async () => {
    const { client, get } = captureClient({ items: [], page: 1, size: 20, total: 0 });

    await listClusters({ page: 0, size: 20 }, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.searchParams.get('page')).toBe('1');
  });

  it('encodes detail and resources cluster ids in the path', async () => {
    const { client, get } = captureClient({});

    await getCluster('cluster/with space', client);
    await getClusterResources('cluster/with space', client);

    expect(get.mock.calls[0]?.[0]).toBe('/api/clusters/cluster%2Fwith%20space');
    expect(get.mock.calls[1]?.[0]).toBe(
      '/api/clusters/cluster%2Fwith%20space/resources',
    );
  });

  it('requests cluster events with limit 50 by default', async () => {
    const { client, get } = captureClient({ clusterId: 'c1', items: [], limit: 50 });

    await getClusterEvents('cluster/one', 50, client);

    const url = new URL(get.mock.calls[0]?.[0], 'http://localhost');
    expect(url.pathname).toBe('/api/clusters/cluster%2Fone/events');
    expect(url.searchParams.get('limit')).toBe('50');
  });
});
