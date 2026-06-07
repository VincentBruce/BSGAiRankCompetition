import type { JsonValue } from '../../api/apiEnvelope';

export const redactedDisplayToken = '[已脱敏]';

const sensitiveKeyPattern = /password|secret|token|apikey|api_key|kubeconfig|stack/iu;
const privateKeyPattern = /BEGIN PRIVATE KEY/iu;

export function sanitizeJsonValue(value: JsonValue): JsonValue {
  if (typeof value === 'string') {
    return privateKeyPattern.test(value) ? redactedDisplayToken : value;
  }

  if (Array.isArray(value)) {
    return value.map((item) => sanitizeJsonValue(item));
  }

  if (value !== null && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value).map(([key, nestedValue]) => [
        key,
        sensitiveKeyPattern.test(key)
          ? redactedDisplayToken
          : sanitizeJsonValue(nestedValue),
      ]),
    );
  }

  return value;
}

export function formatSafeJsonValue(value: JsonValue): string {
  if (value === null) {
    return '-';
  }

  const sanitized = sanitizeJsonValue(value);
  if (typeof sanitized === 'string') {
    return sanitized;
  }

  if (typeof sanitized === 'number' || typeof sanitized === 'boolean') {
    return String(sanitized);
  }

  return JSON.stringify(sanitized, null, 2);
}
