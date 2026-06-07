import type { JsonValue } from './apiEnvelope';

export interface RollingRestartSubmitResponse {
  clusterId: string;
  taskId: string;
  type: 'ROLLING_RESTART' | string;
  taskStatus: string;
  unitCount: number;
  [key: string]: JsonValue;
}
