import type { TaskStepResponse } from '../../api/taskTypes';
import { StatusBadge } from '../clusters/ClusterListPage';
import { displayNullable, mapStepStatus } from './taskDisplay';
import { formatSafeJsonValue } from './safeJsonDisplay';

interface TaskStepTableProps {
  steps: TaskStepResponse[];
}

export function TaskStepTable({ steps }: TaskStepTableProps) {
  if (steps.length === 0) {
    return (
      <div className="table-card">
        <p className="state-text">暂无任务步骤</p>
      </div>
    );
  }

  return (
    <div className="table-card">
      <div className="table-scroll">
        <table aria-label="任务步骤">
          <thead>
            <tr>
              <th>seq</th>
              <th>stepCode</th>
              <th>target</th>
              <th>status</th>
              <th>failureReason</th>
              <th>startedAt</th>
              <th>finishedAt</th>
              <th>result</th>
            </tr>
          </thead>
          <tbody>
            {steps.map((step) => (
              <tr key={`${step.seq}-${step.stepCode}`}>
                <td className="mono">{step.seq}</td>
                <td className="mono">{step.stepCode}</td>
                <td className="mono">{displayNullable(step.target)}</td>
                <td>
                  <StatusBadge value={mapStepStatus(step.status)} />
                </td>
                <td>{displayNullable(step.failureReason)}</td>
                <td className="mono">{displayNullable(step.startedAt)}</td>
                <td className="mono">{displayNullable(step.finishedAt)}</td>
                <td>
                  <pre className="safe-json">
                    {formatSafeJsonValue(step.result, { redactPlainText: true })}
                  </pre>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
