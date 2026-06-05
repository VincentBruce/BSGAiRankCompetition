# PHASE 02.04_B SPEC - 集群创建执行契约

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_02_backend_contract_foundation.md`
  - `docs/01_03_persistence_foundation.md`
  - `docs/01_04_external_contract_foundation.md`
  - `docs/01_06_backend_package_organization.md`
  - `docs/02_01_cluster_read_model.md`
  - `docs/02_02_task_runtime_foundation.md`
  - `docs/02_03_kubernetes_resource_lifecycle_contract.md`
  - `docs/02_04_a_cluster_create_planning_contract.md`
  - `docs/02_04_credential_bootstrap_validation.md`
  - `docs/reference/unit-operator/api/v1alpha2/unitset_types.go`
  - `docs/reference/unit-operator/api/v1alpha2/unitset_funs.go`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/charts/files/clickhouseTemplate.tpl`
- Changelog:
  - `v0.1` (2026-06-05, draft): 初版草案；定义创建集群 REST 入口、DB 提交流程、CREATE task handler、ready wait、初始凭据 SQL/Secret 顺序、失败收口与测试契约。
  - `v0.2` (2026-06-05, draft): 按基座校验结果收紧凭据引导为 confirmed 前阻断门；要求 UnitSet readiness 改用 `spec.units/status.readyUnits`，收紧 name 上限并补残留命名风险。
  - `v0.3` (2026-06-05, draft): 明确 UnitSet readiness adapter 修复纳入本阶段授权范围；补充 credential provisional steps 的总规则，避免实现前误认为步骤 5/6 已定稿。
  - `v0.4` (2026-06-05, draft): 将 `02_04_credential_bootstrap_validation.md` 设为 confirmed 前置依赖，凭据步骤必须按验证决策回填后才能定稿。
  - `v0.5` (2026-06-05, draft): 回填凭据引导验证结论 `BLOCKED`；02.04_B 继续保持 draft，CREATE handler 不得实现 credential steps。
  - `v0.6` (2026-06-05, draft): 按 reference 源码复盘修正阻断原因；记录候选 `CONFIG_INJECTION` 路径，但因缺 runtime evidence 继续保持 draft。
  - `v0.7` (2026-06-05, confirmed): 回填 runtime smoke test 结论 `CONFIG_INJECTION`；锁定 Secret/config-template 前置执行顺序，允许进入实现。
  - `v0.8` (2026-06-05, confirmed): 补齐 package namespace 与 unit-agent AES Secret 执行契约；调整 CREATE steps 为先写 runtime Secrets 再创建 UnitSet。
  - `v0.9` (2026-06-05, confirmed): 授权新增 ConfigMap read/apply 原语；锁定 config-template 读取、归属守卫、错误脱敏与测试要求。
  - `v1.0` (2026-06-05, implemented): 完成创建提交、CREATE task handler、ConfigMap read/apply、UnitSet readiness 字段修复、凭据验证与 lifecycle 收口实现。
  - `v1.1` (2026-06-05, implemented): 修正 review 反馈；ConfigMap transform 改为替换 source `<users>` block 并保留 `secretRead + sha256sum` 运行时渲染，VERIFY 补充 default 空凭据远程拒绝检查。

---

## 0. 目的

Phase 02.04_B 的目标是交付集群创建后端纵切。

本阶段完成后，后端必须具备：

1. `POST /api/clusters`；
2. 创建请求校验与统一响应；
3. 创建前 preflight；
4. `clusters` / `cluster_resources` / `operation_tasks` 提交；
5. `OperationTaskType.CREATE` handler；
6. 写入 runtime Secrets 后创建 Keeper；
7. Keeper ready 后 apply ClickHouse config-template 并创建 ClickHouse；
8. ClickHouse ready 后逐副本验证初始凭据；
9. 创建成功 / 失败 lifecycle 收口。

本阶段不交付前端页面。

---

## 1. Scope

### 1.1 In

- 新增 create cluster REST endpoint。
- 新增 create request / response DTO。
- 新增 create command service。
- 注册 `OperationTaskType.CREATE` production handler。
- 复用 02.04_A plan / preflight / step plan。
- 插入 `clusters`，初始 lifecycle 为 `CREATING`。
- 插入 02.04_A planned resource refs 到 `cluster_resources`。
- 通过 `TaskCommandService` 创建 CREATE task。
- 执行 Keeper UnitSet apply。
- 等待 Keeper UnitSet ready。
- 写入 runtime Secrets：credential Secret 与 unit-agent AES Secret。
- 读取 package namespace 的 ClickHouse config-template，并 apply 派生后的 cluster namespace ConfigMap。
- 执行 ClickHouse UnitSet apply。
- 等待 ClickHouse UnitSet ready。
- 逐副本验证 admin generated password login success、admin empty password rejected、default empty password rejected。
- 成功后更新 lifecycle 为 `RUNNING`。
- 失败 / timeout / orphan 后更新 lifecycle 为 `CREATE_FAILED`。
- 新增 API / service / handler / repository contract tests。

### 1.2 Out

- 不新增前端代码。
- 不新增 DB table。
- 不新增 migration。
- 不新增生产依赖。
- 不新增测试依赖。
- 不修改 02.04_A 的 manifest / naming / preflight 规则。
- 不实现删除集群。
- 不实现创建失败自动回滚。
- 不直接删除 UnitSet / Pod / PVC / Service / Secret。
- 不实现凭据查看、复制、重置或审计。
- 不新增 Credential / AuditLog 表。
- 不实现诊断、监控、滚动重启、扩容。
- 自动化测试不访问真实 Kubernetes。
- 自动化测试不访问真实 ClickHouse。
- 不读取 `docs/design/`。
- 不处理 `docs/ai-usage.md`。

---

## 2. Design Decisions

### 2.1 Backend-only

Phase 02 全部为后端接口阶段。02.04_B 只交付创建集群后端能力。

### 2.2 必要事实已内联

本 spec 已内联本阶段需要的设计事实：

- Namespace 必须已存在，本项目不自动创建 Namespace。
- 同 namespace 下同名 active cluster 阻止创建。
- 同名残留 Kubernetes 资源阻止创建。
- 创建失败不自动回滚。
- 创建 ClickHouse 前必须先等待 Keeper ready。
- 初始密码自动生成。
- K8s Secret 是密码唯一存储位置。
- 初始凭据引导策略已锁定为预创建 config-template 的 `CONFIG_INJECTION`。
- `ALTER USER default` / SQL bootstrap 不属于当前策略。
- ClickHouse access storage 复制不作为初始凭据一致性的依赖。
- DB、日志、异常、API response、task params、step result 不得保存密码明文、密文、hash 或历史。
- Task params 不比较幂等差异；同 cluster active CREATE task 由 02.02 返回已有 task。
- UnitSet readiness 字段必须使用 `spec.units` 与 `status.readyUnits`。

实现线程不得主动读取 `docs/design/`。若本 spec 与既有代码、Master Spec 或已实现 phase 冲突，停止并回报用户。

### 2.3 02.04_A 权威边界

本阶段不得重新定义：

- name planner；
- UnitSet manifest；
- Secret metadata；
- preflight rules；
- planned resource refs；
- step codes。

若执行期需要这些内容，必须调用 02.04_A 交付的 service / builder。

---

## 3. API Contract

所有接口沿用 01.02 的统一响应包装。

### 3.1 `POST /api/clusters`

Request:

```json
{
  "name": "ch-prod",
  "namespace": "analytics-prod",
  "clickHouseReplicas": 2,
  "clickHouseCpu": "2",
  "clickHouseMemory": "4Gi",
  "clickHouseDiskSize": "20Gi",
  "storageClass": "standard",
  "monitoringEnabled": true
}
```

Validation:

| Field | Rule |
| --- | --- |
| `name` | required，DNS-1123 label，长度 `1..39` |
| `namespace` | required，DNS-1123 label，长度 `1..63` |
| `clickHouseReplicas` | required，`2` 或 `3` |
| `clickHouseCpu` | required，Kubernetes quantity |
| `clickHouseMemory` | required，Kubernetes quantity |
| `clickHouseDiskSize` | required，Kubernetes quantity |
| `storageClass` | optional |
| `monitoringEnabled` | optional，缺省 `true` |

Rules:

- Request 不允许携带 clusterId。
- Request 不允许携带 password。
- Request 不允许携带 raw UnitSet / Secret manifest。
- Request 不允许携带 labels / annotations 覆盖项。
- 校验错误使用 01.02 通用 `400 / -400001`。

Response HTTP status: `200`。

Response `returnMessage`:

```json
{
  "clusterId": "cluster-id",
  "taskId": "task-id",
  "taskStatus": "PENDING"
}
```

Rules:

- Response 不返回密码。
- Response 不返回 task params。
- Response 不返回 manifest。
- Response 不返回展示文案字段。

---

## 4. Business Errors

新增错误码：

| HTTP | Code | Name | Meaning |
| --- | --- | --- | --- |
| 404 | `-404103` | `KUBERNETES_NAMESPACE_NOT_FOUND` | Namespace 不存在 |
| 409 | `-409102` | `CLUSTER_NAME_CONFLICT` | 同 namespace 下已有 active cluster |
| 409 | `-409103` | `CLUSTER_RESIDUAL_RESOURCE_EXISTS` | 存在同名残留 K8s 资源 |

复用错误码：

| HTTP | Code | Meaning |
| --- | --- | --- |
| 400 | `-400001` | 请求参数校验失败 |
| 409 | `-409101` | 同 cluster 已有不同类型 active task |
| 502 | `-502101` | Kubernetes preflight / read 失败 |
| 500 | `-620` | 未预期 Java 内部系统异常 |

Rules:

- 业务错误码在同一 HTTP 状态类内递增分配；后三位不编码 phase 号。
- residual resource conflict 的 `returnMessage` 必须包含 blocker 列表。
- 为支持 blocker payload，允许扩展 `BusinessException` 携带 optional returnMessage；既有 constructor 行为不得改变。
- 错误响应不得包含 stack trace、SQL、password、kubeconfig、token。

Residual conflict `returnMessage`:

```json
{
  "message": "存在同名残留 Kubernetes 资源",
  "blockers": [
    {
      "kind": "UnitSet",
      "namespace": "analytics-prod",
      "name": "ch-prod-clickhouse"
    }
  ]
}
```

---

## 5. Submission Flow

### 5.1 Request path

Flow:

1. Controller 接收 request。
2. DTO 校验。
3. 映射为 02.04_A internal command，`monitoringEnabled` 缺省为 `true`。
4. 02.04_A 生成提交计划；提交计划不得包含密码。
5. 执行 02.04_A preflight。
6. preflight passed 后开启 DB transaction。
7. 插入 `clusters`。
8. 插入 `cluster_resources`。
9. 调用 `TaskCommandService.createTask(...)` 创建 CREATE task。
10. 提交 DB transaction。
11. 返回 clusterId / taskId / taskStatus。

### 5.2 DB transaction

`clusters` 插入值：

| Field | Value |
| --- | --- |
| `id` | plan `clusterId` |
| `name` | request `name` |
| `namespace` | request `namespace` |
| `ch_version` | `26.3.9.8` |
| `ch_replicas` | request `clickHouseReplicas` |
| `keeper_replicas` | `3` |
| `ch_cpu` | request `clickHouseCpu` |
| `ch_memory` | request `clickHouseMemory` |
| `ch_disk_size` | request `clickHouseDiskSize` |
| `storage_class` | normalized request `storageClass` |
| `monitoring_enabled` | normalized request `monitoringEnabled` |
| `lifecycle_phase` | `CREATING` |
| `deleted_at` | `null` |

Rules:

- `cluster_resources` 只写 02.04_A `plannedResourceRefs`。
- `cluster_resources` 不写 Unit / Pod / PVC / Service / PodMonitor 等派生资源。
- `operation_tasks.params` 只能保存非敏感 create params。
- transaction 内任一步失败必须整体回滚。
- DB active name unique guard 冲突必须映射为 `CLUSTER_NAME_CONFLICT`，不得泄露 SQL 异常。

### 5.3 Task params

Allowed params:

```json
{
  "clusterId": "cluster-id",
  "name": "ch-prod",
  "namespace": "analytics-prod",
  "clickHouseReplicas": 2,
  "clickHouseCpu": "2",
  "clickHouseMemory": "4Gi",
  "clickHouseDiskSize": "20Gi",
  "storageClass": "standard",
  "monitoringEnabled": true
}
```

Forbidden params:

```text
password
secret data
SQL text
JDBC URL with credential
kubeconfig
raw UnitSet manifest
raw Secret manifest
exception stack
```

### 5.4 Task deadline

CREATE task 不得直接沿用 02.02 `defaultTimeout`。

允许新增 typed properties：

```text
clickhouse-ops.cluster-create.task-timeout=60m
clickhouse-ops.cluster-create.ready-poll-interval=5s
clickhouse-ops.cluster-create.lifecycle-reconcile-interval=30s
clickhouse-ops.cluster-create.jdbc-url-template=jdbc:clickhouse://{unitName}.{headlessService}.{namespace}.svc.cluster.local:8123/default
clickhouse-ops.cluster-create.package-namespace=upm-system
```

Rules:

- `TaskCommandService` 允许新增带 deadline / timeout 的 overload。
- 既有 createTask 方法行为不得改变。
- CREATE task deadline = now + `cluster-create.task-timeout`。
- `cluster-create.package-namespace` 不得为空；仅用于读取已安装 package config-template，不是目标 cluster namespace。

---

## 6. CREATE Handler Flow

Handler type: `OperationTaskType.CREATE`。

Rules:

- Handler 从 task params 重建 02.04_A command / plan。
- Handler 不读取 API request body。
- Handler 不从 DB 读取 password。
- Handler 不把 password 写入 task params、step result、failureReason、日志或 DB。
- Handler 任一步失败后不得执行后续步骤。
- Handler 失败不删除已创建资源。

Steps:

| Seq | Step code | Handler action |
| --- | --- | --- |
| 1 | `WRITE_RUNTIME_SECRETS` | 生成初始密码与 unit-agent AES key，写入 `{clusterName}-credentials` 和 `{clusterName}-agent-aes` Secrets |
| 2 | `CREATE_KEEPER_UNITSET` | 调用 02.03 `applyUnitSet(keeper)` |
| 3 | `WAIT_KEEPER_READY` | 等待 Keeper UnitSet ready |
| 4 | `APPLY_CLICKHOUSE_CONFIG_TEMPLATE` | 从运行时 package template 派生并 apply `{clusterName}-clickhouse-config-template` |
| 5 | `CREATE_CLICKHOUSE_UNITSET` | 调用 02.03 `applyUnitSet(clickhouse)` |
| 6 | `WAIT_CLICKHOUSE_READY` | 等待 ClickHouse UnitSet ready |
| 7 | `VERIFY_CLICKHOUSE_CREDENTIAL` | 逐副本验证 admin generated password 成功、admin empty password 拒绝、default empty password 拒绝 |
| 8 | `MARK_CLUSTER_RUNNING` | 更新 cluster lifecycle 为 `RUNNING` |

Credential steps rule:

- 已验证策略为 `CONFIG_INJECTION`。
- `WRITE_RUNTIME_SECRETS` 必须先于 `CREATE_KEEPER_UNITSET`。
- `WRITE_RUNTIME_SECRETS` 必须先于 `APPLY_CLICKHOUSE_CONFIG_TEMPLATE`。
- `APPLY_CLICKHOUSE_CONFIG_TEMPLATE` 必须先于 `CREATE_CLICKHOUSE_UNITSET`。
- `APPLY_INITIAL_CREDENTIAL_SQL` 不得实现。

Step result:

- 不返回 password。
- 不返回 SQL text。
- 不返回 raw manifest。
- 可以返回 `operationStatus`、`expectedReplicas`、`readyReplicas`、`lifecyclePhase` 等非敏感事实。
- `VERIFY_CLICKHOUSE_CREDENTIAL` 只返回脱敏认证结论，不返回 password、Secret data、JDBC credential、完整 JDBC URL 或完整连接串。
- `WRITE_RUNTIME_SECRETS` 不返回 Secret data 或 Secret value。

---

## 7. Kubernetes Execution Rules

### 7.1 Apply rules

`CREATE_KEEPER_UNITSET` / `CREATE_CLICKHOUSE_UNITSET`:

- `APPLIED` -> step `SUCCEEDED`。
- `OWNERSHIP_MISMATCH` -> step `FAILED`，task `FAILED`，cluster `CREATE_FAILED`。
- Kubernetes write exception -> step `FAILED`，task `FAILED`，cluster `CREATE_FAILED`。

Rules:

- 不直接调用 fabric8。
- 不在 handler 中重写 UnitSet manifest。
- 不因 apply 成功就认为 ready。

### 7.2 Config-template ConfigMap read / apply

`APPLY_CLICKHOUSE_CONFIG_TEMPLATE` 必须通过 `KubernetesAdapter` 完成两步：

1. 从 `{packageNamespace}/clickhouse-26.3.9.8-config-template` 读取 source ConfigMap；
2. 将派生后的 `{clusterNamespace}/{clusterName}-clickhouse-config-template` apply 到目标 namespace。

Source read rules:

- `packageNamespace` 来自 `cluster-create.package-namespace`。
- source ConfigMap missing -> step `FAILED`，task `FAILED`，cluster `CREATE_FAILED`。
- source ConfigMap read exception -> step `FAILED`，task `FAILED`，cluster `CREATE_FAILED`。
- source ConfigMap data 不得写入 task params、step result、failureReason、日志或 API response。
- read exception 必须经 Kubernetes exception mapper 脱敏，`ExternalSystemException.cause` 必须为 `null`。

Target apply rules:

- target ConfigMap 必须写入 02.04_A §5.5 ownership labels。
- target ConfigMap 必须写入 `kubectl.kubernetes.io/default-container-version=26.3.9.8`。
- apply 前必须读取同名目标对象。
- 目标不存在时，创建并返回 `APPLIED`。
- 目标存在且 managed labels 匹配时，视为重入或更新，提交并返回 `APPLIED`。
- 目标存在但 managed labels 不匹配时，返回 `OWNERSHIP_MISMATCH`，不得写入。
- `OWNERSHIP_MISMATCH` -> step `FAILED`，task `FAILED`，cluster `CREATE_FAILED`。
- Kubernetes write exception -> step `FAILED`，task `FAILED`，cluster `CREATE_FAILED`。
- rendered password hash 不得进入 DB、API response、task params、step result、failureReason、日志或静态 ConfigMap data；ConfigMap 只能保存 `secretRead + sha256sum` 模板表达式。

Primitive boundary:

- 允许在本阶段新增 ConfigMap read / apply request-result 类型。
- Result status 复用 02.03：`APPLIED` / `OWNERSHIP_MISMATCH`。
- 不新增 ConfigMap delete 原语。
- 不新增业务错误码。
- 不在 handler 中直接调用 fabric8。

### 7.3 Ready wait

Ready 条件：

| Component | Expected |
| --- | --- |
| Keeper | ready units = `3` |
| ClickHouse | ready units = request `clickHouseReplicas` |

Rules:

- 使用 Kubernetes read adapter 查询 UnitSet readiness。
- poll interval 使用 `cluster-create.ready-poll-interval`。
- ready 前不得进入下一步。
- 查询成功但 CR status 缺失时继续等待，直到 task deadline。
- `NOT_FOUND` 在 wait 中按未 ready 处理，直到 task deadline。
- `UNAUTHORIZED` / `FORBIDDEN` / `MISCONFIGURED` 立即失败。
- 其他 read failure 记录脱敏 reason 后继续等待，直到 task deadline。
- task deadline 到期后由 02.02 runtime 标记 task `TIMEOUT`；cluster 最终必须为 `CREATE_FAILED`。
- 实现前必须修正 UnitSet adapter 字段映射：desired = `spec.units`，ready = `status.readyUnits`。
- 禁止继续读取 `spec.replicas` / `status.readyReplicas`。
- ready-wait 测试必须使用真实 CRD 字段名。

---

## 8. Credential Bootstrap Gate

### 8.1 Validation decision

`docs/02_04_credential_bootstrap_validation.md` 的最终决策为 `CONFIG_INJECTION`。

Evidence summary:

- ClickHouse `default` 用户定义在 package 配置模板中；
- `default` 用户配置包含 `access_management=1`；
- `default` 用户当前无密码且允许 `::/0`；
- UnitSet 支持 `env` / `extraVolume`，并把它们注入到生成的 Units/Pods；
- unit-agent 模板函数支持 `secretRead` 与 `sha256sum`，并具备同 namespace 读取 Secret 的 RBAC；
- UnitSet config-template ConfigMap 可在 ClickHouse UnitSet apply 前由控制面预创建；版本 annotation 匹配时 operator 不会覆盖；
- ClickHouse 官方配置语义支持 `users.d` 和 `password_sha256_hex`，因此 `extraVolume` 挂载用户配置也是候选路径；
- 当前 ClickHouse readiness 使用本地无显式密码 client，因此配置注入保留 loopback-only `default` 用户用于健康检查，并新增生成密码 `admin` 用户用于远程控制面访问；
- disposable Kind / UPMIO runtime 已证明预创建 config-template 策略可让全部 ClickHouse 副本使用同一管理员密码，且空密码远程登录逐副本均被拒绝；
- runtime 验证还确认 package 需要 `LOG_MOUNT`、unit-agent `AES_SECRET_KEY`、namespace ServiceAccount / RBAC、StorageClass 与去除不兼容 setting `max_concurrent_queries`。

由此可得：

- 不使用 SQL bootstrap；
- 不连接 `clickhouse-0` 执行 `ALTER USER default ...`；
- 不能仅把 Secret 写入视为“密码已生效”，必须在 ClickHouse ready 后执行逐副本 credential verification。
- 不能保留远程无密码 `default` 管理员访问。

### 8.2 Confirmed gate result

本 spec 可以进入 `confirmed`。

Required execution order:

1. `WRITE_RUNTIME_SECRETS`
2. `CREATE_KEEPER_UNITSET`
3. `WAIT_KEEPER_READY`
4. `APPLY_CLICKHOUSE_CONFIG_TEMPLATE`
5. `CREATE_CLICKHOUSE_UNITSET`
6. `WAIT_CLICKHOUSE_READY`
7. `VERIFY_CLICKHOUSE_CREDENTIAL`
8. `MARK_CLUSTER_RUNNING`

Rules:

- 禁止实现“只连接 `clickhouse-0` 执行 `ALTER USER default ...`”作为最终方案。
- 禁止把 runtime Secrets 写入成功视为凭据已生效；必须在 ClickHouse ready 后逐副本验证。
- 禁止保留可远程无密码访问的管理员账号。
- 禁止把 password、SQL text、JDBC credential 写入 task params、step result、failureReason、日志或 DB。
- `WRITE_RUNTIME_SECRETS` 写入 credential Secret 与 unit-agent AES Secret。
- Credential Secret data key 固定为 `password`。
- Unit-agent AES Secret name 固定为 `{clusterName}-agent-aes`，data key 固定为 `AES_SECRET_KEY`。
- Unit-agent AES key 长度固定 `32`，格式为 hex string。
- Unit-agent AES key 不是 ClickHouse admin password，但仍不得进入 task params、step result、failureReason、日志、DB 或 API。
- `WRITE_RUNTIME_SECRETS` 失败时不得 apply Keeper UnitSet、ClickHouse config-template 或 ClickHouse UnitSet。
- `APPLY_CLICKHOUSE_CONFIG_TEMPLATE` 失败时不得 apply ClickHouse UnitSet。
- `VERIFY_CLICKHOUSE_CREDENTIAL` 任一副本失败时 task failed，cluster `CREATE_FAILED`。

### 8.3 Step-plan impact

02.04_A 当前 credential-related step code 已锁定为：

```text
WRITE_RUNTIME_SECRETS
APPLY_CLICKHOUSE_CONFIG_TEMPLATE
VERIFY_CLICKHOUSE_CREDENTIAL
```

Rules:

- `WRITE_RUNTIME_SECRETS` 在 handler 执行期生成密码和 unit-agent AES key，并写入两个 Secrets；task params / DB / logs 不保存 Secret values。
- `APPLY_CLICKHOUSE_CONFIG_TEMPLATE` 从 `cluster-create.package-namespace` 下运行时 package config-template 派生并受控转换，不复制 reference template 到生产源码。
- Config-template annotation `kubectl.kubernetes.io/default-container-version` 必须等于 ClickHouse UnitSet `spec.version`。
- Transform must replace the source `<users>` block, keep `default` loopback-only with `no_password`, add generated-password `admin` through `secretRead + sha256sum`, and remove unsupported `max_concurrent_queries`.
- `VERIFY_CLICKHOUSE_CREDENTIAL` 必须逐副本验证 admin generated password login success、admin empty password rejected、default empty password rejected。

### 8.4 Security window

当前策略在 ClickHouse UnitSet 首次 ready 前写入受控 config-template，避免 package 默认远程无密码 `default` 暴露窗口。

`default` 仅允许 loopback 且使用 `no_password`，只服务 package readiness；远程控制面访问使用生成密码的 `admin` 用户。

---

## 9. Lifecycle Rules

### 9.1 Normal path

Lifecycle:

```text
CREATING -> RUNNING
```

Rules:

- 只有 `MARK_CLUSTER_RUNNING` step 可以把 cluster 更新为 `RUNNING`。
- 更新必须带 guard：当前 lifecycle 必须是 `CREATING`。
- 更新成功后 task 可 `SUCCEEDED`。

### 9.2 Failure path

Lifecycle:

```text
CREATING -> CREATE_FAILED
```

Rules:

- Handler 任一步失败时，必须先尽力更新 lifecycle 为 `CREATE_FAILED`，再抛出脱敏异常让 task runtime 标记失败。
- 创建失败不删除 UnitSet、Secret、Pod、PVC、Service、ConfigMap、PodMonitor。
- 已提交的 Kubernetes 状态保持原样，后续由 delete flow 清理。
- cluster `CREATE_FAILED` 仍视为 active cluster；同名创建继续被阻断，直到删除流程完成。

### 9.3 Timeout / orphan reconciliation

必须新增 create-specific lifecycle reconciler。

Rules:

- 启动时 02.02 orphan reconciliation 后，扫描 `CREATING` cluster。
- 周期性扫描 `CREATING` cluster，间隔使用 `cluster-create.lifecycle-reconcile-interval`。
- 启动扫描必须在 02.02 `OrphanTaskReconciler` 完成后执行。
- 若该 cluster 的 CREATE task 已是 `FAILED` 或 `TIMEOUT`，将 cluster lifecycle 更新为 `CREATE_FAILED`。
- 若该 cluster 的 CREATE task 仍是 `PENDING` 或 `RUNNING`，不改 lifecycle。
- 若该 cluster 没有 CREATE task，保持 `CREATING` 并记录脱敏 warning；不自动删除。

---

## 10. Module Boundaries

允许新增：

```text
controller ClusterController#create
dto.cluster.create
service.cluster.create
task handler for CREATE
config cluster-create typed properties
ClickHouseCreateConnectionResolver
create-specific lifecycle reconciler
```

允许扩展：

```text
ApiErrorCode
BusinessException optional returnMessage
GlobalExceptionHandler business payload handling
ClusterRepository lifecycle update methods
TaskCommandService deadline overload
client.kubernetes UnitSet readiness mapping only for spec.units/status.readyUnits
client.kubernetes ConfigMap source read and target apply primitives only for APPLY_CLICKHOUSE_CONFIG_TEMPLATE
```

Readiness adapter fix:

- 本阶段允许修复已实现 02.01 的 UnitSet readiness 字段映射 bug。
- 修复范围仅限 `client.kubernetes` 读取 UnitSet desired / ready 数值。
- desired 必须读取 `spec.units`。
- ready 必须读取 `status.readyUnits`。
- 不得借此改写 02.01 API contract。
- 不得扩大 Kubernetes read model。

ConfigMap adapter extension:

- 本阶段允许新增 `readConfigMap(namespace, name)` 用于读取 package source ConfigMap。
- 本阶段允许新增 `applyConfigMap(request)` 用于提交目标 config-template ConfigMap。
- `applyConfigMap` 必须复用 02.03 managed labels 与 ownership guard 语义。
- `readConfigMap` / `applyConfigMap` exception 必须脱敏，且不得保留 raw cause。
- 扩展范围仅服务 `APPLY_CLICKHOUSE_CONFIG_TEMPLATE`，不得新增通用业务 service 能力。

禁止：

```text
new migration
new table
new production dependency
frontend code
direct fabric8 usage outside client.kubernetes
direct JDBC usage outside client.clickhouse
password persistence
```

---

## 11. Test Requirements

### 11.1 API tests

必须覆盖：

- `POST /api/clusters` 使用统一响应包装。
- success 返回 `clusterId` / `taskId` / `taskStatus=PENDING`。
- request 不带 `monitoringEnabled` 时默认 `true`。
- `name` 长度 `40` 返回 `400 / -400001`。
- 参数校验失败返回 `400 / -400001`。
- active cluster name conflict 返回 `409 / -409102`。
- namespace not found 返回 `404 / -404103`。
- residual resource conflict 返回 `409 / -409103` 且包含 blockers。
- response 不包含 password / manifest / task params。

### 11.2 Submission service tests

必须覆盖：

- preflight passed 后同一 transaction 插入 cluster / resource refs / task。
- transaction 任一步失败回滚。
- DB active name guard 并发冲突映射为 `CLUSTER_NAME_CONFLICT`。
- task params 不包含敏感字段。
- planned steps 完全来自 02.04_A。
- CREATE task deadline 使用 `cluster-create.task-timeout`。
- config-template source 使用 `cluster-create.package-namespace`。

### 11.3 Handler tests

必须覆盖：

- Runtime Secrets 写入成功后才 apply Keeper。
- Keeper apply 成功后才 wait Keeper。
- Keeper ready 后才 apply ClickHouse config-template。
- `APPLY_CLICKHOUSE_CONFIG_TEMPLATE` 先读取 package source ConfigMap，再 apply target ConfigMap。
- source ConfigMap missing -> task failed + cluster `CREATE_FAILED`。
- source ConfigMap read exception -> task failed + cluster `CREATE_FAILED`，failure reason 脱敏。
- target ConfigMap ownership mismatch -> task failed + cluster `CREATE_FAILED`。
- target ConfigMap apply exception -> task failed + cluster `CREATE_FAILED`，failure reason 脱敏。
- ClickHouse config-template apply 成功后才 apply ClickHouse。
- ClickHouse ready 后执行 `VERIFY_CLICKHOUSE_CREDENTIAL`。
- `WRITE_RUNTIME_SECRETS` 失败不触发 Keeper / ClickHouse config-template / ClickHouse apply。
- Credential Secret data key 为 `password`。
- Unit-agent AES Secret data key 为 `AES_SECRET_KEY`，value 为 32 字符 hex string。
- UnitSet ready-wait 使用 `spec.units` / `status.readyUnits`。
- 缺少 `spec.replicas` / `status.readyReplicas` 不影响 ready-wait。
- `VERIFY_CLICKHOUSE_CREDENTIAL` 任一副本失败 -> task failed + cluster `CREATE_FAILED`。
- apply ownership mismatch -> task failed + cluster `CREATE_FAILED`。
- ready wait timeout -> task timeout + cluster `CREATE_FAILED`。
- 任一失败不触发 Kubernetes delete。

### 11.4 Sensitive data tests

必须覆盖：

- task params 不包含 password / Secret data / SQL text / JDBC credential。
- step result 不包含 password / SQL text。
- failureReason 不包含 password / SQL text / stack trace。
- logs 不包含 password。
- Secret value 不得进入日志、异常、task params、step result 或 DB。
- Unit-agent AES key 不得进入日志、异常、task params、step result、DB 或 API。
- source ConfigMap data 不得进入日志、异常、task params、step result、failureReason 或 API。
- Config-template rendered password hash 不得进入 DB、API response、task params、step result、failureReason、logs 或静态 ConfigMap data；ConfigMap 只能保存 `secretRead + sha256sum` 模板表达式。

### 11.5 Lifecycle reconciler tests

必须覆盖：

- startup 后 `CREATING` + terminal failed CREATE task -> `CREATE_FAILED`。
- startup 后 `CREATING` + terminal timeout CREATE task -> `CREATE_FAILED`。
- periodic scan 同样收口。
- `CREATING` + active CREATE task 不收口。
- `RUNNING` / `DELETED` cluster 不被改动。

### 11.6 Boundary tests

必须覆盖：

- 未新增 Flyway migration。
- 未新增生产依赖。
- 自动化测试未访问真实 Kubernetes。
- 自动化测试未访问真实 ClickHouse。
- handler / service 未直接调用 fabric8。
- `docs/design/` 未作为实现输入。

### 11.7 Verification

必须通过：

```bash
./mvnw verify
```

---

## 12. Next-phase Handoff

后续 phase 接管：

- 02.05 删除集群：清理 `CREATE_FAILED` / `RUNNING` cluster 的 UnitSet、Secret、PVC 与残留展示。
- 02.06 凭据：Credential metadata、临时查看 / 复制 / 重置 / audit / OUT_OF_SYNC。
- 02.07 诊断：创建后四层诊断。
- 02.08 监控：Prometheus 与 system table fallback。
- 02.09 滚动重启。
- 02.10 扩容。

---

## 13. Current Conclusion

本阶段目标是交付创建集群后端执行纵切，初始凭据引导策略已锁定为 `CONFIG_INJECTION`。

完成后，用户可以通过后端 API 发起创建任务；系统完成 DB 提交、任务执行、runtime Secrets 写入、Keeper UnitSet 创建与 ready wait、ClickHouse config-template apply、ClickHouse UnitSet 创建与 ready wait、逐副本凭据验证、lifecycle 收口。创建失败不自动回滚，实际资源状态保留给后续删除流程处理。
