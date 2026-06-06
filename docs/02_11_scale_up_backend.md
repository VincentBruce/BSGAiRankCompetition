# PHASE 02.11 SPEC - ClickHouse 扩容后端纵切

- Version: `v1.2`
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
  - `docs/02_07_credential_backend.md`
  - `docs/02_08_diagnosis_backend.md`
  - `docs/02_10_rolling_restart_backend.md`
- Changelog:
  - `v0.1` (2026-06-06, draft): 初版草案；定义 ClickHouse `2 -> 3` 扩容提交 API、`SCALE_OUT` handler、pre/post checks、UnitSet `spec.units` 更新、控制面期望副本更新、拓扑验证与 sentinel 数据追平验证。
  - `v0.2` (2026-06-06, draft): 收紧 topology verify 不依赖旧 Pod 热重载 `remote_servers`；明确 health checker 中性返回契约、本地 sentinel DDL、apply 后 DB update 失败的重提自愈路径与实现可见性边界。
  - `v0.3` (2026-06-06, draft): 对齐 step result 字段白名单，补入 topology 与 cleanup 实际需要的脱敏字段。
  - `v1.0` (2026-06-06, confirmed): 用户确认扩容后端纵切范围、topology / sentinel 验证、失败不回滚与测试门禁可执行，进入实现。
  - `v1.1` (2026-06-06, implemented): 落地 ClickHouse `2 -> 3` 扩容后端纵切；新增 scale-up 提交 API、`SCALE_OUT` handler、中性 health checker 复用、UnitSet apply、guarded expected replicas update、topology / sentinel 验证与脱敏 contract tests；`./mvnw verify` 通过。
  - `v1.2` (2026-06-06, implemented): Review hardening；topology verify 对 ClickHouse authentication / forbidden / misconfigured fatal errors 使用固定安全 reason 快速失败，timeout / unavailable / unknown 仍重试至 deadline。

## 1. Purpose

交付 ClickHouse `2 -> 3` 扩容后端纵切。

本阶段完成后，后端必须支持：

- 提交 ClickHouse 副本数从 `2` 扩到 `3` 的异步任务。
- 扩容前执行最小健康 gate。
- 修改 ClickHouse UnitSet `spec.units` 为 `3`。
- UnitSet apply 成功后，将控制面 `clusters.ch_replicas` 更新为 `3`。
- 等待 Kubernetes ready、ClickHouse topology 同步、replica status 正常。
- 通过 pre-scale sentinel 证明新副本能读到扩容前写入的数据。
- 扩容后执行最小健康 gate。
- 通过任务中心查询扩容进度与失败原因。

本阶段不交付前端页面，不实现缩容。

## 2. Scope

### 2.1 In Scope

- 新增 scale-up controller / command service / DTO。
- 新增 `POST /api/clusters/{clusterId}/scale-up`。
- 注册 `OperationTaskType.SCALE_OUT` production handler。
- 复用 02.02 `TaskCommandService`。
- 复用 02.04_A name planner / UnitSet manifest 规则；允许做最小扩展以支持既有 cluster 的 target replicas manifest。
- 复用 02.03 `applyUnitSet` 写原语。
- 复用 02.01 UnitSet readiness 读模型。
- 复用 02.07 credential metadata 与 Secret read 边界。
- 复用现有 `ClickHouseSqlExecutor` / `ClickHouseConnectionTarget`。
- 允许提取 02.08 诊断检查逻辑为内部 checker，供诊断 task 与 scale-up handler 复用。
- 新增 scale-up typed properties。
- 新增 cluster repository guarded `ch_replicas` update 方法。
- 新增 API / service / handler contract tests。

### 2.2 Non-goals

- 不实现前端页面。
- 不新增 DB table。
- 不新增 migration。
- 不新增生产依赖。
- 不新增测试依赖。
- 不实现 `3 -> 2` 缩容。
- 不支持任意 target replicas。
- 不修改 Keeper 副本数。
- 不新增 cluster lifecycle phase。
- 不把 cluster lifecycle 改为 `SCALING`。
- 不创建 nested `HEALTH_DIAGNOSIS` task。
- 不写 `diagnosis_runs` / `diagnosis_items`。
- 不实现任务取消、暂停、恢复、重试。
- 不删除 UnitSet / Unit / Pod / PVC / Service / ConfigMap / Secret。
- 不直接调用 fabric8 client。
- 自动化测试不访问真实 Kubernetes / ClickHouse / Prometheus。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/`。

## 3. Sealed Facts Inlined

- 本阶段只做 ClickHouse `2 -> 3` scale-up。
- ClickHouse 副本数只能是 `2` 或 `3`。
- Keeper 固定 `3` 副本。
- 扩容前必须做健康检查。
- 扩容后必须做健康检查。
- 扩容不能只依赖 Pod Ready。
- 扩容必须包含 ClickHouse-layer 验证：新副本可登录、新副本可见 3 副本 topology、replica-status 正常、pre-scale sentinel 可从新副本读取。
- 扩容必须用 pre-scale sentinel 证明已有数据被新副本追平。
- UnitSet apply 成功后，控制面期望副本数也必须变为 `3`。
- 扩容失败不回滚到 `2`。
- 扩容后旧 Unit 可能暂时还没识别新 topology；本阶段不得把旧 Pod `remote_servers` 热重载作为成功前提。
- 同 cluster active task 互斥由 02.02 active task guard 保证。
- 同 cluster 已有 active `SCALE_OUT` task 时返回该已有 task。
- 同 cluster 已有其他 active task 时返回 active task conflict。
- K8s Secret 是 password 唯一存储位置。
- task params、step result、failure reason、日志、API response 不得包含 password、Secret data、JDBC credential、kubeconfig、token、SQL 原文或异常堆栈。

若本 spec 与既有代码、Master Spec 或已实现 phase 冲突，停止并回报用户。

## 4. API Contract

所有接口沿用 01.02 统一响应包装。

### 4.1 Submit Scale-up

`POST /api/clusters/{clusterId}/scale-up`

Path:

| Field | Rule |
| --- | --- |
| `clusterId` | required，not blank |

Request body:

- 无 body。
- 若客户端发送 body，后端不得从 body 读取任何字段。

成功 `returnMessage`：

```json
{
  "clusterId": "cluster-id",
  "taskId": "task-id",
  "type": "SCALE_OUT",
  "taskStatus": "PENDING",
  "fromReplicas": 2,
  "targetReplicas": 3
}
```

Rules:

- 只允许 cluster `RUNNING`。
- cluster 不存在或已删除：`-404101`。
- cluster 非 `RUNNING`：`-409108`。
- 同 cluster active task 为 `SCALE_OUT`：返回已有 task。
- 同 cluster active task 为其他 type：`-409101`。
- 无 active task 且 `clusters.ch_replicas=3`：`-409108`。
- 无 active task 且 `clusters.ch_replicas<>2`：`-409108`。
- 提交阶段不得访问 Kubernetes / ClickHouse / Prometheus。
- 扩容进度通过 `GET /api/tasks/{taskId}` 查询。
- `taskStatus` 反映返回 task 的当前真实状态；示例 `PENDING` 仅代表新建 task。
- `fromReplicas` / `targetReplicas` 来自 task params；命中已有 active task 时以已有 task params 为准。

## 5. Business Errors

新增错误码：

| HTTP | Code | Name | Meaning |
| --- | --- | --- | --- |
| 409 | `-409108` | `CLUSTER_SCALE_UP_STATE_CONFLICT` | 当前集群状态或副本数不允许扩容 |

复用错误码：

| HTTP | Code | Meaning |
| --- | --- | --- |
| 404 | `-404101` | 集群不存在 |
| 409 | `-409101` | 同 cluster 已有不同类型 active task |
| 400 | `-400001` | 参数校验错误 |
| 500 | `-620` | 未预期 Java 内部系统异常 |

Rules:

- `-409108` 只用于提交阶段的 lifecycle / replica state conflict。
- 异步 K8s / ClickHouse / diagnosis check 失败不映射为 HTTP 业务码，只进入 task failure reason 与 step failure reason。
- 错误响应不得包含 stack trace、SQL、password、Secret data、kubeconfig、token。

## 6. Submission Flow

### 6.1 Request Path

Flow:

1. Controller 接收 `POST /api/clusters/{clusterId}/scale-up`。
2. 校验 `clusterId` 非空。
3. 查询 active cluster；不存在返回 `CLUSTER_NOT_FOUND`。
4. 校验 lifecycle 为 `RUNNING`；否则返回 `CLUSTER_SCALE_UP_STATE_CONFLICT`。
5. 查询同 cluster active task。
6. 若 active task 为 `SCALE_OUT`，返回已有 task 与其 params 中的 `fromReplicas` / `targetReplicas`。
7. 若 active task 为其他 type，返回 `ACTIVE_TASK_CONFLICT`。
8. 校验当前 `clusters.ch_replicas=2`；否则返回 `CLUSTER_SCALE_UP_STATE_CONFLICT`。
9. 调用 `TaskCommandService.createTask(...)` 创建 `SCALE_OUT` task。
10. 返回 task id / status / fromReplicas / targetReplicas。

Rules:

- transaction 内不得访问外部系统。
- 读取已有 active `SCALE_OUT` task params 只允许解析 `fromReplicas` / `targetReplicas` 两个脱敏字段，不访问外部系统。
- 不新增 scale-up run 表。
- 不改 cluster lifecycle。
- 不在提交阶段更新 `clusters.ch_replicas`。

### 6.2 Task Params

Allowed params:

```json
{
  "clusterId": "cluster-id",
  "clusterName": "ch-prod",
  "namespace": "analytics",
  "fromReplicas": 2,
  "targetReplicas": 3,
  "keeperReplicas": 3,
  "clickHouseCpu": "2",
  "clickHouseMemory": "4Gi",
  "clickHouseDiskSize": "20Gi",
  "storageClass": "standard",
  "monitoringEnabled": true
}
```

Rules:

- `fromReplicas` 固定为提交时 DB `clusters.ch_replicas`，必须为 `2`。
- `targetReplicas` 固定为 `3`。
- `keeperReplicas` 固定为 DB `clusters.keeper_replicas`，必须为 `3`。
- CPU / Memory / Disk / storageClass / monitoringEnabled 来自 DB 当前 cluster，用于重建 ClickHouse UnitSet target manifest。
- 不保存 password。
- 不保存 Secret value。
- 不保存完整 JDBC URL。
- 不保存 K8s raw object。
- 不保存 SQL text。

### 6.3 Planned Steps

| Seq | Step code | Target |
| ---: | --- | --- |
| 1 | `PRECHECK_SCALE_UP` | `scale:precheck` |
| 2 | `RUN_PRE_SCALE_CHECKS` | `scale:precheck` |
| 3 | `WRITE_PRE_SCALE_SENTINEL` | `clickhouse:sentinel` |
| 4 | `APPLY_CLICKHOUSE_SCALE_OUT` | `unitset:{clusterName}-clickhouse` |
| 5 | `MARK_CLUSTER_EXPECTED_REPLICAS` | `cluster:{clusterId}` |
| 6 | `WAIT_CLICKHOUSE_SCALE_READY` | `unitset:{clusterName}-clickhouse` |
| 7 | `VERIFY_CLICKHOUSE_TOPOLOGY` | `clickhouse:topology` |
| 8 | `VERIFY_PRE_SCALE_SENTINEL_ON_NEW_REPLICA` | `clickhouse:2` |
| 9 | `RUN_POST_SCALE_CHECKS` | `scale:postcheck` |
| 10 | `FINALIZE_SCALE_UP` | `scale:finalize` |

Rules:

- Step code 必须稳定。
- Step result 只能包含脱敏事实：`fromReplicas`、`targetReplicas`、`expectedReplicas`、`readyReplicas`、`replicasChecked`、`sentinelId`、`checkSummary`、`operationStatus`、`topologyReplicaCount`、`unhealthyReplicas`、`cleanupStatus`。
- Step result 不得包含 password、Secret data、JDBC URL、SQL text、raw external response。

## 7. Runtime Contract

Handler type: `OperationTaskType.SCALE_OUT`。

### 7.1 Precheck

`PRECHECK_SCALE_UP` 必须完成：

1. 重新读取 cluster，确认存在、未删除、lifecycle 仍为 `RUNNING`。
2. 确认 DB `ch_replicas=2`。
3. 确认 task params `fromReplicas=2`、`targetReplicas=3`、`keeperReplicas=3`。
4. 读取 credential metadata，确认 `status=ACTIVE`。
5. 通过 `KubernetesAdapter.readSecretValue(...)` 确认 admin password 可读。
6. 读取 cluster 顶层 resource refs。
7. 通过 `KubernetesAdapter.readUnitSets(...)` 确认 ClickHouse UnitSet 可读。
8. 确认 ClickHouse UnitSet `desiredReplicas=2`、`readyReplicas=2`。
9. 通过 `KubernetesAdapter.readResources(...)` 确认现有 ClickHouse Unit / Pod 可解析且 ready。
10. 确认 Keeper readiness 为 `3/3`。

Failure rules:

- 任一前置条件失败，task `FAILED`。
- 前置失败不得 apply UnitSet，不得更新 DB `ch_replicas`，不得写 sentinel。
- credential 缺失、`RESETTING`、`OUT_OF_SYNC` 或 Secret 不可读均失败。
- Precheck 只确认 Secret 可读，读取到的 password 不得跨 step 保存；后续 SQL step 必须重新读取 Secret。

### 7.2 Pre-scale Checks

`RUN_PRE_SCALE_CHECKS` 执行扩容前健康 gate。

Rules:

- 不创建 `HEALTH_DIAGNOSIS` task。
- 不写 `diagnosis_runs` / `diagnosis_items`。
- 允许提取 02.08 内部 checker，复用同一检查语义。
- 抽出的 checker 必须返回与 `DiagnosisItem` 解耦的中性结果：`checkKey`、`status`、`source`、`reasonCode`、`evidence`。
- 中性结果不得包含 `diagnosisId`、`seq`、`layer` 或任何 persistence-only 字段。
- checker 必须接受期望 ClickHouse 副本数作为入参：pre-scale 为 `2`，post-scale 为 `3`。
- 02.08 `DiagnosisTaskHandler` 改为使用该 checker 后，既有 diagnosis API 与 diagnosis item contract 必须保持不变，现有 02.08 contract tests 必须继续通过。
- 检查范围固定为 02.08 六项：`K8S_UNITSET_READY`、`K8S_POD_READY`、`CLICKHOUSE_LOGIN`、`CLICKHOUSE_REPLICA_STATUS`、`KEEPER_UNITSET_READY`、`PROMETHEUS_AVAILABLE`。
- `FAIL` 阻断扩容并使 task `FAILED`。
- `WARN` 不阻断扩容，但必须进入 step result 的 `checkSummary`。
- Prometheus 不可用按 02.08 语义通常为 `WARN`，不得单独阻断扩容。
- `PASS` / `WARN` 才允许进入 `WRITE_PRE_SCALE_SENTINEL`。
- 检查证据只保存脱敏摘要，不保存 raw response / SQL / password。

### 7.3 Sentinel SQL

Sentinel 用于证明扩容前已有数据被新副本追平。

Fixed identifiers:

| Item | Value |
| --- | --- |
| Database | `clickhouse_ops_internal` |
| Table | `scale_sentinel` |
| Engine | `ReplicatedMergeTree` |

Rules:

- `sentinelId` 使用 UUID 字符串。
- SQL 必须通过 `ClickHouseSqlExecutor` 执行。
- SQL 连接目标必须使用 admin credential。
- 每个 SQL step 都必须即时读取 Secret；不得跨 step 持久化 password。
- SQL text 不得进入 task params、step result、failure reason、日志或 API response。
- DDL 必须可重入。
- Sentinel DDL 必须在每个目标 replica 本地执行。
- Sentinel DDL 禁止使用 `ON CLUSTER`。
- Sentinel table path 必须使用 ClickHouse macros `{shard}` / `{replica}`。
- Pre-scale 必须先确保 database / replicated table 存在，再写入 sentinel row。
- Post-scale topology ready 后，必须再次执行同一 DDL，确保新 replica 本地 table 存在。
- 验证必须从新 replica index `2` 读取 `sentinelId`，不能只从旧 replica 或 distributed query 读取。

Minimum logical table:

```text
cluster_id String
sentinel_id String
marker String
created_at DateTime64(3)
```

Step result allowed fields:

```json
{
  "sentinelId": "uuid",
  "operationStatus": "WRITTEN"
}
```

Cleanup:

- 允许在 sentinel 验证成功后 best-effort 删除本次 sentinel row。
- cleanup 失败不得把已完成的 scale-up 判失败。
- cleanup 结果只记录 `cleanupStatus`，不得记录 SQL text 或异常明细。

### 7.4 Apply UnitSet Scale-out

`APPLY_CLICKHOUSE_SCALE_OUT` 必须完成：

1. 基于 task params 与 02.04_A name planner 生成既有 ClickHouse UnitSet name。
2. 基于 DB cluster 配置与 target replicas `3` 构造 ClickHouse UnitSet apply request。
3. 保持 02.04_A 已定义的 labels、annotations、resources、storage、env、podMonitor 规则。
4. 只修改 ClickHouse UnitSet `spec.units` 到 `3`。
5. 调用 `KubernetesAdapter.applyUnitSet(...)`。

Rules:

- 必须复用或最小扩展 02.04_A UnitSet manifest builder，禁止另写一套不一致 manifest。
- 允许把 `UnitSetManifestBuilder`、`ClusterCreateNamePlanner`、`ClusterCreateNamePlan`、`ClusterCreateConstants` 的可见性做最小放宽，供 `service.cluster.scale` 复用；02.04_A 既有 contract tests 必须保持通过。
- UnitSet target manifest 的 version 使用 02.04_A 固定常量 `26.3.9.8`；不得从 request 或 task params 引入新版本。
- `applyUnitSet` ownership guard 返回非 `APPLIED` 时 task `FAILED`。
- apply 成功后不得立即判定扩容成功，必须继续 DB expected update、ready wait、topology verify、sentinel verify 与 post-scale checks。

### 7.5 Mark Expected Replicas

`MARK_CLUSTER_EXPECTED_REPLICAS` 必须在 UnitSet apply 成功后立即执行。

Rules:

- 新增 repository guarded update：`clusters.ch_replicas 2 -> 3`。
- guarded update 必须限定 `id`、`deleted_at is null`、`lifecycle_phase=RUNNING`、`ch_replicas=2`。
- update 成功后，控制面读模型应认为期望 ClickHouse 副本数为 `3`。
- update 失败时 task `FAILED`。
- update 成功后，后续任何失败或 timeout 都不得把 `ch_replicas` 回滚为 `2`。
- 若 UnitSet apply 已成功但 guarded update 失败，会形成 K8s 期望 3 / DB 仍为 2 的短暂不一致；此时重新提交 scale-up 必须允许重新 apply 同一 UnitSet 并重试 guarded update，不得卡死。

### 7.6 Wait Kubernetes Ready

`WAIT_CLICKHOUSE_SCALE_READY` 必须轮询 ClickHouse UnitSet。

Ready condition:

- `desiredReplicas=3`
- `readyReplicas=3`
- readiness status is `READY` when available

Rules:

- `desiredReplicas` / `readyReplicas` 必须来自 `KubernetesUnitSetSnapshot`，其底层映射为 `spec.units` / `status.readyUnits`。
- `desiredReplicas` 或 `readyReplicas` 不可读时继续等待至 deadline。
- Kubernetes fatal errors：authentication / forbidden / misconfigured 直接失败。
- 其他临时读失败继续重试至 deadline。

### 7.7 Verify ClickHouse Topology

`VERIFY_CLICKHOUSE_TOPOLOGY` 必须验证 ClickHouse 层已接入新副本。

Checks:

1. 逐副本 `SELECT 1` 登录成功。
2. 连接新 replica index `2`，查询 `system.clusters`，确认 `upm_cluster` 单 shard 下可见 replica count 为 `3`。
3. 逐副本查询 `system.replicas`，确认可见 replicated table 的 `is_readonly = 0` 且 `is_session_expired = 0`。

Rules:

- 该 step 是新副本配置同步 retry 的承载点。
- 新副本暂时未识别 3 副本时继续重试至 deadline。
- 不要求旧 replica `0` / `1` 的 `system.clusters` 立即显示 3 副本；旧 Pod 是否热重载 `remote_servers` 未作为本阶段成功前提。
- ClickHouse authentication / forbidden / misconfigured 这类 fatal errors 直接失败为 `SCALE_UP_TOPOLOGY_UNREADY`。
- 查询失败或 replica unhealthy 可重试至 deadline。
- deadline 前仍不满足则 task `FAILED` 或由 runtime 标记 `TIMEOUT`。
- Step result 只记录 `replicasChecked`、`topologyReplicaCount`、`unhealthyReplicas`。

### 7.8 Verify Sentinel On New Replica

`VERIFY_PRE_SCALE_SENTINEL_ON_NEW_REPLICA` 必须：

1. 在 topology verify 成功后再次执行 sentinel DDL。
2. 连接新 replica index `2`。
3. 从 `clickhouse_ops_internal.scale_sentinel` 读取 pre-scale `sentinelId`。
4. 读到且值匹配才算成功。

Rules:

- 不允许从 replica `0` / `1` 替代验证。
- 不允许用 distributed query 替代验证。
- 未读到 sentinel 时继续重试至 deadline。
- deadline 前仍未读到则 task `FAILED` 或由 runtime 标记 `TIMEOUT`。

### 7.9 Post-scale Checks

`RUN_POST_SCALE_CHECKS` 执行扩容后健康 gate。

Rules:

- 不创建 `HEALTH_DIAGNOSIS` task。
- 不写 `diagnosis_runs` / `diagnosis_items`。
- 检查范围与 `RUN_PRE_SCALE_CHECKS` 相同。
- post-scale checks 必须以 `targetReplicas=3` 作为期望值。
- `PASS` / `WARN` 允许 task 成功。
- `FAIL` 使 task `FAILED`。
- post-scale `FAIL` 不回滚 UnitSet，不回滚 DB `ch_replicas`。

### 7.10 Finalize

`FINALIZE_SCALE_UP` 只记录脱敏完成摘要。

Rules:

- 不更新 cluster lifecycle。
- 不写 diagnosis 表。
- 不写 credential audit。
- 成功 task 的最终状态由 02.02 runtime 标记 `SUCCEEDED`。
- 失败 / timeout / orphan 由 02.02 runtime 收口；本阶段不得增加独立 lifecycle reconciler。

## 8. Module Boundaries

Allowed additions:

- `controller`：新增 scale-up endpoint。
- `dto.cluster.scale`：新增 response DTO。
- `service.cluster.scale`：新增 command service、handler、properties、内部 helper。
- `repository.cluster`：新增 guarded `ch_replicas` update。
- `service.cluster.create`：允许最小扩展 name planner / UnitSet builder 以复用 existing cluster manifest。
- `service.diagnosis`：允许提取内部 checker，使 diagnosis task 与 scale-up handler 共享检查逻辑。
- `config`：新增 scale-up typed properties。
- `exception`：新增 `CLUSTER_SCALE_UP_STATE_CONFLICT`。

Forbidden:

- Controller / service 直接依赖 fabric8。
- 新增 SQL executor 实现。
- 新增 ClickHouse driver 访问入口。
- 新增 diagnosis 表写入路径。
- 修改 02.01 API response contract。
- 修改 02.09 monitoring API contract。
- 修改 `docs/reference/`。

## 9. Security Boundary

禁止以下内容进入 DB、API response、task params、step result、audit、日志、异常：

- password
- Secret data
- JDBC credential
- full JDBC URL
- SQL text
- kubeconfig
- token
- raw K8s object
- raw Prometheus response
- raw ClickHouse row dump
- exception stack

Rules:

- Password 只能从 K8s Secret 即时读取并保存在方法局部变量。
- 不得把 password 从 precheck step 传给后续 SQL step。
- 每个 SQL step 必须重新读取 Secret。
- `ClickHouseConnectionTarget.toString()` 的 redaction 不得作为唯一防线；业务日志不得主动打印 target。
- step failure reason 只能使用固定机器码，例如 `SCALE_UP_CREDENTIAL_UNAVAILABLE`、`SCALE_UP_PRECHECK_FAILED`、`SCALE_UP_TOPOLOGY_UNREADY`、`SCALE_UP_SENTINEL_NOT_REPLICATED`、`SCALE_UP_STEP_FAILED`。

## 10. Tests

### 10.1 API / Command Service

必须覆盖：

- `POST /api/clusters/{clusterId}/scale-up` 成功创建 `SCALE_OUT` task。
- response 使用统一包装，返回 `type=SCALE_OUT`、`fromReplicas=2`、`targetReplicas=3`。
- cluster 不存在或已删除 -> `-404101`。
- cluster 非 `RUNNING` -> `-409108`。
- cluster 已是 `3` 且无 active scale task -> `-409108`。
- active `SCALE_OUT` task -> 返回已有 task，不创建新 task。
- active other task -> `-409101`。
- 提交阶段不访问 Kubernetes / ClickHouse / Prometheus。
- task params 不含敏感字段。

### 10.2 Handler Contract

必须覆盖：

- precheck 失败时不 apply UnitSet、不更新 DB、不写 sentinel。
- pre-scale checks `FAIL` 阻断扩容。
- pre-scale checks `WARN` 继续扩容并记录脱敏摘要。
- apply UnitSet request 使用 target `spec.units=3`，并保留 02.04_A manifest 规则。
- UnitSet apply 成功后才执行 DB `ch_replicas 2 -> 3` guarded update。
- DB update 后任意失败不得回滚到 `2`。
- ready wait 要求 `desiredReplicas=3` 且 `readyReplicas=3`。
- topology verify 只要求新 replica index `2` 的 `system.clusters` 可见 `upm_cluster` replica count = `3`。
- replica-status unhealthy 时重试至 deadline，超时失败。
- sentinel 必须 pre-scale 写入，post-scale 从 replica index `2` 读到。
- sentinel 从旧 replica 读到不能替代新 replica 验证。
- post-scale checks `FAIL` 时 task 失败且 DB 保持 `3`。
- success path 不写 diagnosis 表。
- failure reason、step result、日志中不包含 password、Secret data、JDBC URL、SQL text。

### 10.3 Adapter / Builder

必须覆盖：

- UnitSet scale manifest 复用 02.04_A labels / annotations / storage / resources / env。
- 只改变 ClickHouse UnitSet `spec.units`。
- `KubernetesUnitSetSnapshot` 使用 `desiredReplicas` / `readyReplicas`，不直接依赖底座 raw field。
- fake adapter 不访问真实 Kubernetes。
- fake SQL executor 不访问真实 ClickHouse。

### 10.4 Verification Gate

- `./mvnw verify` 必须通过。
- 不新增 property-based 或 mutation testing 依赖；本阶段状态分支与 verdict gate 用参数化穷举测试覆盖。
- 若 `./mvnw verify` 失败，不得提交。

## 11. Manual Acceptance

实现线程完成后至少确认：

1. `POST /api/clusters/{clusterId}/scale-up` 可提交 task。
2. `GET /api/tasks/{taskId}` 可看到 step 顺序与脱敏进度。
3. 成功后 `GET /api/clusters/{clusterId}` 显示 ClickHouse expected replicas 为 `3`。
4. 失败后不回滚 `clusters.ch_replicas`。
5. 日志与响应不出现 password、Secret data、JDBC credential、SQL text。

自动化测试仍不得依赖真实外部环境。

## 12. Next-phase Handoff

- `3 -> 2` 缩容不在 MVP，后续不得顺手实现。
- 若后续需要把扩容前后检查写入诊断历史，应新开 phase 定义 `diagnosis_runs` 与 task step 的关系。
- 若后续需要更强的 sentinel cleanup，应新开 phase 定义 ClickHouse internal table 生命周期。
- 若运行时证明旧 Pod 必须通过滚动重启才能刷新 `remote_servers`，不得在本阶段补隐式重启；应新开 phase 复用 02.10 rolling restart 能力。
- Phase 02 完成后建议执行一次整体 backend review/stabilization phase。

## 13. Current Conclusion

本阶段只交付 ClickHouse `2 -> 3` 扩容后端纵切。

扩容以 `SCALE_OUT` task 执行；提交接口不做外部调用；handler 内完成 pre-check、sentinel 写入、UnitSet scale apply、DB expected replica 更新、ready wait、ClickHouse topology verify、新副本 sentinel verify 与 post-check。

失败不回滚到 `2`，不新增 lifecycle phase，不写 diagnosis 历史，不触碰前端。
