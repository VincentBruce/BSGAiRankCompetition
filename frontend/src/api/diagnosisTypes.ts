import type { JsonValue } from './apiEnvelope';

export type DiagnosisRunStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'TIMEOUT';

export type DiagnosisVerdict = 'PASS' | 'WARN' | 'FAIL';
export type DiagnosisItemStatus = DiagnosisVerdict;

export type DiagnosisLayer =
  | 'KUBERNETES'
  | 'CLICKHOUSE'
  | 'KEEPER'
  | 'PROMETHEUS';

export type DiagnosisSource =
  | 'KUBERNETES'
  | 'CLICKHOUSE_SQL'
  | 'CLICKHOUSE_SYSTEM_TABLE'
  | 'PROMETHEUS'
  | 'COLLECTION_FAILED'
  | 'NO_DATA';

export interface DiagnosisSubmitResponse {
  diagnosisId: string;
  taskId: string;
  status: DiagnosisRunStatus | string;
  [key: string]: JsonValue;
}

export interface DiagnosisListQuery {
  page: number;
  size: 20;
}

export interface DiagnosisItemCounts {
  pass: number;
  warn: number;
  fail: number;
  [key: string]: JsonValue;
}

export interface DiagnosisListItemResponse {
  id: string;
  clusterId: string;
  taskId: string;
  status: DiagnosisRunStatus | string;
  verdict: DiagnosisVerdict | string | null;
  itemCounts: DiagnosisItemCounts;
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
  [key: string]: JsonValue;
}

export interface DiagnosisListResponse {
  items: DiagnosisListItemResponse[];
  page: number;
  size: number;
  total: number;
  [key: string]: JsonValue;
}

export interface DiagnosisItemResponse {
  seq: number;
  layer: DiagnosisLayer | string;
  checkKey: string;
  status: DiagnosisItemStatus | string;
  source: DiagnosisSource | string;
  reasonCode: string | null;
  evidence: JsonValue;
  [key: string]: JsonValue;
}

export interface DiagnosisDetailResponse {
  id: string;
  clusterId: string;
  taskId: string;
  status: DiagnosisRunStatus | string;
  verdict: DiagnosisVerdict | string | null;
  summary: DiagnosisItemCounts | null;
  items: DiagnosisItemResponse[];
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
  [key: string]: JsonValue;
}
