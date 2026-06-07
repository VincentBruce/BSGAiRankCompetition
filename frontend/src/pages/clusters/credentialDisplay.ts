import type { JsonValue } from '../../api/apiEnvelope';
import { redactedDisplayToken } from '../tasks/safeJsonDisplay';

export interface CredentialStatusDisplay {
  text: string;
  tone: 'success' | 'running' | 'danger' | 'neutral';
  allowsCredentialAction: boolean;
}

export interface CredentialResultDisplay {
  text: string;
  tone: 'success' | 'danger' | 'neutral';
}

const credentialStatusDisplay = new Map<string, CredentialStatusDisplay>([
  [
    'ACTIVE',
    { text: '可用', tone: 'success', allowsCredentialAction: true },
  ],
  [
    'RESETTING',
    { text: '重置中', tone: 'running', allowsCredentialAction: false },
  ],
  [
    'OUT_OF_SYNC',
    { text: '凭据不同步', tone: 'danger', allowsCredentialAction: false },
  ],
]);

const auditActionText = new Map<string, string>([
  ['VIEW', '临时查看'],
  ['COPY', '复制'],
  ['RESET_REQUESTED', '发起重置'],
  ['RESET_SUCCEEDED', '重置成功'],
  ['RESET_FAILED', '重置失败'],
  ['RESET_OUT_OF_SYNC', '重置后不同步'],
]);

const auditResultDisplay = new Map<string, CredentialResultDisplay>([
  ['SUCCEEDED', { text: '成功', tone: 'success' }],
  ['FAILED', { text: '失败', tone: 'danger' }],
]);

const sensitivePlainTextPattern =
  /password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY|jdbc:/iu;
const sensitiveJsonKeyPattern =
  /password|secret|token|apikey|api_key|kubeconfig|stack|rawBody/iu;

export function getCredentialStatusDisplay(
  status: string | null | undefined,
): CredentialStatusDisplay {
  if (status !== null && status !== undefined) {
    const display = credentialStatusDisplay.get(status);
    if (display !== undefined) {
      return display;
    }
  }

  return {
    text: '未知凭据状态',
    tone: 'neutral',
    allowsCredentialAction: false,
  };
}

export function getAuditActionText(action: string | null | undefined): string {
  if (action === null || action === undefined) {
    return '-';
  }

  return auditActionText.get(action) ?? action;
}

export function getAuditResultDisplay(
  result: string | null | undefined,
): CredentialResultDisplay {
  if (result === null || result === undefined) {
    return { text: '-', tone: 'neutral' };
  }

  return auditResultDisplay.get(result) ?? { text: result, tone: 'neutral' };
}

export function displayCredentialTime(value: string | null | undefined): string {
  return value ?? '-';
}

export function displaySecretRefKey(value: string | null | undefined): string {
  return value ?? '-';
}

export function sanitizeCredentialPlainText(
  value: string | null | undefined,
): string {
  if (value === null || value === undefined) {
    return '-';
  }

  return sensitivePlainTextPattern.test(value) ? redactedDisplayToken : value;
}

export function sanitizeCredentialJsonValue(value: JsonValue): JsonValue {
  if (typeof value === 'string') {
    return sanitizeCredentialPlainText(value);
  }

  if (Array.isArray(value)) {
    return value.map((item) => sanitizeCredentialJsonValue(item));
  }

  if (value !== null && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value).map(([key, nestedValue]) => [
        key,
        sensitiveJsonKeyPattern.test(key)
          ? redactedDisplayToken
          : sanitizeCredentialJsonValue(nestedValue),
      ]),
    );
  }

  return value;
}
