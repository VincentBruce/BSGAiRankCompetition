import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import type { ApiClientError } from '../../api/apiErrors';
import * as clusterApiModule from '../../api/clusterApi';
import * as credentialApiModule from '../../api/credentialApi';
import * as diagnosisApiModule from '../../api/diagnosisApi';
import * as monitoringApiModule from '../../api/monitoringApi';
import * as rollingRestartApiModule from '../../api/rollingRestartApi';
import * as scaleUpApiModule from '../../api/scaleUpApi';
import {
  createCluster,
  deleteCluster,
  getCluster,
  getClusterEvents,
  getClusterResources,
  listClusters,
} from '../../api/clusterApi';
import {
  getCredential,
  listCredentialAudits,
} from '../../api/credentialApi';
import {
  getDiagnosis,
  listClusterDiagnoses,
  submitDiagnosis,
} from '../../api/diagnosisApi';
import {
  getMonitoringSeries,
  getMonitoringSummary,
} from '../../api/monitoringApi';
import { submitRollingRestart } from '../../api/rollingRestartApi';
import { submitScaleUp } from '../../api/scaleUpApi';
import type {
  ClusterDetailResponse,
  ClusterEventsResponse,
  ClusterListResponse,
  ClusterResourcesResponse,
} from '../../api/clusterTypes';
import { ClustersPage } from './ClustersPage';

vi.mock('../../api/clusterApi', () => ({
  listClusters: vi.fn(),
  getCluster: vi.fn(),
  getClusterResources: vi.fn(),
  getClusterEvents: vi.fn(),
  createCluster: vi.fn(),
  deleteCluster: vi.fn(),
}));

vi.mock('../../api/diagnosisApi', () => ({
  submitDiagnosis: vi.fn(),
  listClusterDiagnoses: vi.fn(),
  getDiagnosis: vi.fn(),
}));

vi.mock('../../api/monitoringApi', () => ({
  getMonitoringSummary: vi.fn(),
  getMonitoringSeries: vi.fn(),
}));

vi.mock('../../api/credentialApi', () => ({
  getCredential: vi.fn(),
  viewCredential: vi.fn(),
  copyCredential: vi.fn(),
  resetCredential: vi.fn(),
  listCredentialAudits: vi.fn(),
}));

vi.mock('../../api/rollingRestartApi', () => ({
  submitRollingRestart: vi.fn(),
}));

vi.mock('../../api/scaleUpApi', () => ({
  submitScaleUp: vi.fn(),
}));

const mockedListClusters = vi.mocked(listClusters);
const mockedGetCluster = vi.mocked(getCluster);
const mockedGetClusterResources = vi.mocked(getClusterResources);
const mockedGetClusterEvents = vi.mocked(getClusterEvents);
const mockedGetCredential = vi.mocked(
  (credentialApiModule as { getCredential: typeof getCredential }).getCredential,
);
const mockedListCredentialAudits = vi.mocked(
  (credentialApiModule as {
    listCredentialAudits: typeof listCredentialAudits;
  }).listCredentialAudits,
);
const mockedCreateCluster = vi.mocked(
  (clusterApiModule as { createCluster: typeof createCluster }).createCluster,
);
const mockedDeleteCluster = vi.mocked(
  (clusterApiModule as { deleteCluster: typeof deleteCluster }).deleteCluster,
);
const mockedSubmitDiagnosis = vi.mocked(
  (diagnosisApiModule as { submitDiagnosis: typeof submitDiagnosis })
    .submitDiagnosis,
);
const mockedListClusterDiagnoses = vi.mocked(
  (diagnosisApiModule as {
    listClusterDiagnoses: typeof listClusterDiagnoses;
  }).listClusterDiagnoses,
);
const mockedGetDiagnosis = vi.mocked(
  (diagnosisApiModule as { getDiagnosis: typeof getDiagnosis }).getDiagnosis,
);
const mockedGetMonitoringSummary = vi.mocked(
  (monitoringApiModule as {
    getMonitoringSummary: typeof getMonitoringSummary;
  }).getMonitoringSummary,
);
const mockedGetMonitoringSeries = vi.mocked(
  (monitoringApiModule as {
    getMonitoringSeries: typeof getMonitoringSeries;
  }).getMonitoringSeries,
);
const mockedSubmitRollingRestart = vi.mocked(
  (rollingRestartApiModule as {
    submitRollingRestart: typeof submitRollingRestart;
  }).submitRollingRestart,
);
const mockedSubmitScaleUp = vi.mocked(
  (scaleUpApiModule as {
    submitScaleUp: typeof submitScaleUp;
  }).submitScaleUp,
);

function envelope<T>(returnMessage: T) {
  return {
    time: '2026-06-06 10:00:00',
    tid: 'tid-999-0123456789abcdef0123456789abcdef',
    returnCode: '0',
    returnMessage,
  };
}

function apiError(args: Partial<ApiClientError> = {}): ApiClientError {
  return {
    kind: 'BACKEND_ERROR',
    returnCode: '-404001',
    tid: 'tid-999-fedcba9876543210fedcba9876543210',
    message: '资源不存在',
    returnMessage: { message: '资源不存在' },
    ...args,
  };
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((nextResolve) => {
    resolve = nextResolve;
  });
  return { promise, resolve };
}

function clusterList(
  overrides: Partial<ClusterListResponse> = {},
): ClusterListResponse {
  return {
    items: [
      {
        id: 'cluster-1',
        name: 'ch-prod-olap',
        namespace: 'analytics-prod',
        clickHouseReplicas: 2,
        keeperReplicas: 3,
        lifecyclePhase: 'RUNNING',
        readiness: {
          status: 'READY',
          reasonCode: 'ALL_EXPECTED_REPLICAS_READY',
          evidence: {
            clickHouseExpected: 2,
            clickHouseReady: 2,
            keeperExpected: 3,
            keeperReady: 3,
          },
        },
        monitoring: { enabled: true, status: 'NOT_CHECKED' },
        lastOperation: {
          taskId: 'task-1',
          type: 'HEALTH_DIAGNOSIS',
          status: 'SUCCEEDED',
          createdAt: '2026-06-06 09:00:00',
        },
        createdAt: '2026-06-06 08:00:00',
      },
    ],
    page: 1,
    size: 20,
    total: 1,
    ...overrides,
  };
}

function clusterDetail(
  overrides: Partial<ClusterDetailResponse> = {},
): ClusterDetailResponse {
  return {
    id: 'cluster-1',
    name: 'ch-prod-olap',
    namespace: 'analytics-prod',
    version: '26.3.9.8',
    spec: {
      clickHouseReplicas: 2,
      keeperReplicas: 3,
      cpu: '2',
      memory: '4Gi',
      diskSize: '100Gi',
      storageClass: 'standard',
      monitoringEnabled: true,
    },
    lifecyclePhase: 'RUNNING',
    readiness: {
      status: 'READY',
      reasonCode: 'ALL_EXPECTED_REPLICAS_READY',
      evidence: {
        clickHouseExpected: 2,
        clickHouseReady: 2,
        keeperExpected: 3,
        keeperReady: 3,
      },
    },
    monitoring: { enabled: true, status: 'NOT_CHECKED' },
    unitSets: [
      {
        component: 'CLICKHOUSE',
        name: 'ch-prod-olap-clickhouse',
        namespace: 'analytics-prod',
        desiredReplicas: 2,
        readyReplicas: 2,
        readinessStatus: 'READY',
        observedStatus: 'Running',
        reasonCode: 'ALL_EXPECTED_REPLICAS_READY',
      },
      {
        component: 'KEEPER',
        name: 'ch-prod-olap-keeper',
        namespace: 'analytics-prod',
        desiredReplicas: 3,
        readyReplicas: 3,
        readinessStatus: 'READY',
        observedStatus: 'Running',
        reasonCode: 'ALL_EXPECTED_REPLICAS_READY',
      },
    ],
    lastOperation: null,
    createdAt: '2026-06-06 08:00:00',
    updatedAt: '2026-06-06 09:30:00',
    ...overrides,
  };
}

function resources(
  overrides: Partial<ClusterResourcesResponse> = {},
): ClusterResourcesResponse {
  return {
    clusterId: 'cluster-1',
    unitSets: [
      {
        component: 'CLICKHOUSE',
        name: 'ch-prod-olap-clickhouse',
        namespace: 'analytics-prod',
        desiredReplicas: 2,
        readyReplicas: 2,
        readinessStatus: 'READY',
        observedStatus: 'Running',
        reasonCode: 'ALL_EXPECTED_REPLICAS_READY',
      },
    ],
    units: [
      {
        component: 'CLICKHOUSE',
        name: 'clickhouse-0',
        namespace: 'analytics-prod',
        podName: 'clickhouse-0',
        readinessStatus: 'READY',
        observedStatus: 'Running',
        reasonCode: 'ALL_EXPECTED_REPLICAS_READY',
      },
    ],
    pods: [
      {
        component: 'CLICKHOUSE',
        name: 'clickhouse-0',
        namespace: 'analytics-prod',
        phase: 'Running',
        ready: true,
        restartCount: 0,
        nodeName: 'worker-a-07',
        reasonCode: 'ALL_EXPECTED_REPLICAS_READY',
      },
    ],
    services: [
      {
        component: 'CLICKHOUSE',
        name: 'ch-prod-olap',
        namespace: 'analytics-prod',
        type: 'ClusterIP',
        ports: [{ name: 'tcp', port: 9000, protocol: 'TCP' }],
        clusterIp: '10.0.0.10',
      },
    ],
    pvcs: [
      {
        component: 'CLICKHOUSE',
        name: 'data-clickhouse-0',
        namespace: 'analytics-prod',
        phase: 'Bound',
        capacity: '100Gi',
        storageClass: 'standard',
        volumeName: 'pvc-001',
      },
    ],
    unattributedPvcCount: 0,
    ...overrides,
  };
}

function events(
  overrides: Partial<ClusterEventsResponse> = {},
): ClusterEventsResponse {
  return {
    clusterId: 'cluster-1',
    limit: 50,
    items: [
      {
        type: 'Warning',
        reason: 'FailedScheduling',
        message: '0/3 nodes are available',
        involvedObjectKind: 'Pod',
        involvedObjectName: 'clickhouse-0',
        firstSeenAt: '2026-06-06 08:01:00',
        lastSeenAt: '2026-06-06 08:02:00',
        count: 3,
      },
    ],
    ...overrides,
  };
}

function diagnosisList(overrides: Record<string, unknown> = {}) {
  return {
    items: [
      {
        id: 'diag-1',
        clusterId: 'cluster-1',
        taskId: 'task-diagnosis-1',
        status: 'SUCCEEDED',
        verdict: 'WARN',
        itemCounts: { pass: 4, warn: 1, fail: 1 },
        startedAt: '2026-06-07 09:00:00',
        finishedAt: '2026-06-07 09:01:00',
        createdAt: '2026-06-07 08:59:00',
      },
    ],
    page: 1,
    size: 20,
    total: 1,
    ...overrides,
  };
}

function diagnosisDetail(overrides: Record<string, unknown> = {}) {
  return {
    id: 'diag-1',
    clusterId: 'cluster-1',
    taskId: 'task-diagnosis-1',
    status: 'SUCCEEDED',
    verdict: 'WARN',
    summary: { pass: 4, warn: 1, fail: 1 },
    items: [
      {
        seq: 2,
        layer: 'KUBERNETES',
        checkKey: 'K8S_POD_READY',
        status: 'WARN',
        source: 'KUBERNETES',
        reasonCode: null,
        evidence: {
          readyPods: 1,
          jdbcUrl: 'jdbc:clickhouse://user:pw@host:9000/default',
          nested: ['token=abc', 'system.replicas'],
        },
      },
      {
        seq: 1,
        layer: 'CLICKHOUSE',
        checkKey: 'CLICKHOUSE_LOGIN',
        status: 'PASS',
        source: 'CLICKHOUSE_SQL',
        reasonCode: 'LOGIN_OK',
        evidence: true,
      },
    ],
    startedAt: '2026-06-07 09:00:00',
    finishedAt: '2026-06-07 09:01:00',
    createdAt: '2026-06-07 08:59:00',
    ...overrides,
  };
}

function monitoringSummary(overrides: Record<string, unknown> = {}) {
  return {
    clusterId: 'cluster-1',
    clusterName: 'ch-prod-olap',
    window: '5m',
    generatedAt: '2026-06-07 10:00:00',
    metrics: [
      {
        metric: 'POD_CPU',
        unit: 'cores',
        status: 'OK',
        source: 'PROMETHEUS',
        reasonCode: null,
        current: [
          {
            labels: { pod: 'clickhouse-0' },
            value: 0.42,
            at: '2026-06-07 09:59:50',
          },
        ],
      },
    ],
    ...overrides,
  };
}

function monitoringSeries(overrides: Record<string, unknown> = {}) {
  return {
    clusterId: 'cluster-1',
    clusterName: 'ch-prod-olap',
    range: '1h',
    stepSeconds: 60,
    startAt: '2026-06-07 09:00:00',
    endAt: '2026-06-07 10:00:00',
    metrics: [
      {
        metric: 'POD_CPU',
        unit: 'cores',
        status: 'OK',
        source: 'PROMETHEUS',
        reasonCode: null,
        series: [
          {
            labels: { pod: 'clickhouse-0' },
            points: [
              { at: '2026-06-07 09:59:00', value: 0.3 },
              { at: '2026-06-07 10:00:00', value: 0.42 },
            ],
          },
        ],
      },
    ],
    ...overrides,
  };
}

describe('ClustersPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockedListClusters.mockResolvedValue(envelope(clusterList()));
    mockedGetCluster.mockResolvedValue(envelope(clusterDetail()));
    mockedGetClusterResources.mockResolvedValue(envelope(resources()));
    mockedGetClusterEvents.mockResolvedValue(envelope(events()));
    mockedCreateCluster.mockResolvedValue(
      envelope({
        clusterId: 'cluster-created-1',
        taskId: 'task-create-1',
        taskStatus: 'PENDING',
      }),
    );
    mockedDeleteCluster.mockResolvedValue(
      envelope({
        clusterId: 'cluster-1',
        taskId: 'task-delete-1',
        taskStatus: 'PENDING',
      }),
    );
    mockedListClusterDiagnoses.mockResolvedValue(envelope(diagnosisList()));
    mockedGetDiagnosis.mockResolvedValue(envelope(diagnosisDetail()));
    mockedSubmitDiagnosis.mockResolvedValue(
      envelope({
        diagnosisId: 'diag-submit-1',
        taskId: 'task-diagnosis-submit-1',
        status: 'PENDING',
      }),
    );
    mockedGetMonitoringSummary.mockResolvedValue(envelope(monitoringSummary()));
    mockedGetMonitoringSeries.mockResolvedValue(envelope(monitoringSeries()));
    mockedSubmitRollingRestart.mockResolvedValue(
      envelope({
        clusterId: 'cluster-1',
        taskId: 'task-restart-1',
        type: 'ROLLING_RESTART',
        taskStatus: 'PENDING',
        unitCount: 2,
      }),
    );
    mockedSubmitScaleUp.mockResolvedValue(
      envelope({
        clusterId: 'cluster-1',
        taskId: 'task-scale-up-1',
        type: 'SCALE_OUT',
        taskStatus: 'PENDING',
        fromReplicas: 2,
        targetReplicas: 3,
      }),
    );
    mockedGetCredential.mockResolvedValue(
      envelope({
        clusterId: 'cluster-1',
        username: 'admin',
        status: 'ACTIVE',
        secretRef: {
          namespace: 'analytics-prod',
          name: 'ch-prod-credentials',
          key: 'password',
        },
        lastViewedAt: null,
        lastCopiedAt: null,
        lastResetAt: null,
      }),
    );
    mockedListCredentialAudits.mockResolvedValue(
      envelope({
        items: [],
      }),
    );
  });

  it('loads the cluster list on first render', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);

    expect(mockedListClusters).toHaveBeenCalledWith({
      keyword: '',
      phase: '',
      page: 1,
      size: 20,
    });
    expect(await screen.findByText('ch-prod-olap')).toBeInTheDocument();
    expect(screen.getByText('analytics-prod')).toBeInTheDocument();
    expect(screen.getAllByText('运行中').length).toBeGreaterThan(0);
    expect(screen.getByText('已就绪')).toBeInTheDocument();
    expect(screen.getByText('等待采集')).toBeInTheDocument();
    expect(screen.getByText('HEALTH_DIAGNOSIS')).toBeInTheDocument();
  });

  it('keeps the list frame visible while loading', () => {
    mockedListClusters.mockReturnValue(new Promise(() => undefined));

    render(<ClustersPage onOpenTask={vi.fn()} />);

    expect(screen.getByRole('heading', { name: 'ClickHouse 集群' })).toBeInTheDocument();
    expect(screen.getByText('正在加载集群列表')).toBeInTheDocument();
  });

  it('shows empty state without fake data', async () => {
    mockedListClusters.mockResolvedValue(
      envelope(clusterList({ items: [], total: 0 })),
    );

    render(<ClustersPage onOpenTask={vi.fn()} />);

    expect(await screen.findByText('暂无集群')).toBeInTheDocument();
    expect(screen.queryByText('ch-prod-olap')).not.toBeInTheDocument();
  });

  it('shows list error returnCode and tid without raw sensitive body or stack', async () => {
    mockedListClusters.mockRejectedValue(
      apiError({
        message: 'raw response body contains password token kubeconfig stack',
        returnMessage: { message: 'raw response body contains password token kubeconfig stack' },
      }),
    );

    render(<ClustersPage onOpenTask={vi.fn()} />);

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-404001');
    expect(alert).toHaveTextContent('tid-999-fedcba9876543210fedcba9876543210');
    expect(alert).not.toHaveTextContent(/password|secret|token|kubeconfig|stack/iu);
  });

  it('requests keyword and phase only after querying', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');

    fireEvent.change(screen.getByLabelText('关键词'), {
      target: { value: 'analytics' },
    });
    fireEvent.change(screen.getByLabelText('生命周期状态'), {
      target: { value: 'RUNNING' },
    });
    fireEvent.click(screen.getByRole('button', { name: '查询' }));

    await waitFor(() =>
      expect(mockedListClusters).toHaveBeenLastCalledWith({
        keyword: 'analytics',
        phase: 'RUNNING',
        page: 1,
        size: 20,
      }),
    );
  });

  it('resets query conditions and reloads page one', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');

    fireEvent.change(screen.getByLabelText('关键词'), {
      target: { value: 'analytics' },
    });
    fireEvent.change(screen.getByLabelText('生命周期状态'), {
      target: { value: 'RUNNING' },
    });
    fireEvent.click(screen.getByRole('button', { name: '重置' }));

    await waitFor(() =>
      expect(mockedListClusters).toHaveBeenLastCalledWith({
        keyword: '',
        phase: '',
        page: 1,
        size: 20,
      }),
    );
  });

  it('changes pages through pagination controls', async () => {
    mockedListClusters.mockResolvedValue(
      envelope(clusterList({ total: 45, page: 1 })),
    );

    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');

    fireEvent.click(screen.getByRole('button', { name: '下一页' }));

    await waitFor(() =>
      expect(mockedListClusters).toHaveBeenLastCalledWith({
        keyword: '',
        phase: '',
        page: 2,
        size: 20,
      }),
    );
  });

  it('renders the create entry and delete actions only for allowed list lifecycles', async () => {
    mockedListClusters.mockResolvedValue(
      envelope(
        clusterList({
          items: [
            clusterList().items[0],
            {
              ...clusterList().items[0],
              id: 'cluster-creating',
              name: 'ch-creating',
              lifecyclePhase: 'CREATING',
              lastOperation: null,
            },
            {
              ...clusterList().items[0],
              id: 'cluster-delete-failed',
              name: 'ch-delete-failed',
              lifecyclePhase: 'DELETE_FAILED',
              lastOperation: null,
            },
          ],
          total: 3,
        }),
      ),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');

    expect(screen.getByRole('button', { name: '创建集群' })).toBeInTheDocument();
    expect(rowFor('ch-prod-olap').getByRole('button', { name: '删除' })).toBeInTheDocument();
    expect(
      rowFor('ch-creating').queryByRole('button', { name: /删除/u }),
    ).not.toBeInTheDocument();
    expect(
      rowFor('ch-delete-failed').getByRole('button', { name: '继续删除' }),
    ).toBeInTheDocument();
  });

  it('opens list delete dialog without calling API or refreshing the list, then preserves query state on close', async () => {
    mockedListClusters.mockResolvedValue(
      envelope(clusterList({ total: 45, page: 1 })),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');

    fireEvent.change(screen.getByLabelText('关键词'), {
      target: { value: 'analytics' },
    });
    fireEvent.change(screen.getByLabelText('生命周期状态'), {
      target: { value: 'RUNNING' },
    });
    fireEvent.click(screen.getByRole('button', { name: '查询' }));
    await waitFor(() =>
      expect(mockedListClusters).toHaveBeenLastCalledWith({
        keyword: 'analytics',
        phase: 'RUNNING',
        page: 1,
        size: 20,
      }),
    );
    fireEvent.click(screen.getByRole('button', { name: '下一页' }));
    await waitFor(() =>
      expect(mockedListClusters).toHaveBeenLastCalledWith({
        keyword: 'analytics',
        phase: 'RUNNING',
        page: 2,
        size: 20,
      }),
    );
    const callCountBeforeOpen = mockedListClusters.mock.calls.length;

    fireEvent.click(rowFor('ch-prod-olap').getByRole('button', { name: '删除' }));

    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(mockedDeleteCluster).not.toHaveBeenCalled();
    expect(mockedListClusters).toHaveBeenCalledTimes(callCountBeforeOpen);

    fireEvent.click(screen.getByRole('button', { name: '取消' }));

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByLabelText('关键词')).toHaveValue('analytics');
    expect(screen.getByLabelText('生命周期状态')).toHaveValue('RUNNING');
    expect(screen.getByText('第 2 / 3 页')).toBeInTheDocument();
  });

  it('opens create page from cluster list and returns with query state preserved', async () => {
    mockedListClusters.mockResolvedValue(
      envelope(clusterList({ total: 45, page: 1 })),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');

    fireEvent.change(screen.getByLabelText('关键词'), {
      target: { value: 'analytics' },
    });
    fireEvent.change(screen.getByLabelText('生命周期状态'), {
      target: { value: 'RUNNING' },
    });
    fireEvent.click(screen.getByRole('button', { name: '查询' }));
    await waitFor(() =>
      expect(mockedListClusters).toHaveBeenLastCalledWith({
        keyword: 'analytics',
        phase: 'RUNNING',
        page: 1,
        size: 20,
      }),
    );
    fireEvent.click(screen.getByRole('button', { name: '下一页' }));
    await waitFor(() =>
      expect(mockedListClusters).toHaveBeenLastCalledWith({
        keyword: 'analytics',
        phase: 'RUNNING',
        page: 2,
        size: 20,
      }),
    );
    expect(screen.getByText('第 2 / 3 页')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));

    expect(
      screen.getByRole('heading', { name: '创建 ClickHouse 集群' }),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '返回列表' }));

    expect(screen.getByLabelText('关键词')).toHaveValue('analytics');
    expect(screen.getByLabelText('生命周期状态')).toHaveValue('RUNNING');
    expect(screen.getByText('第 2 / 3 页')).toBeInTheDocument();
  });

  it('renders create form defaults without editable version or Keeper replicas', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));

    expect(screen.getByLabelText('ClickHouse 版本')).toHaveValue('26.3.9.8');
    expect(screen.getByLabelText('ClickHouse 版本')).toHaveAttribute('readonly');
    expect(screen.getByLabelText('Keeper 副本数')).toHaveValue('3');
    expect(screen.getByLabelText('Keeper 副本数')).toHaveAttribute('readonly');
    expect(screen.getByLabelText('ClickHouse CPU (m)')).toBeInTheDocument();
    expect(screen.getByLabelText('ClickHouse Memory (Gi)')).toBeInTheDocument();
    expect(screen.getByLabelText('ClickHouse 数据盘大小 (Gi)')).toBeInTheDocument();
    expect(screen.getByLabelText('是否启用 Prometheus 采集')).toBeChecked();
  });

  it('does not call create API when frontend validation fails', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));

    fireEvent.click(screen.getByRole('button', { name: '创建并查看进度' }));

    expect(mockedCreateCluster).not.toHaveBeenCalled();
    expect(screen.getByText('集群名称不能为空')).toBeInTheDocument();
    expect(screen.getByText('所属环境不能为空')).toBeInTheDocument();
    expect(screen.getByText('ClickHouse CPU 不能为空')).toBeInTheDocument();
    expect(screen.getByText('ClickHouse Memory 不能为空')).toBeInTheDocument();
    expect(screen.getByText('ClickHouse 数据盘大小 不能为空')).toBeInTheDocument();
  });

  it('disables submit and back actions while create submit is pending', async () => {
    mockedCreateCluster.mockReturnValue(new Promise(() => undefined));
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));
    fillValidCreateForm();

    fireEvent.click(screen.getByRole('button', { name: '创建并查看进度' }));

    expect(screen.getByRole('button', { name: '创建并查看进度' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '返回列表' })).toBeDisabled();
  });

  it('does not route stale create response after the page unmounts', async () => {
    let resolveCreate: (
      value: Awaited<ReturnType<typeof createCluster>>,
    ) => void = () => undefined;
    mockedCreateCluster.mockReturnValue(
      new Promise((resolve) => {
        resolveCreate = resolve;
      }),
    );
    const onOpenTask = vi.fn();
    const { unmount } = render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));
    fillValidCreateForm();
    fireEvent.click(screen.getByRole('button', { name: '创建并查看进度' }));

    unmount();
    resolveCreate(
      envelope({
        clusterId: 'cluster-created-1',
        taskId: 'task-create-1',
        taskStatus: 'PENDING',
      }),
    );
    await Promise.resolve();

    expect(onOpenTask).not.toHaveBeenCalled();
  });

  it('submits trimmed create request and opens task detail after success', async () => {
    const onOpenTask = vi.fn();
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));
    fillValidCreateForm({
      name: ' ch-audit-lake ',
      namespace: ' audit-prod ',
      storageClass: ' fast-ssd-retain ',
      monitoringEnabled: false,
    });

    fireEvent.click(screen.getByRole('button', { name: '创建并查看进度' }));

    await waitFor(() => expect(onOpenTask).toHaveBeenCalledWith('task-create-1'));
    expect(mockedCreateCluster).toHaveBeenCalledWith({
      name: 'ch-audit-lake',
      namespace: 'audit-prod',
      clickHouseReplicas: 2,
      clickHouseCpu: '250m',
      clickHouseMemory: '1Gi',
      clickHouseDiskSize: '1Gi',
      storageClass: 'fast-ssd-retain',
      monitoringEnabled: false,
    });
    expect(screen.queryByText(/password|manifest|task params/iu)).not.toBeInTheDocument();
  });

  it('submits browser-restored visible create values instead of stale empty state', async () => {
    const onOpenTask = vi.fn();
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));

    setDisplayedInputValue('集群名称', 'ch-restored');
    setDisplayedInputValue('所属环境', 'smoke');
    setDisplayedInputValue('ClickHouse CPU (m)', '250');
    setDisplayedInputValue('ClickHouse Memory (Gi)', '1');
    setDisplayedInputValue('ClickHouse 数据盘大小 (Gi)', '1');

    fireEvent.click(screen.getByRole('button', { name: '创建并查看进度' }));

    await waitFor(() => expect(onOpenTask).toHaveBeenCalledWith('task-create-1'));
    expect(mockedCreateCluster).toHaveBeenCalledWith({
      name: 'ch-restored',
      namespace: 'smoke',
      clickHouseReplicas: 2,
      clickHouseCpu: '250m',
      clickHouseMemory: '1Gi',
      clickHouseDiskSize: '1Gi',
      monitoringEnabled: true,
    });
    expect(screen.queryByText('集群名称不能为空')).not.toBeInTheDocument();
    expect(screen.queryByText('所属环境不能为空')).not.toBeInTheDocument();
  });

  it.each(['-400001', '-404103', '-409101', '-409102', '-502101', '-620'])(
    'shows create API error %s with returnCode and tid while preserving input',
    async (returnCode) => {
      mockedCreateCluster.mockRejectedValue(
        apiError({
          returnCode,
          tid: 'tid-999-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
          message: '创建请求未被接受',
          returnMessage: { message: '创建请求未被接受' },
        }),
      );
      render(<ClustersPage onOpenTask={vi.fn()} />);
      await screen.findByText('ch-prod-olap');
      fireEvent.click(screen.getByRole('button', { name: '创建集群' }));
      fillValidCreateForm({ name: 'ch-audit-lake' });

      fireEvent.click(screen.getByRole('button', { name: '创建并查看进度' }));

      const alert = await screen.findByRole('alert');
      expect(alert).toHaveTextContent(returnCode);
      expect(alert).toHaveTextContent('tid-999-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa');
      expect(screen.getByLabelText('集群名称')).toHaveValue('ch-audit-lake');
    },
  );

  it('renders residual blockers for -409103 through create-local pure text UI', async () => {
    mockedCreateCluster.mockRejectedValue(
      apiError({
        returnCode: '-409103',
        tid: 'tid-999-bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb',
        message: '存在同名残留 Kubernetes 资源',
        returnMessage: {
          message: '存在同名残留 Kubernetes 资源',
          blockers: [
            {
              kind: 'UnitSet',
              namespace: 'audit-prod',
              name: '<img src=x onerror=alert(1)>',
            },
          ],
        },
      }),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));
    fillValidCreateForm();

    fireEvent.click(screen.getByRole('button', { name: '创建并查看进度' }));

    expect(await screen.findByText('残留资源阻断创建')).toBeInTheDocument();
    expect(screen.getByText('UnitSet')).toBeInTheDocument();
    expect(screen.getByText('audit-prod')).toBeInTheDocument();
    expect(
      screen.getByText('<img src=x onerror=alert(1)>'),
    ).toBeInTheDocument();
    expect(document.querySelector('img')).toBeNull();
  });

  it('ignores malformed residual blockers and does not render sensitive returnMessage values', async () => {
    mockedCreateCluster.mockRejectedValue(
      apiError({
        returnCode: '-409103',
        message: '存在同名残留 Kubernetes 资源',
        returnMessage: {
          message: '存在同名残留 Kubernetes 资源',
          blockers: [{ kind: 'UnitSet', namespace: 123, name: 'bad-shape' }],
          password: 'plain-value',
          token: 'token-value',
          kubeconfig: 'kubeconfig-value',
          stack: 'stack-value',
        },
      }),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '创建集群' }));
    fillValidCreateForm();

    fireEvent.click(screen.getByRole('button', { name: '创建并查看进度' }));

    await screen.findByRole('alert');
    expect(screen.queryByText('残留资源阻断创建')).not.toBeInTheDocument();
    expect(screen.queryByText(/plain-value|token-value|kubeconfig-value|stack-value/u))
      .not.toBeInTheDocument();
  });

  it('opens detail and keeps list query after returning', async () => {
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');

    fireEvent.change(screen.getByLabelText('关键词'), {
      target: { value: 'analytics' },
    });
    fireEvent.click(screen.getByRole('button', { name: '查询' }));
    fireEvent.click(await screen.findByRole('button', { name: '查看详情' }));

    expect(await screen.findByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '返回列表' }));

    expect(screen.getByLabelText('关键词')).toHaveValue('analytics');
  });

  it('disables create and delete submit paths when task handoff is unavailable', async () => {
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');

    expect(screen.getByRole('button', { name: '创建集群' })).toBeDisabled();
    expect(screen.getAllByText('任务详情入口不可用').length).toBeGreaterThan(0);
    expect(rowFor('ch-prod-olap').queryByRole('button', { name: '删除' }))
      .not.toBeInTheDocument();
  });

  it('opens recent task from cluster list through the provided callback', async () => {
    const onOpenTask = vi.fn();
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');

    fireEvent.click(screen.getByRole('button', { name: /查看任务 task-1/ }));

    expect(onOpenTask).toHaveBeenCalledWith('task-1');
    expect(screen.queryByRole('button', { name: /取消/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /重试/ })).not.toBeInTheDocument();
  });

  it('submits list delete after strong confirmation and opens task detail without refreshing the list', async () => {
    const onOpenTask = vi.fn();
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    const callCountBeforeDelete = mockedListClusters.mock.calls.length;

    fireEvent.click(rowFor('ch-prod-olap').getByRole('button', { name: '删除' }));
    fillValidDeleteConfirmation();
    fireEvent.click(screen.getByRole('button', { name: '确认删除并查看进度' }));

    await waitFor(() => expect(mockedDeleteCluster).toHaveBeenCalledWith('cluster-1'));
    await waitFor(() => expect(onOpenTask).toHaveBeenCalledWith('task-delete-1'));
    expect(mockedListClusters).toHaveBeenCalledTimes(callCountBeforeDelete);
    expect(screen.queryByText(/password|Secret data|manifest|task params/iu))
      .not.toBeInTheDocument();
  });

  it.each(['-400001', '-404101', '-409101', '-409104', '-620'])(
    'shows delete API error %s in the dialog and keeps confirmation state',
    async (returnCode) => {
      mockedDeleteCluster.mockRejectedValue(
        apiError({
          returnCode,
          tid: 'tid-999-cccccccccccccccccccccccccccccccc',
          message: '删除请求未被接受 raw response body stack',
          returnMessage: { message: '删除请求未被接受 raw response body stack' },
        }),
      );
      render(<ClustersPage onOpenTask={vi.fn()} />);
      await screen.findByText('ch-prod-olap');

      fireEvent.click(rowFor('ch-prod-olap').getByRole('button', { name: '删除' }));
      fillValidDeleteConfirmation();
      fireEvent.click(screen.getByRole('button', { name: '确认删除并查看进度' }));

      const alert = await screen.findByRole('alert');
      expect(alert).toHaveTextContent(returnCode);
      expect(alert).toHaveTextContent('tid-999-cccccccccccccccccccccccccccccccc');
      expect(alert).not.toHaveTextContent(/raw response body|stack/iu);
      expect(screen.getByLabelText('输入集群名称确认删除')).toHaveValue(
        'ch-prod-olap',
      );
      expect(screen.getByLabelText('我确认删除 PVC 与数据')).toBeChecked();
      expect(screen.getByRole('dialog')).toBeInTheDocument();
    },
  );

  it('does not issue a second delete request when the source action is clicked while submit is pending', async () => {
    mockedDeleteCluster.mockReturnValue(new Promise(() => undefined));
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');

    fireEvent.click(rowFor('ch-prod-olap').getByRole('button', { name: '删除' }));
    fillValidDeleteConfirmation();
    fireEvent.click(screen.getByRole('button', { name: '确认删除并查看进度' }));
    fireEvent.click(rowFor('ch-prod-olap').getByRole('button', { name: '删除' }));

    expect(mockedDeleteCluster).toHaveBeenCalledTimes(1);
  });

  it('does not render recent task entry when lastOperation is null', async () => {
    mockedListClusters.mockResolvedValue(
      envelope(
        clusterList({
          items: [
            {
              ...clusterList().items[0],
              lastOperation: null,
            },
          ],
        }),
      ),
    );
    const onOpenTask = vi.fn();
    render(<ClustersPage onOpenTask={onOpenTask} />);

    expect(await screen.findByText('暂无最近任务')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /查看任务/ })).not.toBeInTheDocument();
  });

  it('loads detail header and overview tab', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');

    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));

    expect(await screen.findByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();
    expect(screen.getByText('26.3.9.8')).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: '概览' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    expect(screen.getByText('ClickHouse UnitSet')).toBeInTheDocument();
    expect(screen.getByText('Keeper UnitSet')).toBeInTheDocument();
  });

  it('shows detail delete action for allowed lifecycle and derives replicas from detail spec', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(
        clusterDetail({
          spec: {
            ...clusterDetail().spec,
            clickHouseReplicas: 3,
            keeperReplicas: 3,
          },
          lifecyclePhase: 'RUNNING',
        }),
      ),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    expect(await screen.findByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '删除' }));

    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText('ch-prod-olap')).toBeInTheDocument();
    expect(within(dialog).getByText('analytics-prod')).toBeInTheDocument();
    expect(within(dialog).getByText('RUNNING')).toBeInTheDocument();
    expect(within(dialog).getAllByText('3').length).toBeGreaterThanOrEqual(2);
  });

  it('hides detail delete action for non-deletable lifecycle', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(clusterDetail({ lifecyclePhase: 'CREATING' })),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));

    expect(await screen.findByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /删除/u })).not.toBeInTheDocument();
  });

  it('keeps detail view after cancelling a delete dialog opened from detail', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    expect(await screen.findByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '删除' }));
    fireEvent.click(screen.getByRole('button', { name: '取消' }));

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();
  });

  it('uses continue-delete label in detail for DELETE_FAILED lifecycle', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(clusterDetail({ lifecyclePhase: 'DELETE_FAILED' })),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));

    expect(await screen.findByRole('button', { name: '继续删除' })).toBeInTheDocument();
  });

  it('opens recent task from cluster detail through the provided callback', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(
        clusterDetail({
          lastOperation: {
            taskId: 'detail-task-1',
            type: 'ROLLING_RESTART',
            status: 'RUNNING',
            createdAt: '2026-06-06 09:10:00',
          },
        }),
      ),
    );
    const onOpenTask = vi.fn();
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');

    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    expect(await screen.findByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();
    fireEvent.click(
      screen.getByRole('button', { name: /查看任务 detail-task-1/ }),
    );

    expect(onOpenTask).toHaveBeenCalledWith('detail-task-1');
  });

  it('shows diagnosis tab and loads the first history page only after opening it', async () => {
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });

    expect(screen.getByRole('tab', { name: '健康诊断' })).toBeInTheDocument();
    expect(mockedListClusterDiagnoses).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));

    expect(await screen.findByRole('heading', { name: '健康诊断' })).toBeInTheDocument();
    expect(mockedListClusterDiagnoses).toHaveBeenCalledWith('cluster-1', {
      page: 1,
      size: 20,
    });
    expect(screen.getByRole('button', { name: /查看诊断 diag-1/ }))
      .toBeInTheDocument();
    expect(screen.getByText('完成')).toBeInTheDocument();
    expect(screen.getByText('需关注')).toBeInTheDocument();
    expect(mockedGetDiagnosis).not.toHaveBeenCalled();
  });

  it('renders diagnosis loading, empty, refresh, and pagination states without detail N+1 requests', async () => {
    let resolveList: (
      value: Awaited<ReturnType<typeof listClusterDiagnoses>>,
    ) => void = () => undefined;
    mockedListClusterDiagnoses.mockReturnValueOnce(
      new Promise((resolve) => {
        resolveList = resolve;
      }),
    );
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));

    expect(screen.getByText('正在加载诊断历史')).toBeInTheDocument();
    resolveList(envelope(diagnosisList({ items: [], total: 0 })));
    expect(await screen.findByText('暂无诊断历史')).toBeInTheDocument();
    expect(mockedGetDiagnosis).not.toHaveBeenCalled();

    mockedListClusterDiagnoses.mockResolvedValueOnce(
      envelope(diagnosisList({ total: 45, page: 1 })),
    );
    fireEvent.click(screen.getByRole('button', { name: '刷新诊断历史' }));
    await waitFor(() =>
      expect(mockedListClusterDiagnoses).toHaveBeenLastCalledWith('cluster-1', {
        page: 1,
        size: 20,
      }),
    );

    fireEvent.click(screen.getByRole('button', { name: '下一页' }));
    await waitFor(() =>
      expect(mockedListClusterDiagnoses).toHaveBeenLastCalledWith('cluster-1', {
        page: 2,
        size: 20,
      }),
    );
  });

  it('loads diagnosis detail on demand and safely renders evidence', async () => {
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));
    await screen.findByRole('button', { name: /查看诊断 diag-1/ });

    fireEvent.click(screen.getByRole('button', { name: /查看诊断 diag-1/ }));

    expect(await screen.findByText('诊断详情')).toBeInTheDocument();
    expect(mockedGetDiagnosis).toHaveBeenCalledWith('diag-1');
    expect(screen.getByText('ClickHouse 连通性')).toBeInTheDocument();
    expect(screen.getByText('Pod 就绪')).toBeInTheDocument();
    expect(screen.getAllByText('-').length).toBeGreaterThan(0);
    expect(screen.getByText(/system\.replicas/u)).toBeInTheDocument();
    expect(screen.queryByText(/jdbc:|token=abc|password|Secret data|raw external/u))
      .not.toBeInTheDocument();
    expect(document.querySelector('[dangerouslySetInnerHTML]')).toBeNull();
  });

  it('submits diagnosis for RUNNING clusters and opens task detail without fake progress', async () => {
    const onOpenTask = vi.fn();
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));
    await screen.findByRole('button', { name: /查看诊断 diag-1/ });

    fireEvent.click(screen.getByRole('button', { name: '发起诊断' }));

    await waitFor(() => expect(mockedSubmitDiagnosis).toHaveBeenCalledWith('cluster-1'));
    await waitFor(() =>
      expect(onOpenTask).toHaveBeenCalledWith('task-diagnosis-submit-1'),
    );
    expect(screen.queryByText(/诊断任务进度|当前步骤|任务步骤/u))
      .not.toBeInTheDocument();
  });

  it('disables diagnosis submit and refresh actions while submit is pending', async () => {
    mockedSubmitDiagnosis.mockReturnValue(new Promise(() => undefined));
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));
    await screen.findByRole('button', { name: /查看诊断 diag-1/ });

    fireEvent.click(screen.getByRole('button', { name: '发起诊断' }));

    expect(screen.getByRole('button', { name: '发起诊断' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '刷新诊断历史' })).toBeDisabled();
  });

  it('hides submit diagnosis when the cluster is not RUNNING', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(clusterDetail({ lifecyclePhase: 'CREATE_FAILED' })),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));

    expect(await screen.findByRole('button', { name: /查看诊断 diag-1/ }))
      .toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '发起诊断' })).not.toBeInTheDocument();
  });

  it('hides submit diagnosis when task handoff is unavailable', async () => {
    mockedGetCluster.mockResolvedValue(envelope(clusterDetail({ lifecyclePhase: 'RUNNING' })));
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));

    expect(await screen.findByRole('button', { name: /查看诊断 diag-1/ }))
      .toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '发起诊断' })).not.toBeInTheDocument();
  });

  it.each(['-404101', '-409101', '-409106', '-620'])(
    'keeps diagnosis history and detail visible when submit fails with %s',
    async (returnCode) => {
    mockedSubmitDiagnosis.mockRejectedValue(
      apiError({
        returnCode,
        tid: 'tid-999-dddddddddddddddddddddddddddddddd',
        message: '已有其它 active task raw response body stack',
        returnMessage: { message: '已有其它 active task raw response body stack' },
      }),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));
    await screen.findByRole('button', { name: /查看诊断 diag-1/ });
    fireEvent.click(screen.getByRole('button', { name: /查看诊断 diag-1/ }));
    await screen.findByText('诊断详情');

    fireEvent.click(screen.getByRole('button', { name: '发起诊断' }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent(returnCode);
    expect(alert).toHaveTextContent('tid-999-dddddddddddddddddddddddddddddddd');
    expect(alert).not.toHaveTextContent(/raw response body|stack/u);
    expect(screen.getByRole('button', { name: /查看诊断 diag-1/ }))
      .toBeInTheDocument();
    expect(screen.getByText('诊断详情')).toBeInTheDocument();
    },
  );

  it.each(['-404101', '-620'])(
    'shows diagnosis list error %s while keeping the tab frame',
    async (returnCode) => {
      mockedListClusterDiagnoses.mockRejectedValue(
        apiError({
          returnCode,
          tid: 'tid-999-eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee',
        }),
      );
      render(<ClustersPage />);
      await screen.findByText('ch-prod-olap');
      fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
      await screen.findByRole('heading', { name: 'ch-prod-olap' });
      fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));

      const alert = await screen.findByRole('alert');
      expect(alert).toHaveTextContent(returnCode);
      expect(screen.getByRole('heading', { name: '健康诊断' })).toBeInTheDocument();
    },
  );

  it('shows diagnosis detail -404105 error while preserving history', async () => {
    mockedGetDiagnosis.mockRejectedValue(
      apiError({
        returnCode: '-404105',
        tid: 'tid-999-ffffffffffffffffffffffffffffffff',
      }),
    );
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));
    await screen.findByRole('button', { name: /查看诊断 diag-1/ });

    fireEvent.click(screen.getByRole('button', { name: /查看诊断 diag-1/ }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-404105');
    expect(screen.getByRole('button', { name: /查看诊断 diag-1/ }))
      .toBeInTheDocument();
  });

  it('does not route stale diagnosis submit response after the page unmounts', async () => {
    let resolveSubmit: (
      value: Awaited<ReturnType<typeof submitDiagnosis>>,
    ) => void = () => undefined;
    mockedSubmitDiagnosis.mockReturnValue(
      new Promise((resolve) => {
        resolveSubmit = resolve;
      }),
    );
    const onOpenTask = vi.fn();
    const { unmount } = render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '健康诊断' }));
    await screen.findByRole('button', { name: /查看诊断 diag-1/ });
    fireEvent.click(screen.getByRole('button', { name: '发起诊断' }));

    unmount();
    resolveSubmit(
      envelope({
        diagnosisId: 'diag-submit-1',
        taskId: 'task-diagnosis-submit-1',
        status: 'PENDING',
      }),
    );
    await Promise.resolve();

    expect(onOpenTask).not.toHaveBeenCalled();
  });

  it('shows dash for missing or non-numeric readiness evidence', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(
        clusterDetail({
          readiness: {
            status: 'UNKNOWN',
            reasonCode: 'K8S_STATUS_UNREADABLE',
            evidence: {
              clickHouseExpected: 'two',
            },
          },
        }),
      ),
    );

    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));

    const evidence = await screen.findByLabelText('readiness evidence');
    expect(within(evidence).getByText('CH 期望')).toBeInTheDocument();
    expect(within(evidence).getAllByText('-')).toHaveLength(4);
  });

  it('loads resources tab and keeps detail header when resources fail', async () => {
    mockedGetClusterResources.mockRejectedValue(apiError({ returnCode: '-620' }));

    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    expect(await screen.findByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: 'Unit / Pod' }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-620');
    expect(screen.getByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();
  });

  it('shows resource sections and unattributed PVC hint', async () => {
    mockedGetClusterResources.mockResolvedValue(
      envelope(resources({ unattributedPvcCount: 2 })),
    );

    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: 'Unit / Pod' }));

    expect(await screen.findByRole('table', { name: 'UnitSet 资源' })).toBeInTheDocument();
    expect(screen.getByRole('table', { name: 'Unit 资源' })).toBeInTheDocument();
    expect(screen.getByRole('table', { name: 'Pod 资源' })).toBeInTheDocument();
    expect(screen.getByRole('table', { name: 'Service 资源' })).toBeInTheDocument();
    expect(screen.getByRole('table', { name: 'PVC 资源' })).toBeInTheDocument();
    expect(screen.getByText('发现 2 个归属不明 PVC')).toBeInTheDocument();
    expect(screen.queryByText('CPU')).not.toBeInTheDocument();
    expect(screen.queryByText('Memory')).not.toBeInTheDocument();
  });

  it('loads events on first tab open and can refresh them manually', async () => {
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });

    fireEvent.click(screen.getByRole('tab', { name: '集群事件' }));
    expect(await screen.findByText('FailedScheduling')).toBeInTheDocument();
    expect(mockedGetClusterEvents).toHaveBeenCalledWith('cluster-1', 50);

    fireEvent.click(screen.getByRole('button', { name: '刷新事件' }));
    await waitFor(() => expect(mockedGetClusterEvents).toHaveBeenCalledTimes(2));
  });

  it('ignores stale event responses after a manual refresh', async () => {
    const staleEvents = deferred<ReturnType<typeof envelope<ClusterEventsResponse>>>();
    const latestEvents = deferred<ReturnType<typeof envelope<ClusterEventsResponse>>>();
    mockedGetClusterEvents
      .mockReturnValueOnce(staleEvents.promise)
      .mockReturnValueOnce(latestEvents.promise);

    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });

    fireEvent.click(screen.getByRole('tab', { name: '集群事件' }));
    fireEvent.click(screen.getByRole('button', { name: '刷新事件' }));

    latestEvents.resolve(
      envelope(
        events({
          items: [
            {
              ...events().items[0],
              reason: 'LatestEvent',
              message: 'latest event',
            },
          ],
        }),
      ),
    );
    expect(await screen.findByText('LatestEvent')).toBeInTheDocument();

    staleEvents.resolve(envelope(events()));

    await waitFor(() => expect(screen.getByText('LatestEvent')).toBeInTheDocument());
    expect(screen.queryByText('FailedScheduling')).not.toBeInTheDocument();
  });

  it('keeps detail header when events fail', async () => {
    mockedGetClusterEvents.mockRejectedValue(apiError({ returnCode: '-620' }));

    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });

    fireEvent.click(screen.getByRole('tab', { name: '集群事件' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('-620');
    expect(screen.getByRole('heading', { name: 'ch-prod-olap' })).toBeInTheDocument();
  });

  it('renders monitoring tab in order and loads metrics only after opening it', async () => {
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });

    expect(screen.getAllByRole('tab').map((tab) => tab.textContent)).toEqual([
      '概览',
      'Unit / Pod',
      '健康诊断',
      '监控指标',
      '运维操作',
      '集群事件',
      '凭据',
    ]);
    expect(mockedGetMonitoringSummary).not.toHaveBeenCalled();
    expect(mockedGetMonitoringSeries).not.toHaveBeenCalled();
    expect(mockedGetCredential).not.toHaveBeenCalled();
    expect(mockedListCredentialAudits).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('tab', { name: '监控指标' }));

    expect(await screen.findByRole('heading', { name: '监控指标' })).toBeInTheDocument();
    expect(mockedGetMonitoringSummary).toHaveBeenCalledWith('cluster-1', {
      window: '5m',
    });
    expect(mockedGetMonitoringSeries).toHaveBeenCalledWith('cluster-1', {
      range: '1h',
    });
    expect(screen.getAllByText('420 m').length).toBeGreaterThan(0);
  });

  it('renders operations tab with rolling restart and scale-up operation cards in order', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });

    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    expect(
      screen.getAllByRole('heading', { level: 2 }).map((heading) => heading.textContent),
    ).toEqual(['滚动重启', '扩容到 3 副本']);
    expect(
      screen.getByRole('heading', { name: '滚动重启' }),
    ).toBeInTheDocument();
    expect(screen.getByText('仅重启 ClickHouse Unit')).toBeInTheDocument();
    expect(screen.getByText('Keeper 不受影响')).toBeInTheDocument();
    expect(screen.getByText('按 Unit 顺序逐个执行')).toBeInTheDocument();
    expect(
      screen.getByText('当前 Unit 就绪并通过 SQL 验证后才进入下一个 Unit'),
    ).toBeInTheDocument();
    expect(screen.getAllByText('进度在任务详情中查看')).toHaveLength(2);
    expect(
      screen.getByText('Unit 0: 删除 Pod -> 等待 Unit Ready -> SQL 验证'),
    ).toBeInTheDocument();
    expect(
      screen.getByText('Unit 1: 删除 Pod -> 等待 Unit Ready -> SQL 验证'),
    ).toBeInTheDocument();
    expect(
      screen.getByRole('heading', { name: '扩容到 3 副本' }),
    ).toBeInTheDocument();
    expect(screen.getByText('只支持 ClickHouse 2 -> 3 副本扩容')).toBeInTheDocument();
    expect(
      screen.getByText('Keeper 固定 3 副本，不在本操作中扩容'),
    ).toBeInTheDocument();
    expect(screen.getByText('扩容任务会执行扩容前检查')).toBeInTheDocument();
    expect(
      screen.getByText('扩容任务会写入 sentinel 数据并在新副本验证追平'),
    ).toBeInTheDocument();
    expect(screen.getByText('扩容任务会执行扩容后检查')).toBeInTheDocument();
    expect(screen.getByText('当前 ClickHouse 副本: 2')).toBeInTheDocument();
    expect(screen.getByText('目标 ClickHouse 副本: 3')).toBeInTheDocument();
    expect(
      screen.getByText(
        '流程: 扩容前检查 -> 写入 sentinel -> 提交 UnitSet 扩容 -> 等待 3 副本 Ready -> 验证新副本数据追平 -> 扩容后检查',
      ),
    ).toBeInTheDocument();
    expect(screen.queryByRole('textbox', { name: /副本/u })).not.toBeInTheDocument();
    expect(screen.queryByText(/任务进度|当前步骤|step 状态/iu)).not.toBeInTheDocument();
  });

  it('submits rolling restart for RUNNING clusters and opens task detail', async () => {
    const onOpenTask = vi.fn();
    mockedSubmitRollingRestart.mockResolvedValue(
      envelope({
        clusterId: 'cluster-1',
        taskId: 'task-restart-running-1',
        type: 'ROLLING_RESTART',
        taskStatus: 'RUNNING',
        unitCount: 2,
      }),
    );
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    expect(screen.getByRole('button', { name: '启动滚动重启' })).toBeEnabled();
    fireEvent.click(screen.getByRole('button', { name: '启动滚动重启' }));
    expect(screen.getByRole('dialog')).toHaveTextContent('这是高风险运维操作');
    expect(screen.getByRole('dialog')).toHaveTextContent(
      '只重启 ClickHouse Unit，不重启 Keeper',
    );
    expect(screen.getByRole('dialog')).toHaveTextContent('将逐个 Unit 执行');
    expect(screen.getByRole('dialog')).toHaveTextContent(
      '执行期间可能出现短暂连接波动',
    );
    expect(screen.getByRole('dialog')).toHaveTextContent(
      '提交后进入任务详情查看进度',
    );
    fireEvent.click(screen.getByRole('button', { name: '确认启动并查看任务' }));

    await waitFor(() =>
      expect(mockedSubmitRollingRestart).toHaveBeenCalledWith('cluster-1'),
    );
    await waitFor(() =>
      expect(onOpenTask).toHaveBeenCalledWith('task-restart-running-1'),
    );
    expect(screen.queryByText('RUNNING')).not.toBeInTheDocument();
  });

  it('submits scale-up for RUNNING clusters with 2 replicas and opens task detail', async () => {
    const onOpenTask = vi.fn();
    mockedSubmitScaleUp.mockResolvedValue(
      envelope({
        clusterId: 'cluster-1',
        taskId: 'task-scale-existing-active',
        type: 'SCALE_OUT',
        taskStatus: 'RUNNING',
        fromReplicas: 9,
        targetReplicas: 10,
      }),
    );
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    expect(screen.getByRole('button', { name: '提交扩容' })).toBeEnabled();
    fireEvent.click(screen.getByRole('button', { name: '提交扩容' }));
    expect(screen.getByRole('dialog')).toHaveTextContent('这是高风险运维操作');
    expect(screen.getByRole('dialog')).toHaveTextContent(
      '只支持 ClickHouse 2 -> 3 扩容',
    );
    expect(screen.getByRole('dialog')).toHaveTextContent(
      '提交后控制面期望副本会变为 3',
    );
    expect(screen.getByRole('dialog')).toHaveTextContent(
      '后续失败不会自动回滚到 2',
    );
    expect(screen.getByRole('dialog')).toHaveTextContent(
      '扩容会执行前置检查、sentinel 验证和扩容后检查',
    );
    expect(screen.getByRole('dialog')).toHaveTextContent(
      '提交后进入任务详情查看进度',
    );
    fireEvent.click(screen.getByRole('button', { name: '确认扩容并查看任务' }));

    await waitFor(() =>
      expect(mockedSubmitScaleUp).toHaveBeenCalledWith('cluster-1'),
    );
    await waitFor(() =>
      expect(onOpenTask).toHaveBeenCalledWith('task-scale-existing-active'),
    );
    expect(screen.queryByText('RUNNING')).not.toBeInTheDocument();
    expect(screen.queryByText('9')).not.toBeInTheDocument();
    expect(screen.queryByText('10')).not.toBeInTheDocument();
  });

  it('disables scale-up when the cluster is not RUNNING', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(clusterDetail({ lifecyclePhase: 'CREATE_FAILED' })),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    expect(screen.getByRole('button', { name: '提交扩容' })).toBeDisabled();
    expect(screen.getAllByText('集群未运行').length).toBeGreaterThan(0);
    expect(mockedSubmitScaleUp).not.toHaveBeenCalled();
  });

  it('disables scale-up for clusters already at 3 replicas', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(
        clusterDetail({
          spec: {
            ...clusterDetail().spec,
            clickHouseReplicas: 3,
          },
        }),
      ),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    expect(screen.getByText('当前 ClickHouse 副本: 3')).toBeInTheDocument();
    expect(screen.getByText('目标 ClickHouse 副本: -')).toBeInTheDocument();
    expect(screen.getByText('状态: 已是目标副本数')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '提交扩容' })).toBeDisabled();
    expect(screen.getByText('已是 3 副本')).toBeInTheDocument();
  });

  it('disables scale-up when task handoff is unavailable', async () => {
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    expect(screen.getByRole('button', { name: '提交扩容' })).toBeDisabled();
    expect(screen.getAllByText('任务详情入口不可用').length).toBeGreaterThan(0);
  });

  it('renders dash scale-up plan and disables submit for unsupported replicas', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(
        clusterDetail({
          spec: {
            ...clusterDetail().spec,
            clickHouseReplicas: 4,
          },
        }),
      ),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    const plan = screen.getByLabelText('扩容计划预览');
    expect(within(plan).getByText('当前 ClickHouse 副本: -')).toBeInTheDocument();
    expect(within(plan).getByText('目标 ClickHouse 副本: -')).toBeInTheDocument();
    expect(within(plan).getByText('状态: -')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '提交扩容' })).toBeDisabled();
    expect(screen.getByText('仅支持 2 -> 3 扩容')).toBeInTheDocument();
  });

  it('does not call scale-up API when confirmation is cancelled', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '提交扩容' }));
    fireEvent.click(screen.getByRole('button', { name: '取消' }));

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(mockedSubmitScaleUp).not.toHaveBeenCalled();
  });

  it('keeps operations tab selected and shows sanitized scale-up submit errors', async () => {
    mockedSubmitScaleUp.mockRejectedValue(
      apiError({
        returnCode: '-409108',
        tid: 'tid-999-22222222222222222222222222222222',
        message:
          '当前集群状态不允许扩容 Exception stack select * from system.users jdbc:clickhouse://host password Secret kubeconfig token',
        returnMessage: {
          message:
            '当前集群状态不允许扩容 Exception stack select * from system.users jdbc:clickhouse://host password Secret kubeconfig token',
        },
      }),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));
    fireEvent.click(screen.getByRole('button', { name: '提交扩容' }));
    fireEvent.click(screen.getByRole('button', { name: '确认扩容并查看任务' }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-409108');
    expect(alert).toHaveTextContent('tid-999-22222222222222222222222222222222');
    expect(alert).not.toHaveTextContent(
      /Exception stack|select \*|jdbc:|password|Secret|kubeconfig|token/iu,
    );
    expect(
      screen.getByRole('heading', { name: '滚动重启' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: '运维操作' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
  });

  it('disables duplicate scale-up confirmation while submit is in flight', async () => {
    mockedSubmitScaleUp.mockReturnValue(new Promise(() => undefined));
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '提交扩容' }));
    fireEvent.click(screen.getByRole('button', { name: '确认扩容并查看任务' }));
    fireEvent.click(screen.getByRole('button', { name: '确认扩容并查看任务' }));

    expect(screen.getByRole('button', { name: '确认扩容并查看任务' }))
      .toBeDisabled();
    expect(mockedSubmitScaleUp).toHaveBeenCalledTimes(1);
  });

  it('disables rolling restart when the cluster is not RUNNING', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(clusterDetail({ lifecyclePhase: 'CREATE_FAILED' })),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    expect(screen.getByRole('button', { name: '启动滚动重启' })).toBeDisabled();
    expect(screen.getAllByText('集群未运行').length).toBeGreaterThan(0);
    expect(mockedSubmitRollingRestart).not.toHaveBeenCalled();
  });

  it('disables rolling restart when task handoff is unavailable', async () => {
    render(<ClustersPage />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    expect(screen.getByRole('button', { name: '启动滚动重启' })).toBeDisabled();
    expect(screen.getAllByText('任务详情入口不可用').length).toBeGreaterThan(0);
  });

  it('renders dash plan and disables submit for unsupported replicas', async () => {
    mockedGetCluster.mockResolvedValue(
      envelope(
        clusterDetail({
          spec: {
            ...clusterDetail().spec,
            clickHouseReplicas: 4,
          },
        }),
      ),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    const plan = screen.getByLabelText('滚动重启计划预览');
    expect(within(plan).getByText('-')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '启动滚动重启' })).toBeDisabled();
    expect(screen.getByText('仅支持 2 或 3 副本')).toBeInTheDocument();
  });

  it('does not call rolling restart API when confirmation is cancelled', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '启动滚动重启' }));
    fireEvent.click(screen.getByRole('button', { name: '取消' }));

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(mockedSubmitRollingRestart).not.toHaveBeenCalled();
  });

  it('keeps operations tab selected and shows sanitized submit errors', async () => {
    mockedSubmitRollingRestart.mockRejectedValue(
      apiError({
        returnCode: '-409107',
        tid: 'tid-999-11111111111111111111111111111111',
        message:
          '当前集群状态不允许滚动重启 Exception stack select * from system.users jdbc:clickhouse://host password Secret kubeconfig token',
        returnMessage: {
          message:
            '当前集群状态不允许滚动重启 Exception stack select * from system.users jdbc:clickhouse://host password Secret kubeconfig token',
        },
      }),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));
    fireEvent.click(screen.getByRole('button', { name: '启动滚动重启' }));
    fireEvent.click(screen.getByRole('button', { name: '确认启动并查看任务' }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-409107');
    expect(alert).toHaveTextContent('tid-999-11111111111111111111111111111111');
    expect(alert).not.toHaveTextContent(
      /Exception stack|select \*|jdbc:|password|Secret|kubeconfig|token/iu,
    );
    expect(screen.getByRole('tab', { name: '运维操作' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
  });

  it('disables duplicate rolling restart confirmation while submit is in flight', async () => {
    mockedSubmitRollingRestart.mockReturnValue(new Promise(() => undefined));
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '启动滚动重启' }));
    fireEvent.click(screen.getByRole('button', { name: '确认启动并查看任务' }));
    fireEvent.click(screen.getByRole('button', { name: '确认启动并查看任务' }));

    expect(screen.getByRole('button', { name: '确认启动并查看任务' }))
      .toBeDisabled();
    expect(mockedSubmitRollingRestart).toHaveBeenCalledTimes(1);
  });

  it('opens scale-up confirmation without opening rolling restart confirmation', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '提交扩容' }));

    expect(screen.getByRole('dialog')).toHaveAccessibleName('确认扩容');
    expect(screen.queryByText('确认滚动重启')).not.toBeInTheDocument();
  });

  it('opens rolling restart confirmation without opening scale-up confirmation', async () => {
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '启动滚动重启' }));

    expect(screen.getByRole('dialog')).toHaveAccessibleName('确认滚动重启');
    expect(screen.queryByText('确认扩容')).not.toBeInTheDocument();
  });

  it('keeps rolling restart error when scale-up fails later', async () => {
    mockedSubmitRollingRestart.mockRejectedValue(
      apiError({
        returnCode: '-409107',
        tid: 'tid-999-33333333333333333333333333333333',
        message: '滚动重启请求未被接受',
        returnMessage: { message: '滚动重启请求未被接受' },
      }),
    );
    mockedSubmitScaleUp.mockRejectedValue(
      apiError({
        returnCode: '-409108',
        tid: 'tid-999-44444444444444444444444444444444',
        message: '扩容请求未被接受',
        returnMessage: { message: '扩容请求未被接受' },
      }),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '启动滚动重启' }));
    fireEvent.click(screen.getByRole('button', { name: '确认启动并查看任务' }));
    expect(await screen.findByText('滚动重启请求未被接受')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '提交扩容' }));
    fireEvent.click(screen.getByRole('button', { name: '确认扩容并查看任务' }));

    expect(await screen.findByText('扩容请求未被接受')).toBeInTheDocument();
    expect(screen.getByText('滚动重启请求未被接受')).toBeInTheDocument();
  });

  it('keeps scale-up error when rolling restart fails later', async () => {
    mockedSubmitScaleUp.mockRejectedValue(
      apiError({
        returnCode: '-409108',
        tid: 'tid-999-55555555555555555555555555555555',
        message: '扩容请求未被接受',
        returnMessage: { message: '扩容请求未被接受' },
      }),
    );
    mockedSubmitRollingRestart.mockRejectedValue(
      apiError({
        returnCode: '-409107',
        tid: 'tid-999-66666666666666666666666666666666',
        message: '滚动重启请求未被接受',
        returnMessage: { message: '滚动重启请求未被接受' },
      }),
    );
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '提交扩容' }));
    fireEvent.click(screen.getByRole('button', { name: '确认扩容并查看任务' }));
    expect(await screen.findByText('扩容请求未被接受')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '启动滚动重启' }));
    fireEvent.click(screen.getByRole('button', { name: '确认启动并查看任务' }));

    expect(await screen.findByText('滚动重启请求未被接受')).toBeInTheDocument();
    expect(screen.getByText('扩容请求未被接受')).toBeInTheDocument();
  });

  it('keeps operation in-flight states local to each card', async () => {
    mockedSubmitScaleUp.mockReturnValue(new Promise(() => undefined));
    render(<ClustersPage onOpenTask={vi.fn()} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });
    fireEvent.click(screen.getByRole('tab', { name: '运维操作' }));

    fireEvent.click(screen.getByRole('button', { name: '提交扩容' }));
    fireEvent.click(screen.getByRole('button', { name: '确认扩容并查看任务' }));

    expect(screen.getByRole('button', { name: '确认扩容并查看任务' }))
      .toBeDisabled();
    expect(screen.getByRole('button', { name: '启动滚动重启' })).toBeEnabled();
  });

  it('loads credential tab only after opening it and passes task handoff', async () => {
    const onOpenTask = vi.fn();
    render(<ClustersPage onOpenTask={onOpenTask} />);
    await screen.findByText('ch-prod-olap');
    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    await screen.findByRole('heading', { name: 'ch-prod-olap' });

    fireEvent.click(screen.getByRole('tab', { name: '凭据' }));

    expect(await screen.findByRole('heading', { name: '凭据' })).toBeInTheDocument();
    expect(mockedGetCredential).toHaveBeenCalledWith('cluster-1');
    expect(mockedListCredentialAudits).toHaveBeenCalledWith('cluster-1');
    expect(screen.getByText('admin')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '重置' })).toBeEnabled();
  });
});

function fillValidCreateForm(
  overrides: Partial<{
    name: string;
    namespace: string;
    clickHouseCpu: string;
    clickHouseMemory: string;
    clickHouseDiskSize: string;
    storageClass: string;
    monitoringEnabled: boolean;
  }> = {},
) {
  fireEvent.change(screen.getByLabelText('集群名称'), {
    target: { value: overrides.name ?? 'ch-audit-lake' },
  });
  fireEvent.change(screen.getByLabelText('所属环境'), {
    target: { value: overrides.namespace ?? 'audit-prod' },
  });
  fireEvent.change(screen.getByLabelText('ClickHouse CPU (m)'), {
    target: { value: overrides.clickHouseCpu ?? '250' },
  });
  fireEvent.change(screen.getByLabelText('ClickHouse Memory (Gi)'), {
    target: { value: overrides.clickHouseMemory ?? '1' },
  });
  fireEvent.change(screen.getByLabelText('ClickHouse 数据盘大小 (Gi)'), {
    target: { value: overrides.clickHouseDiskSize ?? '1' },
  });
  fireEvent.change(screen.getByLabelText('StorageClass'), {
    target: { value: overrides.storageClass ?? '' },
  });

  if (overrides.monitoringEnabled === false) {
    fireEvent.click(screen.getByLabelText('是否启用 Prometheus 采集'));
  }
}

function setDisplayedInputValue(label: string, value: string) {
  const input = screen.getByLabelText(label) as HTMLInputElement;
  const valueSetter = Object.getOwnPropertyDescriptor(
    window.HTMLInputElement.prototype,
    'value',
  )?.set;
  expect(valueSetter).toEqual(expect.any(Function));
  valueSetter?.call(input, value);
}

function fillValidDeleteConfirmation() {
  fireEvent.change(screen.getByLabelText('输入集群名称确认删除'), {
    target: { value: 'ch-prod-olap' },
  });
  fireEvent.click(screen.getByLabelText('我确认删除 PVC 与数据'));
}

function rowFor(clusterName: string) {
  const table = screen.getByRole('table', { name: 'ClickHouse 集群列表' });
  const cell = within(table).getByText(clusterName);
  const row = cell.closest('tr');
  expect(row).not.toBeNull();
  return within(row as HTMLElement);
}
