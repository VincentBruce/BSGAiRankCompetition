import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { createApiClient } from './apiClient';
import type { ApiClientError } from './apiErrors';
import type { JsonValue } from './apiEnvelope';

const responseTid = 'tid-999-0123456789abcdef0123456789abcdef';

function envelope(returnMessage: JsonValue, returnCode = '0', tid = responseTid) {
  return {
    time: '2026-06-06 10:00:00',
    tid,
    returnMessage,
    returnCode,
  };
}

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', 'X-Tid': responseTid },
  });
}

function mockFetch(responseFactory: () => Response | Promise<Response>) {
  return vi.fn(
    async (
      _input: Parameters<typeof fetch>[0],
      _init?: Parameters<typeof fetch>[1],
    ): Promise<Response> => {
      void _input;
      void _init;
      return responseFactory();
    },
  );
}

function installDeterministicCrypto() {
  let byte = 1;

  vi.stubGlobal('crypto', {
    getRandomValues: <T extends ArrayBufferView>(array: T): T => {
      const bytes = new Uint8Array(
        array.buffer,
        array.byteOffset,
        array.byteLength,
      );
      bytes.fill(byte);
      byte += 1;
      return array;
    },
  });
}

describe('api client contract', () => {
  beforeEach(() => {
    installDeterministicCrypto();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('parses a successful envelope without stringifying returnMessage', async () => {
    const fetchImpl = mockFetch(() =>
      jsonResponse(envelope({ status: 'UP', service: 'clickhouse-ops-backend' })),
    );
    const client = createApiClient({ fetchImpl });

    const result = await client.get('/api/system/health');

    expect(result.returnCode).toBe('0');
    expect(result.tid).toBe(responseTid);
    expect(result.returnMessage).toEqual({
      status: 'UP',
      service: 'clickhouse-ops-backend',
    });
  });

  it.each([
    ['object', { ok: true }],
    ['array', ['a', 1, false]],
    ['string', 'ready'],
    ['number', 42],
    ['boolean', true],
    ['null', null],
  ] satisfies Array<[string, JsonValue]>)(
    'preserves %s returnMessage values',
    async (_label, returnMessage) => {
      const fetchImpl = mockFetch(() => jsonResponse(envelope(returnMessage)));
      const client = createApiClient({ fetchImpl });

      const result = await client.get('/api/system/health');

      expect(result.returnMessage).toEqual(returnMessage);
    },
  );

  it('turns non-zero returnCode into BACKEND_ERROR', async () => {
    const fetchImpl = mockFetch(() =>
      jsonResponse(envelope({ message: '参数校验错误' }, '-400001')),
    );
    const client = createApiClient({ fetchImpl });

    await expect(client.get('/api/system/health')).rejects.toMatchObject({
      kind: 'BACKEND_ERROR',
      returnCode: '-400001',
      tid: responseTid,
      message: '参数校验错误',
      returnMessage: { message: '参数校验错误' },
    } satisfies Partial<ApiClientError>);
  });

  it('uses a valid error envelope even when HTTP status is not 2xx', async () => {
    const fetchImpl = mockFetch(() =>
      jsonResponse(envelope({ message: 'Java 内部系统异常' }, '-620'), 500),
    );
    const client = createApiClient({ fetchImpl });

    await expect(client.get('/api/system/health')).rejects.toMatchObject({
      kind: 'BACKEND_ERROR',
      returnCode: '-620',
      tid: responseTid,
      message: 'Java 内部系统异常',
    } satisfies Partial<ApiClientError>);
  });

  it('turns fetch rejection into NETWORK_ERROR without exposing the exception', async () => {
    const fetchImpl = vi.fn(
      async (
        _input: Parameters<typeof fetch>[0],
        _init?: Parameters<typeof fetch>[1],
      ): Promise<Response> => {
        void _input;
        void _init;
        throw new TypeError('Failed to fetch with stack details');
      },
    );
    const client = createApiClient({ fetchImpl });

    await expect(client.get('/api/system/health')).rejects.toMatchObject({
      kind: 'NETWORK_ERROR',
      returnCode: null,
      tid: null,
      message: '网络连接失败',
      returnMessage: null,
    } satisfies Partial<ApiClientError>);
  });

  it('turns non JSON bodies into INVALID_RESPONSE and uses response header tid', async () => {
    const fetchImpl = mockFetch(
      () =>
        new Response('not-json', {
          status: 200,
          headers: { 'Content-Type': 'text/plain', 'X-Tid': responseTid },
        }),
    );
    const client = createApiClient({ fetchImpl });

    await expect(client.get('/api/system/health')).rejects.toMatchObject({
      kind: 'INVALID_RESPONSE',
      returnCode: null,
      tid: responseTid,
      message: '后端响应格式无效',
      returnMessage: null,
    } satisfies Partial<ApiClientError>);
  });

  it.each(['time', 'tid', 'returnMessage', 'returnCode'])(
    'turns an envelope missing %s into INVALID_RESPONSE',
    async (missingField) => {
      const body = envelope({ ok: true }) as Record<string, unknown>;
      delete body[missingField];
      const fetchImpl = mockFetch(() => jsonResponse(body));
      const client = createApiClient({ fetchImpl });

      await expect(client.get('/api/system/health')).rejects.toMatchObject({
        kind: 'INVALID_RESPONSE',
        returnCode: null,
        tid: responseTid,
        message: '后端响应格式无效',
      } satisfies Partial<ApiClientError>);
    },
  );

  it('sends a valid X-Tid request header', async () => {
    const fetchImpl = mockFetch(() => jsonResponse(envelope({ ok: true })));
    const client = createApiClient({ fetchImpl });

    await client.get('/api/system/health');

    const headers = new Headers(fetchImpl.mock.calls[0]?.[1]?.headers);
    expect(headers.get('X-Tid')).toMatch(/^tid-999-[0-9a-f]{32}$/);
  });

  it('generates a fresh tid for each request', async () => {
    const fetchImpl = mockFetch(() => jsonResponse(envelope({ ok: true })));
    const client = createApiClient({ fetchImpl });

    await client.get('/api/system/health');
    await client.get('/api/system/health');

    const firstHeaders = new Headers(fetchImpl.mock.calls[0]?.[1]?.headers);
    const secondHeaders = new Headers(fetchImpl.mock.calls[1]?.[1]?.headers);
    expect(firstHeaders.get('X-Tid')).toMatch(/^tid-999-[0-9a-f]{32}$/);
    expect(secondHeaders.get('X-Tid')).toMatch(/^tid-999-[0-9a-f]{32}$/);
    expect(secondHeaders.get('X-Tid')).not.toBe(firstHeaders.get('X-Tid'));
  });

  it('joins VITE_API_BASE_URL-style base URLs without duplicate slashes', async () => {
    const fetchImpl = mockFetch(() => jsonResponse(envelope({ ok: true })));
    const client = createApiClient({
      fetchImpl,
      baseUrl: 'https://control-plane.example.com/api/',
    });

    await client.get('/api/system/health');

    expect(fetchImpl.mock.calls[0]?.[0]).toBe(
      'https://control-plane.example.com/api/system/health',
    );
  });

  it('preserves query strings when joining an absolute base URL', async () => {
    const fetchImpl = mockFetch(() => jsonResponse(envelope({ ok: true })));
    const client = createApiClient({
      fetchImpl,
      baseUrl: 'https://control-plane.example.com/api/',
    });

    await client.get('/api/clusters/cluster-1/monitoring/summary?window=5m');

    expect(fetchImpl.mock.calls[0]?.[0]).toBe(
      'https://control-plane.example.com/api/clusters/cluster-1/monitoring/summary?window=5m',
    );
  });
});
