# PHASE 02.04_A SPEC - 集群创建计划契约

- Version: `v1.0`
- Status: `implemented`
- Depends on:
  - `docs/01_03_persistence_foundation.md`
  - `docs/01_04_external_contract_foundation.md`
  - `docs/01_06_backend_package_organization.md`
  - `docs/02_01_cluster_read_model.md`
  - `docs/02_02_task_runtime_foundation.md`
  - `docs/02_03_kubernetes_resource_lifecycle_contract.md`
  - `docs/02_04_credential_bootstrap_validation.md`
  - `docs/reference/unit-operator/api/v1alpha2/unitset_types.go`
  - `docs/reference/unit-operator/api/v1alpha2/unitset_funs.go`
  - `docs/reference/unit-operator/api/v1alpha2/unit_funcs.go`
  - `docs/reference/unit-operator/api/v1alpha2/const.go`
  - `docs/reference/unit-operator/examples/unitsets/clickhouse-unitset.yaml`
  - `docs/reference/unit-operator/examples/unitsets/clickhouse-keeper-unitset.yaml`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/charts/templates/podtemplate.yaml`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/charts/files/clickhouseTemplate.tpl`
  - `docs/reference/upm-packages/clickhouse-keeper/26.3.9.8/charts/templates/podtemplate.yaml`
- Changelog:
  - `v0.1` (2026-06-05, draft): 初版草案；定义创建集群的内部计划、UnitSet/Secret manifest 构造、残留 preflight、敏感数据边界与测试契约。
  - `v0.2` (2026-06-05, draft): 收紧异步任务敏感数据边界；提交计划不含密码，初始密码只在 CREATE handler 执行期生成并构造 Secret request。
  - `v0.3` (2026-06-05, draft): 补齐基座校验结果；收紧 name 上限为 39，补 PodTemplate 残留，明确 UnitSet ready 字段为 `spec.units/status.readyUnits`，并将凭据引导设为 confirmed 前阻断项。
  - `v0.4` (2026-06-05, draft): 将 `02_04_credential_bootstrap_validation.md` 设为 confirmed 前置依赖，避免凭据策略未经验证即定稿。
  - `v0.5` (2026-06-05, draft): 回填凭据引导验证结论 `BLOCKED`；02.04_A 继续保持 draft，等待 runtime 证据补齐或 sealed decision 被用户重开。
  - `v0.6` (2026-06-05, draft): 按 reference 源码复盘修正阻断原因；记录候选 `CONFIG_INJECTION` 路径，但因缺 runtime evidence 继续保持 draft。
  - `v0.7` (2026-06-05, confirmed): 回填 runtime smoke test 结论 `CONFIG_INJECTION`；锁定预创建 credential Secret 与 ClickHouse config-template 的计划边界，允许进入实现。
  - `v0.8` (2026-06-05, confirmed): 补齐 package namespace 与 unit-agent AES Secret 契约；将 config-template 等集群级辅助资源 component 收敛为 `cluster`，避免越过 01.03 component 枚举。
  - `v0.9` (2026-06-05, confirmed): 补齐 ClickHouse config-template ConfigMap ownership labels；明确 labels 不改变 operator 的版本 annotation 保留逻辑。
  - `v1.0` (2026-06-05, implemented): 完成 create internal command / plan、name planner、UnitSet / Secret / config-template reference builder、敏感值 generator、只读 preflight、plannedResourceRefs、taskStepPlan 与契约测试，标记本 phase 已实现。

---

## 0. 目的

Phase 02.04_A 的目标是交付创建集群前的确定性计划层。

本阶段完成后，后端必须具备：

1. 创建请求内部模型与校验；
2. ClickHouse / Keeper UnitSet apply request 构造；
3. 初始凭据 Secret 引用、unit-agent AES Secret 引用、密码 generator 边界与 ClickHouse config-template reference；
4. 创建前 DB / Kubernetes preflight；
5. 创建任务 step plan 模板；
6. 计划层契约测试。

本阶段不交付创建接口，不执行创建任务。

---

## 1. Scope

### 1.1 In

- 新增 cluster create planning service。
- 新增 cluster create internal command / plan 类型。
- 新增 UnitSet manifest builder。
- 新增 Credential Secret reference builder。
- 新增 Unit-agent AES Secret reference builder。
- 新增 ClickHouse config-template reference builder。
- 新增初始密码 generator。
- 新增 create preflight service。
- 扩展 Kubernetes adapter 的只读 preflight 方法。
- 复用 `ClusterRepository.findActiveByName(namespace, name)`。
- 生成后续 02.04_B 使用的 task step plan。
- 新增 service / builder / adapter fake contract tests。

### 1.2 Out

- 不新增前端代码。
- 不新增 REST API。
- 不新增 controller。
- 不注册 task handler。
- 不创建 task。
- 不插入或更新 `clusters`。
- 不插入 `cluster_resources`。
- 不更新 cluster lifecycle。
- 不新增 DB table。
- 不新增 migration。
- 不新增生产依赖。
- 不新增测试依赖。
- 不执行 Kubernetes 写操作。
- 不访问真实 Kubernetes。
- 不访问 ClickHouse。
- 不访问 Prometheus。
- 不实现 ready wait。
- 不实现创建失败收口。
- 不实现凭据查看、复制、重置或审计。
- 不构造含 password data 的 Secret apply request。
- 不实现初始凭据引导执行。
- 不新增业务错误码。
- 不读取 `docs/design/`。
- 不处理 `docs/ai-usage.md`。

---

## 2. Design Decisions

### 2.1 Backend-only

Phase 02 全部为后端接口阶段。02.04_A 只交付创建流程内部计划层。

### 2.2 02.04 拆分边界

- `02_04_a`: 计划、manifest、preflight、step plan。
- `02_04_b`: REST API、task 创建、DB 写入、Kubernetes apply、ready wait、lifecycle 收口。

02.04_A 不产生用户可见能力，但 02.04_B 不得重新定义本阶段已锁定的 manifest、命名、preflight 与 step plan。

### 2.3 必要事实已内联

本 spec 已内联本阶段需要的设计事实：

- Namespace 必须已存在；本项目不自动创建 Namespace。
- 同名 active cluster 阻止创建。
- 同名残留 Kubernetes 资源阻止创建。
- 创建失败不自动回滚，残留由删除流程清理。
- ClickHouse 与 Keeper 都由 UnitSet 管理。
- Keeper 固定 3 副本。
- ClickHouse 固定 2 或 3 副本。
- ClickHouse 版本固定 `26.3.9.8`。
- UnitSet apiVersion 固定 `upm.syntropycloud.io/v1alpha2`。
- UnitSet kind 固定 `UnitSet`。
- UnitSet 派生 Unit 名称为 `<unitset-name>-<ordinal>`。
- UnitSet 派生 unit service 名称为 `<unit-name>-svc`。
- UnitSet 派生 PVC 名称为 `<unit-name>-data`。
- UnitSet ready 字段为 `spec.units` 与 `status.readyUnits`。
- ClickHouse package 通过 annotation `upm.api/clickhouse-keeper.service-name` 获取 Keeper UnitSet 名。
- K8s Secret 是密码唯一存储位置。
- DB、日志、异常、API response、task params、step result 不得保存密码明文、密文、hash 或历史。

实现线程不得主动读取 `docs/design/`。若本 spec 与既有代码、Master Spec 或已实现 phase 冲突，停止并回报用户。

---

## 3. Create Command Contract

### 3.1 Internal command

本阶段只定义内部 command，不暴露 REST DTO。

Fields:

| Field | Rule |
| --- | --- |
| `name` | DNS-1123 label，长度 `1..39` |
| `namespace` | DNS-1123 label，长度 `1..63` |
| `clickHouseReplicas` | `2` 或 `3` |
| `clickHouseCpu` | not blank，Kubernetes quantity string |
| `clickHouseMemory` | not blank，Kubernetes quantity string |
| `clickHouseDiskSize` | not blank，Kubernetes quantity string |
| `storageClass` | nullable；非空时 trim 后写入 UnitSet storage |
| `monitoringEnabled` | boolean |

Rules:

- `name` 不做大小写自动转换；非法输入直接校验失败。
- `name` 长度上限 `39` 用于保证 `{name}-clickhouse-headless-svc` 不超过 DNS label 63 字符。
- `clickHouseCpu` / `clickHouseMemory` / `clickHouseDiskSize` 必须能被 Kubernetes `Quantity` 解析。
- `storageClass` 为空时不写 `storageClassName`。
- `keeperReplicas` 不允许由 command 传入，固定为 `3`。
- `clickHouseVersion` 不允许由 command 传入，固定为 `26.3.9.8`。
- 计划层生成 `clusterId`，使用 UUID 字符串。

### 3.2 Name plan

For `name = ch-prod`:

| Item | Value |
| --- | --- |
| `clusterId` | generated UUID string |
| `keeperUnitSetName` | `ch-prod-keeper` |
| `clickHouseUnitSetName` | `ch-prod-clickhouse` |
| `credentialSecretName` | `ch-prod-credentials` |
| `unitAgentAesSecretName` | `ch-prod-agent-aes` |
| `keeperServiceNameForClickHouse` | `ch-prod-keeper` |

Rules:

- 所有派生命名必须由同一个 name planner 生成。
- 禁止在 02.04_B 或后续 phase 重新手写同一命名规则。

### 3.3 Component mapping

| Domain | ClickHouse | Keeper | Secret |
| --- | --- | --- | --- |
| DB `cluster_resources.component` | `clickhouse` | `keeper` | `cluster` |
| K8s label component value | `clickhouse` | `keeper` | `cluster` |
| API enum value | `CLICKHOUSE` | `KEEPER` | `CLUSTER` |
| UnitSet `spec.type` | `clickhouse` | `clickhouse-keeper` | n/a |
| UPM service label | `clickhouse` | `clickhouse-keeper` | n/a |

API 大写枚举不得用于 K8s label 过滤或 DB source value 写入。

---

## 4. UnitSet Plan Contract

### 4.1 Common metadata

Both UnitSets must include labels:

```text
app.kubernetes.io/managed-by=clickhouse-ops
clickhouse-ops.upm.io/cluster-id={clusterId}
clickhouse-ops.upm.io/cluster-name={clusterName}
clickhouse-ops.upm.io/component={clickhouse|keeper}
upm.api/service-group.name={clusterName}
upm.api/service-group.type=clickhouse-sg
upm.api/service.type={clickhouse|clickhouse-keeper}
```

Rules:

- `clickhouse-ops.*` labels are ownership labels.
- `upm.api/*` labels are package/runtime labels.
- Builder 不允许 caller 覆盖上述 labels。

### 4.2 Keeper UnitSet spec

Fields:

| Field | Value |
| --- | --- |
| `apiVersion` | `upm.syntropycloud.io/v1alpha2` |
| `kind` | `UnitSet` |
| `metadata.name` | `{clusterName}-keeper` |
| `spec.type` | `clickhouse-keeper` |
| `spec.version` | `26.3.9.8` |
| `spec.units` | `3` |
| `spec.resources.requests.cpu` | `250m` |
| `spec.resources.requests.memory` | `512Mi` |
| `spec.resources.limits.cpu` | `1` |
| `spec.resources.limits.memory` | `2Gi` |
| `spec.storage[0].name` | `data` |
| `spec.storage[0].size` | `10Gi` |
| `spec.storage[0].mountPath` | `/var/lib/clickhouse-keeper` |
| `spec.emptyDir[0].name` | `log` |
| `spec.emptyDir[0].size` | `1Gi` |
| `spec.emptyDir[0].mountPath` | `/var/log/clickhouse-keeper` |
| `spec.unitService.type` | `ClusterIP` |
| `spec.env[AES_SECRET_KEY].valueFrom.secretKeyRef.name` | `{clusterName}-agent-aes` |
| `spec.env[AES_SECRET_KEY].valueFrom.secretKeyRef.key` | `AES_SECRET_KEY` |

Rules:

- Keeper storageClass 与 ClickHouse storageClass 保持一致；为空时不写。
- `log` emptyDir 必须存在，用于满足 package template 的 `LOG_MOUNT`。
- 必须通过 `AES_SECRET_KEY` env 引用 `{clusterName}-agent-aes`。
- `{clusterName}-agent-aes` Secret 必须先于 Keeper UnitSet apply。
- 本阶段不暴露 Keeper CPU / Memory / Disk 配置入口。

### 4.3 ClickHouse UnitSet spec

Fields:

| Field | Value |
| --- | --- |
| `apiVersion` | `upm.syntropycloud.io/v1alpha2` |
| `kind` | `UnitSet` |
| `metadata.name` | `{clusterName}-clickhouse` |
| `metadata.annotations['upm.api/clickhouse-keeper.service-name']` | `{clusterName}-keeper` |
| `spec.type` | `clickhouse` |
| `spec.version` | `26.3.9.8` |
| `spec.units` | command `clickHouseReplicas` |
| `spec.resources.requests.cpu` | command `clickHouseCpu` |
| `spec.resources.requests.memory` | command `clickHouseMemory` |
| `spec.resources.limits.cpu` | command `clickHouseCpu` |
| `spec.resources.limits.memory` | command `clickHouseMemory` |
| `spec.storage[0].name` | `data` |
| `spec.storage[0].size` | command `clickHouseDiskSize` |
| `spec.storage[0].mountPath` | `/var/lib/clickhouse` |
| `spec.emptyDir[0].name` | `log` |
| `spec.emptyDir[0].size` | `1Gi` |
| `spec.emptyDir[0].mountPath` | `/var/log/clickhouse` |
| `spec.unitService.type` | `ClusterIP` |
| `spec.env[AES_SECRET_KEY].valueFrom.secretKeyRef.name` | `{clusterName}-agent-aes` |
| `spec.env[AES_SECRET_KEY].valueFrom.secretKeyRef.key` | `AES_SECRET_KEY` |

Rules:

- 当前数据模型只有一组 CPU / Memory 字段，requests 与 limits 写同值。
- `storageClass` 非空时写入 `spec.storage[0].storageClassName`。
- `log` emptyDir 必须存在，用于满足 package template 的 `LOG_MOUNT`。
- 必须通过 `AES_SECRET_KEY` env 引用 `{clusterName}-agent-aes`。
- `{clusterName}-agent-aes` Secret 必须先于 ClickHouse UnitSet apply。
- `monitoringEnabled` 为 `true` 时写入 `spec.podMonitor.enable=true`，不写 endpoints。
- `monitoringEnabled` 为 `false` 时不写 `spec.podMonitor`。
- 缺少 PodMonitor CRD 不在本阶段处理，由 02.04_B 在执行阶段接管。

---

## 5. Credential Bootstrap Boundary

### 5.1 Validation decision

`docs/02_04_credential_bootstrap_validation.md` 的最终决策为 `CONFIG_INJECTION`。

已确认事实：

- 当前 ClickHouse package 默认模板仍暴露无密码、远程可达的 `default` 用户。
- UnitSet 支持 `env` / `extraVolume`，并把它们注入到生成的 Units/Pods。
- unit-agent 模板函数支持 `secretRead` 与 `sha256sum`，并具备同 namespace 读取 Secret 的 RBAC。
- UnitSet config-template ConfigMap 可由控制面在 ClickHouse UnitSet apply 前预创建；只要 `kubectl.kubernetes.io/default-container-version` 等于 `26.3.9.8`，operator 不会用 package template 覆盖它。
- ClickHouse 官方配置语义支持 `users.d` 和 `password_sha256_hex`，因此 `extraVolume` 挂载用户配置也是候选路径。
- `CONFIG_INJECTION` 已在 disposable Kind / UPMIO runtime 中通过 2 个 ClickHouse 副本的 generated-password 正向登录与 empty-password 负向登录验证。
- 最终策略为预创建 ClickHouse UnitSet config-template ConfigMap；不使用 SQL bootstrap。

Impact:

- 本 spec 可以进入 `confirmed`。
- 本阶段必须定义 Secret metadata、config-template ConfigMap reference 与 step plan 顺序。
- 本阶段仍不得构造含 `data.password` 的 Secret apply request；password 只在 02.04_B CREATE handler 执行期生成并写入 K8s Secret。
- 本阶段不得定义 ClickHouse SQL target 或 SQL text。
- ClickHouse config-template ConfigMap 必须由运行时 package template 派生并受控转换，不得把 reference template 复制进本仓库源码。

### 5.2 A 阶段允许交付

Rules:

- Credential Secret name 固定为 `{clusterName}-credentials`。
- Credential Secret component 固定为 `cluster`。
- Unit-agent AES Secret name 固定为 `{clusterName}-agent-aes`。
- Unit-agent AES Secret component 固定为 `cluster`。
- 初始密码 generator 允许在本阶段实现，但只返回执行期内存值，不进入 plan / task params / DB。
- 密码长度固定 `32`。
- 密码字符集固定为 `A-Z a-z 0-9 _ -`。
- 密码不得进入 plan、`toString`、日志、异常、task params、step result、DB。
- Unit-agent AES key 不是 ClickHouse admin password，但仍是敏感数据。
- Unit-agent AES key 长度固定 `32`，格式为 hex string。
- Unit-agent AES key 不得进入 plan、`toString`、日志、异常、task params、step result、DB 或 API。
- 提交计划、task params、planned steps 不得包含密码。
- 本阶段不得构造含 `data.password` 的 Secret apply request。
- 本阶段不得构造含 `data.AES_SECRET_KEY` 的 Secret apply request。
- 本阶段不得定义 ClickHouse SQL target 或 SQL text。
- 本阶段必须定义不含密码的 config-template ConfigMap reference 与 step code；模板转换细节只允许描述结构，不得在计划或日志中包含 password / hash。

### 5.3 Credential Secret reference

Fields:

| Field | Value |
| --- | --- |
| `namespace` | command namespace |
| `name` | `{clusterName}-credentials` |
| `component` | `cluster` |
| `type` | `Opaque` |

Labels:

```text
app.kubernetes.io/managed-by=clickhouse-ops
clickhouse-ops.upm.io/cluster-id={clusterId}
clickhouse-ops.upm.io/cluster-name={clusterName}
clickhouse-ops.upm.io/component=cluster
```

Rules:

- 该 reference 只描述 Secret metadata。
- Secret data key 固定为 `password`。
- Credential Secret 必须在 ClickHouse config-template ConfigMap 与 ClickHouse UnitSet apply 前写入。
- 密码本身仍只能存在于该 K8s Secret。

### 5.4 Unit-agent AES Secret reference

Fields:

| Field | Value |
| --- | --- |
| `namespace` | command namespace |
| `name` | `{clusterName}-agent-aes` |
| `component` | `cluster` |
| `type` | `Opaque` |

Labels:

```text
app.kubernetes.io/managed-by=clickhouse-ops
clickhouse-ops.upm.io/cluster-id={clusterId}
clickhouse-ops.upm.io/cluster-name={clusterName}
clickhouse-ops.upm.io/component=cluster
```

Rules:

- 该 reference 只描述 Secret metadata。
- Secret data key 固定为 `AES_SECRET_KEY`。
- Secret value 由 02.04_B handler 执行期生成。
- Secret value 长度固定 `32`，格式为 hex string。
- Secret 必须在 Keeper UnitSet 与 ClickHouse UnitSet apply 前写入。
- Secret value 不得进入 plan、task params、step result、failureReason、日志、DB 或 API。

### 5.5 ClickHouse config-template reference

Fields:

| Field | Value |
| --- | --- |
| `namespace` | command namespace |
| `name` | `{clusterName}-clickhouse-config-template` |
| `component` | `cluster` |
| `source package namespace` | 02.04_B typed property `clickhouse-ops.cluster-create.package-namespace` |
| `annotation kubectl.kubernetes.io/default-container-version` | `26.3.9.8` |

Labels:

```text
app.kubernetes.io/managed-by=clickhouse-ops
clickhouse-ops.upm.io/cluster-id={clusterId}
clickhouse-ops.upm.io/cluster-name={clusterName}
clickhouse-ops.upm.io/component=cluster
```

Transform contract:

- Source template must be read at execution time from `{packageNamespace}/clickhouse-26.3.9.8-config-template`.
- `packageNamespace` default is `upm-system` and is owned by 02.04_B typed properties.
- Ownership labels are additive and must not replace or remove `kubectl.kubernetes.io/default-container-version`.
- Operator retention remains determined by `kubectl.kubernetes.io/default-container-version=26.3.9.8`; ownership labels must not change that behavior.
- Replace the `<users>` block:
  - `default` user: loopback-only networks, `no_password`, `access_management=1`.
  - `admin` user: remote network allowed, `password_sha256_hex` rendered from the credential Secret by `secretRead` + `sha256sum`, `access_management=1`.
- Remove unsupported ClickHouse setting `max_concurrent_queries` from the generated profile block.
- Do not copy `docs/reference/` template content into production source.
- Do not store rendered password hash in DB, task params, step result, failureReason, logs, or API response.

---

## 6. Preflight Contract

### 6.1 Checks

Preflight 必须按顺序执行：

1. DB active cluster name check；
2. Kubernetes namespace exists check；
3. deterministic Kubernetes residual resource check。

Rules:

- 任一检查失败即返回 failed result，不继续后续检查。
- Preflight 不写 DB。
- Preflight 不写 Kubernetes。
- Preflight 不创建 Namespace。
- Preflight 不删除残留资源。
- Kubernetes read 异常返回 `KUBERNETES_READ_FAILED`，message 必须脱敏。

### 6.2 DB active cluster name check

Rules:

- 使用 `ClusterRepository.findActiveByName(namespace, name)`。
- 找到 active cluster 时返回 `ACTIVE_CLUSTER_EXISTS`。
- `DELETED` cluster 不阻止创建。

### 6.3 Namespace exists check

允许扩展 `KubernetesAdapter`：

```text
namespaceExists(namespace)
```

Rules:

- Namespace 不存在返回 `NAMESPACE_NOT_FOUND`。
- 读取失败返回 `KUBERNETES_READ_FAILED`。
- 不允许 fallback 到自动创建 Namespace。

### 6.4 Residual resource check

允许扩展 `KubernetesAdapter`：

```text
findExistingResources(namespace, resourceRefs)
```

检查范围必须包含：

| Kind | Name rule |
| --- | --- |
| `UnitSet` | `{clusterName}-keeper`, `{clusterName}-clickhouse` |
| `Secret` | `{clusterName}-credentials`, `{clusterName}-agent-aes` |
| `Unit` | `{unitSetName}-{ordinal}` |
| `Pod` | `{unitSetName}-{ordinal}` |
| `PersistentVolumeClaim` | `{unitSetName}-{ordinal}-data` |
| `Service` | `{unitSetName}-svc`, `{unitSetName}-headless-svc`, `{unitSetName}-{ordinal}-svc` |
| `ConfigMap` | `{unitSetName}-config-template`, `{unitSetName}-{ordinal}-config-value` |
| `PodTemplate` | `{unitSetName}-podtemplate` |
| `PodMonitor` | `monitoringEnabled=true` 且 CRD 存在时，`{unitSetName}-exporter-podmon` |

Rules:

- 任一同名资源存在即返回 `RESIDUAL_RESOURCE_EXISTS`。
- 残留检查不区分 managed labels；同名即阻断创建。
- 返回 result 必须包含 blocker kind / namespace / name。
- 不得只依赖 `cluster_resources`。
- PodMonitor CRD 不存在不得阻断创建，不得映射为 `KUBERNETES_READ_FAILED`。

### 6.5 Preflight result

Allowed status:

```text
PASSED
FAILED
```

Allowed failure reason:

```text
ACTIVE_CLUSTER_EXISTS
NAMESPACE_NOT_FOUND
RESIDUAL_RESOURCE_EXISTS
KUBERNETES_READ_FAILED
```

本阶段不把 failure reason 映射为 API 业务错误码。

---

## 7. Create Plan Output

Plan 必须包含：

```text
clusterId
clusterName
namespace
clickHouseVersion
clickHouseReplicas
keeperReplicas
keeperUnitSetApplyRequest
clickHouseUnitSetApplyRequest
credentialSecretRef
unitAgentAesSecretRef
clickHouseConfigTemplateRef
plannedResourceRefs
taskStepPlan
```

`plannedResourceRefs` 只包含控制面自建顶层资源：

| Kind | Component | Name |
| --- | --- | --- |
| `UnitSet` | `keeper` | `{clusterName}-keeper` |
| `UnitSet` | `clickhouse` | `{clusterName}-clickhouse` |
| `Secret` | `cluster` | `{clusterName}-credentials` |
| `Secret` | `cluster` | `{clusterName}-agent-aes` |
| `ConfigMap` | `cluster` | `{clusterName}-clickhouse-config-template` |

Rules:

- 派生资源不得写入 `plannedResourceRefs`。
- `plannedResourceRefs` 用于 02.04_B 写入 `cluster_resources`。
- 提交计划不得包含密码。
- credential Secret reference 不得包含密码。
- unit-agent AES Secret reference 不得包含 Secret value。
- ClickHouse config-template plannedResourceRef 是 `CONFIG_INJECTION` 的必需顶层资源。

---

## 8. Task Step Plan

02.04_A 只生成 step plan，不创建 task。

Step codes:

| Seq | Step code | Target |
| --- | --- | --- |
| 1 | `WRITE_RUNTIME_SECRETS` | `secret:{clusterName}-credentials,secret:{clusterName}-agent-aes` |
| 2 | `CREATE_KEEPER_UNITSET` | `unitset:{clusterName}-keeper` |
| 3 | `WAIT_KEEPER_READY` | `unitset:{clusterName}-keeper` |
| 4 | `APPLY_CLICKHOUSE_CONFIG_TEMPLATE` | `configmap:{clusterName}-clickhouse-config-template` |
| 5 | `CREATE_CLICKHOUSE_UNITSET` | `unitset:{clusterName}-clickhouse` |
| 6 | `WAIT_CLICKHOUSE_READY` | `unitset:{clusterName}-clickhouse` |
| 7 | `VERIFY_CLICKHOUSE_CREDENTIAL` | `clickhouse:{clusterId}` |
| 8 | `MARK_CLUSTER_RUNNING` | `cluster:{clusterId}` |

Rules:

- Step code 是稳定机器键，不是展示文案。
- 02.04_B 必须使用本阶段生成的 step plan。
- 本阶段不定义 step result 内容。
- `WRITE_RUNTIME_SECRETS` 必须先于 `CREATE_KEEPER_UNITSET`。
- `WRITE_RUNTIME_SECRETS` 必须先于 `APPLY_CLICKHOUSE_CONFIG_TEMPLATE`。
- `APPLY_CLICKHOUSE_CONFIG_TEMPLATE` 必须先于 `CREATE_CLICKHOUSE_UNITSET`。
- `APPLY_INITIAL_CREDENTIAL_SQL` 不属于当前策略，不得生成。
- `VERIFY_CLICKHOUSE_CREDENTIAL` 只记录脱敏认证结论，不记录 password、Secret data、JDBC credential、完整 JDBC URL 或完整连接串。

---

## 9. Module Boundaries

允许新增：

```text
service.cluster.create
client.kubernetes preflight read types
```

允许扩展：

```text
KubernetesAdapter
Fabric8KubernetesAdapter
KubernetesResourceClient
fake/test Kubernetes adapter
```

禁止新增或修改：

```text
controller
dto REST response
GlobalExceptionHandler
ApiErrorCode
Flyway migration
task handler registration
```

Repository 只允许复用既有 active cluster 查询；若现有查询方法不足，只允许增加只读方法。

---

## 10. Test Requirements

### 10.1 Builder tests

必须覆盖：

- name planner 生成所有名称。
- invalid name / namespace / replicas 被拒绝。
- `name` 长度 `40` 被拒绝，长度 `39` 可通过。
- Keeper UnitSet spec 与 §4.2 一致。
- ClickHouse UnitSet spec 与 §4.3 一致。
- Keeper / ClickHouse UnitSet 均引用 `{clusterName}-agent-aes` 的 `AES_SECRET_KEY`。
- ClickHouse Keeper annotation 写入 `{clusterName}-keeper`。
- ClickHouse config-template reference metadata、ownership labels、version annotation 与 component=`cluster` 正确。
- component source value 使用小写。
- API 大写 enum 不进入 DB / K8s source value。
- `storageClass` 空与非空两种路径。
- monitoring enabled / disabled 两种路径。

### 10.2 Secret tests

必须覆盖：

- password generator 长度、字符集、随机性。
- Credential Secret reference metadata 与 labels 正确。
- Unit-agent AES Secret reference metadata 与 labels 正确。
- Unit-agent AES key generator 长度、hex 格式与随机性。
- plan / reference / result 的 `toString` 不输出 password。
- plan / reference / result 的 `toString` 不输出 `AES_SECRET_KEY` value。
- 失败 message 不输出 password。
- 失败 message 不输出 `AES_SECRET_KEY` value。
- 本阶段不会构造含 `data.password` 的 Secret apply request。
- 本阶段不会构造含 `data.AES_SECRET_KEY` 的 Secret apply request。

### 10.3 Preflight tests

必须覆盖：

- active cluster name 阻断。
- `DELETED` cluster 不阻断。
- namespace 不存在阻断。
- namespace read failure 返回 `KUBERNETES_READ_FAILED`。
- UnitSet / Secret 残留阻断。
- Unit / Pod / PVC / Service / ConfigMap / PodTemplate 残留阻断。
- `monitoringEnabled=true` 且 PodMonitor CRD 存在时，PodMonitor 残留阻断。
- PodMonitor CRD 不存在时不阻断创建。
- 残留检查同名即阻断，不依赖 managed labels。
- residual result 返回 blocker kind / namespace / name。

### 10.4 Boundary tests

必须覆盖：

- 本阶段未新增 REST API。
- 本阶段未注册 `OperationTaskType.CREATE` handler。
- 本阶段未新增 migration。
- 本阶段未新增生产依赖。
- 本阶段不访问真实 Kubernetes。

### 10.5 Verification

必须通过：

```bash
./mvnw verify
```

---

## 11. Next-phase Handoff

02.04_B 接管：

- `POST /api/clusters`。
- API 参数到 internal command 的映射。
- 业务错误码映射。
- task 创建。
- `clusters` 插入为 `CREATING`。
- `cluster_resources` 写入。
- Keeper / ClickHouse apply 执行。
- Runtime Secrets 写入。
- ClickHouse config-template apply。
- Keeper ready wait。
- ClickHouse ready wait。
- create success 后 lifecycle 更新为 `RUNNING`。
- create failure 后 lifecycle 更新为 `CREATE_FAILED`。
- 创建失败不自动回滚。
- 初始凭据生效与 runtime Secrets 写入顺序由 02.04_B 执行。

---

## 12. Current Conclusion

本阶段只交付创建计划层。

完成后，创建流程所需的命名、UnitSet manifest、Credential Secret reference、unit-agent AES Secret reference、ClickHouse config-template reference、preflight、step plan 已可被测试锁定；真正的创建 API、任务执行、DB 写入、Kubernetes apply、runtime Secrets 写入、ready wait、credential bootstrap 与 lifecycle 收口留给 02.04_B。
