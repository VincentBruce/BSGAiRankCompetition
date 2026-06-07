import type { JsonValue } from './apiEnvelope';

export type CredentialStatus = 'ACTIVE' | 'RESETTING' | 'OUT_OF_SYNC';

export type CredentialAuditAction =
  | 'VIEW'
  | 'COPY'
  | 'RESET_REQUESTED'
  | 'RESET_SUCCEEDED'
  | 'RESET_FAILED'
  | 'RESET_OUT_OF_SYNC';

export type CredentialAuditResult = 'SUCCEEDED' | 'FAILED';

export interface CredentialSecretRefResponse {
  namespace: string;
  name: string;
  key: string;
  [key: string]: JsonValue;
}

export interface CredentialMetadataResponse {
  clusterId: string;
  username: string;
  status: CredentialStatus | string;
  secretRef: CredentialSecretRefResponse;
  lastViewedAt: string | null;
  lastCopiedAt: string | null;
  lastResetAt: string | null;
  [key: string]: JsonValue;
}

export interface CredentialViewResponse {
  clusterId: string;
  username: string;
  credentialStatus: CredentialStatus | string;
  password: string;
  [key: string]: JsonValue;
}

export interface CredentialResetResponse {
  taskId: string;
  type: 'CREDENTIAL_RESET' | string;
  status: string;
  [key: string]: JsonValue;
}

export interface CredentialAuditItemResponse {
  id: string;
  action: CredentialAuditAction | string;
  result: CredentialAuditResult | string;
  actor: string;
  message: string | null;
  createdAt: string;
  [key: string]: JsonValue;
}

export interface CredentialAuditListResponse {
  items: CredentialAuditItemResponse[];
  [key: string]: JsonValue;
}
