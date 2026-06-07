import { describe, expect, it } from 'vitest';

import { formatDiagnosisEvidenceValue } from './diagnosisEvidenceDisplay';

describe('diagnosisEvidenceDisplay', () => {
  it('formats primitive and missing evidence values through safe json display', () => {
    expect(formatDiagnosisEvidenceValue(null)).toBe('-');
    expect(formatDiagnosisEvidenceValue('ready')).toBe('ready');
    expect(formatDiagnosisEvidenceValue(2)).toBe('2');
    expect(formatDiagnosisEvidenceValue(true)).toBe('true');
  });

  it('recursively redacts shared sensitive keys and diagnosis-local sensitive values', () => {
    const privateKeyMarker = ['BEGIN', 'PRIVATE', 'KEY'].join(' ');
    const formatted = formatDiagnosisEvidenceValue({
      password: 'plain',
      nested: [
        'jdbc:clickhouse://user:pw@host:9000/db',
        `-----${privateKeyMarker}-----`,
        'token=abc',
        { api_key: 'abc', safe: 'ordinary reason' },
      ],
    });

    expect(formatted).toContain('"password": "[已脱敏]"');
    expect(formatted).toContain('"[已脱敏]"');
    expect(formatted).toContain('"api_key": "[已脱敏]"');
    expect(formatted).not.toMatch(/plain|jdbc:|token=abc|BEGIN PRIVATE KEY|abc/u);
  });

  it('does not redact ordinary table names or reason text through broad SQL heuristics', () => {
    const formatted = formatDiagnosisEvidenceValue({
      table: 'system.replicas',
      reason: 'query queue is empty',
    });

    expect(formatted).toContain('system.replicas');
    expect(formatted).toContain('query queue is empty');
  });
});
