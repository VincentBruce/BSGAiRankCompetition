import type { JsonValue } from './apiEnvelope';

export type ClusterLifecyclePhase =
  | 'CREATING'
  | 'RUNNING'
  | 'DELETING'
  | 'CREATE_FAILED'
  | 'DELETE_FAILED';

export type ClusterLifecyclePhaseFilter = ClusterLifecyclePhase | '';

export type ReadinessStatus =
  | 'READY'
  | 'NOT_READY'
  | 'CREATING'
  | 'DELETING'
  | 'FAILED'
  | 'UNKNOWN';

export type ResourceReadinessStatus = 'READY' | 'NOT_READY' | 'UNKNOWN';

export type MonitoringStatus = 'DISABLED' | 'NOT_CHECKED';

export type LastOperationStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'TIMEOUT';

export type ClusterListQuery = {
  keyword?: string;
  phase?: ClusterLifecyclePhaseFilter;
  page: number;
  size: 20;
};

export type CreateClusterRequest = {
  name: string;
  namespace: string;
  clickHouseReplicas: 2 | 3;
  clickHouseCpu: string;
  clickHouseMemory: string;
  clickHouseDiskSize: string;
  storageClass?: string;
  monitoringEnabled: boolean;
};

export type ClusterCreateResponse = {
  clusterId: string;
  taskId: string;
  taskStatus: string;
  [key: string]: JsonValue;
};

export type ClusterDeleteResponse = {
  clusterId: string;
  taskId: string;
  taskStatus: string;
  [key: string]: JsonValue;
};

export type DeleteClusterTarget = {
  id: string;
  name: string;
  namespace: string;
  lifecyclePhase: string;
  clickHouseReplicas: number;
  keeperReplicas: number;
};

export type ClusterReadinessResponse = {
  status: ReadinessStatus | string;
  reasonCode: string | null;
  evidence: Record<string, JsonValue> | null;
  [key: string]: JsonValue;
};

export type ClusterMonitoringResponse = {
  enabled: boolean;
  status: MonitoringStatus | string;
  [key: string]: JsonValue;
};

export type LastOperationResponse = {
  taskId: string;
  type: string;
  status: LastOperationStatus | string;
  createdAt: string;
  [key: string]: JsonValue;
};

export type ClusterListItemResponse = {
  id: string;
  name: string;
  namespace: string;
  clickHouseReplicas: number;
  keeperReplicas: number;
  lifecyclePhase: ClusterLifecyclePhase | string;
  readiness: ClusterReadinessResponse;
  monitoring: ClusterMonitoringResponse;
  lastOperation: LastOperationResponse | null;
  createdAt: string;
  [key: string]: JsonValue;
};

export type ClusterListResponse = {
  items: ClusterListItemResponse[];
  page: number;
  size: number;
  total: number;
  [key: string]: JsonValue;
};

export type ClusterSpecResponse = {
  clickHouseReplicas: number;
  keeperReplicas: number;
  cpu: string;
  memory: string;
  diskSize: string;
  storageClass: string;
  monitoringEnabled: boolean;
  [key: string]: JsonValue;
};

export type UnitSetResourceResponse = {
  component: string;
  name: string;
  namespace: string;
  desiredReplicas: number | null;
  readyReplicas: number | null;
  readinessStatus: ResourceReadinessStatus | string;
  observedStatus: string | null;
  reasonCode: string | null;
  [key: string]: JsonValue;
};

export type UnitResourceResponse = {
  component: string;
  name: string;
  namespace: string;
  podName: string | null;
  readinessStatus: ResourceReadinessStatus | string;
  observedStatus: string | null;
  reasonCode: string | null;
  [key: string]: JsonValue;
};

export type PodResourceResponse = {
  component: string;
  name: string;
  namespace: string;
  phase: string | null;
  ready: boolean;
  restartCount: number;
  nodeName: string | null;
  reasonCode: string | null;
  [key: string]: JsonValue;
};

export type ServicePortResponse = {
  name: string;
  port: number;
  protocol: string;
  [key: string]: JsonValue;
};

export type ServiceResourceResponse = {
  component: string;
  name: string;
  namespace: string;
  type: string | null;
  ports: ServicePortResponse[];
  clusterIp: string | null;
  [key: string]: JsonValue;
};

export type PvcResourceResponse = {
  component: string;
  name: string;
  namespace: string;
  phase: string | null;
  capacity: string | null;
  storageClass: string | null;
  volumeName: string | null;
  [key: string]: JsonValue;
};

export type ClusterDetailResponse = {
  id: string;
  name: string;
  namespace: string;
  version: string;
  spec: ClusterSpecResponse;
  lifecyclePhase: ClusterLifecyclePhase | string;
  readiness: ClusterReadinessResponse;
  monitoring: ClusterMonitoringResponse;
  unitSets: UnitSetResourceResponse[];
  lastOperation: LastOperationResponse | null;
  createdAt: string;
  updatedAt: string;
  [key: string]: JsonValue;
};

export type ClusterResourcesResponse = {
  clusterId: string;
  unitSets: UnitSetResourceResponse[];
  units: UnitResourceResponse[];
  pods: PodResourceResponse[];
  services: ServiceResourceResponse[];
  pvcs: PvcResourceResponse[];
  unattributedPvcCount: number;
  [key: string]: JsonValue;
};

export type EventSnapshotResponse = {
  type: string;
  reason: string;
  message: string;
  involvedObjectKind: string;
  involvedObjectName: string;
  firstSeenAt: string | null;
  lastSeenAt: string | null;
  count: number | null;
  [key: string]: JsonValue;
};

export type ClusterEventsResponse = {
  clusterId: string;
  items: EventSnapshotResponse[];
  limit: number;
  [key: string]: JsonValue;
};
