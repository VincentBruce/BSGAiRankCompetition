import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ReactNode,
  type RefObject,
} from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import { getCluster, getClusterEvents } from '../../api/clusterApi';
import type {
  ClusterDetailResponse,
  ClusterEventsResponse,
  DeleteClusterTarget,
} from '../../api/clusterTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import { LastOperation, StatusBadge } from './ClusterListPage';
import { ClusterCredentialTab } from './ClusterCredentialTab';
import { ClusterDiagnosisTab } from './ClusterDiagnosisTab';
import { ClusterEventsTab } from './ClusterEventsTab';
import { ClusterMonitoringTab } from './ClusterMonitoringTab';
import { ClusterOverviewTab } from './ClusterOverviewTab';
import { ClusterOperationsTab } from './ClusterOperationsTab';
import { ClusterResourcesTab } from './ClusterResourcesTab';
import type { ClusterDetailTab } from './ClustersPage';
import {
  mapLifecyclePhase,
  mapMonitoringStatus,
  mapReadinessStatus,
} from './clusterDisplay';
import {
  getDeleteClusterActionLabel,
  toDeleteTargetFromDetail,
} from './clusterDeleteRules';

type DetailState =
  | { status: 'loading' }
  | { status: 'success'; data: ClusterDetailResponse }
  | { status: 'error'; error: ApiClientError };

type EventsState =
  | { status: 'idle' }
  | { status: 'loading' }
  | { status: 'success'; data: ClusterEventsResponse }
  | { status: 'error'; error: ApiClientError };

interface ClusterDetailPageProps {
  clusterId: string;
  activeTab: ClusterDetailTab;
  onTabChange: (tab: ClusterDetailTab) => void;
  onBack: () => void;
  onOpenTask?: (taskId: string) => void;
  onRequestDelete?: (target: DeleteClusterTarget) => void;
}

export function ClusterDetailPage({
  clusterId,
  activeTab,
  onBack,
  onOpenTask,
  onRequestDelete,
  onTabChange,
}: ClusterDetailPageProps) {
  const [detailState, setDetailState] = useState<DetailState>({ status: 'loading' });
  const [eventsState, setEventsState] = useState<EventsState>({ status: 'idle' });
  const isMountedRef = useRef(true);
  const eventsRequestIdRef = useRef(0);

  useEffect(() => {
    isMountedRef.current = true;
    return () => {
      isMountedRef.current = false;
      eventsRequestIdRef.current += 1;
    };
  }, []);

  useEffect(() => {
    let cancelled = false;

    getCluster(clusterId)
      .then((result) => {
        if (!cancelled) {
          setDetailState({ status: 'success', data: result.returnMessage });
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) {
          setDetailState({ status: 'error', error: normalizeApiError(error) });
        }
      });

    return () => {
      cancelled = true;
    };
  }, [clusterId]);

  const loadEvents = useCallback(() => {
    const requestId = eventsRequestIdRef.current + 1;
    eventsRequestIdRef.current = requestId;
    setEventsState({ status: 'loading' });
    getClusterEvents(clusterId, 50)
      .then((result) => {
        if (isCurrentRequest(isMountedRef, eventsRequestIdRef, requestId)) {
          setEventsState({ status: 'success', data: result.returnMessage });
        }
      })
      .catch((error: unknown) => {
        if (isCurrentRequest(isMountedRef, eventsRequestIdRef, requestId)) {
          setEventsState({ status: 'error', error: normalizeApiError(error) });
        }
      });
  }, [clusterId]);

  if (detailState.status === 'loading') {
    return (
      <section className="page-panel cluster-page">
        <button className="btn" onClick={onBack} type="button">
          返回列表
        </button>
        <p className="state-text">正在加载集群详情</p>
      </section>
    );
  }

  if (detailState.status === 'error') {
    return (
      <section className="page-panel cluster-page">
        <button className="btn" onClick={onBack} type="button">
          返回列表
        </button>
        <AppErrorBanner error={detailState.error} />
      </section>
    );
  }

  const detail = detailState.data;
  const deleteActionLabel = getDeleteClusterActionLabel(detail.lifecyclePhase);

  return (
    <section className="page-panel cluster-page" aria-label="集群详情页面">
      <div className="detail-head">
        <div className="detail-head-actions">
          <button className="btn" onClick={onBack} type="button">
            返回列表
          </button>
          {deleteActionLabel !== null && onRequestDelete !== undefined ? (
            <button
              className="btn danger-soft"
              onClick={() => onRequestDelete(toDeleteTargetFromDetail(detail))}
              type="button"
            >
              {deleteActionLabel}
            </button>
          ) : null}
        </div>
        <div>
          <p className="eyebrow">Cluster Detail</p>
          <h1>{detail.name}</h1>
        </div>
      </div>

      <div className="summary-grid">
        <SummaryItem label="所属环境" value={detail.namespace} mono />
        <SummaryItem label="ClickHouse 副本" value={detail.spec.clickHouseReplicas} />
        <SummaryItem label="Keeper 副本" value={detail.spec.keeperReplicas} />
        <SummaryItem
          label="生命周期"
          value={<StatusBadge value={mapLifecyclePhase(detail.lifecyclePhase)} />}
        />
        <SummaryItem
          label="就绪状态"
          value={<StatusBadge value={mapReadinessStatus(detail.readiness.status)} />}
        />
        <SummaryItem
          label="监控状态"
          value={<StatusBadge value={mapMonitoringStatus(detail.monitoring.status)} />}
        />
        <SummaryItem label="ClickHouse 版本" value={detail.version} mono />
        <SummaryItem
          label="最近任务"
          value={
            <LastOperation
              onOpenTask={onOpenTask}
              operation={detail.lastOperation}
            />
          }
        />
      </div>

      <div className="tabs" role="tablist" aria-label="集群详情">
        <TabButton
          activeTab={activeTab}
          tab="overview"
          onTabChange={onTabChange}
        >
          概览
        </TabButton>
        <TabButton
          activeTab={activeTab}
          tab="resources"
          onTabChange={onTabChange}
        >
          Unit / Pod
        </TabButton>
        <TabButton
          activeTab={activeTab}
          tab="diagnosis"
          onTabChange={onTabChange}
        >
          健康诊断
        </TabButton>
        <TabButton
          activeTab={activeTab}
          tab="monitoring"
          onTabChange={onTabChange}
        >
          监控指标
        </TabButton>
        <TabButton
          activeTab={activeTab}
          tab="operations"
          onTabChange={onTabChange}
        >
          运维操作
        </TabButton>
        <TabButton
          activeTab={activeTab}
          tab="events"
          onTabChange={(tab) => {
            onTabChange(tab);
            if (eventsState.status === 'idle') {
              loadEvents();
            }
          }}
        >
          集群事件
        </TabButton>
        <TabButton
          activeTab={activeTab}
          tab="credential"
          onTabChange={onTabChange}
        >
          凭据
        </TabButton>
      </div>

      {activeTab === 'overview' ? <ClusterOverviewTab detail={detail} /> : null}
      {activeTab === 'resources' ? (
        <ClusterResourcesTab clusterId={detail.id} />
      ) : null}
      {activeTab === 'diagnosis' ? (
        <ClusterDiagnosisTab
          clusterId={detail.id}
          lifecyclePhase={detail.lifecyclePhase}
          onOpenTask={onOpenTask}
        />
      ) : null}
      {activeTab === 'monitoring' ? (
        <ClusterMonitoringTab clusterId={detail.id} />
      ) : null}
      {activeTab === 'operations' ? (
        <ClusterOperationsTab
          clickHouseReplicas={detail.spec.clickHouseReplicas}
          clusterId={detail.id}
          lifecyclePhase={detail.lifecyclePhase}
          onOpenTask={onOpenTask}
        />
      ) : null}
      {activeTab === 'events' ? (
        <ClusterEventsTab eventsState={eventsState} onRefresh={loadEvents} />
      ) : null}
      {activeTab === 'credential' ? (
        <ClusterCredentialTab
          clusterId={detail.id}
          lifecyclePhase={detail.lifecyclePhase}
          onOpenTask={onOpenTask}
        />
      ) : null}
    </section>
  );
}

function SummaryItem({
  label,
  value,
  mono = false,
}: {
  label: string;
  value: string | number | ReactNode;
  mono?: boolean;
}) {
  return (
    <div className="summary-item">
      <span className="label">{label}</span>
      <strong className={mono ? 'mono' : undefined}>{value}</strong>
    </div>
  );
}

function TabButton({
  activeTab,
  children,
  onTabChange,
  tab,
}: {
  activeTab: ClusterDetailTab;
  children: ReactNode;
  onTabChange: (tab: ClusterDetailTab) => void;
  tab: ClusterDetailTab;
}) {
  return (
    <button
      aria-selected={activeTab === tab}
      className={activeTab === tab ? 'is-active' : undefined}
      onClick={() => onTabChange(tab)}
      role="tab"
      type="button"
    >
      {children}
    </button>
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}

function isCurrentRequest(
  isMountedRef: RefObject<boolean>,
  requestIdRef: RefObject<number>,
  requestId: number,
): boolean {
  return isMountedRef.current && requestIdRef.current === requestId;
}
