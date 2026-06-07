import type { DiagnosisDetailResponse } from '../../api/diagnosisTypes';
import { StatusBadge } from './ClusterListPage';
import {
  displayCount,
  displayNullable,
  mapDiagnosisCheckKey,
  mapDiagnosisLayer,
  mapDiagnosisRunStatus,
  mapDiagnosisSource,
  mapDiagnosisVerdict,
} from './diagnosisDisplay';
import { formatDiagnosisEvidenceValue } from './diagnosisEvidenceDisplay';

interface DiagnosisDetailPanelProps {
  detail: DiagnosisDetailResponse;
}

export function DiagnosisDetailPanel({ detail }: DiagnosisDetailPanelProps) {
  const orderedItems = [...detail.items].sort((left, right) => left.seq - right.seq);

  return (
    <div className="tab-panel" aria-label="诊断详情面板">
      <div className="section-block">
        <div className="section-head">
          <h2>诊断详情</h2>
        </div>
        <dl className="resource-dl">
          <div>
            <dt>diagnosisId</dt>
            <dd className="mono">{detail.id}</dd>
          </div>
          <div>
            <dt>taskId</dt>
            <dd className="mono">{detail.taskId}</dd>
          </div>
          <div>
            <dt>status</dt>
            <dd>
              <StatusBadge value={mapDiagnosisRunStatus(detail.status)} />
            </dd>
          </div>
          <div>
            <dt>verdict</dt>
            <dd>
              <StatusBadge value={mapDiagnosisVerdict(detail.verdict)} />
            </dd>
          </div>
          <div>
            <dt>pass / warn / fail</dt>
            <dd className="mono">
              {displayCount(detail.summary?.pass)} / {displayCount(detail.summary?.warn)} /{' '}
              {displayCount(detail.summary?.fail)}
            </dd>
          </div>
          <div>
            <dt>startedAt</dt>
            <dd className="mono">{displayNullable(detail.startedAt)}</dd>
          </div>
          <div>
            <dt>finishedAt</dt>
            <dd className="mono">{displayNullable(detail.finishedAt)}</dd>
          </div>
          <div>
            <dt>createdAt</dt>
            <dd className="mono">{detail.createdAt}</dd>
          </div>
        </dl>
      </div>

      <div className="table-card">
        {orderedItems.length === 0 ? (
          <p className="state-text">暂无诊断检查项</p>
        ) : (
          <div className="table-scroll">
            <table aria-label="诊断检查项">
              <thead>
                <tr>
                  <th>seq</th>
                  <th>layer</th>
                  <th>checkKey</th>
                  <th>status</th>
                  <th>source</th>
                  <th>reasonCode</th>
                  <th>evidence</th>
                </tr>
              </thead>
              <tbody>
                {orderedItems.map((item) => (
                  <tr key={`${item.seq}-${item.checkKey}`}>
                    <td className="mono">{item.seq}</td>
                    <td>
                      <StatusBadge value={mapDiagnosisLayer(item.layer)} />
                    </td>
                    <td>
                      <span>{mapDiagnosisCheckKey(item.checkKey)}</span>
                      <span className="subtle mono">{item.checkKey}</span>
                    </td>
                    <td>
                      <StatusBadge value={mapDiagnosisVerdict(item.status)} />
                    </td>
                    <td>{mapDiagnosisSource(item.source)}</td>
                    <td className="mono">{displayNullable(item.reasonCode)}</td>
                    <td>
                      <pre className="safe-json">
                        {formatDiagnosisEvidenceValue(item.evidence)}
                      </pre>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
