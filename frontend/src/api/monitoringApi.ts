import type { ApiClient } from './apiClient';
import { defaultApiClient } from './apiClient';
import type { ApiEnvelope } from './apiEnvelope';
import type {
  MonitoringRange,
  MonitoringSeriesQuery,
  MonitoringSeriesResponse,
  MonitoringSummaryQuery,
  MonitoringSummaryResponse,
  MonitoringWindow,
} from './monitoringTypes';

const defaultWindow: MonitoringWindow = '5m';
const defaultRange: MonitoringRange = '1h';

export function getMonitoringSummary(
  clusterId: string,
  query: Partial<MonitoringSummaryQuery> | undefined = undefined,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<MonitoringSummaryResponse>> {
  const params = new URLSearchParams();
  params.set('window', query?.window ?? defaultWindow);

  return client.get<MonitoringSummaryResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/monitoring/summary?${params.toString()}`,
  );
}

export function getMonitoringSeries(
  clusterId: string,
  query: Partial<MonitoringSeriesQuery> | undefined = undefined,
  client: ApiClient = defaultApiClient,
): Promise<ApiEnvelope<MonitoringSeriesResponse>> {
  const params = new URLSearchParams();
  params.set('range', query?.range ?? defaultRange);

  return client.get<MonitoringSeriesResponse>(
    `/api/clusters/${encodePathSegment(clusterId)}/monitoring/series?${params.toString()}`,
  );
}

function encodePathSegment(value: string): string {
  return encodeURIComponent(value);
}
