import { describe, expect, it } from 'vitest';

import {
  displayCredentialTime,
  getAuditActionText,
  getAuditResultDisplay,
  getCredentialStatusDisplay,
  displaySecretRefKey,
  sanitizeCredentialPlainText,
} from './credentialDisplay';

describe('credential display mapping', () => {
  it.each([
    ['ACTIVE', '可用', 'success', true],
    ['RESETTING', '重置中', 'running', false],
    ['OUT_OF_SYNC', '凭据不同步', 'danger', false],
    ['SOMETHING_NEW', '未知凭据状态', 'neutral', false],
    [null, '未知凭据状态', 'neutral', false],
    [undefined, '未知凭据状态', 'neutral', false],
  ])(
    'maps credential status %s',
    (status, text, tone, allowsCredentialAction) => {
      expect(getCredentialStatusDisplay(status)).toEqual({
        text,
        tone,
        allowsCredentialAction,
      });
    },
  );

  it.each([
    ['VIEW', '临时查看'],
    ['COPY', '复制'],
    ['RESET_REQUESTED', '发起重置'],
    ['RESET_SUCCEEDED', '重置成功'],
    ['RESET_FAILED', '重置失败'],
    ['RESET_OUT_OF_SYNC', '重置后不同步'],
    ['NEW_ACTION', 'NEW_ACTION'],
    [null, '-'],
    [undefined, '-'],
  ])('maps audit action %s', (action, text) => {
    expect(getAuditActionText(action)).toBe(text);
  });

  it.each([
    ['SUCCEEDED', '成功', 'success'],
    ['FAILED', '失败', 'danger'],
    ['PARTIAL', 'PARTIAL', 'neutral'],
    [null, '-', 'neutral'],
    [undefined, '-', 'neutral'],
  ])('maps audit result %s', (result, text, tone) => {
    expect(getAuditResultDisplay(result)).toEqual({ text, tone });
  });

  it('displays null times as a dash', () => {
    expect(displayCredentialTime(null)).toBe('-');
    expect(displayCredentialTime(undefined)).toBe('-');
    expect(displayCredentialTime('2026-06-07 10:00:00')).toBe(
      '2026-06-07 10:00:00',
    );
  });

  it.each([
    'contains password=fake-runtime-password-for-display-test',
    'contains Secret data from backend',
    'contains token marker',
    'contains apikey marker',
    'contains api_key marker',
    'contains kubeconfig marker',
    '-----BEGIN PRIVATE KEY-----',
    'jdbc:mysql://user:fake-runtime-password-for-display-test@localhost/db',
  ])('redacts sensitive audit message %s', (message) => {
    expect(sanitizeCredentialPlainText(message)).toBe('[已脱敏]');
  });

  it.each([
    ['RESET_FAILED', 'RESET_FAILED'],
    ['system-admin', 'system-admin'],
    ['-409105', '-409105'],
    [null, '-'],
    [undefined, '-'],
  ])('keeps non-sensitive plain text %s', (message, expected) => {
    expect(sanitizeCredentialPlainText(message)).toBe(expected);
  });

  it('does not redact the literal Secret key coordinate password', () => {
    const secretRef = {
      namespace: 'analytics-prod',
      name: 'ch-prod-credentials',
      key: 'password',
    };

    expect(displaySecretRefKey(secretRef.key)).toBe('password');
    expect(sanitizeCredentialPlainText(secretRef.key)).toBe('[已脱敏]');
  });
});
