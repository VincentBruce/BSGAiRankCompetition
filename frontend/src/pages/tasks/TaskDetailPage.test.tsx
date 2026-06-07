import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { getTask } from '../../api/taskApi';
import type { TaskDetailResponse } from '../../api/taskTypes';
import { TaskDetailPage } from './TaskDetailPage';

vi.mock('../../api/taskApi', () => ({
  getTask: vi.fn(),
}));

const mockedGetTask = vi.mocked(getTask);

function envelope<T>(returnMessage: T) {
  return {
    time: '2026-06-07 10:00:00',
    tid: 'tid-999-0123456789abcdef0123456789abcdef',
    returnCode: '0',
    returnMessage,
  };
}

function taskDetail(overrides: Partial<TaskDetailResponse> = {}): TaskDetailResponse {
  return {
    id: 'task-1',
    clusterId: 'cluster-1',
    clusterName: 'ch-prod-olap',
    namespace: 'analytics-prod',
    type: 'HEALTH_DIAGNOSIS',
    status: 'SUCCEEDED',
    failureReason: null,
    deadline: '2026-06-07 10:10:00',
    startedAt: '2026-06-07 10:01:00',
    finishedAt: '2026-06-07 10:03:00',
    createdAt: '2026-06-07 10:00:00',
    steps: [],
    ...overrides,
  };
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((nextResolve) => {
    resolve = nextResolve;
  });
  return { promise, resolve };
}

describe('TaskDetailPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('ignores a stale manual refresh response after taskId changes', async () => {
    const staleRefresh = deferred<ReturnType<typeof envelope<TaskDetailResponse>>>();
    mockedGetTask
      .mockResolvedValueOnce(envelope(taskDetail({ id: 'task-1' })))
      .mockReturnValueOnce(staleRefresh.promise)
      .mockResolvedValueOnce(envelope(taskDetail({ id: 'task-2' })));

    const { rerender } = render(
      <TaskDetailPage onBack={vi.fn()} taskId="task-1" />,
    );
    expect(await screen.findByText('task-1')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '刷新详情' }));
    rerender(<TaskDetailPage onBack={vi.fn()} taskId="task-2" />);

    expect(await screen.findByText('task-2')).toBeInTheDocument();
    staleRefresh.resolve(envelope(taskDetail({ id: 'task-1' })));

    await waitFor(() => expect(screen.getByText('task-2')).toBeInTheDocument());
    expect(screen.queryByText('task-1')).not.toBeInTheDocument();
  });
});
