import type { ApiClient } from './apiClient';
import { defaultApiClient } from './apiClient';
import type { ApiEnvelope } from './apiEnvelope';
import type {
  DiagnosisDetailResponse,
  DiagnosisListQuery,
  DiagnosisListResponse,
  DiagnosisSubmitResponse,
} from './diagnosisTypes';

export function submitDiagnosis(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<DiagnosisSubmitResponse>> {
  return client.request<DiagnosisSubmitResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/diagnoses`,
    {
      method: 'POST',
    },
  );
}

export function listClusterDiagnoses(
  clusterId: string,
  query: DiagnosisListQuery,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<DiagnosisListResponse>> {
  const params = new URLSearchParams();
  params.set('page', String(Math.max(1, query.page)));
  params.set('size', '20');

  return client.get<DiagnosisListResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/diagnoses?${params.toString()}`,
  );
}

export function getDiagnosis(
  diagnosisId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<DiagnosisDetailResponse>> {
  return client.get<DiagnosisDetailResponse>(
    `/api/diagnoses/${encodePathSegment(diagnosisId)}`,
  );
}

function encodePathSegment(value: string): string {
  return encodeURIComponent(value);
}
