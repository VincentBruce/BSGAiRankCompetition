import { useEffect, useState } from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import { listTasks } from '../../api/taskApi';
import type {
  OperationTaskStatusFilter,
  OperationTaskTypeFilter,
  TaskListQuery,
  TaskListResponse,
} from '../../api/taskTypes';
import { TaskDetailPage } from './TaskDetailPage';
import { TaskListPage } from './TaskListPage';

export type TaskCenterView = 'list' | 'detail';

export interface TaskRouteIntent {
  taskId: string;
  nonce: number;
}

type ListState =
  | { status: 'loading' }
  | { status: 'success'; data: TaskListResponse }
  | { status: 'error'; error: ApiClientError };

interface TaskCenterPageProps {
  routeIntent: TaskRouteIntent | null;
}

const pageSize = 20;

export function TaskCenterPage({ routeIntent }: TaskCenterPageProps) {
  const [view, setView] = useState<TaskCenterView>(
    routeIntent === null ? 'list' : 'detail',
  );
  const [taskId, setTaskId] = useState<string | null>(
    routeIntent?.taskId ?? null,
  );
  const [detailReloadSignal, setDetailReloadSignal] = useState(
    routeIntent?.nonce ?? 0,
  );
  const [dismissedIntentNonce, setDismissedIntentNonce] = useState<number | null>(
    null,
  );
  const [type, setType] = useState<OperationTaskTypeFilter>('');
  const [status, setStatus] = useState<OperationTaskStatusFilter>('');
  const [draftType, setDraftType] = useState<OperationTaskTypeFilter>('');
  const [draftStatus, setDraftStatus] = useState<OperationTaskStatusFilter>('');
  const [page, setPage] = useState(1);
  const [reloadKey, setReloadKey] = useState(0);
  const [listState, setListState] = useState<ListState>({ status: 'loading' });

  const query: TaskListQuery = {
    type,
    status,
    page,
    size: pageSize,
  };

  const activeIntent =
    routeIntent !== null && routeIntent.nonce !== dismissedIntentNonce
      ? routeIntent
      : null;
  const effectiveView = activeIntent === null ? view : 'detail';
  const effectiveTaskId = activeIntent?.taskId ?? taskId;
  const effectiveReloadSignal = activeIntent?.nonce ?? detailReloadSignal;

  useEffect(() => {
    if (effectiveView !== 'list') {
      return undefined;
    }

    let cancelled = false;
    const currentQuery: TaskListQuery = {
      type,
      status,
      page,
      size: pageSize,
    };

    listTasks(currentQuery)
      .then((result) => {
        if (!cancelled) {
          setListState({ status: 'success', data: result.returnMessage });
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) {
          setListState({ status: 'error', error: normalizeApiError(error) });
        }
      });

    return () => {
      cancelled = true;
    };
  }, [effectiveView, page, reloadKey, status, type]);

  if (effectiveView === 'detail' && effectiveTaskId !== null) {
    return (
      <TaskDetailPage
        key={`${effectiveTaskId}-${effectiveReloadSignal}`}
        onBack={() => {
          if (activeIntent !== null) {
            setDismissedIntentNonce(activeIntent.nonce);
          }
          setView('list');
        }}
        taskId={effectiveTaskId}
      />
    );
  }

  return (
    <TaskListPage
      listState={listState}
      onOpenDetail={(nextTaskId) => {
        setTaskId(nextTaskId);
        setDetailReloadSignal((current) => current + 1);
        setDismissedIntentNonce(null);
        setView('detail');
      }}
      onPageChange={(nextPage) => {
        setListState({ status: 'loading' });
        setPage(nextPage);
        setReloadKey((current) => current + 1);
      }}
      onQuery={() => {
        setListState({ status: 'loading' });
        setType(draftType);
        setStatus(draftStatus);
        setPage(1);
        setReloadKey((current) => current + 1);
      }}
      onRefresh={() => {
        setListState({ status: 'loading' });
        setReloadKey((current) => current + 1);
      }}
      onReset={() => {
        setListState({ status: 'loading' });
        setDraftType('');
        setDraftStatus('');
        setType('');
        setStatus('');
        setPage(1);
        setReloadKey((current) => current + 1);
      }}
      onUpdateDraftStatus={setDraftStatus}
      onUpdateDraftType={setDraftType}
      query={query}
      queryDraft={{ type: draftType, status: draftStatus }}
    />
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
