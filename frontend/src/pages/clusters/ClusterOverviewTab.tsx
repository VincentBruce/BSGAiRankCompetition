import type {
  ClusterDetailResponse,
  UnitSetResourceResponse,
} from '../../api/clusterTypes';
import {
  displayText,
  formatEvidenceCount,
  mapResourceReadinessStatus,
  rawMachineDisplay,
} from './clusterDisplay';
import { StatusBadge } from './ClusterListPage';

export function ClusterOverviewTab({ detail }: { detail: ClusterDetailResponse }) {
  return (
    <div className="tab-panel" role="tabpanel">
      <section className="section-block">
        <div className="section-head">
          <h2>规格摘要</h2>
        </div>
        <dl className="metric-grid">
          <Metric label="CPU" value={detail.spec.cpu} />
          <Metric label="Memory" value={detail.spec.memory} />
          <Metric label="Disk" value={detail.spec.diskSize} />
          <Metric label="StorageClass" value={detail.spec.storageClass} />
          <Metric
            label="monitoringEnabled"
            value={detail.spec.monitoringEnabled ? 'true' : 'false'}
          />
        </dl>
      </section>

      <section className="section-block">
        <div className="section-head">
          <h2>readiness evidence</h2>
        </div>
        <dl className="metric-grid" aria-label="readiness evidence">
          <Metric
            label="CH 期望"
            value={formatEvidenceCount(detail.readiness.evidence, 'clickHouseExpected')}
          />
          <Metric
            label="CH 就绪"
            value={formatEvidenceCount(detail.readiness.evidence, 'clickHouseReady')}
          />
          <Metric
            label="Keeper 期望"
            value={formatEvidenceCount(detail.readiness.evidence, 'keeperExpected')}
          />
          <Metric
            label="Keeper 就绪"
            value={formatEvidenceCount(detail.readiness.evidence, 'keeperReady')}
          />
        </dl>
      </section>

      <section className="section-block">
        <div className="section-head">
          <h2>UnitSet 摘要</h2>
        </div>
        {detail.unitSets.length === 0 ? (
          <p className="state-text">暂无 UnitSet 数据</p>
        ) : (
          <div className="unitset-cards">
            <UnitSetCard title="ClickHouse UnitSet" unitSet={findUnitSet(detail, 'CLICKHOUSE')} />
            <UnitSetCard title="Keeper UnitSet" unitSet={findUnitSet(detail, 'KEEPER')} />
          </div>
        )}
      </section>
    </div>
  );
}

function UnitSetCard({
  title,
  unitSet,
}: {
  title: string;
  unitSet: UnitSetResourceResponse | null;
}) {
  if (unitSet === null) {
    return (
      <article className="resource-card">
        <h3>{title}</h3>
        <p className="state-text">暂无数据</p>
      </article>
    );
  }

  return (
    <article className="resource-card">
      <div className="resource-card__head">
        <h3>{title}</h3>
        <StatusBadge value={mapResourceReadinessStatus(unitSet.readinessStatus)} />
      </div>
      <dl className="resource-dl">
        <Metric label="名称" value={unitSet.name} />
        <Metric label="Namespace" value={unitSet.namespace} />
        <Metric label="desiredReplicas" value={displayText(unitSet.desiredReplicas)} />
        <Metric label="readyReplicas" value={displayText(unitSet.readyReplicas)} />
        <Metric
          label="observedStatus"
          value={rawMachineDisplay(unitSet.observedStatus).text}
        />
        <Metric label="reasonCode" value={displayText(unitSet.reasonCode)} />
      </dl>
    </article>
  );
}

function Metric({
  label,
  value,
}: {
  label: string;
  value: string | number | boolean | null | undefined;
}) {
  return (
    <div>
      <dt>{label}</dt>
      <dd className="mono">{displayText(value)}</dd>
    </div>
  );
}

function findUnitSet(
  detail: ClusterDetailResponse,
  component: string,
): UnitSetResourceResponse | null {
  return detail.unitSets.find((unitSet) => unitSet.component === component) ?? null;
}
