# PHASE 02.10 SPEC - 滚动重启后端纵切

- Version: `v1.1`
- Status: `implemented`
- Changelog:
  - `v1.1` (2026-06-06, implemented): 完成滚动重启提交 API、`ROLLING_RESTART` handler、Unit by Unit Pod delete / ready wait / SQL verify、Pod UID/deleting/ownedByControlPlane 内部快照扩展、契约测试与 `./mvnw verify` 验证；确认未新增 DB migration。
  - `v1.0` (2026-06-06, confirmed): 用户确认滚动重启后端纵切范围、Pod ownership 前置校验、Unit by Unit 执行、ready wait 与 SQL verify 契约可执行，进入实现。
  - `v0.3` (2026-06-06, draft): 补齐 `KubernetesPodSnapshot.ownedByControlPlane` 内部字段，确保 precheck ownership 校验可实现且与 `deletePod` guard 同源。
  - `v0.2` (2026-06-06, draft): 补齐 Pod ownership 标签传播事实、precheck 标签校验、Secret 读取时机、ready wait 暂缺 Pod 语义与响应状态澄清。
  - `v0.1` (2026-06-06, draft): 初版草案；定义滚动重启提交接口、`ROLLING_RESTART` task handler、Pod delete、Unit ready wait 与逐副本 SQL verify 契约。

## 1. Purpose

交付 ClickHouse 滚动重启后端纵切。

本阶段完成后，后端必须支持：

- 提交集群滚动重启任务。
- 按 ClickHouse Unit 顺序逐个删除 Pod。
- 每个 Unit 重建并通过健康校验后，才处理下一个 Unit。
- 任一 Unit 失败即停止后续重启，task 进入 `FAILED` 或 `TIMEOUT`。
- 通过现有任务中心查询执行进度与 step 结果。

本阶段不交付前端页面，不新增重启历史表。

## 2. Depends on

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

不读取 `docs/design/`。

## 3. Scope

### 3.1 In Scope

- 新增 rolling restart controller / command service / DTO。
- 新增 `POST /api/clusters/{clusterId}/rolling-restarts`。
- 注册 `OperationTaskType.ROLLING_RESTART` production handler。
- 复用 02.02 `TaskCommandService`。
- 复用 02.03 `deletePod` 写原语。
- 复用 02.01 K8s resources / readiness 读模型。
- 扩展内部 `KubernetesPodSnapshot`，用于识别 Pod 是否已被重建与是否归属本控制面。
- 复用 02.07 credential metadata 与 Secret read 边界。
- 复用现有 `ClickHouseSqlExecutor` / `ClickHouseConnectionTarget`。
- 新增 rolling restart typed properties。
- 补齐 API / service / handler contract tests。

### 3.2 Non-goals

- 不实现前端页面。
- 不新增 DB table。
- 不新增 migration。
- 不新增生产依赖。
- 不新增测试依赖。
- 不新增 cluster lifecycle phase。
- 不把 cluster lifecycle 改为 `RESTARTING`。
- 不实现同步重启。
- 不实现任务取消、暂停、恢复、重试。
- 不实现 Keeper 重启。
- 不实现扩容。
- 不修改 UnitSet spec。
- 不删除 UnitSet / Unit / PVC / Service / ConfigMap / Secret。
- 不直接调用 fabric8 client。
- 不创建诊断任务。
- 不写 diagnosis 表。
- 不访问真实 Kubernetes / ClickHouse。
- 不处理 `docs/ai-usage.md`。

## 4. Sealed Facts Inlined

- 滚动重启必须 Unit by Unit 执行。
- 当前 Unit 未通过健康校验前，不得处理下一个 Unit。
- 重启原语是删除 ClickHouse Pod，由底座自动恢复 Pod。
- Pod 删除必须经过 02.03 ownership guard。
- Pod ownership 标签传播已按 reference 核对：UnitSet labels 复制到 Unit，Pod labels 合并 Unit labels；ClickHouse 26.3.9.8 PodTemplate 未定义本项目 ownership keys。
- `KubernetesPodSnapshot.ownedByControlPlane` 必须与 02.03 `deletePod` ownership guard 使用同一判定逻辑。
- 实现线程不需要重新读取 `docs/reference/`；若运行态 Pod 缺少 ownership 标签，按 precheck failure 处理并停止。
- ClickHouse 集群拓扑为单 shard，副本数为 2 或 3。
- Keeper 固定 3 副本，本阶段不重启 Keeper。
- 集群在滚动重启期间仍保持 lifecycle `RUNNING`。
- 同 cluster active task 互斥由 02.02 active task guard 保证。
- 同 cluster 已有 active `ROLLING_RESTART` task 时返回该已有 task。
- 同 cluster 已有其他 active task 时返回 active task conflict。
- K8s Secret 是 password 唯一存储位置。
- task params、step result、failure reason、日志、API response 不得包含 password、Secret data、JDBC credential、kubeconfig、token、SQL 原文或异常堆栈。

若本 spec 与既有代码、Master Spec 或已实现 phase 冲突，停止并回报用户。

## 5. API Contract

所有接口沿用 01.02 统一响应包装。

### 5.1 Submit Rolling Restart

`POST /api/clusters/{clusterId}/rolling-restarts`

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
  "type": "ROLLING_RESTART",
  "taskStatus": "PENDING",
  "unitCount": 2
}
```

Rules:

- 只允许 cluster `RUNNING`。
- cluster 不存在或已删除：`-404101`。
- cluster 非 `RUNNING`：`-409107`。
- 同 cluster active task 为 `ROLLING_RESTART`：返回已有 task。
- 同 cluster active task 为其他 type：`-409101`。
- 提交阶段不得访问 Kubernetes / ClickHouse / Prometheus。
- 重启进度通过 `GET /api/tasks/{taskId}` 查询。
- `taskStatus` 反映返回 task 的当前真实状态；示例 `PENDING` 仅代表新建 task。
- `unitCount` 等于 task params `clickHouseReplicas`，也等于 DB `clusters.ch_replicas`。

## 6. Business Errors

新增错误码：

| HTTP | Code | Name | Meaning |
| --- | --- | --- | --- |
| 409 | `-409107` | `CLUSTER_ROLLING_RESTART_STATE_CONFLICT` | 当前集群状态不允许滚动重启 |

复用错误码：

| HTTP | Code | Meaning |
| --- | --- | --- |
| 404 | `-404101` | 集群不存在 |
| 409 | `-409101` | 同 cluster 已有不同类型 active task |
| 400 | `-400001` | 参数校验错误 |
| 500 | `-620` | 未预期 Java 内部系统异常 |

Rules:

- `-409107` 只用于提交阶段的 cluster lifecycle 冲突。
- 异步 K8s / ClickHouse 执行失败不映射为 HTTP 业务码，只进入 task failure reason 与 step failure reason。
- 错误响应不得包含 stack trace、SQL、password、Secret data、kubeconfig、token。

## 7. Submission Flow

### 7.1 Request Path

Flow:

1. Controller 接收 `POST /api/clusters/{clusterId}/rolling-restarts`。
2. 校验 `clusterId` 非空。
3. 查询 active cluster；不存在返回 `CLUSTER_NOT_FOUND`。
4. 校验 lifecycle 为 `RUNNING`；否则返回 `CLUSTER_ROLLING_RESTART_STATE_CONFLICT`。
5. 调用 `TaskCommandService.createTask(...)` 创建 `ROLLING_RESTART` task。
6. 返回 task id / status / unitCount。

Rules:

- 使用 DB 中的 `cluster.ch_replicas` 作为 `unitCount`。
- 不新增 rolling restart run 表。
- 不改 cluster lifecycle。
- transaction 内不得访问外部系统。

### 7.2 Task Params

Allowed params:

```json
{
  "clusterId": "cluster-id",
  "clusterName": "ch-prod",
  "namespace": "analytics",
  "clickHouseReplicas": 3
}
```

Rules:

- 不保存 password。
- 不保存 Secret value。
- 不保存完整 JDBC URL。
- 不保存 K8s raw object。
- 不保存 SQL text。
- `clickHouseReplicas` 必须来自 DB，值为 2 或 3。

### 7.3 Planned Steps

Step plan:

| Seq | Step code | Target |
| ---: | --- | --- |
| 1 | `PRECHECK_ROLLING_RESTART` | `restart:precheck` |
| 2 | `DELETE_CLICKHOUSE_POD_0` | `clickhouse:0` |
| 3 | `WAIT_CLICKHOUSE_UNIT_READY_0` | `clickhouse:0` |
| 4 | `VERIFY_CLICKHOUSE_UNIT_0` | `clickhouse:0` |
| 5 | `DELETE_CLICKHOUSE_POD_1` | `clickhouse:1` |
| 6 | `WAIT_CLICKHOUSE_UNIT_READY_1` | `clickhouse:1` |
| 7 | `VERIFY_CLICKHOUSE_UNIT_1` | `clickhouse:1` |
| 8 | `DELETE_CLICKHOUSE_POD_2` | `clickhouse:2` |
| 9 | `WAIT_CLICKHOUSE_UNIT_READY_2` | `clickhouse:2` |
| 10 | `VERIFY_CLICKHOUSE_UNIT_2` | `clickhouse:2` |

Rules:

- 2 副本集群只创建 index `0..1` 的 steps。
- 3 副本集群创建 index `0..2` 的 steps。
- Step code 必须稳定，不使用运行时 Pod name 拼接。
- Step result 只能包含脱敏事实：`unitIndex`、`podName`、`operationStatus`、`expectedReplicas`、`readyReplicas`、`replicasChecked`。

## 8. Runtime Contract

Handler type: `OperationTaskType.ROLLING_RESTART`。

### 8.1 Precheck

`PRECHECK_ROLLING_RESTART` 必须完成：

1. 重新读取 cluster，确认存在、未删除、lifecycle 仍为 `RUNNING`。
2. 读取 credential metadata，确认 `status=ACTIVE`。
3. 通过 `KubernetesAdapter.readSecretValue(...)` 确认 admin password 可读。
4. 读取 cluster 顶层 resource refs。
5. 通过 `KubernetesAdapter.readResources(...)` 获取 Unit / Pod 快照。
6. 解析 ClickHouse Unit index `0..clickHouseReplicas-1` 与目标 Pod。
7. 确认每个目标 Unit / Pod 可唯一解析。
8. 确认每个目标 Pod `component=CLICKHOUSE`。
9. 确认每个目标 Pod `ownedByControlPlane=true`。
10. 记录每个目标 Pod 的 pre-delete `uid`。
11. 确认 Keeper Pod 不进入重启计划。

Failure rules:

- 任一前置条件失败，task `FAILED`。
- 前置失败不得删除任何 Pod。
- credential 缺失、`RESETTING`、`OUT_OF_SYNC` 或 Secret 不可读均失败。
- Precheck 只确认 Secret 可读，读取到的 password 不得跨 step 保存；verify step 必须重新读取 Secret。
- K8s resources 不可读失败。
- Unit / Pod 缺失或重复失败。
- Pod `ownedByControlPlane=false` 失败。

### 8.2 Target Resolution

UnitSet name 来源：

- 复用 02.04_A name planner。
- ClickHouse UnitSet name 为 planner 派生值。

Unit index 解析：

- 目标 Unit name 必须为 `{clickHouseUnitSetName}-{index}`。
- 优先使用 `KubernetesUnitSnapshot.podName` 定位 Pod。
- 若 `podName` 为空，允许用同名 Pod `{clickHouseUnitSetName}-{index}` 作为候选。
- 若无法唯一定位 Pod，precheck 失败。
- 目标 Pod 必须有 Kubernetes `uid`；缺失时 precheck 失败。

Rules:

- 不使用用户输入 Pod name。
- 不允许前端选择重启顺序。
- 重启顺序固定为 `0 -> 1 -> 2`。
- Pod ownership 仍由 02.03 `deletePod` 执行最终校验。

### 8.3 Delete Pod

每个 `DELETE_CLICKHOUSE_POD_{index}`：

1. 调用 `KubernetesAdapter.deletePod(...)`。
2. 仅当 result status 为 `DELETED` 时进入下一步。
3. result status 为 `NOT_FOUND` 或 `OWNERSHIP_MISMATCH` 时失败。

Rules:

- 不直接删除 Unit。
- 不直接删除 PVC。
- 不直接删除 Service。
- 不直接删除 Keeper Pod。
- `NOT_FOUND` 不视为成功；本阶段 fail-closed。

### 8.4 Wait Unit Ready

每个 `WAIT_CLICKHOUSE_UNIT_READY_{index}`：

1. 轮询 `KubernetesAdapter.readUnitSets(...)` 与 `readResources(...)`。
2. 确认 ClickHouse UnitSet `desiredReplicas == clickHouseReplicas`。
3. 确认 ClickHouse UnitSet `readyReplicas == clickHouseReplicas`。
4. 每轮按 Unit index 重新解析目标 Unit / Pod。
5. 确认目标 Unit readiness 为 `READY`。
6. 确认目标 Pod `uid != preDeleteUid`。
7. 确认目标 Pod 不处于 deletion。
8. 确认目标 Pod ready。
9. 等待过程中持续检查 task deadline。

Rules:

- Handler 必须通过 `KubernetesUnitSetSnapshot.desiredReplicas` / `readyReplicas` 判断 UnitSet readiness。
- `KubernetesUnitSetSnapshot` mapper 必须继续从 `spec.units` / `status.readyUnits` 映射，不得回退到 `spec.replicas` / `status.readyReplicas`。
- Pod re-created 判断必须使用 Kubernetes `metadata.uid`，不得只按 Pod name 判断。
- `KubernetesPodSnapshot` 可新增内部字段 `uid` 与 `deleting`；不得改变 02.01 对外 API response contract。
- `KubernetesPodSnapshot` 必须新增内部字段 `ownedByControlPlane`；mapper 使用与 `Fabric8KubernetesAdapter.deletePod(...)` 相同的 ownership predicate。
- 缺少 desired / ready 字段时视为不可读，继续等待直到 deadline。
- Wait 阶段目标 Unit / Pod 暂时不存在时，按尚未 ready 处理并继续轮询至 deadline；不得按 precheck 语义立即失败。
- K8s transient read failure 可继续等待。
- K8s `AUTHENTICATION_FAILED` / `FORBIDDEN` / `MISCONFIGURED` 必须立即失败。
- deadline 到达时 task `TIMEOUT`。

### 8.5 SQL Verify

每个 `VERIFY_CLICKHOUSE_UNIT_{index}` 必须在 ready wait 成功后执行。

Verification:

1. 重新读取 02.07 credential Secret 中的 admin password。
2. 对每个 ClickHouse replica 执行 `SELECT 1`。
3. 对每个 ClickHouse replica 执行 replica status check。
4. 全部 replica 均通过后，才允许进入下一个 Unit。

Replica status check:

- 复用 02.08 `CLICKHOUSE_REPLICA_STATUS` 的最小语义。
- 本阶段刻意采用 02.08 诊断口径，不使用监控 fallback 的 `queue_size` 口径。
- `system.replicas` 无行时视为健康。
- 任一 replica SQL 失败或 unhealthy count 非 0，当前 Unit verify 失败。

Rules:

- 不把 SQL text 写入 task params、step result、failure reason 或日志。
- 不把 password、JDBC credential、完整 JDBC URL 写入任何持久化内容。
- verify step 读取到的 password 只允许保存在当前方法栈内，用完即丢弃。
- SQL verify 失败后不得继续删除后续 Pod。

### 8.6 Failure Semantics

Rules:

- 任一 step 失败，task `FAILED`。
- 任一 step timeout，task `TIMEOUT`。
- 已完成重启的 Unit 不回滚。
- 未处理的后续 Unit 保持原状。
- cluster lifecycle 保持 `RUNNING`。
- orphan `ROLLING_RESTART` task 由 02.02 runtime 收口为 `FAILED` 或 `TIMEOUT`，不恢复执行。
- 本阶段不新增 rolling restart lifecycle reconciler。

## 9. Configuration

新增 typed properties：

Prefix: `clickhouse-ops.rolling-restart`

| Property | Default | Rule |
| --- | --- | --- |
| `task-timeout` | `30m` | positive |
| `poll-interval` | `5s` | positive |

Rules:

- `task-timeout` 传给 `TaskCommandService.createTask(...)`。
- `poll-interval` 仅用于 handler ready wait。
- ClickHouse 单次查询 timeout 复用 `clickhouse-ops.external.clickhouse.query-timeout`。
- Kubernetes 单次请求 timeout 复用 `clickhouse-ops.external.kubernetes.request-timeout`。
- 不新增线程池。

## 10. Package / File Scope

允许新增或修改：

- `controller`
- `dto.cluster.restart`
- `service.cluster.restart`
- `client.kubernetes` 内部 Pod snapshot / mapper 字段扩展：`uid`、`deleting`、`ownedByControlPlane`
- `config` 或 `service.cluster.restart` 下的 rolling restart properties wiring
- `exception.ApiErrorCode`
- `application*.yml` 中必要的默认配置
- 相关 tests

禁止修改：

- DB migration，除非实现发现现有 schema 无法保存 `ROLLING_RESTART`。
- 02.04 create contract。
- 02.06 delete contract。
- 02.07 credential reset contract。
- 02.08 diagnosis API contract。
- `docs/ai-usage.md`。

## 11. Test Contract

### 11.1 API / Service

必须覆盖：

- submit success returns `clusterId` / `taskId` / `type` / `taskStatus` / `unitCount`。
- same active `ROLLING_RESTART` response may return `RUNNING` taskStatus。
- missing cluster -> `-404101`。
- deleted cluster -> `-404101`。
- non-`RUNNING` cluster -> `-409107`。
- same active `ROLLING_RESTART` task returns existing task。
- different active task -> `-409101`。
- submission does not call Kubernetes / ClickHouse。

### 11.2 Handler

必须覆盖：

- 2 replicas 生成并执行 index `0 -> 1` steps。
- 3 replicas 生成并执行 index `0 -> 1 -> 2` steps。
- precheck credential unavailable fails before any Pod delete。
- precheck reads Secret only to validate availability and does not persist password into step result。
- precheck missing target Unit / Pod fails before any Pod delete。
- precheck `ownedByControlPlane=false` fails before any Pod delete。
- Pod delete `NOT_FOUND` fails and stops。
- Pod delete `OWNERSHIP_MISMATCH` fails and stops。
- wait requires recreated Pod uid different from pre-delete uid。
- ready old Pod with same uid does not pass wait。
- temporarily absent target Pod during wait keeps polling until deadline。
- Unit 0 未 ready 前不得 delete Unit 1 Pod。
- Unit ready wait timeout -> task timeout。
- SQL verify failure stops subsequent Pod delete。
- SQL verify checks every expected replica。
- SQL verify re-reads Secret and does not reuse precheck password state。
- Keeper Pod is never deleted。
- step result contains no password / Secret data / JDBC credential / SQL text。

### 11.3 Configuration

必须覆盖：

- `task-timeout` 必须为 positive。
- `poll-interval` 必须为 positive。

### 11.4 Security

必须覆盖：

- task params 不含敏感字段。
- step result 不含敏感字段。
- failure reason 不含敏感字段。
- `ClickHouseConnectionTarget.toString()` 不泄漏完整 JDBC URL 或 credential。
- rolling restart 不写 credential audit。

## 12. Acceptance Gates

实现完成后必须通过：

```bash
./mvnw verify
```

提交前必须检查：

```bash
git diff --staged
rg -n "password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY" <staged files>
```

Rules:

- `docs/ai-usage.md` 不进入提交。
- 若 staged diff 中出现测试占位 credential，必须确认不是真实凭据。
- 若 `./mvnw verify` 失败，不得提交。

## 13. Next-phase Handoff

留给后续 phase：

- 扩容后端纵切。
- Phase 02 完整后端 review / stabilization。
- 前端页面对接。
- 真实环境滚动重启 smoke test。

## 14. Current Conclusion

`implemented`。

本阶段已实现滚动重启后端纵切，可通过任务中心查询执行进度与 step 结果；未新增前端页面、DB table 或 migration。
