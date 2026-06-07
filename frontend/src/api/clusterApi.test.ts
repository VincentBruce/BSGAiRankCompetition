import { describe, expect, it, vi } from 'vitest';

import type { ApiClient } from './apiClient';
import type { ApiEnvelope, JsonValue } from './apiEnvelope';
import * as clusterApi from './clusterApi';
import {
  deleteCluster,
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

type CreateClusterFn = (
  request: {
    name: string;
    namespace: string;
    clickHouseReplicas: 2 | 3;
    clickHouseCpu: string;
    clickHouseMemory: string;
    clickHouseDiskSize: string;
    storageClass?: string;
    monitoringEnabled: boolean;
  },
  client?: ApiClient,
) => Promise<
  ApiEnvelope<{
    clusterId: string;
    taskId: string;
    taskStatus: string;
    [key: string]: JsonValue;
  }>
>;

function requireCreateCluster(): CreateClusterFn {
  const createCluster = (clusterApi as { createCluster?: CreateClusterFn })
    .createCluster;
  expect(createCluster).toEqual(expect.any(Function));
  return createCluster as CreateClusterFn;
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

  it('posts a trimmed create cluster JSON body without forbidden fields', async () => {
    const { client, request } = captureClient({
      clusterId: 'cluster-1',
      taskId: 'task-create-1',
      taskStatus: 'RUNNING',
    });

    await requireCreateCluster()(
      {
        name: ' ch-audit-lake ',
        namespace: ' audit-prod ',
        clickHouseReplicas: 2,
        clickHouseCpu: ' 4 ',
        clickHouseMemory: ' 16Gi ',
        clickHouseDiskSize: ' 500Gi ',
        storageClass: ' ',
        monitoringEnabled: true,
      },
      client,
    );

    expect(request).toHaveBeenCalledWith(
      '/api/clusters',
      expect.objectContaining({ method: 'POST' }),
    );
    const init = request.mock.calls[0]?.[1] as RequestInit;
    expect(new Headers(init.headers).get('Content-Type')).toBe('application/json');
    expect(JSON.parse(String(init.body))).toEqual({
      name: 'ch-audit-lake',
      namespace: 'audit-prod',
      clickHouseReplicas: 2,
      clickHouseCpu: '4',
      clickHouseMemory: '16Gi',
      clickHouseDiskSize: '500Gi',
      monitoringEnabled: true,
    });
    expect(String(init.body)).not.toMatch(
      /clusterId|clickHouseVersion|keeperReplicas|password|manifest|labels|annotations/u,
    );
  });

  it('sends storageClass only when present and keeps monitoringEnabled explicit', async () => {
    const { client, request } = captureClient({
      clusterId: 'cluster-1',
      taskId: 'task-create-1',
      taskStatus: 'PENDING',
    });

    await requireCreateCluster()(
      {
        name: 'ch-audit-lake',
        namespace: 'audit-prod',
        clickHouseReplicas: 3,
        clickHouseCpu: '4',
        clickHouseMemory: '16Gi',
        clickHouseDiskSize: '500Gi',
        storageClass: ' fast-ssd-retain ',
        monitoringEnabled: false,
      },
      client,
    );

    const init = request.mock.calls[0]?.[1] as RequestInit;
    expect(JSON.parse(String(init.body))).toMatchObject({
      storageClass: 'fast-ssd-retain',
      monitoringEnabled: false,
    });
  });

  it('returns the backend create response as the task handoff contract', async () => {
    const { client } = captureClient({
      clusterId: 'cluster-1',
      taskId: 'task-create-1',
      taskStatus: 'PENDING',
      extra: { accepted: true },
    });

    const result = await requireCreateCluster()(
      {
        name: 'ch-audit-lake',
        namespace: 'audit-prod',
        clickHouseReplicas: 2,
        clickHouseCpu: '4',
        clickHouseMemory: '16Gi',
        clickHouseDiskSize: '500Gi',
        monitoringEnabled: true,
      },
      client,
    );

    expect(result.returnMessage.clusterId).toBe('cluster-1');
    expect(result.returnMessage.taskId).toBe('task-create-1');
    expect(result.returnMessage.taskStatus).toBe('PENDING');
  });

  it('deletes a cluster through an encoded DELETE request without body or content type', async () => {
    const { client, request } = captureClient({
      clusterId: 'cluster/with space',
      taskId: 'task-delete-1',
      taskStatus: 'RUNNING',
    });

    await deleteCluster('cluster/with space', client);

    expect(request).toHaveBeenCalledWith(
      '/api/clusters/cluster%2Fwith%20space',
      expect.objectContaining({ method: 'DELETE' }),
    );
    const init = request.mock.calls[0]?.[1] as RequestInit;
    expect(init.body).toBeUndefined();
    expect(new Headers(init.headers).get('Content-Type')).toBeNull();
  });

  it('returns the backend delete response as the task handoff contract', async () => {
    const { client } = captureClient({
      clusterId: 'cluster-1',
      taskId: 'task-delete-1',
      taskStatus: 'PENDING',
      extra: { accepted: true },
    });

    const result = await deleteCluster('cluster-1', client);

    expect(result.returnMessage.clusterId).toBe('cluster-1');
    expect(result.returnMessage.taskId).toBe('task-delete-1');
    expect(result.returnMessage.taskStatus).toBe('PENDING');
    expect(JSON.stringify(result.returnMessage)).not.toMatch(
      /password|Secret data|manifest|task params/iu,
    );
  });
});
