# PHASE 02.03 SPEC - Kubernetes 资源生命周期原语

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_04_external_contract_foundation.md`
  - `docs/01_06_backend_package_organization.md`
  - `docs/02_01_cluster_read_model.md`
  - `docs/02_02_task_runtime_foundation.md`
- Changelog:
  - `v0.1` (2026-06-05, draft): 初版草案；定义 UnitSet / Secret / Pod 删除等 Kubernetes 写操作原语、标签归属规则、脱敏边界与 adapter contract tests。
  - `v0.2` (2026-06-05, draft): 补齐 apply 归属校验、Pod 删除标签缺失 fail-safe 语义、02.04 残留/namespace 接管点，并收紧 annotations 不得改变结构字段。
  - `v1.0` (2026-06-05, confirmed): 确认 Kubernetes 资源生命周期原语边界、归属校验、Secret 脱敏、测试范围与验收门禁可执行，进入实现。
  - `v1.1` (2026-06-05, implemented): 完成 UnitSet / Secret / Pod delete 写原语、typed operation descriptor、归属校验、Secret 脱敏与契约测试，标记本 phase 已实现。

---

## 0. 目的

Phase 02.03 的目标是交付后续业务任务可复用的 Kubernetes 写操作原语。

本阶段完成后，后端必须具备：

1. UnitSet 声明式提交能力；
2. UnitSet 删除能力；
3. Secret 提交与删除能力；
4. Pod 删除能力；
5. Kubernetes 写操作结果契约；
6. 写操作标签、归属校验、异常脱敏与契约测试。

本阶段不交付任何集群创建、删除、滚动重启或凭据业务流程。

---

## 1. Scope

### 1.1 In

- 扩展 `KubernetesAdapter` 写操作方法。
- 扩展 `KubernetesResourceClient` 写操作方法。
- 新增 Kubernetes operation request / result 类型。
- 复用并补强 `KubernetesLabels`。
- 为 UnitSet / Secret 写入统一 managed labels。
- 为删除操作增加归属校验。
- 为 Secret 写操作增加敏感信息保护测试。
- 新增 Kubernetes write adapter contract tests。

### 1.2 Out

- 不新增前端代码。
- 不新增 REST API。
- 不新增 DB table。
- 不新增 migration。
- 不新增 repository。
- 不新增 task handler。
- 不新增任务类型。
- 不注册任何生产业务 handler。
- 不实现创建集群。
- 不实现删除集群。
- 不实现凭据查看、复制或重置。
- 不实现滚动重启。
- 不实现扩容。
- 不实现 ready wait。
- 不访问真实 Kubernetes。
- 不访问 ClickHouse。
- 不访问 Prometheus。
- 不新增生产依赖。
- 不新增测试依赖。
- 不新增 PVC 删除原语。
- 不新增 PodMonitor 创建或删除原语。
- 不读取 `docs/design/`。
- 不处理 `docs/ai-usage.md`。

---

## 2. Design Decisions

### 2.1 Backend-only

Phase 02 全部为后端接口阶段。02.03 只交付 Kubernetes adapter 写侧能力。

### 2.2 必要设计事实已内联

本 spec 已内联本阶段需要的设计事实：

- Kubernetes 是 UnitSet / Unit / Pod / PVC / Service / Event / Secret 的运行态事实来源。
- UnitSet 与 Secret 是控制面创建的顶层资源。
- Unit / Pod / PVC / Service 是 `unit-operator` 派生资源。
- PVC 删除随底座 Unit teardown 完成，本项目不直接删除 PVC。
- 删除与残留识别必须基于实时 Kubernetes 发现，不只依赖 DB 静态资源引用。
- Secret 是密码唯一存储位置。
- DB、日志、异常、API response、task params、step result 都不得保存 Secret data。
- 02.01 已固定 Kubernetes label key 与 component 大小写规则。
- 02.02 已提供 task runtime；本阶段不注册具体 business handler。

实现线程不得主动读取 `docs/design/`。若本 spec 与既有代码、Master Spec 或已实现 phase 冲突，停止并回报用户。

### 2.3 写操作入口

后续业务代码只能通过 `KubernetesAdapter` 使用本阶段写原语，不得直接注入或调用 fabric8 `KubernetesClient`。

允许新增的方法：

```text
applyUnitSet(request)
deleteUnitSet(request)
applySecret(request)
deleteSecret(request)
deletePod(request)
```

禁止新增的方法：

```text
deletePersistentVolumeClaim(...)
patchScale(...)
createPod(...)
createService(...)
createPodMonitor(...)
```

### 2.4 Typed operation descriptor

本阶段采用 typed operation descriptor，不把 fabric8 原始对象暴露给 service / task 层。

禁止：

- controller / service / task 层直接构造 fabric8 `GenericKubernetesResource`；
- controller / service / task 层直接构造 fabric8 `Secret` / `Pod`；
- operation request 里保存异常对象、kubeconfig、token、password 日志文本。

允许：

- `client.kubernetes` package 内部使用 fabric8 对象；
- UnitSet request 携带 `spec` 对象；
- Secret request 携带待写入的 secret data，但不得在 `toString`、日志、异常、result 中暴露。

---

## 3. Operation Contract

### 3.1 UnitSet apply

Request 必须包含：

| Field | Rule |
| --- | --- |
| `apiVersion` | not blank |
| `namespace` | not blank |
| `name` | not blank |
| `clusterId` | not blank |
| `clusterName` | not blank |
| `component` | source value: `clickhouse` / `keeper` |
| `spec` | not null object |
| `annotations` | nullable |

Rules:

- `kind` 固定为 `UnitSet`。
- adapter 负责构造 Kubernetes metadata。
- adapter 必须写入 §4.1 managed labels。
- operation request 不允许携带额外 labels。
- apply 前必须读取同名目标对象。
- 目标不存在时，创建并返回 `APPLIED`。
- 目标存在且 managed labels 匹配时，视为重入或更新，提交并返回 `APPLIED`。
- 目标存在但 managed labels 不匹配时，返回 `OWNERSHIP_MISMATCH`，不得写入。
- 除归属校验外，本阶段不比较远端对象差异，不要求返回 created / updated / unchanged。
- apply 成功只表示声明已提交给 Kubernetes，不表示 UnitSet ready。

### 3.2 UnitSet delete

Request 必须包含：

| Field | Rule |
| --- | --- |
| `apiVersion` | not blank |
| `namespace` | not blank |
| `name` | not blank |
| `clusterId` | not blank |

Rules:

- 删除前必须读取目标对象。
- 目标不存在返回 `NOT_FOUND`，不得抛异常。
- 目标存在但 managed labels 不匹配，返回 `OWNERSHIP_MISMATCH`，不得删除。
- 目标存在且归属匹配，提交删除并返回 `DELETED`。
- 不直接删除 Unit / Pod / PVC / Service；由底座按 UnitSet 生命周期处理。

### 3.3 Secret apply

Request 必须包含：

| Field | Rule |
| --- | --- |
| `namespace` | not blank |
| `name` | not blank |
| `clusterId` | not blank |
| `clusterName` | not blank |
| `component` | source value: `cluster` |
| `stringData` or `data` | not empty |

Rules:

- Secret type 默认 `Opaque`。
- adapter 必须写入 §4.1 managed labels。
- operation request 不允许携带额外 labels。
- apply 前必须读取同名目标对象。
- 目标不存在时，创建并返回 `APPLIED`。
- 目标存在且 managed labels 匹配时，视为重入或更新，提交并返回 `APPLIED`。
- 目标存在但 managed labels 不匹配时，返回 `OWNERSHIP_MISMATCH`，不得写入。
- Secret value 不得进入 result。
- Secret value 不得进入 exception message。
- Secret value 不得进入 log。
- Secret request 的 `toString` 不得输出 secret value。
- apply 成功只表示 Secret 已提交给 Kubernetes，不表示 ClickHouse 账号密码已生效。

### 3.4 Secret delete

Request 必须包含：

| Field | Rule |
| --- | --- |
| `namespace` | not blank |
| `name` | not blank |
| `clusterId` | not blank |

Rules:

- 删除前必须读取目标对象。
- 目标不存在返回 `NOT_FOUND`，不得抛异常。
- 目标存在但 managed labels 不匹配，返回 `OWNERSHIP_MISMATCH`，不得删除。
- 目标存在且归属匹配，提交删除并返回 `DELETED`。

### 3.5 Pod delete

Request 必须包含：

| Field | Rule |
| --- | --- |
| `namespace` | not blank |
| `name` | not blank |
| `clusterId` | not blank |

Rules:

- 只用于后续滚动重启。
- 删除前必须读取目标 Pod。
- Pod 不存在返回 `NOT_FOUND`，不得抛异常。
- Pod 存在但 managed labels 不匹配，返回 `OWNERSHIP_MISMATCH`，不得删除。
- Pod 归属只按 managed labels 判定；标签缺失按归属不匹配处理，不使用 ownerReference 兜底删除。
- Pod 存在且归属匹配，提交删除并返回 `DELETED`。
- 本阶段不等待新 Pod ready。
- 本阶段不做 ClickHouse SQL 校验。

---

## 4. Metadata Contract

### 4.1 Managed labels

所有本阶段创建或更新的 UnitSet / Secret 必须写入：

```text
clickhouse-ops.upm.io/cluster-id=<clusterId>
clickhouse-ops.upm.io/cluster-name=<clusterName>
clickhouse-ops.upm.io/component=<component source value>
app.kubernetes.io/managed-by=clickhouse-ops
```

Rules:

- label key 与 value 复用 02.01 和现有 `KubernetesLabels`。
- `component` 写入小写 source value。
- API DTO 层的大写 component value 不得用于 label 写入或 label selector。
- 删除归属校验至少检查 `managed-by` 与 `cluster-id`。
- `cluster-name` 只用于可读性，不作为删除归属的唯一依据。

### 4.2 Caller-provided metadata

允许 operation request 携带额外 annotations。

不允许 operation request 携带额外 labels。Labels 只能由 adapter 根据 §4.1 生成。

额外 annotations 不得改变或表达以下结构字段：

- managed labels；
- `metadata.name`；
- `metadata.namespace`；
- `kind`；
- `apiVersion`。

---

## 5. Result Contract

### 5.1 Result fields

所有写操作 result 必须包含：

| Field | Rule |
| --- | --- |
| `status` | enum |
| `kind` | resource kind |
| `namespace` | resource namespace |
| `name` | resource name |

### 5.2 Status enum

Allowed values:

```text
APPLIED
DELETED
NOT_FOUND
OWNERSHIP_MISMATCH
```

Rules:

- UnitSet / Secret apply 成功返回 `APPLIED`。
- UnitSet / Secret apply 目标存在但归属不匹配时返回 `OWNERSHIP_MISMATCH`。
- delete 目标不存在返回 `NOT_FOUND`。
- delete 归属不匹配返回 `OWNERSHIP_MISMATCH`。
- delete 成功提交返回 `DELETED`。
- result 不包含 Secret data。
- result 不包含原始 Kubernetes response body。

---

## 6. Error Contract

### 6.1 Adapter exception

Kubernetes 写操作异常沿用 01.04 的 `ExternalSystemException`。

Rules:

- fabric8 / Kubernetes raw exception 必须经 `KubernetesExceptionMapper` 转换。
- `ExternalSystemException.cause` 必须为 `null`。
- message 必须脱敏。
- 不新增 `@ExceptionHandler`。
- 不新增业务错误码。

### 6.2 Not found

删除前读取目标对象时：

- 目标不存在是正常幂等结果，返回 `NOT_FOUND`。
- `get` 返回 `null` 或 Kubernetes 返回 404 都必须归一为 `NOT_FOUND`。
- list / get 调用本身失败仍按外部异常处理。

### 6.3 Ownership mismatch

归属不匹配是受控拒绝结果，返回 `OWNERSHIP_MISMATCH`。

业务 phase 接到该结果后可决定失败 task 或返回业务错误；本阶段不定义业务处理。

---

## 7. Module Boundary

### 7.1 Production package

允许修改：

```text
backend/src/main/java/com/bsgai/clickhouseops/client/kubernetes
```

允许新增 request / result / enum 类型到同一 package。

禁止修改：

```text
controller
service.cluster
service.task
repository
task
model
db/migration
```

若实现发现必须改上述 package 才能完成本阶段，停止并回报用户。

### 7.2 Test package

允许新增或修改：

```text
backend/src/test/java/com/bsgai/clickhouseops/client/kubernetes
```

优先复用现有 fake `KubernetesResourceClient` 风格。

---

## 8. Test Requirements

### 8.1 Adapter contract tests

必须覆盖：

- UnitSet apply 写入 metadata、spec 与 managed labels。
- UnitSet apply：同名目标不存在 -> `APPLIED`。
- UnitSet apply：同名目标存在且归属匹配 -> `APPLIED`。
- UnitSet apply：同名目标存在但归属不匹配 -> `OWNERSHIP_MISMATCH` 且未写入。
- UnitSet delete：存在且归属匹配 -> `DELETED`。
- UnitSet delete：不存在 -> `NOT_FOUND`。
- UnitSet delete：归属不匹配 -> `OWNERSHIP_MISMATCH` 且未删除。
- Secret apply 写入 managed labels。
- Secret apply：同名目标不存在 -> `APPLIED`。
- Secret apply：同名目标存在且归属匹配 -> `APPLIED`。
- Secret apply：同名目标存在但归属不匹配 -> `OWNERSHIP_MISMATCH` 且未写入。
- Secret apply / result / exception / `toString` 不暴露 secret value。
- Secret delete：存在、缺失、归属不匹配三种路径。
- Pod delete：存在、缺失、归属不匹配三种路径。
- fabric8 exception 映射为脱敏 `ExternalSystemException`。

### 8.2 Boundary tests

必须覆盖：

- service / task / controller package 不直接依赖 fabric8 `KubernetesClient`。
- 本阶段未新增 REST endpoint。
- 本阶段未新增 DB migration。
- 本阶段未新增生产或测试依赖。

### 8.3 Verification

必须运行：

```text
./mvnw verify
```

本阶段不新增 property-based 或 mutation testing 依赖。Kubernetes 写原语的输入空间有限，以契约测试覆盖边界、幂等、归属和脱敏即可。

---

## 9. Acceptance Gates

完成本阶段必须满足：

- `KubernetesAdapter` 暴露 UnitSet / Secret / Pod delete 写原语。
- 后续 business handler 无需直接使用 fabric8 API。
- UnitSet / Secret apply 必须写入统一 managed labels。
- UnitSet / Secret apply 必须先做归属校验。
- 删除操作必须先做归属校验。
- apply / delete 遇到同名但非本控制面纳管的对象必须返回 `OWNERSHIP_MISMATCH`，不得覆盖或删除。
- 删除缺失对象必须幂等返回 `NOT_FOUND`。
- 归属不匹配不得删除对象。
- Secret value 不得出现在 result、exception、日志或 `toString`。
- 不新增 REST API。
- 不新增 DB migration。
- 不新增 task handler。
- 不访问真实 Kubernetes。
- `./mvnw verify` 通过。

---

## 10. Next-phase Handoff

- 02.04 cluster create：使用 UnitSet apply / Secret apply 原语，负责构造 ClickHouse / Keeper 具体 UnitSet spec、写 DB resource refs、等待 ready。
- 02.04 cluster create：负责在调用 apply 前执行同名 active cluster 与同名残留 K8s 资源阻断；apply 的 `OWNERSHIP_MISMATCH` 是最后防线，不替代创建前检查。
- 02.04 cluster create：负责确认 Namespace 已存在并做业务错误映射；本项目不自动创建 Namespace。
- 02.05 cluster delete：使用 UnitSet delete / Secret delete 原语，负责删除顺序、失败重试、残留展示与 task step 编排。
- 02.06 credential backend：使用 Secret apply 原语更新凭据 Secret，负责 SQL 先行、失败补偿、audit 与 OUT_OF_SYNC。
- 02.09 rolling restart：使用 Pod delete 原语，负责 Unit by Unit 顺序、ready wait 与 ClickHouse SQL 校验。
- 02.10 scale up：后续可复用 UnitSet apply 原语提交 replicas 变更；本阶段不实现 patch scale。

---

## 11. Current Conclusion

Phase 02.03 只整理 Kubernetes 写操作能力。

它不产生用户可见接口，不改变数据库，不注册任务，不实现任何业务流程。

它为 02.04 之后的创建、删除、凭据、重启、扩容提供可测试、脱敏、归属安全的 Kubernetes adapter 原语。
