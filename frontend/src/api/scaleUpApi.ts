import type { ApiClient } from './apiClient';
import { defaultApiClient } from './apiClient';
import type { ApiEnvelope } from './apiEnvelope';
import type { ScaleUpSubmitResponse } from './scaleUpTypes';

export function submitScaleUp(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<ScaleUpSubmitResponse>> {
  return client.request<ScaleUpSubmitResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/scale-up`,
    {
      method: 'POST',
    },
  );
}

function encodePathSegment(value: string): string {
  return encodeURIComponent(value);
}
