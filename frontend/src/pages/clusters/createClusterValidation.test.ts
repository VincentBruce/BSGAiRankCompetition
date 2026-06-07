import { describe, expect, it } from 'vitest';

type CreateClusterFormValues = {
  name: string;
  namespace: string;
  clickHouseReplicas: number;
  clickHouseCpu: string;
  clickHouseMemory: string;
  clickHouseDiskSize: string;
  storageClass: string;
  monitoringEnabled: boolean;
};

type ValidationResult = {
  isValid: boolean;
  errors: Partial<Record<keyof CreateClusterFormValues, string>>;
};

type ValidationModule = {
  validateCreateClusterForm: (
    values: CreateClusterFormValues,
  ) => ValidationResult;
  toCreateClusterRequest: (values: CreateClusterFormValues) => {
    name: string;
    namespace: string;
    clickHouseReplicas: 2 | 3;
    clickHouseCpu: string;
    clickHouseMemory: string;
    clickHouseDiskSize: string;
    storageClass?: string;
    monitoringEnabled: boolean;
  };
};

async function loadValidation(): Promise<ValidationModule> {
  const module = (await import(
    /* @vite-ignore */ './createClusterValidation'
  )) as ValidationModule;
  expect(module.validateCreateClusterForm).toEqual(expect.any(Function));
  return module;
}

function validValues(
  overrides: Partial<CreateClusterFormValues> = {},
): CreateClusterFormValues {
  return {
    name: 'ch-audit-lake',
    namespace: 'audit-prod',
    clickHouseReplicas: 2,
    clickHouseCpu: '250',
    clickHouseMemory: '1',
    clickHouseDiskSize: '1',
    storageClass: '',
    monitoringEnabled: true,
    ...overrides,
  };
}

describe('create cluster form validation', () => {
  it('requires a valid DNS-1123 cluster name with max length 39', async () => {
    const { validateCreateClusterForm } = await loadValidation();

    expect(validateCreateClusterForm(validValues({ name: '' })).errors.name).toBeDefined();
    expect(
      validateCreateClusterForm(validValues({ name: 'a'.repeat(39) })).errors.name,
    ).toBeUndefined();
    expect(
      validateCreateClusterForm(validValues({ name: 'a'.repeat(40) })).errors.name,
    ).toBeDefined();
    expect(
      validateCreateClusterForm(validValues({ name: 'Invalid_Name' })).errors.name,
    ).toBeDefined();
  });

  it('requires a valid DNS-1123 namespace with max length 63', async () => {
    const { validateCreateClusterForm } = await loadValidation();

    expect(
      validateCreateClusterForm(validValues({ namespace: '' })).errors.namespace,
    ).toBeDefined();
    expect(
      validateCreateClusterForm(validValues({ namespace: 'a'.repeat(63) })).errors
        .namespace,
    ).toBeUndefined();
    expect(
      validateCreateClusterForm(validValues({ namespace: 'a'.repeat(64) })).errors
        .namespace,
    ).toBeDefined();
    expect(
      validateCreateClusterForm(validValues({ namespace: '-audit-prod' })).errors
        .namespace,
    ).toBeDefined();
  });

  it('allows only 2 or 3 ClickHouse replicas', async () => {
    const { validateCreateClusterForm } = await loadValidation();

    expect(
      validateCreateClusterForm(validValues({ clickHouseReplicas: 2 })).errors
        .clickHouseReplicas,
    ).toBeUndefined();
    expect(
      validateCreateClusterForm(validValues({ clickHouseReplicas: 3 })).errors
        .clickHouseReplicas,
    ).toBeUndefined();
    expect(
      validateCreateClusterForm(validValues({ clickHouseReplicas: 1 })).errors
        .clickHouseReplicas,
    ).toBeDefined();
  });

  it('requires non-empty ClickHouse resource quantities but allows empty StorageClass', async () => {
    const { validateCreateClusterForm } = await loadValidation();

    expect(
      validateCreateClusterForm(validValues({ clickHouseCpu: ' ' })).errors
        .clickHouseCpu,
    ).toBeDefined();
    expect(
      validateCreateClusterForm(validValues({ clickHouseMemory: ' ' })).errors
        .clickHouseMemory,
    ).toBeDefined();
    expect(
      validateCreateClusterForm(validValues({ clickHouseDiskSize: ' ' })).errors
        .clickHouseDiskSize,
    ).toBeDefined();
    expect(
      validateCreateClusterForm(validValues({ storageClass: ' ' })).errors
        .storageClass,
    ).toBeUndefined();
  });

  it('accepts only positive integer resource values without unit suffixes', async () => {
    const { validateCreateClusterForm } = await loadValidation();

    expect(validateCreateClusterForm(validValues({ clickHouseCpu: '250' })).errors.clickHouseCpu).toBeUndefined();
    expect(validateCreateClusterForm(validValues({ clickHouseMemory: '1' })).errors.clickHouseMemory).toBeUndefined();
    expect(validateCreateClusterForm(validValues({ clickHouseDiskSize: '1' })).errors.clickHouseDiskSize).toBeUndefined();

    for (const invalidValue of ['0', '-1', '0.5', '250m']) {
      expect(
        validateCreateClusterForm(validValues({ clickHouseCpu: invalidValue })).errors
          .clickHouseCpu,
      ).toBeDefined();
    }
    for (const invalidValue of ['0', '-1', '1.5', '1Gi']) {
      expect(
        validateCreateClusterForm(validValues({ clickHouseMemory: invalidValue }))
          .errors.clickHouseMemory,
      ).toBeDefined();
      expect(
        validateCreateClusterForm(validValues({ clickHouseDiskSize: invalidValue }))
          .errors.clickHouseDiskSize,
      ).toBeDefined();
    }
  });

  it('converts resource numeric inputs to Kubernetes quantities for the backend request', async () => {
    const { toCreateClusterRequest } = await loadValidation();

    expect(
      toCreateClusterRequest(
        validValues({
          clickHouseCpu: ' 250 ',
          clickHouseMemory: ' 1 ',
          clickHouseDiskSize: ' 1 ',
        }),
      ),
    ).toMatchObject({
      clickHouseCpu: '250m',
      clickHouseMemory: '1Gi',
      clickHouseDiskSize: '1Gi',
    });
  });
});
