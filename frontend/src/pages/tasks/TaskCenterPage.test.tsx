import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { ApiClientError } from '../../api/apiErrors';
import { getTask, listTasks } from '../../api/taskApi';
import type { TaskDetailResponse, TaskListResponse } from '../../api/taskTypes';
import { TaskCenterPage, type TaskRouteIntent } from './TaskCenterPage';

vi.mock('../../api/taskApi', () => ({
  listTasks: vi.fn(),
  getTask: vi.fn(),
}));

const mockedListTasks = vi.mocked(listTasks);
const mockedGetTask = vi.mocked(getTask);

function envelope<T>(returnMessage: T) {
  return {
    time: '2026-06-07 10:00:00',
    tid: 'tid-999-0123456789abcdef0123456789abcdef',
    returnCode: '0',
    returnMessage,
  };
}

function apiError(args: Partial<ApiClientError> = {}): ApiClientError {
  return {
    kind: 'BACKEND_ERROR',
    returnCode: '-404102',
    tid: 'tid-999-fedcba9876543210fedcba9876543210',
    message: '任务不存在',
    returnMessage: { message: '任务不存在', stack: 'raw stack' },
    ...args,
  };
}

function taskList(overrides: Partial<TaskListResponse> = {}): TaskListResponse {
  return {
    items: [
      {
        id: 'task-1',
        clusterId: 'cluster-1',
        clusterName: 'ch-prod-olap',
        namespace: 'analytics-prod',
        type: 'HEALTH_DIAGNOSIS',
        status: 'RUNNING',
        failureReason: null,
        deadline: '2026-06-07 10:10:00',
        startedAt: '2026-06-07 10:01:00',
        finishedAt: null,
        createdAt: '2026-06-07 10:00:00',
      },
    ],
    page: 1,
    size: 20,
    total: 1,
    ...overrides,
  };
}

function taskDetail(
  overrides: Partial<TaskDetailResponse> = {},
): TaskDetailResponse {
  return {
    id: 'task-1',
    clusterId: 'cluster-1',
    clusterName: 'ch-prod-olap',
    namespace: 'analytics-prod',
    type: 'HEALTH_DIAGNOSIS',
    status: 'RUNNING',
    failureReason: null,
    deadline: '2026-06-07 10:10:00',
    startedAt: '2026-06-07 10:01:00',
    finishedAt: null,
    createdAt: '2026-06-07 10:00:00',
    steps: [
      {
        seq: 1,
        stepCode: 'CHECK_KEEPER',
        status: 'SUCCEEDED',
        failureReason: null,
        target: 'keeper',
        result: { ready: true },
        startedAt: '2026-06-07 10:01:00',
        finishedAt: '2026-06-07 10:02:00',
      },
      {
        seq: 2,
        stepCode: 'CHECK_CLICKHOUSE',
        status: 'RUNNING',
        failureReason: null,
        target: 'clickhouse',
        result: {
          nested: [{ token: 'abc' }],
          message: 'safe',
        },
        startedAt: '2026-06-07 10:02:00',
        finishedAt: null,
      },
    ],
    ...overrides,
  };
}

describe('TaskCenterPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockedListTasks.mockResolvedValue(envelope(taskList()));
    mockedGetTask.mockResolvedValue(envelope(taskDetail()));
  });

  afterEach(() => {
    vi.clearAllTimers();
    vi.useRealTimers();
  });

  it('loads task list on first render without polling or detail N+1 calls', async () => {
    render(<TaskCenterPage routeIntent={null} />);

    expect(mockedListTasks).toHaveBeenCalledWith({
      type: '',
      status: '',
      page: 1,
      size: 20,
    });
    expect(await screen.findByText('task-1')).toBeInTheDocument();
    expect(screen.getAllByText('健康诊断').length).toBeGreaterThan(0);
    expect(screen.getAllByText('进行中').length).toBeGreaterThan(0);
    expect(screen.queryByText('当前步骤')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /取消/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /重试/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /创建任务/ })).not.toBeInTheDocument();
    expect(mockedGetTask).not.toHaveBeenCalled();
  });

  it('redacts task list failure reasons before rendering them', async () => {
    mockedListTasks.mockResolvedValue(
      envelope(
        taskList({
          items: [
            {
              ...taskList().items[0],
              failureReason:
                'JDBC URL jdbc:clickhouse://user:pw@host:9000/default; select * from system.users',
            },
          ],
        }),
      ),
    );

    render(<TaskCenterPage routeIntent={null} />);

    expect(await screen.findByText('[已脱敏]')).toBeInTheDocument();
    expect(screen.queryByText(/jdbc:|system\.users|select \*/iu))
      .not.toBeInTheDocument();
  });

  it('keeps the list frame visible for loading, empty, and error states', async () => {
    mockedListTasks.mockReturnValueOnce(new Promise(() => undefined));
    const { rerender } = render(<TaskCenterPage routeIntent={null} />);

    expect(screen.getByRole('heading', { name: '任务中心' })).toBeInTheDocument();
    expect(screen.getByText('正在加载任务列表')).toBeInTheDocument();

    mockedListTasks.mockResolvedValueOnce(envelope(taskList({ items: [], total: 0 })));
    rerender(<TaskCenterPage routeIntent={null} />);
    fireEvent.click(screen.getByRole('button', { name: '刷新' }));
    expect(await screen.findByText('暂无任务')).toBeInTheDocument();

    mockedListTasks.mockRejectedValueOnce(apiError({ returnCode: '-500001' }));
    fireEvent.click(screen.getByRole('button', { name: '刷新' }));
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-500001');
    expect(alert).toHaveTextContent('tid-999-fedcba9876543210fedcba9876543210');
  });

  it('queries, resets, refreshes, and changes pages through explicit actions', async () => {
    mockedListTasks.mockResolvedValue(envelope(taskList({ total: 45 })));
    render(<TaskCenterPage routeIntent={null} />);
    await screen.findByText('task-1');

    fireEvent.change(screen.getByLabelText('任务类型'), {
      target: { value: 'DELETE' },
    });
    fireEvent.change(screen.getByLabelText('任务状态'), {
      target: { value: 'FAILED' },
    });
    fireEvent.click(screen.getByRole('button', { name: '查询' }));

    await waitFor(() =>
      expect(mockedListTasks).toHaveBeenLastCalledWith({
        type: 'DELETE',
        status: 'FAILED',
        page: 1,
        size: 20,
      }),
    );

    fireEvent.click(screen.getByRole('button', { name: '下一页' }));
    await waitFor(() =>
      expect(mockedListTasks).toHaveBeenLastCalledWith({
        type: 'DELETE',
        status: 'FAILED',
        page: 2,
        size: 20,
      }),
    );

    fireEvent.click(screen.getByRole('button', { name: '刷新' }));
    await waitFor(() =>
      expect(mockedListTasks).toHaveBeenLastCalledWith({
        type: 'DELETE',
        status: 'FAILED',
        page: 2,
        size: 20,
      }),
    );

    fireEvent.click(screen.getByRole('button', { name: '重置' }));
    await waitFor(() =>
      expect(mockedListTasks).toHaveBeenLastCalledWith({
        type: '',
        status: '',
        page: 1,
        size: 20,
      }),
    );
  });

  it('opens detail, renders task fields and steps, then returns with list query preserved', async () => {
    render(<TaskCenterPage routeIntent={null} />);
    await screen.findByText('task-1');

    fireEvent.change(screen.getByLabelText('任务类型'), {
      target: { value: 'HEALTH_DIAGNOSIS' },
    });
    fireEvent.click(screen.getByRole('button', { name: '查询' }));
    fireEvent.click(await screen.findByRole('button', { name: '查看详情' }));

    await waitFor(() =>
      expect(
        screen.getByRole('heading', { name: '任务详情' }),
      ).toBeInTheDocument(),
    );
    expect(mockedGetTask).toHaveBeenCalledWith('task-1');
    expect(screen.getAllByText('CHECK_CLICKHOUSE').length).toBeGreaterThan(0);
    expect(screen.getByText('当前步骤')).toBeInTheDocument();
    expect(screen.getByText('执行中')).toBeInTheDocument();
    expect(screen.getByRole('table', { name: '任务步骤' })).toBeInTheDocument();
    expect(screen.getByText(/\[已脱敏\]/u)).toBeInTheDocument();
    expect(screen.queryByText('abc')).not.toBeInTheDocument();
    expect(screen.queryByText('params')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '返回列表' }));
    expect(screen.getByLabelText('任务类型')).toHaveValue('HEALTH_DIAGNOSIS');
  });

  it('redacts detail and step failure reasons before rendering them', async () => {
    mockedGetTask.mockResolvedValueOnce(
      envelope(
        taskDetail({
          failureReason: 'delete from system.parts where active = 0',
          steps: [
            {
              ...taskDetail().steps[0],
              failureReason: 'jdbc:clickhouse://user:pw@host:9000/default',
              result: { message: 'safe' },
            },
          ],
        }),
      ),
    );

    render(<TaskCenterPage routeIntent={{ taskId: 'task-1', nonce: 1 }} />);

    expect((await screen.findAllByText('[已脱敏]')).length).toBeGreaterThanOrEqual(
      2,
    );
    expect(screen.queryByText(/delete from|system\.parts|jdbc:/iu))
      .not.toBeInTheDocument();
  });

  it('polls active task detail every three seconds and stops for terminal status', async () => {
    vi.useFakeTimers();
    mockedGetTask
      .mockResolvedValueOnce(envelope(taskDetail({ status: 'RUNNING' })))
      .mockResolvedValueOnce(envelope(taskDetail({ status: 'SUCCEEDED' })));

    render(<TaskCenterPage routeIntent={{ taskId: 'task-1', nonce: 1 }} />);

    await flushMicrotasks();
    expect(screen.getByRole('heading', { name: '任务详情' })).toBeInTheDocument();
    expect(mockedGetTask).toHaveBeenCalledTimes(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(3000);
    });
    expect(mockedGetTask).toHaveBeenCalledTimes(2);
    expect(screen.getByText('成功')).toBeInTheDocument();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(3000);
    });
    expect(mockedGetTask).toHaveBeenCalledTimes(2);
  });

  it('does not poll terminal task detail', async () => {
    vi.useFakeTimers();
    mockedGetTask.mockResolvedValueOnce(envelope(taskDetail({ status: 'FAILED' })));

    render(<TaskCenterPage routeIntent={{ taskId: 'task-1', nonce: 1 }} />);
    await flushMicrotasks();
    expect(screen.getByRole('heading', { name: '任务详情' })).toBeInTheDocument();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(3000);
    });

    expect(mockedGetTask).toHaveBeenCalledTimes(1);
  });

  it('keeps previous successful detail when polling fails', async () => {
    vi.useFakeTimers();
    mockedGetTask
      .mockResolvedValueOnce(envelope(taskDetail({ status: 'RUNNING' })))
      .mockRejectedValueOnce(apiError({ returnCode: '-404102' }));

    render(<TaskCenterPage routeIntent={{ taskId: 'task-1', nonce: 1 }} />);
    await flushMicrotasks();
    expect(screen.getAllByText('CHECK_CLICKHOUSE').length).toBeGreaterThan(0);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(3000);
    });

    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent('-404102');
    expect(screen.getAllByText('CHECK_CLICKHOUSE').length).toBeGreaterThan(0);
  });

  it('supports manual detail refresh and shows not-found errors through the error model', async () => {
    mockedGetTask
      .mockResolvedValueOnce(envelope(taskDetail({ status: 'SUCCEEDED' })))
      .mockRejectedValueOnce(apiError({ returnCode: '-404102' }));

    render(<TaskCenterPage routeIntent={{ taskId: 'task-1', nonce: 1 }} />);
    expect((await screen.findAllByText('CHECK_CLICKHOUSE')).length).toBeGreaterThan(
      0,
    );

    fireEvent.click(screen.getByRole('button', { name: '刷新详情' }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('-404102');
    expect(alert).toHaveTextContent('tid-999-fedcba9876543210fedcba9876543210');
    expect(alert).not.toHaveTextContent('raw stack');
    expect(screen.getAllByText('CHECK_CLICKHOUSE').length).toBeGreaterThan(0);
  });

  it('reacts to repeated route intents for the same task id', async () => {
    const firstIntent: TaskRouteIntent = { taskId: 'task-1', nonce: 1 };
    const secondIntent: TaskRouteIntent = { taskId: 'task-1', nonce: 2 };
    const { rerender } = render(<TaskCenterPage routeIntent={firstIntent} />);
    await screen.findByRole('heading', { name: '任务详情' });

    rerender(<TaskCenterPage routeIntent={secondIntent} />);

    await waitFor(() => expect(mockedGetTask).toHaveBeenCalledTimes(2));
  });

  it('renders empty step table state', async () => {
    mockedGetTask.mockResolvedValueOnce(envelope(taskDetail({ steps: [] })));
    render(<TaskCenterPage routeIntent={{ taskId: 'task-1', nonce: 1 }} />);

    expect(await screen.findByText('暂无任务步骤')).toBeInTheDocument();
    const detail = screen.getByLabelText('任务详情概要');
    expect(within(detail).getAllByText('-').length).toBeGreaterThan(0);
  });
});

async function flushMicrotasks() {
  await act(async () => {
    await Promise.resolve();
  });
}
