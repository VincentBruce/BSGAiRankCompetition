import { useEffect, useState } from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import { deleteCluster, listClusters } from '../../api/clusterApi';
import type {
  ClusterLifecyclePhaseFilter,
  ClusterListQuery,
  ClusterListResponse,
  DeleteClusterTarget,
} from '../../api/clusterTypes';
import { ClusterDetailPage } from './ClusterDetailPage';
import { ClusterListPage } from './ClusterListPage';
import { CreateClusterPage } from './CreateClusterPage';
import { DeleteClusterConfirmDialog } from './DeleteClusterConfirmDialog';

export type ClusterView = 'list' | 'detail' | 'create';
export type ClusterDetailTab =
  | 'overview'
  | 'resources'
  | 'diagnosis'
  | 'monitoring'
  | 'operations'
  | 'events'
  | 'credential';

type ListState =
  | { status: 'loading' }
  | { status: 'success'; data: ClusterListResponse }
  | { status: 'error'; error: ApiClientError };

const pageSize = 20;

export function ClustersPage({
  onOpenTask,
}: {
  onOpenTask?: (taskId: string) => void;
}) {
  const [view, setView] = useState<ClusterView>('list');
  const [clusterId, setClusterId] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<ClusterDetailTab>('overview');
  const [keyword, setKeyword] = useState('');
  const [phase, setPhase] = useState<ClusterLifecyclePhaseFilter>('');
  const [draftKeyword, setDraftKeyword] = useState('');
  const [draftPhase, setDraftPhase] = useState<ClusterLifecyclePhaseFilter>('');
  const [page, setPage] = useState(1);
  const [reloadKey, setReloadKey] = useState(0);
  const [listState, setListState] = useState<ListState>({ status: 'loading' });
  const [deleteTarget, setDeleteTarget] = useState<DeleteClusterTarget | null>(
    null,
  );

  const query: ClusterListQuery = {
    keyword,
    phase,
    page,
    size: pageSize,
  };

  useEffect(() => {
    if (view !== 'list') {
      return;
    }

    let cancelled = false;
    const currentQuery: ClusterListQuery = {
      keyword,
      phase,
      page,
      size: pageSize,
    };

    listClusters(currentQuery)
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
  }, [keyword, page, phase, reloadKey, view]);

  function handleRequestDelete(target: DeleteClusterTarget) {
    setDeleteTarget((current) => current ?? target);
  }

  async function handleSubmitDelete(target: DeleteClusterTarget) {
    if (onOpenTask === undefined) {
      return;
    }

    const result = await deleteCluster(target.id);
    onOpenTask(result.returnMessage.taskId);
  }

  const deleteDialog =
    deleteTarget !== null &&
    (view === 'detail' ||
      (view === 'list' &&
        listState.status === 'success' &&
        listState.data.items.length > 0)) ? (
      <DeleteClusterConfirmDialog
        onClose={() => setDeleteTarget(null)}
        onSubmit={handleSubmitDelete}
        target={deleteTarget}
      />
    ) : null;

  if (view === 'detail' && clusterId !== null) {
    return (
      <>
        <ClusterDetailPage
          activeTab={activeTab}
          clusterId={clusterId}
          onBack={() => setView('list')}
          onOpenTask={onOpenTask}
          onRequestDelete={
            onOpenTask === undefined ? undefined : handleRequestDelete
          }
          onTabChange={setActiveTab}
        />
        {deleteDialog}
      </>
    );
  }

  if (view === 'create') {
    return (
      <CreateClusterPage
        onBack={() => setView('list')}
        onOpenTask={onOpenTask}
      />
    );
  }

  return (
    <>
      <ClusterListPage
        listState={listState}
        onOpenCreate={() => {
          if (onOpenTask !== undefined) {
            setView('create');
          }
        }}
        onOpenDetail={(nextClusterId) => {
          setClusterId(nextClusterId);
          setActiveTab('overview');
          setView('detail');
        }}
        onOpenTask={onOpenTask}
        onPageChange={(nextPage) => {
          setListState({ status: 'loading' });
          setPage(nextPage);
          setReloadKey((current) => current + 1);
        }}
        onQuery={() => {
          setListState({ status: 'loading' });
          setKeyword(draftKeyword);
          setPhase(draftPhase);
          setPage(1);
          setReloadKey((current) => current + 1);
        }}
        onRequestDelete={
          onOpenTask === undefined ? undefined : handleRequestDelete
        }
        onReset={() => {
          setListState({ status: 'loading' });
          setDraftKeyword('');
          setDraftPhase('');
          setKeyword('');
          setPhase('');
          setPage(1);
          setReloadKey((current) => current + 1);
        }}
        onUpdateDraftKeyword={setDraftKeyword}
        onUpdateDraftPhase={setDraftPhase}
        query={query}
        queryDraft={{ keyword: draftKeyword, phase: draftPhase }}
        taskHandoffAvailable={onOpenTask !== undefined}
      />
      {deleteDialog}
    </>
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
