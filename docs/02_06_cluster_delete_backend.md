# PHASE 02.06 SPEC - 集群删除后端纵切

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
  - `docs/02_04_b_cluster_create_execution_contract.md`
  - `docs/02_05_review_cluster_create_stabilization.md`
  - `docs/reference/unit-operator/pkg/controller/unitset/unitset_unit.go`
  - `docs/reference/unit-operator/pkg/controller/unit/unit_pvc.go`
  - `docs/reference/unit-operator/pkg/controller/unit/unit_delete.go`
- Changelog:
  - `v1.1` (2026-06-05, implemented): 完成 DELETE API、DELETE task 提交与 handler、ConfigMap delete、实时残留等待、DELETE lifecycle 收口与契约测试，标记本 phase 已实现。
  - `v1.0` (2026-06-05, confirmed): 用户确认删除后端纵切范围、状态分支、PVC finalizer 前置核对、ConfigMap delete 扩展与验收门禁，进入实现。
  - `v0.2` (2026-06-05, draft): 补齐 PVC finalizer 依据、删除状态分支、DELETE lifecycle reconciler scope、API 错误表与 step 命名边界。
  - `v0.1` (2026-06-05, draft): 初版草案；定义删除集群 REST 入口、DELETE task 提交、反向资源清理、残留等待、失败收口与测试契约。

---

## 0. 目的

Phase 02.06 的目标是交付集群删除后端纵切。

本阶段完成后，后端必须具备：

1. `DELETE /api/clusters/{clusterId}`；
2. 删除请求状态校验与统一响应；
3. `OperationTaskType.DELETE` handler；
4. ClickHouse 先删、Keeper 后删；
5. runtime Secret / ConfigMap 清理；
6. PVC / Unit / Pod / Service 残留等待；
7. 删除成功 / 失败 lifecycle 收口；
8. 删除失败后可重复发起删除。

本阶段不交付前端页面。

---

## 1. Scope

### 1.1 In

- 新增 delete cluster REST endpoint。
- 新增 delete response DTO。
- 新增 delete command service。
- 注册 `OperationTaskType.DELETE` production handler。
- 复用 02.04_A name planner / resource refs / step target 命名。
- 复用 02.02 `TaskCommandService` 创建 DELETE task。
- 扩展 `KubernetesAdapter` 支持 ConfigMap delete。
- 删除 ClickHouse UnitSet。
- 等待 ClickHouse 相关 UnitSet / Unit / Pod / PVC / Service 清空。
- 删除 ClickHouse config-template ConfigMap。
- 删除 credential Secret。
- 删除 Keeper UnitSet。
- 等待 Keeper 相关 UnitSet / Unit / Pod / PVC / Service 清空。
- 删除 unit-agent AES Secret。
- 新增或泛化 DELETE lifecycle reconciler。
- 成功后将 cluster soft delete 为 `DELETED`。
- 失败 / timeout / orphan 后将 lifecycle 收口为 `DELETE_FAILED`。
- 新增 API / service / handler / adapter contract tests。

### 1.2 Out

- 不新增前端代码。
- 不新增 DB table。
- 不新增 migration。
- 不新增生产依赖。
- 不新增测试依赖。
- 不实现 force-delete。
- 不实现同步删除接口。
- 不直接删除 Unit / Pod / PVC / Service。
- 不直接删除 PodMonitor。
- 不删除未归属本控制面的同名资源。
- 不删除 Kubernetes Namespace。
- 不实现创建失败自动回滚。
- 不实现凭据查看、复制、重置或审计。
- 不实现诊断、监控、滚动重启、扩容。
- 自动化测试不访问真实 Kubernetes。
- 自动化测试不访问真实 ClickHouse。
- 不读取 `docs/design/`。
- 不处理 `docs/ai-usage.md`。

---

## 2. Design Decisions

### 2.1 Backend-only

Phase 02 全部为后端接口阶段。02.06 只交付删除集群后端能力。

### 2.2 必要事实已内联

本 spec 已内联本阶段需要的设计事实：

- 删除集群必须先清理 ClickHouse，再清理 Keeper。
- 删除 cluster 也删除 PVC 与数据；PVC 删除由底座 Unit teardown 完成，本项目不直接删除 PVC。
- PVC 回收依赖 `unit-operator` 派生 Unit 时写入 `FinalizerPvcDelete`，并由 Unit delete reconciler 按 finalizer 删除 PVC。
- 删除失败不提供 force-delete。
- 删除失败必须保留 residual resources 与 failure reason 的可查询性。
- 删除与残留识别必须基于实时 Kubernetes discovery，不只依赖 DB 静态 resource refs。
- K8s Secret 是密码唯一存储位置；删除流程不得读取或返回 Secret data。
- `cluster_resources` 只保存控制面规划的顶层资源引用，不保存 Unit / Pod / PVC / Service。
- `TaskCommandService` 对同 cluster active task 的规则为：同 type 返回已有 task，异 type 返回冲突。
- 02.04_A 已锁定命名规则；本阶段不得重新手写派生命名。

实现线程不得主动读取 `docs/design/`。若本 spec 与既有代码、Master Spec 或已实现 phase 冲突，停止并回报用户。

### 2.3 PVC teardown 前置事实

本阶段不新增独立基座验证 phase。

实现前必须核对以下 reference 事实仍成立：

- `unitset_unit.go` 创建 Unit 时写入 `FinalizerPodDelete` 与 `FinalizerPvcDelete`；
- `unit_pvc.go` 说明 PVC 不通过 ownerReference 跟随 Unit 自动删除；
- `unit_delete.go` 仅在 Unit 带 `FinalizerPvcDelete` 时删除 PVC。

若任一事实与当前 reference 不一致，停止实现并回报用户。

### 2.4 删除语义

删除接口只提交异步 DELETE task，不等待 Kubernetes 资源实际清空。

允许发起删除的 lifecycle：

```text
RUNNING
CREATE_FAILED
DELETE_FAILED
```

Rules:

- `RUNNING` 删除正常集群。
- `CREATE_FAILED` 删除创建失败残留。
- `DELETE_FAILED` 允许再次发起删除。
- `CREATING` 不允许删除；若存在 active task，返回 active task conflict。
- `DELETING` 且存在 active DELETE task 时，返回已有 DELETE task。
- `DELETING` 但不存在 active DELETE task 时，返回 delete state conflict。
- `DELETED` 或 `deleted_at is not null` 按不存在处理。

---

## 3. API Contract

所有接口沿用 01.02 的统一响应包装。

### 3.1 `DELETE /api/clusters/{clusterId}`

Path:

| Field | Rule |
| --- | --- |
| `clusterId` | required，not blank |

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

- Response 不返回 password、Secret data、manifest、task params、stack trace。
- 重复删除同一个 active DELETE task 时返回已有 task。
- 删除任务完成状态通过 `GET /api/tasks/{taskId}` 查询。
- 残留资源通过 `GET /api/clusters/{clusterId}/resources` 查询，直到 cluster 被 soft delete。

---

## 4. Business Errors

新增错误码：

| HTTP | Code | Name | Meaning |
| --- | --- | --- | --- |
| 409 | `-409104` | `CLUSTER_DELETE_STATE_CONFLICT` | 当前 cluster lifecycle 不允许发起删除 |

复用错误码：

| HTTP | Code | Meaning |
| --- | --- | --- |
| 404 | `-404101` | 集群不存在 |
| 409 | `-409101` | 同 cluster 已有不同类型 active task |
| 500 | `-620` | 未预期 Java 内部系统异常 |

Rules:

- 业务错误码在同一 HTTP 状态类内递增分配；后三位不编码 phase 号。
- `CLUSTER_DELETE_STATE_CONFLICT` 不替代 active task conflict。
- 错误响应不得包含 stack trace、SQL、password、Secret data、kubeconfig、token。

---

## 5. Submission Flow

### 5.1 Request path

Flow:

1. Controller 接收 `DELETE /api/clusters/{clusterId}`。
2. 校验 `clusterId` 非空。
3. 查询 active cluster；不存在返回 `CLUSTER_NOT_FOUND`。
4. 查询 active task。
5. 按 §5.2 状态分支处理所有不可提交场景。
6. 开启 DB transaction。
7. guarded 更新 lifecycle 为 `DELETING`。
8. 调用 `TaskCommandService.createTask(...)` 创建 DELETE task。
9. 提交 DB transaction。
10. 返回 clusterId / taskId / taskStatus。

Rules:

- transaction 内任一步失败必须整体回滚。
- 若 `TaskCommandService` 因 active non-DELETE task 抛冲突，cluster lifecycle 不得变为 `DELETING`。
- `operation_tasks.params` 只保存 clusterId / name / namespace / version / replicas 等非敏感删除上下文。
- 不在提交阶段访问 Kubernetes。

### 5.2 状态分支

| Cluster lifecycle | Active task | Result |
| --- | --- | --- |
| `RUNNING` | none | submit DELETE |
| `CREATE_FAILED` | none | submit DELETE |
| `DELETE_FAILED` | none | submit DELETE |
| `RUNNING` / `CREATE_FAILED` / `DELETE_FAILED` | `DELETE` | return existing DELETE task |
| any active lifecycle | non-`DELETE` | `409 / -409101` |
| `CREATING` | any active task | `409 / -409101` |
| `CREATING` | none | `409 / -409104` |
| `DELETING` | `DELETE` | return existing DELETE task |
| `DELETING` | none | `409 / -409104` |
| `DELETED` or `deleted_at != null` | any | `404 / -404101` |

Rules:

- 上表判断必须发生在 guarded lifecycle 更新前。
- 只有 `submit DELETE` 分支允许执行 `RUNNING|CREATE_FAILED|DELETE_FAILED -> DELETING`。
- 并发提交导致的 active task guard 冲突仍由 `TaskCommandService` 兜底；同 type 返回已有 DELETE，异 type 返回 `-409101`。

### 5.3 Task params

Allowed params:

```json
{
  "clusterId": "cluster-id",
  "name": "ch-prod",
  "namespace": "analytics-prod",
  "clickHouseReplicas": 2,
  "keeperReplicas": 3,
  "clickHouseVersion": "26.3.9.8"
}
```

Forbidden params:

- password；
- Secret data；
- AES key；
- rendered config-template；
- kubeconfig；
- token；
- manifest body；
- raw exception message；
- SQL text。

---

## 6. DELETE Task Contract

### 6.1 Step plan

DELETE task steps:

| Seq | Step code | Target |
| --- | --- | --- |
| 1 | `DELETE_CLICKHOUSE_UNITSET` | `unitset:{name}-clickhouse` |
| 2 | `WAIT_CLICKHOUSE_RESOURCES_DELETED` | `component:clickhouse` |
| 3 | `DELETE_CLICKHOUSE_CONFIG_TEMPLATE` | `configmap:{name}-clickhouse-config-template` |
| 4 | `DELETE_CREDENTIAL_SECRET` | `secret:{name}-credentials` |
| 5 | `DELETE_KEEPER_UNITSET` | `unitset:{name}-keeper` |
| 6 | `WAIT_KEEPER_RESOURCES_DELETED` | `component:keeper` |
| 7 | `DELETE_UNIT_AGENT_AES_SECRET` | `secret:{name}-agent-aes` |
| 8 | `MARK_CLUSTER_DELETED` | `cluster:{clusterId}` |

Rules:

- 本表的 `{name}` 仅为示意；实际名称一律由 02.04_A planner 派生。
- step codes 是稳定机器键。
- step result 不得包含 Secret data。
- 任一步失败后不执行后续步骤。
- `NOT_FOUND` 删除结果视为该资源已清理，step 成功。
- `OWNERSHIP_MISMATCH` 必须使 step failed、task failed、cluster `DELETE_FAILED`。
- external exception 必须脱敏后进入 failure reason。

### 6.2 Resource cleanup order

Rules:

- ClickHouse UnitSet 必须先于 Keeper UnitSet 删除。
- ClickHouse config-template ConfigMap 在 ClickHouse runtime resources 清空后删除。
- Credential Secret 在 ClickHouse runtime resources 清空后删除。
- Unit-agent AES Secret 在 Keeper runtime resources 清空后删除。
- 不直接删除 PVC；等待底座通过 Unit teardown 清理。
- 不直接删除 Pod；滚动重启 phase 才使用 Pod delete 原语。
- 不删除 Namespace。

### 6.3 Residual wait

ClickHouse wait must confirm no residual resources for component `clickhouse`:

```text
UnitSet
Unit
Pod
PVC
Service
PodTemplate
```

Keeper wait must confirm no residual resources for component `keeper`:

```text
UnitSet
Unit
Pod
PVC
Service
PodTemplate
```

Rules:

- 残留识别必须使用实时 Kubernetes discovery。
- `cluster_resources` 只作为顶层 ref 与命名输入，不是 residual 判断的唯一来源。
- residual list 必须按 kind / namespace / name 去重。
- 查询失败时不允许假定已清理；必须继续重试直到 deadline 或 fatal external error。
- deadline 到期仍有 residual resources 时，当前 wait step failed，failure reason 必须包含脱敏后的 residual summary。
- residual summary 只包含 kind / namespace / name / component，不包含 manifest、Secret data、PVC storage path 或底层异常堆栈。

### 6.4 Lifecycle 收口

本阶段必须新增 `ClusterDeleteLifecycleReconciler`，或泛化既有 lifecycle reconciler 覆盖 DELETE。

Startup order:

- `OrphanTaskReconciler` 保持 `@Order(0)`。
- DELETE lifecycle reconciler 必须在 orphan task 收口之后执行，order 大于 `0`。

Success:

- `MARK_CLUSTER_DELETED` 必须 guarded soft delete cluster。
- soft delete 成功后 `lifecycle_phase=DELETED` 且 `deleted_at` 非空。
- soft delete 后集群不再出现在 active list。
- soft delete 后同 namespace/name 可重新创建。

Failure:

- DELETE task `FAILED` / `TIMEOUT` 后，cluster lifecycle 必须收口为 `DELETE_FAILED`。
- startup orphan DELETE task 收口后，cluster lifecycle 必须收口为 `DELETE_FAILED`。
- `DELETE_FAILED` 不修改 `deleted_at`。
- `DELETE_FAILED` 必须允许再次发起 DELETE。
- 不自动回滚已删除的 Kubernetes 资源。

---

## 7. Kubernetes Adapter Extension

### 7.1 ConfigMap delete

本阶段允许新增：

```text
deleteConfigMap(request)
```

Request 必须包含：

| Field | Rule |
| --- | --- |
| `namespace` | not blank |
| `name` | not blank |
| `clusterId` | not blank |

Rules:

- 删除前必须读取目标 ConfigMap。
- 目标不存在返回 `NOT_FOUND`，不得抛异常。
- 目标存在但 managed labels 不匹配，返回 `OWNERSHIP_MISMATCH`，不得删除。
- 目标存在且归属匹配，提交删除并返回 `DELETED`。
- ConfigMap data 不得进入 result、exception message、log、`toString`。
- 不新增 ConfigMap patch / generic delete 能力。

### 7.2 Delete result handling

DELETE handler 对 Kubernetes operation result 的处理：

| Status | Handler behavior |
| --- | --- |
| `DELETED` | step success |
| `NOT_FOUND` | step success |
| `OWNERSHIP_MISMATCH` | step failure |

---

## 8. Tests

### 8.1 API contract tests

必须覆盖：

- `DELETE /api/clusters/{clusterId}` success 返回 clusterId / taskId / taskStatus。
- cluster 不存在返回 `404 / -404101`。
- `RUNNING` 可发起 DELETE。
- `CREATE_FAILED` 可发起 DELETE。
- `DELETE_FAILED` 可再次发起 DELETE。
- `CREATING` 返回 conflict，不创建 DELETE task。
- `DELETING` 且 active DELETE 存在时返回已有 task。
- active non-DELETE task 返回 `409 / -409101`。
- response 不包含 password / Secret data / manifest / stack trace。

### 8.2 Service / transaction tests

必须覆盖：

- lifecycle guarded 更新与 DELETE task 创建在同一 transaction。
- task 创建失败时 lifecycle 回滚。
- DELETE task params 不含敏感字段。
- 重复 active DELETE 返回已有 task。
- `DELETING` 无 active DELETE 返回 `CLUSTER_DELETE_STATE_CONFLICT`。

### 8.3 Handler tests

必须覆盖：

- 正常路径按 §6.1 顺序执行。
- ClickHouse 先删、Keeper 后删。
- UnitSet / ConfigMap / Secret `NOT_FOUND` 视为成功。
- ownership mismatch 进入 failed，不继续后续步骤。
- ClickHouse residual 未清空时不删除 Keeper。
- Keeper residual 未清空时不 soft delete cluster。
- deadline 到期残留存在时 task failed，cluster 最终 `DELETE_FAILED`。
- 成功后 soft delete cluster，释放 active name guard。
- step result / failure reason 不包含 Secret data。

### 8.4 Lifecycle reconciler tests

必须覆盖：

- DELETE task `FAILED` 后 `DELETING -> DELETE_FAILED`。
- DELETE task `TIMEOUT` 后 `DELETING -> DELETE_FAILED`。
- startup orphan DELETE task 被 02.02 收口后，cluster 进入 `DELETE_FAILED`。
- `DELETED` / `CREATE_FAILED` / `RUNNING` 不被误改。
- startup order 保证 orphan DELETE task 先被 02.02 收口，再由 DELETE lifecycle reconciler 转换 cluster lifecycle。

### 8.5 Adapter contract tests

必须覆盖：

- `deleteConfigMap` missing target 返回 `NOT_FOUND`。
- `deleteConfigMap` ownership mismatch 不删除。
- `deleteConfigMap` ownership match 返回 `DELETED`。
- ConfigMap data 不进入 result / exception / log。
- external exception mapping 脱敏且不保留 raw cause。

### 8.6 Mutation testing

本阶段核心逻辑为状态分支与删除顺序。

Rules:

- 若仓库已配置 mutation testing，必须覆盖 delete state machine / handler ordering / ownership mismatch 分支。
- 若仓库仍未配置 mutation testing，不为本阶段新增依赖；最终回复必须说明未运行原因与参数化/契约测试替代范围。

---

## 9. Acceptance Gates

实现完成后必须通过：

```bash
./mvnw verify
git diff --check
```

提交前必须检查 staged 内容：

```bash
git diff --cached --name-only
git diff --cached
git diff --cached --name-only -z | xargs -0 rg -n "password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY"
```

Acceptance:

- 本 spec 所列 In scope 全部实现。
- Out scope 没有被实现。
- `docs/design/` 未被读取或修改。
- `docs/ai-usage.md` 未进入提交。
- 无真实 Kubernetes / ClickHouse 自动化访问。
- 无 Secret data / password / AES key / kubeconfig / token 泄露。
- `./mvnw verify` 通过。

---

## 10. Next-phase Handoff

后续 phase 接管：

- Credential backend：只接管凭据查看、复制、重置与审计；不得把删除 phase 的 Secret 删除语义改成读取密码。
- Diagnosis backend：可读取 `RUNNING` cluster；不诊断 `DELETING` / `DELETED` cluster。
- Monitoring backend：可读取 `RUNNING` cluster；`DELETE_FAILED` 只展示残留解释，不做指标聚合承诺。
- Rolling restart / scale-up：只允许作用于 `RUNNING` cluster。
- 后续 review phase 应重点检查删除失败残留展示、重复删除幂等、name guard 释放与敏感信息边界。

---

## 11. Current Conclusion

当前为 `implemented`。

复杂度：适中偏上，但适合单 phase。

原因：

- 不需要新的 schema 或外部依赖；
- PVC teardown 依赖 reference 中 Unit finalizer 行为，已在 §2.3 设为实现前核对项；
- 需要跨 API、task runtime、Kubernetes adapter、lifecycle reconciler 与 read model；
- 主要风险集中在删除顺序、残留等待、失败收口和敏感信息边界。

实现口径：

- 本阶段不新增 `DELETE_FAILED` 专用 residual payload；使用 failure reason 的脱敏 residual summary 与 `GET /resources`。
- `DELETING` 无 active DELETE task 返回 `-409104`。
- ConfigMap delete 纳入 02.06，不回改 02.03 implemented spec。
