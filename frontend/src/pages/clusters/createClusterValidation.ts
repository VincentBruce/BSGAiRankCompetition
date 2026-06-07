import type { CreateClusterRequest } from '../../api/clusterTypes';

export type CreateClusterFormValues = {
  name: string;
  namespace: string;
  clickHouseReplicas: number;
  clickHouseCpu: string;
  clickHouseMemory: string;
  clickHouseDiskSize: string;
  storageClass: string;
  monitoringEnabled: boolean;
};

export type CreateClusterValidationErrors = Partial<
  Record<keyof CreateClusterFormValues, string>
>;

export type CreateClusterValidationResult = {
  isValid: boolean;
  errors: CreateClusterValidationErrors;
};

const dns1123LabelPattern = /^[a-z0-9]([-a-z0-9]*[a-z0-9])?$/u;
const positiveIntegerPattern = /^[1-9][0-9]*$/u;

export function validateCreateClusterForm(
  values: CreateClusterFormValues,
): CreateClusterValidationResult {
  const errors: CreateClusterValidationErrors = {};
  validateDnsLabel(values.name, 39, '集群名称', 'name', errors);
  validateDnsLabel(values.namespace, 63, '所属环境', 'namespace', errors);

  if (values.clickHouseReplicas !== 2 && values.clickHouseReplicas !== 3) {
    errors.clickHouseReplicas = 'ClickHouse 副本数只能为 2 或 3';
  }

  validatePositiveInteger(
    values.clickHouseCpu,
    'ClickHouse CPU',
    'clickHouseCpu',
    errors,
  );
  validatePositiveInteger(
    values.clickHouseMemory,
    'ClickHouse Memory',
    'clickHouseMemory',
    errors,
  );
  validatePositiveInteger(
    values.clickHouseDiskSize,
    'ClickHouse 数据盘大小',
    'clickHouseDiskSize',
    errors,
  );

  return {
    isValid: Object.keys(errors).length === 0,
    errors,
  };
}

export function toCreateClusterRequest(
  values: CreateClusterFormValues,
): CreateClusterRequest {
  const storageClass = values.storageClass.trim();
  const request: CreateClusterRequest = {
    name: values.name.trim(),
    namespace: values.namespace.trim(),
    clickHouseReplicas: values.clickHouseReplicas === 3 ? 3 : 2,
    clickHouseCpu: `${values.clickHouseCpu.trim()}m`,
    clickHouseMemory: `${values.clickHouseMemory.trim()}Gi`,
    clickHouseDiskSize: `${values.clickHouseDiskSize.trim()}Gi`,
    monitoringEnabled: values.monitoringEnabled,
  };

  if (storageClass.length > 0) {
    request.storageClass = storageClass;
  }

  return request;
}

function validatePositiveInteger(
  value: string,
  label: string,
  field: 'clickHouseCpu' | 'clickHouseMemory' | 'clickHouseDiskSize',
  errors: CreateClusterValidationErrors,
) {
  const normalized = value.trim();

  if (normalized.length === 0) {
    errors[field] = `${label} 不能为空`;
    return;
  }

  if (!positiveIntegerPattern.test(normalized)) {
    errors[field] = `${label} 必须填写正整数，单位由系统固定`;
  }
}

function validateDnsLabel(
  value: string,
  maxLength: number,
  label: string,
  field: 'name' | 'namespace',
  errors: CreateClusterValidationErrors,
) {
  const normalized = value.trim();

  if (normalized.length === 0) {
    errors[field] = `${label}不能为空`;
    return;
  }

  if (normalized.length > maxLength) {
    errors[field] = `${label}长度不能超过 ${maxLength}`;
    return;
  }

  if (!dns1123LabelPattern.test(normalized)) {
    errors[field] = `${label}必须是 DNS-1123 label`;
  }
}
