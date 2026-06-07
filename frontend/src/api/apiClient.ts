import {
  createBackendError,
  createInvalidResponseError,
  createNetworkError,
} from './apiErrors';
import type { ApiEnvelope, JsonValue } from './apiEnvelope';
import { parseApiEnvelope } from './apiEnvelope';
import { createTid, isValidTid } from './apiTid';

export interface ApiClient {
  get<T extends JsonValue = JsonValue>(
    path: string,
    init?: RequestInit,
  ): Promise<ApiEnvelope<T>>;
  request<T extends JsonValue = JsonValue>(
    path: string,
    init?: RequestInit,
  ): Promise<ApiEnvelope<T>>;
}

export interface ApiClientOptions {
  baseUrl?: string;
  fetchImpl?: typeof fetch;
}

export function createApiClient(options: ApiClientOptions = {}): ApiClient {
  const baseUrl = options.baseUrl ?? import.meta.env.VITE_API_BASE_URL ?? '';
  const fetchImpl = options.fetchImpl ?? fetch;

  async function request<T extends JsonValue = JsonValue>(
    path: string,
    init: RequestInit = {},
  ): Promise<ApiEnvelope<T>> {
    const requestTid = createTid();
    const headers = new Headers(init.headers);
    headers.set('X-Tid', requestTid);

    let response: Response;
    try {
      response = await fetchImpl(buildRequestUrl(baseUrl, path), {
        ...init,
        headers,
      });
    } catch {
      throw createNetworkError();
    }

    const headerTid = response.headers.get('X-Tid');
    let body: unknown;
    try {
      body = await response.json();
    } catch {
      throw createInvalidResponseError(isValidTid(headerTid) ? headerTid : null);
    }

    const parsed = parseApiEnvelope(body);
    if (parsed === null) {
      throw createInvalidResponseError(isValidTid(headerTid) ? headerTid : null);
    }

    if (parsed.returnCode !== '0') {
      throw createBackendError({
        returnCode: parsed.returnCode,
        tid: parsed.tid,
        returnMessage: parsed.returnMessage,
      });
    }

    return parsed as ApiEnvelope<T>;
  }

  return {
    get: (path, init) => request(path, { ...init, method: 'GET' }),
    request,
  };
}

export const defaultApiClient = createApiClient();

function buildRequestUrl(baseUrl: string, path: string): string {
  const normalizedPath = path.startsWith('/') ? path : `/${path}`;
  const trimmedBase = baseUrl.trim().replace(/\/+$/, '');

  if (trimmedBase.length === 0) {
    return normalizedPath;
  }

  if (/^https?:\/\//u.test(trimmedBase)) {
    const url = new URL(trimmedBase);
    const requestUrl = new URL(normalizedPath, 'http://request.local');
    url.pathname = joinUrlPath(url.pathname, requestUrl.pathname);
    url.search = requestUrl.search;
    url.hash = requestUrl.hash;
    return url.toString();
  }

  return joinUrlPath(trimmedBase, normalizedPath);
}

function joinUrlPath(basePath: string, path: string): string {
  const normalizedBase = basePath.replace(/\/+$/, '');
  const normalizedPath = path.startsWith('/') ? path : `/${path}`;

  if (normalizedBase.length === 0) {
    return normalizedPath;
  }

  if (normalizedPath === normalizedBase) {
    return normalizedBase;
  }

  if (normalizedPath.startsWith(`${normalizedBase}/`)) {
    return normalizedPath;
  }

  return `${normalizedBase}${normalizedPath}`.replace(/\/{2,}/gu, '/');
}
