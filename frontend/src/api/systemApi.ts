import type { ApiClient } from './apiClient';
import { defaultApiClient } from './apiClient';
import type { ApiEnvelope, JsonValue } from './apiEnvelope';

export type SystemHealthPayload = {
  status: string;
  service: string;
  [key: string]: JsonValue;
};

export function getSystemHealth(
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<SystemHealthPayload>> {
  return client.get<SystemHealthPayload>('/api/system/health');
}
