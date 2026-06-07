import { describe, expect, it } from 'vitest';

import {
  canDeleteCluster,
  getDeleteClusterActionLabel,
} from './clusterDeleteRules';

describe('cluster delete rules', () => {
  it.each([
    ['RUNNING', '删除'],
    ['CREATE_FAILED', '删除残留'],
    ['DELETE_FAILED', '继续删除'],
  ])('allows %s clusters with label %s', (phase, label) => {
    expect(canDeleteCluster(phase)).toBe(true);
    expect(getDeleteClusterActionLabel(phase)).toBe(label);
  });

  it.each(['CREATING', 'DELETING', 'UNKNOWN', '', null, undefined])(
    'hides delete action for %s',
    (phase) => {
      expect(canDeleteCluster(phase)).toBe(false);
      expect(getDeleteClusterActionLabel(phase)).toBeNull();
    },
  );
});
