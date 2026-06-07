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

  it('redacts JDBC URLs and SQL statements in nested string values', () => {
    const formatted = formatSafeJsonValue(
      {
        result: [
          'jdbc:clickhouse://user:pw@host:9000/default',
          'select * from system.users where name = currentUser()',
          'insert into audit_log values (1)',
          '普通 SQL 验证说明',
        ],
      },
      { redactPlainText: true },
    );

    expect(formatted).not.toMatch(/jdbc:|system\.users|audit_log/u);
    expect(formatted).toContain('"普通 SQL 验证说明"');
    expect(formatted.match(/\[已脱敏\]/gu)).toHaveLength(3);
  });
});
