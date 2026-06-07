import { useMemo } from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import type {
  OperationTaskStatusFilter,
  OperationTaskTypeFilter,
  TaskListItemResponse,
  TaskListQuery,
  TaskListResponse,
} from '../../api/taskTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import { StatusBadge } from '../clusters/ClusterListPage';
import {
  displayNullable,
  displayTaskClusterName,
  mapTaskStatus,
  mapTaskType,
} from './taskDisplay';

type ListState =
  | { status: 'loading' }
  | { status: 'success'; data: TaskListResponse }
  | { status: 'error'; error: ApiClientError };

interface TaskListPageProps {
  query: TaskListQuery;
  queryDraft: {
    type: OperationTaskTypeFilter;
    status: OperationTaskStatusFilter;
  };
  listState: ListState;
  onUpdateDraftType: (type: OperationTaskTypeFilter) => void;
  onUpdateDraftStatus: (status: OperationTaskStatusFilter) => void;
  onQuery: () => void;
  onReset: () => void;
  onRefresh: () => void;
  onPageChange: (page: number) => void;
  onOpenDetail: (taskId: string) => void;
}

export function TaskListPage({
  listState,
  onOpenDetail,
  onPageChange,
  onQuery,
  onRefresh,
  onReset,
  onUpdateDraftStatus,
  onUpdateDraftType,
  query,
  queryDraft,
}: TaskListPageProps) {
  const totalPages = useMemo(() => {
    if (listState.status !== 'success') {
      return 1;
    }

    return Math.max(1, Math.ceil(listState.data.total / query.size));
  }, [listState, query.size]);

  return (
    <section className="page-panel task-page" aria-label="任务中心页面">
      <div className="page-head">
        <div>
          <p className="eyebrow">Tasks</p>
          <h1>任务中心</h1>
        </div>
      </div>

      <form
        className="task-toolbar"
        onSubmit={(event) => {
          event.preventDefault();
          onQuery();
        }}
      >
        <label>
          <span>任务类型</span>
          <select
            name="type"
            onChange={(event) =>
              onUpdateDraftType(event.target.value as OperationTaskTypeFilter)
            }
            value={queryDraft.type}
          >
            <option value="">全部</option>
            <option value="CREATE">创建集群</option>
            <option value="DELETE">删除集群</option>
            <option value="HEALTH_DIAGNOSIS">健康诊断</option>
            <option value="ROLLING_RESTART">滚动重启</option>
            <option value="SCALE_OUT">副本扩容</option>
            <option value="CREDENTIAL_RESET">重置凭据</option>
          </select>
        </label>
        <label>
          <span>任务状态</span>
          <select
            name="status"
            onChange={(event) =>
              onUpdateDraftStatus(event.target.value as OperationTaskStatusFilter)
            }
            value={queryDraft.status}
          >
            <option value="">全部</option>
            <option value="PENDING">待执行</option>
            <option value="RUNNING">进行中</option>
            <option value="SUCCEEDED">成功</option>
            <option value="FAILED">失败</option>
            <option value="TIMEOUT">超时</option>
          </select>
        </label>
        <div className="toolbar-actions">
          <button className="btn primary" type="submit">
            查询
          </button>
          <button className="btn" onClick={onReset} type="button">
            重置
          </button>
          <button className="btn" onClick={onRefresh} type="button">
            刷新
          </button>
        </div>
      </form>

      {listState.status === 'error' ? (
        <AppErrorBanner error={listState.error} />
      ) : null}

      <div className="table-card" aria-busy={listState.status === 'loading'}>
        {listState.status === 'loading' ? (
          <p className="state-text">正在加载任务列表</p>
        ) : null}

        {listState.status === 'success' && listState.data.items.length === 0 ? (
          <p className="state-text">暂无任务</p>
        ) : null}

        {listState.status === 'success' && listState.data.items.length > 0 ? (
          <TaskListTable
            onOpenDetail={onOpenDetail}
            tasks={listState.data.items}
          />
        ) : null}
      </div>

      <div className="pagination" aria-label="任务列表分页">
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

function TaskListTable({
  onOpenDetail,
  tasks,
}: {
  onOpenDetail: (taskId: string) => void;
  tasks: TaskListItemResponse[];
}) {
  return (
    <div className="table-scroll">
      <table aria-label="任务列表">
        <thead>
          <tr>
            <th>任务 ID</th>
            <th>类型</th>
            <th>集群</th>
            <th>命名空间</th>
            <th>状态</th>
            <th>开始时间</th>
            <th>结束时间</th>
            <th>创建时间</th>
            <th>失败原因</th>
            <th>入口</th>
          </tr>
        </thead>
        <tbody>
          {tasks.map((task) => (
            <tr key={task.id}>
              <td className="mono">{task.id}</td>
              <td>
                <StatusBadge value={mapTaskType(task.type)} />
              </td>
              <td>{displayTaskClusterName(task.clusterName)}</td>
              <td className="mono">{displayNullable(task.namespace)}</td>
              <td>
                <StatusBadge value={mapTaskStatus(task.status)} />
              </td>
              <td className="mono">{displayNullable(task.startedAt)}</td>
              <td className="mono">{displayNullable(task.finishedAt)}</td>
              <td className="mono">{task.createdAt}</td>
              <td>{displayNullable(task.failureReason)}</td>
              <td>
                <button
                  className="btn"
                  onClick={() => onOpenDetail(task.id)}
                  type="button"
                >
                  查看详情
                </button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
