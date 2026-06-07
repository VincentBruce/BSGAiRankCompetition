import { useMemo } from 'react';

import { AppErrorBanner } from '../../components/AppErrorBanner';
import type { ApiClientError } from '../../api/apiErrors';
import type {
  ClusterLifecyclePhaseFilter,
  ClusterListItemResponse,
  ClusterListQuery,
  ClusterListResponse,
  DeleteClusterTarget,
} from '../../api/clusterTypes';
import {
  displayText,
  mapLastOperationStatus,
  mapLifecyclePhase,
  mapMonitoringStatus,
  mapReadinessStatus,
} from './clusterDisplay';
import {
  getDeleteClusterActionLabel,
  toDeleteTargetFromListItem,
} from './clusterDeleteRules';

type ListState =
  | { status: 'loading' }
  | { status: 'success'; data: ClusterListResponse }
  | { status: 'error'; error: ApiClientError };

interface ClusterListPageProps {
  query: ClusterListQuery;
  queryDraft: {
    keyword: string;
    phase: ClusterLifecyclePhaseFilter;
  };
  listState: ListState;
  onUpdateDraftKeyword: (keyword: string) => void;
  onUpdateDraftPhase: (phase: ClusterLifecyclePhaseFilter) => void;
  onQuery: () => void;
  onReset: () => void;
  onPageChange: (page: number) => void;
  onOpenCreate: () => void;
  onOpenDetail: (clusterId: string) => void;
  onOpenTask?: (taskId: string) => void;
  onRequestDelete?: (target: DeleteClusterTarget) => void;
  taskHandoffAvailable: boolean;
}

export function ClusterListPage({
  queryDraft,
  query,
  listState,
  onQuery,
  onReset,
  onPageChange,
  onOpenCreate,
  onOpenDetail,
  onOpenTask,
  onRequestDelete,
  onUpdateDraftKeyword,
  onUpdateDraftPhase,
  taskHandoffAvailable,
}: ClusterListPageProps) {
  const totalPages = useMemo(() => {
    if (listState.status !== 'success') {
      return 1;
    }

    return Math.max(1, Math.ceil(listState.data.total / query.size));
  }, [listState, query.size]);

  return (
    <section className="page-panel cluster-page" aria-label="集群列表页面">
      <div className="page-head">
        <div>
          <p className="eyebrow">Clusters</p>
          <h1>ClickHouse 集群</h1>
        </div>
        <div className="page-head-actions">
          <button
            className="btn primary"
            disabled={!taskHandoffAvailable}
            onClick={onOpenCreate}
            type="button"
          >
            创建集群
          </button>
          {!taskHandoffAvailable ? (
            <span className="field-hint">任务详情入口不可用</span>
          ) : null}
        </div>
      </div>

      <form
        className="cluster-toolbar"
        onSubmit={(event) => {
          event.preventDefault();
          onQuery();
        }}
      >
        <label>
          <span>关键词</span>
          <input
            name="keyword"
            onChange={(event) => onUpdateDraftKeyword(event.target.value)}
            placeholder="集群名 / 所属环境"
            type="search"
            value={queryDraft.keyword}
          />
        </label>
        <label>
          <span>生命周期状态</span>
          <select
            name="phase"
            onChange={(event) =>
              onUpdateDraftPhase(event.target.value as ClusterLifecyclePhaseFilter)
            }
            value={queryDraft.phase}
          >
            <option value="">全部</option>
            <option value="CREATING">创建中</option>
            <option value="RUNNING">运行中</option>
            <option value="DELETING">删除中</option>
            <option value="CREATE_FAILED">创建失败</option>
            <option value="DELETE_FAILED">删除失败</option>
          </select>
        </label>
        <div className="toolbar-actions">
          <button className="btn primary" type="submit">
            查询
          </button>
          <button className="btn" onClick={onReset} type="button">
            重置
          </button>
        </div>
      </form>

      {listState.status === 'error' ? (
        <AppErrorBanner error={listState.error} />
      ) : null}

      <div className="table-card" aria-busy={listState.status === 'loading'}>
        {listState.status === 'loading' ? (
          <p className="state-text">正在加载集群列表</p>
        ) : null}

        {listState.status === 'success' && listState.data.items.length === 0 ? (
          <p className="state-text">暂无集群</p>
        ) : null}

        {listState.status === 'success' && listState.data.items.length > 0 ? (
          <ClusterListTable
            clusters={listState.data.items}
            onOpenDetail={onOpenDetail}
            onOpenTask={onOpenTask}
            onRequestDelete={onRequestDelete}
          />
        ) : null}
      </div>

      <div className="pagination" aria-label="集群列表分页">
        <button
          className="btn"
          disabled={query.page <= 1}
          onClick={() => onPageChange(Math.max(1, query.page - 1))}
          type="button"
        >
          上一页
        </button>
        <span>
          第 {query.page} / {totalPages} 页
        </span>
        <button
          className="btn"
          disabled={query.page >= totalPages}
          onClick={() => onPageChange(query.page + 1)}
          type="button"
        >
          下一页
        </button>
      </div>
    </section>
  );
}

function ClusterListTable({
  clusters,
  onOpenDetail,
  onOpenTask,
  onRequestDelete,
}: {
  clusters: ClusterListItemResponse[];
  onOpenDetail: (clusterId: string) => void;
  onOpenTask?: (taskId: string) => void;
  onRequestDelete?: (target: DeleteClusterTarget) => void;
}) {
  return (
    <div className="table-scroll">
      <table aria-label="ClickHouse 集群列表">
        <thead>
          <tr>
            <th>集群名称</th>
            <th>所属环境</th>
            <th>副本数</th>
            <th>生命周期</th>
            <th>就绪</th>
            <th>监控</th>
            <th>最近操作</th>
            <th>创建时间</th>
            <th>入口</th>
          </tr>
        </thead>
        <tbody>
          {clusters.map((cluster) => (
            <tr key={cluster.id}>
              <td className="mono">{cluster.name}</td>
              <td className="mono">{cluster.namespace}</td>
              <td>
                CH {cluster.clickHouseReplicas} / Keeper {cluster.keeperReplicas}
              </td>
              <td>
                <StatusBadge value={mapLifecyclePhase(cluster.lifecyclePhase)} />
              </td>
              <td>
                <StatusBadge value={mapReadinessStatus(cluster.readiness.status)} />
                {cluster.readiness.reasonCode !== null ? (
                  <span className="subtle mono">{cluster.readiness.reasonCode}</span>
                ) : null}
              </td>
              <td>
                <StatusBadge value={mapMonitoringStatus(cluster.monitoring.status)} />
              </td>
              <td>
                <LastOperation
                  onOpenTask={onOpenTask}
                  operation={cluster.lastOperation}
                />
              </td>
              <td className="mono">{cluster.createdAt}</td>
              <td>
                <span className="action-cell">
                  <button
                    className="btn"
                    onClick={() => onOpenDetail(cluster.id)}
                    type="button"
                  >
                    查看详情
                  </button>
                  <DeleteActionButton
                    cluster={cluster}
                    onRequestDelete={onRequestDelete}
                  />
                </span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function DeleteActionButton({
  cluster,
  onRequestDelete,
}: {
  cluster: ClusterListItemResponse;
  onRequestDelete?: (target: DeleteClusterTarget) => void;
}) {
  const label = getDeleteClusterActionLabel(cluster.lifecyclePhase);
  if (label === null || onRequestDelete === undefined) {
    return null;
  }

  return (
    <button
      className="btn danger-soft"
      onClick={() => onRequestDelete(toDeleteTargetFromListItem(cluster))}
      type="button"
    >
      {label}
    </button>
  );
}

export function LastOperation({
  onOpenTask,
  operation,
}: {
  onOpenTask?: (taskId: string) => void;
  operation: ClusterListItemResponse['lastOperation'];
}) {
  if (operation === null) {
    return <span className="subtle">暂无最近任务</span>;
  }

  return (
    <span className="stacked-cell">
      <span className="mono">{operation.type}</span>
      <StatusBadge value={mapLastOperationStatus(operation.status)} />
      {onOpenTask !== undefined ? (
        <button
          className="link-button mono"
          onClick={() => onOpenTask(operation.taskId)}
          type="button"
        >
          查看任务 {displayText(operation.taskId)}
        </button>
      ) : (
        <span className="subtle mono">{displayText(operation.taskId)}</span>
      )}
      <span className="subtle mono">{operation.createdAt}</span>
    </span>
  );
}

export function StatusBadge({ value }: { value: { text: string; tone: string } }) {
  return <span className={`status-badge status-badge--${value.tone}`}>{value.text}</span>;
}
