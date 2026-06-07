import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';

import type { ApiClientError } from '../../api/apiErrors';
import type { DeleteClusterTarget } from '../../api/clusterTypes';
import { DeleteClusterConfirmDialog } from './DeleteClusterConfirmDialog';

const target: DeleteClusterTarget = {
  id: 'cluster-1',
  name: 'ch-prod-olap',
  namespace: 'analytics-prod',
  lifecyclePhase: 'RUNNING',
  clickHouseReplicas: 2,
  keeperReplicas: 3,
};

function apiError(returnCode: string): ApiClientError {
  return {
    kind: 'BACKEND_ERROR',
    returnCode,
    tid: 'tid-999-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
    message: '删除请求未被接受',
    returnMessage: { message: '删除请求未被接受' },
  };
}

describe('DeleteClusterConfirmDialog', () => {
  it('shows the target summary and destructive delete guidance', () => {
    render(
      <DeleteClusterConfirmDialog
        onClose={vi.fn()}
        onSubmit={vi.fn()}
        target={target}
      />,
    );

    expect(screen.getByRole('dialog')).toHaveAttribute('aria-modal', 'true');
    expect(screen.getByText('ch-prod-olap')).toBeInTheDocument();
    expect(screen.getByText('analytics-prod')).toBeInTheDocument();
    expect(screen.getByText('RUNNING')).toBeInTheDocument();
    expect(screen.getByText('2')).toBeInTheDocument();
    expect(screen.getByText('3')).toBeInTheDocument();
    expect(screen.getByText(/先删除 ClickHouse，再删除 Keeper/u)).toBeInTheDocument();
    expect(screen.getByText(/删除会移除 PVC 与数据/u)).toBeInTheDocument();
    expect(screen.getByText(/不提供 force-delete/u)).toBeInTheDocument();
  });

  it('requires exact cluster name and PVC data confirmation before submit', () => {
    render(
      <DeleteClusterConfirmDialog
        onClose={vi.fn()}
        onSubmit={vi.fn()}
        target={target}
      />,
    );

    const submitButton = screen.getByRole('button', {
      name: '确认删除并查看进度',
    });
    expect(submitButton).toBeDisabled();

    fireEvent.change(screen.getByLabelText('输入集群名称确认删除'), {
      target: { value: 'CH-PROD-OLAP' },
    });
    fireEvent.click(screen.getByLabelText('我确认删除 PVC 与数据'));
    expect(submitButton).toBeDisabled();

    fireEvent.change(screen.getByLabelText('输入集群名称确认删除'), {
      target: { value: ' ch-prod-olap ' },
    });
    expect(submitButton).toBeEnabled();
  });

  it('does not call submit when confirmation requirements are not met', () => {
    const onSubmit = vi.fn();
    render(
      <DeleteClusterConfirmDialog
        onClose={vi.fn()}
        onSubmit={onSubmit}
        target={target}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: '确认删除并查看进度' }));

    expect(onSubmit).not.toHaveBeenCalled();
  });

  it('submits the target and disables all close actions while pending', async () => {
    const onSubmit = vi.fn(() => new Promise<void>(() => undefined));
    render(
      <DeleteClusterConfirmDialog
        onClose={vi.fn()}
        onSubmit={onSubmit}
        target={target}
      />,
    );

    fillConfirmation();
    fireEvent.click(screen.getByRole('button', { name: '确认删除并查看进度' }));

    expect(onSubmit).toHaveBeenCalledWith(target);
    expect(screen.getByRole('button', { name: '确认删除并查看进度' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '取消' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '关闭' })).toBeDisabled();
  });

  it.each(['-400001', '-404101', '-409101', '-409104', '-620'])(
    'keeps confirmation input when delete API error %s is shown',
    async (returnCode) => {
      const onSubmit = vi.fn().mockRejectedValue(apiError(returnCode));
      render(
        <DeleteClusterConfirmDialog
          onClose={vi.fn()}
          onSubmit={onSubmit}
          target={target}
        />,
      );
      fillConfirmation();

      fireEvent.click(screen.getByRole('button', { name: '确认删除并查看进度' }));

      const alert = await screen.findByRole('alert');
      expect(alert).toHaveTextContent(returnCode);
      expect(alert).toHaveTextContent('tid-999-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa');
      expect(screen.getByLabelText('输入集群名称确认删除')).toHaveValue(
        'ch-prod-olap',
      );
      expect(screen.getByLabelText('我确认删除 PVC 与数据')).toBeChecked();
      expect(screen.queryByText(/raw response body|stack/iu)).not.toBeInTheDocument();
    },
  );

  it('clears local input, checkbox, and error when cancelled without submitting', async () => {
    const onSubmit = vi.fn().mockRejectedValue(apiError('-404101'));
    render(
      <DeleteClusterConfirmDialog
        onClose={vi.fn()}
        onSubmit={onSubmit}
        target={target}
      />,
    );
    fillConfirmation();
    fireEvent.click(screen.getByRole('button', { name: '确认删除并查看进度' }));
    await screen.findByRole('alert');

    fireEvent.click(screen.getByRole('button', { name: '取消' }));

    expect(screen.getByLabelText('输入集群名称确认删除')).toHaveValue('');
    expect(screen.getByLabelText('我确认删除 PVC 与数据')).not.toBeChecked();
    await waitFor(() =>
      expect(screen.queryByRole('alert')).not.toBeInTheDocument(),
    );
  });

  it('ignores an async response after unmount', async () => {
    let resolveSubmit: () => void = () => undefined;
    const onSubmit = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const onClose = vi.fn();
    const { unmount } = render(
      <DeleteClusterConfirmDialog
        onClose={onClose}
        onSubmit={onSubmit}
        target={target}
      />,
    );
    fillConfirmation();
    fireEvent.click(screen.getByRole('button', { name: '确认删除并查看进度' }));

    unmount();
    resolveSubmit();
    await Promise.resolve();

    expect(onClose).not.toHaveBeenCalled();
  });
});

function fillConfirmation() {
  fireEvent.change(screen.getByLabelText('输入集群名称确认删除'), {
    target: { value: 'ch-prod-olap' },
  });
  fireEvent.click(screen.getByLabelText('我确认删除 PVC 与数据'));
}
