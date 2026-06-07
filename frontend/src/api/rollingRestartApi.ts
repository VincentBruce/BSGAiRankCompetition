import type { ApiClient } from './apiClient';
import { defaultApiClient } from './apiClient';
import type { ApiEnvelope } from './apiEnvelope';
import type { RollingRestartSubmitResponse } from './rollingRestartTypes';

export function submitRollingRestart(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<RollingRestartSubmitResponse>> {
  return client.request<RollingRestartSubmitResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/rolling-restarts`,
    {
      method: 'POST',
    },
  );
}

function encodePathSegment(value: string): string {
  return encodeURIComponent(value);
}
