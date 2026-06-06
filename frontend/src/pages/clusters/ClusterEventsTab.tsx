import type { ApiClientError } from '../../api/apiErrors';
import type { ClusterEventsResponse } from '../../api/clusterTypes';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import { displayText, rawMachineDisplay, sanitizeDisplayText } from './clusterDisplay';
import { StatusBadge } from './ClusterListPage';

type EventsState =
  | { status: 'idle' }
  | { status: 'loading' }
  | { status: 'success'; data: ClusterEventsResponse }
  | { status: 'error'; error: ApiClientError };

export function ClusterEventsTab({
  eventsState,
  onRefresh,
}: {
  eventsState: EventsState;
  onRefresh: () => void;
}) {
  return (
    <div className="tab-panel" role="tabpanel">
      <div className="section-head">
        <h2>集群事件</h2>
        <button className="btn" onClick={onRefresh} type="button">
          刷新事件
        </button>
      </div>
      {eventsState.status === 'idle' || eventsState.status === 'loading' ? (
        <p className="state-text">正在加载集群事件</p>
      ) : null}
      {eventsState.status === 'error' ? (
        <AppErrorBanner error={eventsState.error} />
      ) : null}
      {eventsState.status === 'success' ? (
        <EventsTable data={eventsState.data} />
      ) : null}
    </div>
  );
}

function EventsTable({ data }: { data: ClusterEventsResponse }) {
  if (data.items.length === 0) {
    return <p className="state-text">暂无集群事件</p>;
  }

  return (
    <div className="table-scroll">
      <table aria-label="集群事件">
        <thead>
          <tr>
            <th>lastSeenAt</th>
            <th>involvedObjectKind</th>
            <th>involvedObjectName</th>
            <th>type</th>
            <th>reason</th>
            <th>message</th>
            <th>count</th>
          </tr>
        </thead>
        <tbody>
          {data.items.map((item) => (
            <tr key={`${item.involvedObjectKind}/${item.involvedObjectName}/${item.reason}`}>
              <td className="mono">{displayText(item.lastSeenAt)}</td>
              <td className="mono">{item.involvedObjectKind}</td>
              <td className="mono">{item.involvedObjectName}</td>
              <td>
                <StatusBadge value={rawMachineDisplay(item.type)} />
              </td>
              <td className="mono">{item.reason}</td>
              <td>{sanitizeDisplayText(item.message)}</td>
              <td>{displayText(item.count)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
