import { describe, expect, it } from 'vitest';

import { formatSafeJsonValue, sanitizeJsonValue } from './safeJsonDisplay';

describe('safeJsonDisplay', () => {
  it('formats null and primitive JSON values without losing type semantics', () => {
    expect(formatSafeJsonValue(null)).toBe('-');
    expect(formatSafeJsonValue('ready')).toBe('ready');
    expect(formatSafeJsonValue(2)).toBe('2');
    expect(formatSafeJsonValue(true)).toBe('true');
  });

  it('formats objects and arrays as pretty JSON', () => {
    expect(formatSafeJsonValue({ ready: true, items: [1, 2] })).toBe(
      JSON.stringify({ ready: true, items: [1, 2] }, null, 2),
    );
  });

  it('redacts sensitive keys recursively with the shared token', () => {
    expect(
      sanitizeJsonValue({
        password: 'plain',
        nested: [{ api_key: 'abc' }, { stack: 'trace' }],
        visible: 'safe',
      }),
    ).toEqual({
      password: '[已脱敏]',
      nested: [{ api_key: '[已脱敏]' }, { stack: '[已脱敏]' }],
      visible: 'safe',
    });
  });

  it('redacts string values containing a private-key marker recursively', () => {
    const privateKeyMarker = ['BEGIN', 'PRIVATE', 'KEY'].join(' ');

    expect(
      sanitizeJsonValue({
        outer: ['safe', `-----${privateKeyMarker}-----`],
      }),
    ).toEqual({
      outer: ['safe', '[已脱敏]'],
    });
  });
});
