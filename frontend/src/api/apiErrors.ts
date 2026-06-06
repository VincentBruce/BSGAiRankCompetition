import type { JsonValue } from './apiEnvelope';
import { isValidTid } from './apiTid';

export type ApiClientErrorKind =
  | 'BACKEND_ERROR'
  | 'NETWORK_ERROR'
  | 'INVALID_RESPONSE';

export interface ApiClientError {
  kind: ApiClientErrorKind;
  returnCode: string | null;
  tid: string | null;
  message: string;
  returnMessage: JsonValue;
}

export function createApiClientError(error: ApiClientError): ApiClientError {
  return {
    kind: error.kind,
    returnCode: error.returnCode,
    tid: error.tid,
    message: error.message,
    returnMessage: error.returnMessage,
  };
}

export function createBackendError(args: {
  returnCode: string;
  tid: string;
  returnMessage: JsonValue;
}): ApiClientError {
  return createApiClientError({
    kind: 'BACKEND_ERROR',
    returnCode: args.returnCode,
    tid: args.tid,
    message: extractSafeMessage(args.returnMessage) ?? '请求失败',
    returnMessage: args.returnMessage,
  });
}

export function createInvalidResponseError(tid: string | null): ApiClientError {
  return createApiClientError({
    kind: 'INVALID_RESPONSE',
    returnCode: null,
    tid,
    message: '后端响应格式无效',
    returnMessage: null,
  });
}

export function createNetworkError(): ApiClientError {
  return createApiClientError({
    kind: 'NETWORK_ERROR',
    returnCode: null,
    tid: null,
    message: '网络连接失败',
    returnMessage: null,
  });
}

export function isApiClientError(error: unknown): error is ApiClientError {
  if (error === null || typeof error !== 'object') {
    return false;
  }

  const candidate = error as Partial<ApiClientError>;
  return (
    (candidate.kind === 'BACKEND_ERROR' ||
      candidate.kind === 'NETWORK_ERROR' ||
      candidate.kind === 'INVALID_RESPONSE') &&
    (typeof candidate.returnCode === 'string' ||
      candidate.returnCode === null) &&
    (isValidTid(candidate.tid) || candidate.tid === null) &&
    typeof candidate.message === 'string' &&
    Object.hasOwn(candidate, 'returnMessage')
  );
}

export function extractSafeMessage(returnMessage: JsonValue): string | null {
  if (
    returnMessage !== null &&
    typeof returnMessage === 'object' &&
    !Array.isArray(returnMessage) &&
    typeof returnMessage.message === 'string'
  ) {
    return returnMessage.message;
  }

  return null;
}
