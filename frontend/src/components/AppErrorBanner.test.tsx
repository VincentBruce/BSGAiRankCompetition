import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { AppErrorBanner } from './AppErrorBanner';
import type { ApiClientError } from '../api/apiErrors';

describe('AppErrorBanner', () => {
  it('shows customer-safe code and tid details', () => {
    const error: ApiClientError = {
      kind: 'BACKEND_ERROR',
      returnCode: '-400001',
      tid: 'tid-999-0123456789abcdef0123456789abcdef',
      message: '参数校验错误',
      returnMessage: { message: '参数校验错误' },
    };

    render(<AppErrorBanner error={error} />);

    expect(screen.getByRole('alert')).toBeInTheDocument();
    expect(screen.getByText('请求参数需要调整')).toBeInTheDocument();
    expect(screen.getByText('-400001')).toBeInTheDocument();
    expect(
      screen.getByText('tid-999-0123456789abcdef0123456789abcdef'),
    ).toBeInTheDocument();
    expect(screen.getByText('参数校验错误')).toBeInTheDocument();
  });

  it('does not render stack, raw body, or sensitive keys from returnMessage', () => {
    const error: ApiClientError = {
      kind: 'BACKEND_ERROR',
      returnCode: '-620',
      tid: 'tid-999-fedcba9876543210fedcba9876543210',
      message: '安全错误摘要',
      returnMessage: {
        message: '安全错误摘要',
        stack: 'java.lang.RuntimeException at package.Service',
        rawBody: '{"password":"plain"}',
        password: 'plain',
        secret: 'secret-value',
        token: 'token-value',
        kubeconfig: 'apiVersion: v1',
      },
    };

    render(<AppErrorBanner error={error} />);

    expect(screen.getByRole('alert')).toHaveTextContent('安全错误摘要');
    expect(screen.queryByText(/RuntimeException/)).not.toBeInTheDocument();
    expect(screen.queryByText(/rawBody/)).not.toBeInTheDocument();
    expect(screen.queryByText(/password/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/secret/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/token/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/kubeconfig/i)).not.toBeInTheDocument();
  });

  it('does not render SQL text from backend error messages', () => {
    const error: ApiClientError = {
      kind: 'BACKEND_ERROR',
      returnCode: '-620',
      tid: 'tid-999-fedcba9876543210fedcba9876543210',
      message: 'insert into audit_log values (1)',
      returnMessage: { message: 'insert into audit_log values (1)' },
    };

    render(<AppErrorBanner error={error} />);

    expect(screen.getByRole('alert')).toHaveTextContent('系统暂时不可用');
    expect(screen.getByRole('alert')).not.toHaveTextContent(/insert|audit_log/iu);
  });
});
