import { useEffect, useState } from 'react';

import type { ApiClientError } from '../api/apiErrors';
import { createNetworkError, isApiClientError } from '../api/apiErrors';
import { getSystemHealth } from '../api/systemApi';
import { AppErrorBanner } from '../components/AppErrorBanner';
import type { BackendStatus } from '../components/BackendStatusBadge';
import { BackendStatusBadge } from '../components/BackendStatusBadge';
import { ReferencePlaceholder } from '../pages/ReferencePlaceholder';
import { ClustersPage } from '../pages/clusters/ClustersPage';
import {
  TaskCenterPage,
  type TaskRouteIntent,
} from '../pages/tasks/TaskCenterPage';
import { appRoutes, type AppRoute } from './appRoutes';

export function AppShell() {
  const [activeRoute, setActiveRoute] = useState<AppRoute>('clusters');
  const [taskRouteIntent, setTaskRouteIntent] =
    useState<TaskRouteIntent | null>(null);
  const [backendStatus, setBackendStatus] =
    useState<BackendStatus>('checking');
  const [backendTid, setBackendTid] = useState<string | null>(null);
  const [backendService, setBackendService] = useState<string | null>(null);
  const [globalError, setGlobalError] = useState<ApiClientError | null>(null);

  useEffect(() => {
    let cancelled = false;

    getSystemHealth()
      .then((result) => {
        if (cancelled) {
          return;
        }
        setBackendStatus('connected');
        setBackendTid(result.tid);
        setBackendService(result.returnMessage.service);
        setGlobalError(null);
      })
      .catch((error: unknown) => {
        if (cancelled) {
          return;
        }
        const normalizedError = isApiClientError(error)
          ? error
          : createNetworkError();
        setBackendStatus('failed');
        setBackendTid(normalizedError.tid);
        setBackendService(null);
        setGlobalError(normalizedError);
      });

    return () => {
      cancelled = true;
    };
  }, []);

  function openTaskDetail(taskId: string) {
    setTaskRouteIntent((current) => ({
      taskId,
      nonce: (current?.nonce ?? 0) + 1,
    }));
    setActiveRoute('tasks');
  }

  function switchRoute(route: AppRoute) {
    if (route === 'tasks') {
      setTaskRouteIntent(null);
    }
    setActiveRoute(route);
  }

  return (
    <div className="app-shell">
      <aside className="app-sidebar">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true" />
          <div>
            <strong>ClickHouse Ops</strong>
            <span>UPMIO 运维平台</span>
          </div>
        </div>

        <nav className="app-nav" aria-label="全局导航">
          {appRoutes.map((route) => (
            <button
              aria-current={route.key === activeRoute ? 'page' : undefined}
              className={route.key === activeRoute ? 'is-active' : undefined}
              key={route.key}
              onClick={() => switchRoute(route.key)}
              type="button"
            >
              <span>{route.eyebrow}</span>
              <strong>{route.label}</strong>
            </button>
          ))}
        </nav>

        <section className="sidebar-note" aria-label="前端边界">
          <strong>前端边界</strong>
          <p>页面只展示后端聚合结果；底层系统访问均由后端统一入口承接。</p>
        </section>
      </aside>

      <main className="app-main">
        <header className="app-topbar">
          <div>
            <p className="eyebrow">Control Plane</p>
            <p className="topbar-title">ClickHouse 运维控制台</p>
          </div>
          <BackendStatusBadge
            service={backendService}
            status={backendStatus}
            tid={backendTid}
          />
        </header>

        <div className="app-content">
          <AppErrorBanner error={globalError} />
          {activeRoute === 'clusters' ? (
            <ClustersPage onOpenTask={openTaskDetail} />
          ) : null}
          {activeRoute === 'tasks' ? (
            <TaskCenterPage
              key={
                taskRouteIntent === null
                  ? 'tasks-list'
                  : `tasks-${taskRouteIntent.taskId}-${taskRouteIntent.nonce}`
              }
              routeIntent={taskRouteIntent}
            />
          ) : null}
          {activeRoute === 'reference' ? <ReferencePlaceholder /> : null}
        </div>
      </main>
    </div>
  );
}
