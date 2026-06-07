import type { JsonValue } from './apiEnvelope';

export interface ScaleUpSubmitResponse {
  clusterId: string;
  taskId: string;
  type: 'SCALE_OUT' | string;
  taskStatus: string;
  fromReplicas: number;
  targetReplicas: number;
  [key: string]: JsonValue;
}
