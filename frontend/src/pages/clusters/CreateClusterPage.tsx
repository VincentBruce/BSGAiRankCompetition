import type { FormEvent } from 'react';
import { useEffect, useRef, useState } from 'react';

import { createCluster } from '../../api/clusterApi';
import type { ApiClientError } from '../../api/apiErrors';
import { createNetworkError, isApiClientError } from '../../api/apiErrors';
import { AppErrorBanner } from '../../components/AppErrorBanner';
import { CreateResidualBlockerList } from './CreateResidualBlockerList';
import {
  type CreateClusterFormValues,
  type CreateClusterValidationErrors,
  toCreateClusterRequest,
  validateCreateClusterForm,
} from './createClusterValidation';
import { extractCreateResidualBlockers } from './createResidualBlockers';

const initialValues: CreateClusterFormValues = {
  name: '',
  namespace: '',
  clickHouseReplicas: 2,
  clickHouseCpu: '',
  clickHouseMemory: '',
  clickHouseDiskSize: '',
  storageClass: '',
  monitoringEnabled: true,
};

export function CreateClusterPage({
  onBack,
  onOpenTask,
}: {
  onBack: () => void;
  onOpenTask?: (taskId: string) => void;
}) {
  const [values, setValues] = useState<CreateClusterFormValues>(initialValues);
  const [errors, setErrors] = useState<CreateClusterValidationErrors>({});
  const [submitError, setSubmitError] = useState<ApiClientError | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const mountedRef = useRef(true);

  useEffect(() => {
    return () => {
      mountedRef.current = false;
    };
  }, []);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const submittedValues = readCreateClusterFormValues(event.currentTarget);
    const validation = validateCreateClusterForm(submittedValues);
    setValues(submittedValues);
    setErrors(validation.errors);

    if (!validation.isValid) {
      setSubmitError(null);
      return;
    }

    if (onOpenTask === undefined) {
      setSubmitError(null);
      return;
    }

    setIsSubmitting(true);
    setSubmitError(null);

    try {
      const result = await createCluster(toCreateClusterRequest(submittedValues));
      if (mountedRef.current) {
        onOpenTask(result.returnMessage.taskId);
      }
    } catch (error: unknown) {
      if (mountedRef.current) {
        setSubmitError(normalizeApiError(error));
        setIsSubmitting(false);
      }
    }
  }

  const blockers =
    submitError?.returnCode === '-409103'
      ? extractCreateResidualBlockers(submitError.returnMessage)
      : [];

  return (
    <section className="page-panel cluster-page" aria-label="创建集群页面">
      <div className="page-head">
        <div>
          <p className="eyebrow">Create Cluster</p>
          <h1>创建 ClickHouse 集群</h1>
          <p className="page-lead">
            提交创建请求后，由系统后台编排 Keeper 与 ClickHouse 资源。
          </p>
        </div>
        <button
          className="btn"
          disabled={isSubmitting}
          onClick={onBack}
          type="button"
        >
          返回列表
        </button>
      </div>

      <form className="create-form" noValidate onSubmit={handleSubmit}>
        <section className="form-section" aria-label="基础信息">
          <div className="section-head">
            <h2>基础信息</h2>
          </div>
          <div className="form-grid form-grid--three">
            <TextField
              error={errors.name}
              label="集群名称"
              name="name"
              onChange={(name) => setValues((current) => ({ ...current, name }))}
              placeholder="ch-audit-lake"
              value={values.name}
            />
            <TextField
              error={errors.namespace}
              label="所属环境"
              name="namespace"
              onChange={(namespace) =>
                setValues((current) => ({ ...current, namespace }))
              }
              placeholder="audit-prod"
              value={values.namespace}
            />
            <ReadOnlyField
              label="ClickHouse 版本"
              name="clickHouseVersion"
              value="26.3.9.8"
            />
          </div>
        </section>

        <section className="form-section" aria-label="规格">
          <div className="section-head">
            <h2>规格</h2>
          </div>
          <div className="form-grid form-grid--three">
            <label className="field">
              <span>ClickHouse 副本数</span>
              <select
                name="clickHouseReplicas"
                onChange={(event) =>
                  setValues((current) => ({
                    ...current,
                    clickHouseReplicas: Number(event.target.value),
                  }))
                }
                value={values.clickHouseReplicas}
              >
                <option value={2}>2</option>
                <option value={3}>3</option>
              </select>
              {errors.clickHouseReplicas !== undefined ? (
                <span className="field-error">{errors.clickHouseReplicas}</span>
              ) : (
                <span className="field-hint">只支持 2 或 3。</span>
              )}
            </label>
            <ReadOnlyField label="Keeper 副本数" name="keeperReplicas" value="3" />
            <TextField
              error={errors.clickHouseCpu}
              label="ClickHouse CPU (m)"
              name="clickHouseCpu"
              onChange={(clickHouseCpu) =>
                setValues((current) => ({ ...current, clickHouseCpu }))
              }
              placeholder="250"
              value={values.clickHouseCpu}
            />
            <TextField
              error={errors.clickHouseMemory}
              label="ClickHouse Memory (Gi)"
              name="clickHouseMemory"
              onChange={(clickHouseMemory) =>
                setValues((current) => ({ ...current, clickHouseMemory }))
              }
              placeholder="1"
              value={values.clickHouseMemory}
            />
            <TextField
              error={errors.clickHouseDiskSize}
              label="ClickHouse 数据盘大小 (Gi)"
              name="clickHouseDiskSize"
              onChange={(clickHouseDiskSize) =>
                setValues((current) => ({ ...current, clickHouseDiskSize }))
              }
              placeholder="1"
              value={values.clickHouseDiskSize}
            />
            <TextField
              error={errors.storageClass}
              label="StorageClass"
              name="storageClass"
              onChange={(storageClass) =>
                setValues((current) => ({ ...current, storageClass }))
              }
              placeholder="为空使用默认 StorageClass"
              value={values.storageClass}
            />
          </div>
        </section>

        <section className="form-section" aria-label="监控">
          <div className="section-head">
            <h2>监控</h2>
          </div>
          <label className="checkbox-field">
            <input
              checked={values.monitoringEnabled}
              name="monitoringEnabled"
              onChange={(event) =>
                setValues((current) => ({
                  ...current,
                  monitoringEnabled: event.target.checked,
                }))
              }
              type="checkbox"
            />
            <span>是否启用 Prometheus 采集</span>
          </label>
        </section>

        <AppErrorBanner error={submitError} />
        <CreateResidualBlockerList blockers={blockers} />

        <div className="form-actions">
          <span className="subtle">前端仅提交请求，进度由任务详情承接。</span>
          {onOpenTask === undefined ? (
            <span className="field-hint">任务详情入口不可用</span>
          ) : null}
          <button
            className="btn primary"
            disabled={isSubmitting || onOpenTask === undefined}
            type="submit"
          >
            创建并查看进度
          </button>
        </div>
      </form>
    </section>
  );
}

function readCreateClusterFormValues(form: HTMLFormElement): CreateClusterFormValues {
  const data = new FormData(form);

  return {
    name: textValue(data, 'name'),
    namespace: textValue(data, 'namespace'),
    clickHouseReplicas: Number(textValue(data, 'clickHouseReplicas')),
    clickHouseCpu: textValue(data, 'clickHouseCpu'),
    clickHouseMemory: textValue(data, 'clickHouseMemory'),
    clickHouseDiskSize: textValue(data, 'clickHouseDiskSize'),
    storageClass: textValue(data, 'storageClass'),
    monitoringEnabled: checkedValue(form, 'monitoringEnabled'),
  };
}

function textValue(data: FormData, name: string): string {
  const value = data.get(name);
  return typeof value === 'string' ? value : '';
}

function checkedValue(form: HTMLFormElement, name: string): boolean {
  const field = form.elements.namedItem(name);
  return field instanceof HTMLInputElement ? field.checked : false;
}

function TextField({
  error,
  label,
  name,
  onChange,
  placeholder,
  value,
}: {
  error?: string;
  label: string;
  name: string;
  onChange: (value: string) => void;
  placeholder: string;
  value: string;
}) {
  return (
    <label className="field">
      <span>{label}</span>
      <input
        name={name}
        onChange={(event) => onChange(event.target.value)}
        placeholder={placeholder}
        value={value}
      />
      {error !== undefined ? <span className="field-error">{error}</span> : null}
    </label>
  );
}

function ReadOnlyField({
  label,
  name,
  value,
}: {
  label: string;
  name: string;
  value: string;
}) {
  return (
    <label className="field">
      <span>{label}</span>
      <input name={name} readOnly value={value} />
    </label>
  );
}

function normalizeApiError(error: unknown): ApiClientError {
  return isApiClientError(error) ? error : createNetworkError();
}
