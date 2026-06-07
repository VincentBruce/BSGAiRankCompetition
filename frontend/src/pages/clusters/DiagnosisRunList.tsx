import type {
  DiagnosisListItemResponse,
  DiagnosisListResponse,
} from '../../api/diagnosisTypes';
import { StatusBadge } from './ClusterListPage';
import {
  displayCount,
  displayNullable,
  mapDiagnosisRunStatus,
  mapDiagnosisVerdict,
} from './diagnosisDisplay';

interface DiagnosisRunListProps {
  data: DiagnosisListResponse;
  page: number;
  onOpenDetail: (diagnosisId: string) => void;
  onOpenTask?: (taskId: string) => void;
  onPageChange: (page: number) => void;
}

export function DiagnosisRunList({
  data,
  page,
  onOpenDetail,
  onOpenTask,
  onPageChange,
}: DiagnosisRunListProps) {
  const totalPages = Math.max(1, Math.ceil(data.total / 20));

  if (data.items.length === 0) {
    return (
      <div className="table-card">
        <p className="state-text">暂无诊断历史</p>
      </div>
    );
  }

  return (
    <>
      <div className="table-card">
        <div className="table-scroll">
          <table aria-label="诊断历史列表">
            <thead>
              <tr>
                <th>创建时间</th>
                <th>状态</th>
                <th>总体结论</th>
                <th>PASS / WARN / FAIL</th>
                <th>开始时间</th>
                <th>结束时间</th>
                <th>任务入口</th>
                <th>详情入口</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((item) => (
                <DiagnosisRunRow
                  item={item}
                  key={item.id}
                  onOpenDetail={onOpenDetail}
                  onOpenTask={onOpenTask}
                />
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="pagination" aria-label="诊断历史分页">
        <button
          className="btn"
          disabled={page <= 1}
          onClick={() => onPageChange(Math.max(1, page - 1))}
          type="button"
        >
          上一页
        </button>
        <span>
          第 {page} / {totalPages} 页
        </span>
        <button
          className="btn"
          disabled={page >= totalPages}
          onClick={() => onPageChange(page + 1)}
          type="button"
        >
          下一页
        </button>
      </div>
    </>
  );
}

function DiagnosisRunRow({
  item,
  onOpenDetail,
  onOpenTask,
}: {
  item: DiagnosisListItemResponse;
  onOpenDetail: (diagnosisId: string) => void;
  onOpenTask?: (taskId: string) => void;
}) {
  return (
    <tr>
      <td className="mono">{item.createdAt}</td>
      <td>
        <StatusBadge value={mapDiagnosisRunStatus(item.status)} />
      </td>
      <td>
        <StatusBadge value={mapDiagnosisVerdict(item.verdict)} />
      </td>
      <td className="mono">
        {displayCount(item.itemCounts?.pass)} / {displayCount(item.itemCounts?.warn)} /{' '}
        {displayCount(item.itemCounts?.fail)}
      </td>
      <td className="mono">{displayNullable(item.startedAt)}</td>
      <td className="mono">{displayNullable(item.finishedAt)}</td>
      <td>
        <button
          className="link-button"
          onClick={() => onOpenTask?.(item.taskId)}
          type="button"
        >
          查看任务 {item.taskId}
        </button>
      </td>
      <td>
        <button
          className="btn"
          onClick={() => onOpenDetail(item.id)}
          type="button"
        >
          查看诊断 {item.id}
        </button>
      </td>
    </tr>
  );
}
