import { useEffect, useState, type ReactNode } from 'react';

import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import { getClusterResources } from '../../api/clusterApi';
import type {
  ClusterResourcesResponse,
  PodResourceResponse,
  PvcResourceResponse,
  ServiceResourceResponse,
  UnitResourceResponse,
  UnitSetResourceResponse,
} from '../../api/clusterTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import {
  displayText,
  mapResourceReadinessStatus,
  rawMachineDisplay,
} from './clusterDisplay';
import { StatusBadge } from './ClusterListPage';

type ResourcesState =
  | { status: 'loading' }
  | { status: 'success'; data: ClusterResourcesResponse }
  | { status: 'error'; error: ApiClientError };

export function ClusterResourcesTab({ clusterId }: { clusterId: string }) {
  const [resourcesState, setResourcesState] = useState<ResourcesState>({
    status: 'loading',
  });

  useEffect(() => {
    let cancelled = false;

    getClusterResources(clusterId)
      .then((result) => {
        if (!cancelled) {
          setResourcesState({ status: 'success', data: result.returnMessage });
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) {
          setResourcesState({ status: 'error', error: normalizeApiError(error) });
        }
      });

    return () => {
      cancelled = true;
    };
  }, [clusterId]);

  return (
    <div className="tab-panel" role="tabpanel">
      {resourcesState.status === 'loading' ? (
        <p className="state-text">正在加载 Unit / Pod 资源</p>
      ) : null}
      {resourcesState.status === 'error' ? (
        <AppErrorBanner error={resourcesState.error} />
      ) : null}
      {resourcesState.status === 'success' ? (
        <ResourcesContent data={resourcesState.data} />
      ) : null}
    </div>
  );
}

function ResourcesContent({ data }: { data: ClusterResourcesResponse }) {
  return (
    <div className="resource-sections">
      {data.unattributedPvcCount > 0 ? (
        <p className="notice">发现 {data.unattributedPvcCount} 个归属不明 PVC</p>
      ) : null}
      <UnitSetSection items={data.unitSets} />
      <UnitSection items={data.units} />
      <PodSection items={data.pods} />
      <ServiceSection items={data.services} />
      <PvcSection items={data.pvcs} />
    </div>
  );
}

function UnitSetSection({ items }: { items: UnitSetResourceResponse[] }) {
  return (
    <ResourceSection emptyText="暂无 UnitSet 资源" title="UnitSet">
      {items.length > 0 ? (
        <table aria-label="UnitSet 资源">
          <thead>
            <tr>
              <th>Component</th>
              <th>Name</th>
              <th>Namespace</th>
              <th>desiredReplicas</th>
              <th>readyReplicas</th>
              <th>readinessStatus</th>
              <th>observedStatus</th>
              <th>reasonCode</th>
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={`${item.namespace}/${item.name}`}>
                <td className="mono">{item.component}</td>
                <td className="mono">{item.name}</td>
                <td className="mono">{item.namespace}</td>
                <td>{displayText(item.desiredReplicas)}</td>
                <td>{displayText(item.readyReplicas)}</td>
                <td>
                  <StatusBadge value={mapResourceReadinessStatus(item.readinessStatus)} />
                </td>
                <td>
                  <StatusBadge value={rawMachineDisplay(item.observedStatus)} />
                </td>
                <td className="mono">{displayText(item.reasonCode)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : null}
    </ResourceSection>
  );
}

function UnitSection({ items }: { items: UnitResourceResponse[] }) {
  return (
    <ResourceSection emptyText="暂无 Unit 资源" title="Unit">
      {items.length > 0 ? (
        <table aria-label="Unit 资源">
          <thead>
            <tr>
              <th>Component</th>
              <th>Name</th>
              <th>Namespace</th>
              <th>Pod</th>
              <th>readinessStatus</th>
              <th>observedStatus</th>
              <th>reasonCode</th>
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={`${item.namespace}/${item.name}`}>
                <td className="mono">{item.component}</td>
                <td className="mono">{item.name}</td>
                <td className="mono">{item.namespace}</td>
                <td className="mono">{displayText(item.podName)}</td>
                <td>
                  <StatusBadge value={mapResourceReadinessStatus(item.readinessStatus)} />
                </td>
                <td>
                  <StatusBadge value={rawMachineDisplay(item.observedStatus)} />
                </td>
                <td className="mono">{displayText(item.reasonCode)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : null}
    </ResourceSection>
  );
}

function PodSection({ items }: { items: PodResourceResponse[] }) {
  return (
    <ResourceSection emptyText="暂无 Pod 资源" title="Pod">
      {items.length > 0 ? (
        <table aria-label="Pod 资源">
          <thead>
            <tr>
              <th>Component</th>
              <th>Name</th>
              <th>Namespace</th>
              <th>phase</th>
              <th>ready</th>
              <th>restartCount</th>
              <th>nodeName</th>
              <th>reasonCode</th>
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={`${item.namespace}/${item.name}`}>
                <td className="mono">{item.component}</td>
                <td className="mono">{item.name}</td>
                <td className="mono">{item.namespace}</td>
                <td>
                  <StatusBadge value={rawMachineDisplay(item.phase)} />
                </td>
                <td>{item.ready ? 'true' : 'false'}</td>
                <td>{item.restartCount}</td>
                <td className="mono">{displayText(item.nodeName)}</td>
                <td className="mono">{displayText(item.reasonCode)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : null}
    </ResourceSection>
  );
}

function ServiceSection({ items }: { items: ServiceResourceResponse[] }) {
  return (
    <ResourceSection emptyText="暂无 Service 资源" title="Service">
      {items.length > 0 ? (
        <table aria-label="Service 资源">
          <thead>
            <tr>
              <th>Component</th>
              <th>Name</th>
              <th>Namespace</th>
              <th>type</th>
              <th>ports</th>
              <th>clusterIp</th>
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={`${item.namespace}/${item.name}`}>
                <td className="mono">{item.component}</td>
                <td className="mono">{item.name}</td>
                <td className="mono">{item.namespace}</td>
                <td>
                  <StatusBadge value={rawMachineDisplay(item.type)} />
                </td>
                <td className="mono">
                  {item.ports
                    .map((port) => `${port.name}:${port.port}/${port.protocol}`)
                    .join(', ')}
                </td>
                <td className="mono">{displayText(item.clusterIp)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : null}
    </ResourceSection>
  );
}

function PvcSection({ items }: { items: PvcResourceResponse[] }) {
  return (
    <ResourceSection emptyText="暂无 PVC 资源" title="PVC">
      {items.length > 0 ? (
        <table aria-label="PVC 资源">
          <thead>
            <tr>
              <th>Component</th>
              <th>Name</th>
              <th>Namespace</th>
              <th>phase</th>
              <th>capacity</th>
              <th>storageClass</th>
              <th>volumeName</th>
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={`${item.namespace}/${item.name}`}>
                <td className="mono">{item.component}</td>
                <td className="mono">{item.name}</td>
                <td className="mono">{item.namespace}</td>
                <td>
                  <StatusBadge value={rawMachineDisplay(item.phase)} />
                </td>
                <td>{displayText(item.capacity)}</td>
                <td className="mono">{displayText(item.storageClass)}</td>
                <td className="mono">{displayText(item.volumeName)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : null}
    </ResourceSection>
  );
}

function ResourceSection({
  children,
  emptyText,
  title,
}: {
  children: ReactNode;
  emptyText: string;
  title: string;
}) {
  return (
    <section className="section-block">
      <div className="section-head">
        <h2>{title}</h2>
      </div>
      {children ?? <p className="state-text">{emptyText}</p>}
    </section>
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
