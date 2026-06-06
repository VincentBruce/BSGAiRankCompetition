export type JsonValue =
  | null
  | string
  | number
  | boolean
  | JsonValue[]
  | { [key: string]: JsonValue };

export interface ApiEnvelope<T extends JsonValue = JsonValue> {
  time: string;
  tid: string;
  returnMessage: T;
  returnCode: string;
}

export function isJsonValue(value: unknown): value is JsonValue {
  if (value === null) {
    return true;
  }

  const valueType = typeof value;
  if (
    valueType === 'string' ||
    valueType === 'number' ||
    valueType === 'boolean'
  ) {
    return true;
  }

  if (Array.isArray(value)) {
    return value.every((item) => isJsonValue(item));
  }

  if (valueType === 'object') {
    return Object.values(value as Record<string, unknown>).every((item) =>
      isJsonValue(item),
    );
  }

  return false;
}

export function parseApiEnvelope(value: unknown): ApiEnvelope | null {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) {
    return null;
  }

  const candidate = value as Record<string, unknown>;
  if (
    typeof candidate.time !== 'string' ||
    typeof candidate.tid !== 'string' ||
    typeof candidate.returnCode !== 'string' ||
    !Object.hasOwn(candidate, 'returnMessage') ||
    !isJsonValue(candidate.returnMessage)
  ) {
    return null;
  }

  return {
    time: candidate.time,
    tid: candidate.tid,
    returnMessage: candidate.returnMessage,
    returnCode: candidate.returnCode,
  };
}
