import type { ApiClient } from './apiClient';
import { defaultApiClient } from './apiClient';
import type { ApiEnvelope } from './apiEnvelope';
import type {
  ClusterDetailResponse,
  ClusterEventsResponse,
  ClusterListQuery,
  ClusterListResponse,
  ClusterResourcesResponse,
} from './clusterTypes';

export function listClusters(
  query: ClusterListQuery,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<ClusterListResponse>> {
  const params = new URLSearchParams();
  params.set('page', String(Math.max(1, query.page)));
  params.set('size', '20');

  const keyword = query.keyword?.trim() ?? '';
  if (keyword.length > 0) {
    params.set('keyword', keyword);
  }

  if (query.phase !== undefined && query.phase !== '') {
    params.set('phase', query.phase);
  }

  return client.get<ClusterListResponse>(`/api/clusters?${params.toString()}`);
}

export function getCluster(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<ClusterDetailResponse>> {
  return client.get<ClusterDetailResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}`,
  );
}

export function getClusterResources(
  clusterId: string,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<ClusterResourcesResponse>> {
  return client.get<ClusterResourcesResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/resources`,
  );
}

export function getClusterEvents(
  clusterId: string,
  limit = 50,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<ClusterEventsResponse>> {
  const params = new URLSearchParams();
  params.set('limit', String(limit));
  return client.get<ClusterEventsResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/events?${params.toString()}`,
  );
}

function encodePathSegment(value: string): string {
  return encodeURIComponent(value);
}
