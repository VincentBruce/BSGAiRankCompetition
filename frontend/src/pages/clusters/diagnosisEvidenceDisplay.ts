import type { JsonValue } from '../../api/apiEnvelope';
import {
  formatSafeJsonValue,
  redactedDisplayToken,
} from '../tasks/safeJsonDisplay';

const jdbcPrefixPattern = /^\s*jdbc:/iu;
const privateKeyPattern = /BEGIN PRIVATE KEY/iu;
const sensitiveAssignmentPattern =
  /\b(?:password|secret|token|apikey|api_key)\s*=/iu;

export function formatDiagnosisEvidenceValue(
  value: JsonValue | undefined,
): string {
  return formatSafeJsonValue(
    value === undefined ? null : applyDiagnosisEvidenceGuard(value),
    { redactPlainText: true },
  );
}

function applyDiagnosisEvidenceGuard(value: JsonValue): JsonValue {
  if (typeof value === 'string') {
    return isSensitiveDiagnosisValue(value) ? redactedDisplayToken : value;
  }

  if (Array.isArray(value)) {
    return value.map((item) => applyDiagnosisEvidenceGuard(item));
  }

  if (value !== null && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value).map(([key, nestedValue]) => [
        key,
        applyDiagnosisEvidenceGuard(nestedValue),
      ]),
    );
  }

  return value;
}

function isSensitiveDiagnosisValue(value: string): boolean {
  const trimmed = value.trim();
  return (
    jdbcPrefixPattern.test(trimmed) ||
    privateKeyPattern.test(value) ||
    sensitiveAssignmentPattern.test(value)
  );
}
