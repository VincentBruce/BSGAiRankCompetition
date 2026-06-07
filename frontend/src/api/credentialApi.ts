import type { ApiClient } from './apiClient';
import { defaultApiClient } from './apiClient';
import type { ApiEnvelope } from './apiEnvelope';
import type {
  CredentialAuditListResponse,
  CredentialMetadataResponse,
  CredentialResetResponse,
  CredentialViewResponse,
} from './credentialTypes';

export function getCredential(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<CredentialMetadataResponse>> {
  return client.get<CredentialMetadataResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/credential`,
  );
}

export function viewCredential(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<CredentialViewResponse>> {
  return client.request<CredentialViewResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/credential/view`,
    { method: 'POST' },
  );
}

export function copyCredential(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<CredentialViewResponse>> {
  return client.request<CredentialViewResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/credential/copy`,
    { method: 'POST' },
  );
}

export function resetCredential(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<CredentialResetResponse>> {
  return client.request<CredentialResetResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/credential/reset`,
    { method: 'POST' },
  );
}

export function listCredentialAudits(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<CredentialAuditListResponse>> {
  return client.get<CredentialAuditListResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/credential/audits`,
  );
}

function encodePathSegment(value: string): string {
  return encodeURIComponent(value);
}
