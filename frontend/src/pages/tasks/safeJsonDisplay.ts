import type { JsonValue } from '../../api/apiEnvelope';

export const redactedDisplayToken = '[已脱敏]';

interface SafeJsonDisplayOptions {
  redactPlainText?: boolean;
}

const sensitiveKeyPattern = /password|secret|token|apikey|api_key|kubeconfig|stack/iu;
const privateKeyPattern = /BEGIN PRIVATE KEY/iu;
const jdbcUrlPattern = /\bjdbc:[^\s"']*/iu;
const sensitiveTermPattern =
  /password|secret|token|apikey|api_key|kubeconfig|stack|rawBody/iu;
const sensitiveAssignmentPattern =
  /\b(?:password|secret|token|apikey|api_key|kubeconfig)\s*[:=]/iu;
const sqlStatementPattern =
  /\b(?:select\s+(?:\*|[\w".(),\s]+)(?:\s+from\b)?|insert\s+into\b|update\s+[\w".]+\s+set\b|delete\s+from\b|create\s+(?:table|database|user)\b|drop\s+(?:table|database|user)\b|alter\s+(?:table|database)\b)/iu;

export function sanitizeJsonValue(
  value: JsonValue,
  options: SafeJsonDisplayOptions = {},
): JsonValue {
  if (typeof value === 'string') {
    return sanitizeJsonStringValue(value, options);
  }

  if (Array.isArray(value)) {
    return value.map((item) => sanitizeJsonValue(item, options));
  }

  if (value !== null && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value).map(([key, nestedValue]) => [
        key,
        sensitiveKeyPattern.test(key)
          ? redactedDisplayToken
          : sanitizeJsonValue(nestedValue, options),
      ]),
    );
  }

  return value;
}

export function sanitizePlainTextValue(value: string): string {
  return isSensitiveTextValue(value) ? redactedDisplayToken : value;
}

export function formatSafeJsonValue(
  value: JsonValue,
  options: SafeJsonDisplayOptions = {},
): string {
  if (value === null) {
    return '-';
  }

  const sanitized = sanitizeJsonValue(value, options);
  if (typeof sanitized === 'string') {
    return sanitized;
  }

  if (typeof sanitized === 'number' || typeof sanitized === 'boolean') {
    return String(sanitized);
  }

  return JSON.stringify(sanitized, null, 2);
}

function sanitizeJsonStringValue(
  value: string,
  options: SafeJsonDisplayOptions,
): string {
  if (privateKeyPattern.test(value)) {
    return redactedDisplayToken;
  }

  if (options.redactPlainText === true) {
    return sanitizePlainTextValue(value);
  }

  return value;
}

function isSensitiveTextValue(value: string): boolean {
  return (
    privateKeyPattern.test(value) ||
    jdbcUrlPattern.test(value) ||
    sensitiveTermPattern.test(value) ||
    sensitiveAssignmentPattern.test(value) ||
    sqlStatementPattern.test(value)
  );
}
