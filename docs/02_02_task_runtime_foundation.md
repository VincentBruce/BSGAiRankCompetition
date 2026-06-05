# PHASE 02.02 SPEC - 任务运行时底座

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_02_backend_contract_foundation.md`
  - `docs/01_03_persistence_foundation.md`
  - `docs/01_06_backend_package_organization.md`
  - `docs/02_01_cluster_read_model.md`
  - `docs/design/DataModeling.md`
- Changelog:
  - `v0.1` (2026-06-05, draft): 初版草案；定义任务中心只读 API、任务创建入口、状态机、单机 runner、step 记录、orphan active task 收口与测试门禁。
  - `v0.2` (2026-06-05, draft): 修正 orphan PENDING 收口与 Master sealed decision 对齐；移除同 type params 比较；收紧 active_task_guard 并发冲突处理、错误码编号与 handler timeout 限制。
  - `v0.3` (2026-06-05, draft): 补齐运行期 timeout sweep、terminal task 的 step finalization 规则，并限定 `PENDING -> FAILED` 只用于 orphan 收口路径。
  - `v0.4` (2026-06-05, draft): 明确 timeout sweep 单周期执行、step finalization 的 guarded 幂等性、当前阶段不补索引与后续业务需设置 per-task deadline。
  - `v1.0` (2026-06-05, confirmed): 确认任务运行时底座、任务中心只读 API、状态机、timeout/orphan 收口、错误语义、测试范围与验收门禁可执行，进入实现。
  - `v1.1` (2026-06-05, implemented): 按实现收口补齐 bounded worker executor、startup polling gate、guarded terminal finalization 与 poll/sweep 控制面线程模型，标记本 phase 已实现。

---

## 0. 目的

Phase 02.02 的目标是交付后续业务任务共用的运行时底座。

本阶段完成后，后端必须具备：

1. 任务中心列表 API；
2. 任务详情 API；
3. 内部任务创建入口；
4. 任务状态机；
5. step 状态记录能力；
6. 单实例 in-process task runner；
7. 应用启动时 orphan active task 收口。

本阶段不交付任何具体业务任务。

---

## 1. Scope

### 1.1 In

- 新增 `TaskController`。
- 新增 task read DTO。
- 新增 task read service。
- 新增内部 task command service。
- 新增 task runtime / runner / handler registry。
- 新增 task state machine。
- 扩展现有 task repository。
- 扩展现有 task step repository。
- 新增最小业务错误映射。
- 新增 API / service / repository / runtime contract tests。

### 1.2 Out

- 不新增前端代码。
- 不新增 DB table。
- 不新增 migration。
- 不新增生产依赖。
- 不新增测试依赖。
- 不新增任务类型。
- 不新增 K8s 写操作。
- 不访问真实 Kubernetes。
- 不访问真实 ClickHouse。
- 不访问 Prometheus。
- 不实现创建集群。
- 不实现删除集群。
- 不实现健康诊断。
- 不实现监控采集。
- 不实现凭据重置。
- 不实现滚动重启。
- 不实现扩容。
- 不实现任务取消、重试、暂停、恢复 API。
- 不实现分布式调度或跨实例 lease。
- 除 `docs/design/DataModeling.md` 的 task 语义相关段落外，不读取其他 `docs/design/` 文档。
- 不处理 `docs/ai-usage.md`。

---

## 2. Design Decisions

### 2.1 Backend-only

Phase 02 全部为后端接口阶段。02.02 只交付任务运行时底座与任务中心只读 API。

### 2.2 必要设计事实已内联

本 spec 已内联本阶段需要的设计事实：

- MySQL 是 task / task step 的事实来源。
- `operation_tasks` 与 `operation_task_steps` 已由 01.03 建表。
- 同一 cluster 同一时间最多一条 `PENDING` 或 `RUNNING` task。
- `PENDING` / `RUNNING` 是 active task。
- `SUCCEEDED` / `FAILED` / `TIMEOUT` 是 terminal task。
- `SKIPPED` 只用于 step，不用于 task。
- task params、step result、failure reason 不得保存敏感信息或异常堆栈。
- 控制面进程重启后遗留的 `PENDING` / `RUNNING` active task 必须收口为 failed 或 timeout，不恢复执行。
- 运行期过期 active task 必须通过 timeout sweep 收口为 `TIMEOUT`。
- task 进入 terminal 状态时不得留下 active step。
- 同 cluster 存在 active task 时，请求 type 相同返回已有 task，不比较 params，不修改在途任务参数；请求 type 不同返回冲突。
- 本阶段只建立 runner 机制，不注册任何生产业务 handler。

实现线程只允许读取 `docs/design/DataModeling.md` 中的 task 语义相关段落；不得主动读取其他 `docs/design/` 文档。若本 spec 与既有代码或 Master Spec 冲突，停止并回报用户。

### 2.3 最小接口

本阶段只允许新增 2 个读接口：

```text
GET /api/tasks
GET /api/tasks/{taskId}
```

禁止新增任何 task 写接口。

### 2.4 运行时形态

本阶段 runner 固定为单应用实例内运行。

允许：

- Spring scheduling；
- Spring 管理的单机 worker；
- MySQL `SELECT ... FOR UPDATE SKIP LOCKED` claim pending task。

禁止：

- 引入 MQ；
- 引入分布式锁；
- 引入新调度框架；
- 引入 lease 表或 heartbeat 表；
- 跨实例恢复正在执行的 task。

### 2.5 任务创建入口

本阶段提供内部 service 方法创建 task，不提供 REST 创建入口。

后续业务 phase 只能通过该入口创建 task，不得直接调用 repository 插入 task。

---

## 3. API Contract

所有接口沿用 01.02 的统一响应包装。

禁止在响应 DTO 中返回 `label`、`displayName`、`displayText` 等展示文案字段。

### 3.1 `GET /api/tasks`

Query:

- `clusterId`: 非必填。
- `type`: 非必填，值为 `CREATE` / `DELETE` / `HEALTH_DIAGNOSIS` / `ROLLING_RESTART` / `SCALE_OUT` / `CREDENTIAL_RESET`。
- `status`: 非必填，值为 `PENDING` / `RUNNING` / `SUCCEEDED` / `FAILED` / `TIMEOUT`。
- `page`: 非必填 int，默认 `1`，最小 `1`。
- `size`: 非必填 int，默认 `20`，范围 `1..100`。

Response `returnMessage`:

```json
{
  "items": [
    {
      "id": "task-id",
      "clusterId": "cluster-id",
      "clusterName": "ch-prod-olap",
      "namespace": "analytics-prod",
      "type": "CREATE",
      "status": "RUNNING",
      "failureReason": null,
      "deadline": "yyyy-MM-dd HH:mm:ss",
      "startedAt": "yyyy-MM-dd HH:mm:ss",
      "finishedAt": null,
      "createdAt": "yyyy-MM-dd HH:mm:ss"
    }
  ],
  "page": 1,
  "size": 20,
  "total": 1
}
```

Rules:

- 默认按 `createdAt desc, id desc` 排序。
- 不隐藏已删除 cluster 的历史 task。
- `clusterName` / `namespace` 来自 DB `clusters` 当前记录；cluster 已删除时仍返回历史记录中的当前 DB 值。
- 若因异常历史数据导致 cluster 行缺失，task 仍返回，`clusterName` / `namespace` 为 `null`，不得返回 500。
- 不返回 `params`。
- 不返回 step 明细。

### 3.2 `GET /api/tasks/{taskId}`

Response `returnMessage`:

```json
{
  "id": "task-id",
  "clusterId": "cluster-id",
  "clusterName": "ch-prod-olap",
  "namespace": "analytics-prod",
  "type": "CREATE",
  "status": "FAILED",
  "failureReason": "task failed",
  "deadline": "yyyy-MM-dd HH:mm:ss",
  "startedAt": "yyyy-MM-dd HH:mm:ss",
  "finishedAt": "yyyy-MM-dd HH:mm:ss",
  "createdAt": "yyyy-MM-dd HH:mm:ss",
  "steps": [
    {
      "seq": 1,
      "stepCode": "CREATE_KEEPER_UNITSET",
      "status": "SUCCEEDED",
      "failureReason": null,
      "target": "keeper",
      "result": {
        "ready": true
      },
      "startedAt": "yyyy-MM-dd HH:mm:ss",
      "finishedAt": "yyyy-MM-dd HH:mm:ss"
    }
  ]
}
```

Rules:

- `taskId` 不存在时返回业务 404。
- `steps` 按 `seq asc` 返回。
- 不返回 `params`。
- 不返回 `operation_task_steps.name`。
- `stepCode` 是稳定机器键，后续前端负责展示文案。
- `result` 保持 JSON 类型，不把 object / array / scalar 强转为 string。

---

## 4. Runtime Contract

### 4.1 TaskCommandService

Package:

- `service.task`

Responsibilities:

- 提供内部 task 创建入口。
- 生成 task id 与 step id。
- 写入 `PENDING` task。
- 写入初始 `PENDING` steps。
- 写入空参数 task 的 `{}` params。
- 设置默认 deadline。
- 处理同 cluster active task 冲突。

Create rule:

1. 同 cluster 无 active task -> 创建新 task。
2. 同 cluster 有 active task，且 type 相同 -> 返回已有 active task，不比较 params，不修改已有 task params。
3. 同 cluster 有 active task，且 type 不同 -> 抛出业务冲突。

Rules:

- planned steps 必须非空，`seq` 从 `1` 开始且连续。
- `operation_task_steps.name` 是持久化必填内部值；本阶段写入与 `stepCode` 相同的值，API 不返回它。
- 创建 task 与创建 steps 必须在同一事务内完成。
- 不允许创建没有 registered handler 的 task，除非测试显式使用 test-only handler。
- 不允许绕过 `OperationTaskRepository` / `OperationTaskStepRepository`。

Concurrent insert rule:

- DB `active_task_guard` unique key 是同 cluster 单 active task 的最终仲裁。
- 若创建时 insert 撞到 `active_task_guard` 唯一键，必须重新读取该 cluster active task。
- 重读后 type 相同 -> 返回已有 active task。
- 重读后 type 不同 -> 抛出业务冲突。
- 重读后仍无 active task -> 最多重试创建一次；仍失败则抛出受控业务冲突，不泄露 SQL 异常。

### 4.2 TaskHandler

Package:

- `task`

Contract:

- 每个生产 handler 只绑定一个 `OperationTaskType`。
- handler 必须通过 runtime context 记录 step 状态。
- handler 不得直接更新 task / step repository。
- handler 不得向 `params` / `result` / `failureReason` 写入敏感信息。

本阶段不新增任何生产业务 handler。

测试允许使用 test-only handler fixture。

### 4.3 TaskRunner

Package:

- `task`

Responsibilities:

- 每轮 polling 开始先执行 timeout sweep。
- 周期性 claim `PENDING` task。
- 将 claimed task 标记为 `RUNNING`。
- 将 claimed task 提交到 bounded worker executor 调用对应 `TaskHandler`。
- handler 成功后将 task 标记为 `SUCCEEDED`。
- handler 失败后将 task 标记为 `FAILED`。
- deadline 超时后将 task 标记为 `TIMEOUT`。
- 对未执行的后续 planned step 标记 `SKIPPED`。

Rules:

- runner 不直接包含业务逻辑。
- runner 不访问 Kubernetes / ClickHouse / Prometheus。
- runner 不吞异常；必须转换为受控 failure reason。
- failure reason 必须脱敏、截断到 1024 字符以内，且不得包含异常堆栈。
- task 已进入 terminal 状态后不得再执行 handler。
- unsupported handler type 必须让 task 进入 `FAILED`，failure reason 为受控文本。
- poll / timeout sweep 运行在 Spring scheduling 触发线程上，必须是轻量控制面逻辑，不得同步等待 handler 完成。
- runner 必须先获取 worker slot，再 claim pending task；若 worker pool 已满，不得 claim 新 task。
- claimed task 必须提交到 bounded in-process worker pool 后异步执行；`pollOnce` 不等待 handler 完成。
- worker pool 大小必须等于 `workerConcurrency`，`workerConcurrency` 表示本应用实例内真实并发 handler 数上限。
- timeout 在 claim 前、handler 调用前、step 状态更新前检查；本阶段不实现 Java 线程强制中断。
- 本阶段不抢占正在执行的 Java handler；后续业务 handler 必须在步骤边界通过 runtime context 检查 timeout。
- 若 timeout sweep 已先将 running task 收口为 `TIMEOUT`，仍在运行的 handler 后续成功或失败收口必须因 task guarded transition 更新 0 行，不得覆盖已进入 terminal 的 task 状态或 step 收口结果。
- timeout sweep 与 orphan 收口必须复用同一套 terminal step finalization 规则。

### 4.4 Timeout Sweep

每个 runner poll 周期开始前必须执行一次 timeout sweep。

Rules:

- `status in (PENDING, RUNNING)` 且 `deadline < now` -> task `TIMEOUT`。
- failure reason 固定为 `Task deadline exceeded`。
- timeout sweep 必须同步执行 terminal step finalization。
- timeout sweep 完成后，runner 才能 claim pending task。
- `workerConcurrency > 1` 时，timeout sweep 仍按 poll 周期执行一次，不按 worker 数重复执行。
- timeout sweep 不依赖 worker slot；即使 worker pool 已满或某个 handler 阻塞，后续 poll 周期仍必须能继续执行 sweep。

Scope:

- 本阶段不抢占正在执行的 Java handler。
- 若 handler 正在执行且不经过 runtime context 边界，task 仍可由后续 timeout sweep 进入 `TIMEOUT`；该 Java handler 可能继续运行到自然返回，但不得覆盖 timeout 结果。

### 4.5 Claim Rule

Claim pending task 必须在 repository 层事务内完成。

Claim order:

1. `created_at asc`
2. `id asc`

Claim filter:

- `status = PENDING`
- `deadline is null or deadline > now`

Claim mutation:

- `status = RUNNING`
- `started_at = now`
- `failure_reason = null`

Implementation note:

- MySQL 8.4 支持 `FOR UPDATE SKIP LOCKED`。
- 若实现期发现当前 Spring JDBC 查询形态不适合 `SKIP LOCKED`，必须保持单事务 claim 原子性，并在 spec review 中说明替代 SQL。

### 4.6 Orphan Active Task

应用启动时必须先执行 orphan 收口，再启动 runner polling。

Rules:

1. `PENDING` 或 `RUNNING` 且 `deadline < now` -> `TIMEOUT`。
2. 启动时遗留的 `RUNNING` 且未超时 -> `FAILED`。
3. 启动时遗留的 `PENDING` 且未超时 -> `FAILED`。

Failure reason:

- `FAILED`: `Task interrupted before completion`
- `TIMEOUT`: `Task deadline exceeded`

Scope:

- 本阶段不恢复执行历史 `RUNNING` task。
- 本阶段不做跨实例 orphan 判断。
- orphan 收口必须同步执行 terminal step finalization。
- runner polling 必须通过 startup gate 等待 orphan 收口完成后才能执行。
- orphan 收口失败时 startup gate 不得打开；实现必须显式记录 error 日志，使 fail-closed 状态可观测。

### 4.7 Terminal Step Finalization

task 进入任一 terminal 状态时，必须同步收口该 task 的 active steps。

Rules:

- finalization 必须使用 guarded transition，只更新仍处 active 状态的 step。
- finalization 对并发 handler 写入幂等；若 handler 已先把 step 写入 terminal 状态，finalization 不得覆盖该 step 历史结果。
- task -> `FAILED`:
  - `RUNNING` step -> `FAILED`
  - `PENDING` step -> `SKIPPED`
- task -> `TIMEOUT`:
  - `RUNNING` step -> `TIMEOUT`
  - `PENDING` step -> `SKIPPED`
- task -> `SUCCEEDED`:
  - 不允许存在 `PENDING` 或 `RUNNING` step。
  - 若仍存在 active step，拒绝将 task 标记为 `SUCCEEDED`。

Timestamp:

- 被收口到 terminal 的 step 必须设置 `finishedAt`。
- 被标记 `SKIPPED` 的 step 不设置 `startedAt`。

---

## 5. State Machine

### 5.1 Task Status

Allowed transitions:

| From | To |
| --- | --- |
| `PENDING` | `RUNNING` |
| `PENDING` | `FAILED` |
| `PENDING` | `TIMEOUT` |
| `RUNNING` | `SUCCEEDED` |
| `RUNNING` | `FAILED` |
| `RUNNING` | `TIMEOUT` |

Forbidden:

- terminal -> any status；
- `PENDING` -> `SUCCEEDED`；
- `SUCCEEDED` / `FAILED` / `TIMEOUT` -> any status。

Timestamp rules:

- `RUNNING` must set `startedAt` if it is null。
- terminal status must set `finishedAt` if it is null。
- 状态更新不得清空已存在的 `startedAt` / `finishedAt`。
- `PENDING -> FAILED` 仅允许 OrphanTaskReconciler 使用；runner 正常执行路径不得把未 claim 的 `PENDING` task 直接标记为 `FAILED`。

### 5.2 Step Status

Allowed transitions:

| From | To |
| --- | --- |
| `PENDING` | `RUNNING` |
| `PENDING` | `SKIPPED` |
| `PENDING` | `TIMEOUT` |
| `RUNNING` | `SUCCEEDED` |
| `RUNNING` | `FAILED` |
| `RUNNING` | `TIMEOUT` |

Forbidden:

- terminal -> any status；
- `PENDING` -> `SUCCEEDED`；
- `PENDING` -> `FAILED`。

Timestamp rules:

- `RUNNING` must set `startedAt` if it is null。
- terminal status must set `finishedAt` if it is null。
- `SKIPPED` must set `finishedAt` and must not set `startedAt` when step never started。

---

## 6. Backend Modules

### 6.1 Controller

Package:

- `controller`

New class:

- `TaskController`

Responsibilities:

- 声明 2 个 GET endpoint。
- 做参数校验。
- 调用 task read service。
- 不直接访问 repository / runner。

### 6.2 DTO

Package:

- `dto.task`

DTO 只表达本阶段 task API 响应与查询参数。

禁止：

- 新增未来 phase 的占位 DTO。
- 返回展示文案字段。
- 返回密码、Secret data、token、kubeconfig。
- 返回 raw `params`。

### 6.3 Service

Package:

- `service.task`

New classes:

- `TaskReadService`
- `TaskCommandService`

Responsibilities:

- TaskReadService 聚合 task、cluster、steps。
- TaskCommandService 创建 task 与 planned steps。
- service 层负责业务错误转换。

### 6.4 Runtime

Package:

- `task`

Allowed classes:

- `TaskRunner`
- `TaskHandler`
- `TaskHandlerRegistry`
- `TaskExecutionContext`
- `TaskStateMachine`
- `TaskStepPlan`
- `TaskWorkerExecutor`
- `BoundedTaskWorkerExecutor`
- `OrphanTaskReconciler`

Rules:

- 名称可按实现微调，但职责必须保持。
- runtime 包不得依赖 controller。
- handler registry 不得在缺 handler 时让 task 永远停在 `RUNNING`。

### 6.5 Repository

Allowed changes:

- `OperationTaskRepository` 增加 task page 查询。
- `OperationTaskRepository` 增加 task detail 查询所需方法。
- `OperationTaskRepository` 增加 active task conflict 查询。
- `OperationTaskRepository` 增加 atomic claim pending task。
- `OperationTaskRepository` 增加 guarded status transition。
- `OperationTaskRepository` 增加 timeout sweep 查询/更新方法。
- `OperationTaskRepository` 增加 orphan active task 收口方法。
- `OperationTaskStepRepository` 增加 guarded status transition。
- `OperationTaskStepRepository` 增加 terminal step finalization 方法。
- `OperationTaskStepRepository` 增加批量 mark skipped。

Forbidden:

- 不改 schema。
- 不新增 repository 异常层级，除非已有异常无法表达实际错误。
- 不读取或写入密码。

### 6.6 Configuration

Package:

- `config.task`

New classes:

- `TaskRuntimeConfiguration`
- `TaskRuntimeProperties`
- `TaskRuntimeScheduler`
- `TaskRuntimeStartupGate`

Prefix:

```text
clickhouse-ops.task.runtime
```

Properties:

- `enabled`: boolean, default `true`
- `pollInterval`: duration, default `1s`
- `workerConcurrency`: int, default `1`, range `1..8`
- `defaultTimeout`: duration, default `30m`

Rules:

- 不新增外部配置文件。
- 测试可通过 property 覆盖禁用 polling。
- `workerConcurrency` 本阶段约束单实例 bounded worker pool 的线程数，即真实 in-process handler 并发上限；不代表分布式并发能力。
- `defaultTimeout` 只作为无显式 deadline 的兜底值；后续业务 phase 必须按真实任务耗时设置 per-task deadline。

Execution model:

- `TaskRuntimeScheduler` 只触发 `TaskRunner.pollOnce`。
- startup gate 未标记 reconciled 前，scheduler 必须跳过 polling。
- `pollOnce` 在调度线程执行 timeout sweep、检查 worker slot、claim pending task、提交 worker。
- handler 在 `BoundedTaskWorkerExecutor` 的 worker 线程中执行。
- worker pool 满载时，polling 周期仍执行 timeout sweep，但不得继续 claim pending task。
- worker thread 不负责 scheduling；poll interval 与 timeout sweep 不受单个长 handler 同步阻塞。

---

## 7. Error Contract

### 7.1 New Business Errors

本阶段只新增真实需要的业务错误：

| HTTP | returnCode | Message |
| --- | --- | --- |
| 404 | `-404102` | 任务不存在 |
| 409 | `-409101` | 集群已有任务执行中 |

Rules:

- 不定义业务错误全集。
- 不暴露异常栈。
- `-409101` 仅用于 `TaskCommandService` 的 active task conflict；本阶段没有 REST 写接口触发它。
- 业务错误码在同一 HTTP 状态类内递增分配；后三位不编码 phase 号。

### 7.2 Exception Mapping

Mapping:

- missing task -> `-404102`。
- active task conflict -> `-409101`。
- runner 内部未预期异常 -> task `FAILED` + sanitized failure reason，不走 API `-620`。
- API 层未预期异常仍沿用 01.02 `-620`。

---

## 8. Tests

### 8.1 API Contract Tests

Must cover:

- 2 个 GET endpoint 都使用统一响应包装。
- `taskId` 不存在返回 `404 / -404102`。
- query 参数非法返回现有 `400` 通用错误。
- list 支持 `clusterId` / `type` / `status` / page / size。
- detail steps 按 `seq asc`。
- 响应不包含 `label` / `displayName` / `displayText`。
- 响应不包含 `params`。
- 不存在任何本阶段禁止的 task 写接口。

### 8.2 Repository Tests

Must cover:

- task page 查询排序与过滤。
- task detail 查询不隐藏已删除 cluster 的历史 task。
- same cluster active task conflict 查询。
- atomic claim 只 claim `PENDING` 且未过 deadline 的 task。
- claim 后 task 变为 `RUNNING` 并设置 `started_at`。
- active_task_guard 唯一键并发冲突后重读 active task：同 type 返回已有、异 type 返回冲突。
- timeout sweep 收口过期 `PENDING` task -> `TIMEOUT`。
- timeout sweep 收口过期 `RUNNING` task -> `TIMEOUT`。
- status transition 使用 expected current status guard。
- step status transition 使用 expected current status guard。
- terminal step finalization：task `FAILED` 时 `RUNNING` step -> `FAILED`，`PENDING` step -> `SKIPPED`。
- terminal step finalization：task `TIMEOUT` 时 `RUNNING` step -> `TIMEOUT`，`PENDING` step -> `SKIPPED`。
- terminal step finalization：task `SUCCEEDED` 前存在 active step 时拒绝完成。
- mark skipped 只影响仍为 `PENDING` 的后续 steps。
- orphan 收口规则覆盖 `PENDING` expired / `RUNNING` expired / `RUNNING` non-expired / `PENDING` non-expired，四者均进入 terminal 状态。

### 8.3 State Machine Tests

Must cover:

- task 所有允许状态流转。
- task 所有禁止状态流转。
- step 所有允许状态流转。
- step 所有禁止状态流转。
- timestamp rules。

状态机必须使用参数化穷举测试覆盖 from × to 组合。

不为本阶段新增 property-based 或 mutation testing 依赖。理由：task / step 状态集合有限，参数化穷举测试必须覆盖完整 transition matrix；该覆盖在本阶段等价于对核心状态机的穷举锁定。若仓库后续已配置 mutation testing 命令，再按 AGENTS.md 在 phase 收尾运行。

### 8.4 Runtime Tests

Must use fake / test-only handler。

Must cover:

- handler 成功 -> steps succeeded -> task succeeded。
- handler 失败 -> current step failed -> remaining pending steps skipped -> task failed。
- timeout sweep 在 claim 前执行，过期 `PENDING` 不会永久停留。
- `workerConcurrency` 对应真实并发 worker 数，多个 handler 可并发执行。
- handler 阻塞时 `pollOnce` 必须返回，后续 poll 能继续执行 timeout sweep。
- worker pool 满载时不得继续 claim pending task。
- deadline exceeded -> task timeout，current running step timeout，remaining pending steps skipped。
- 已被 timeout sweep 收口为 `TIMEOUT` 的 task，不得被仍在运行的 handler 后续覆盖为 `SUCCEEDED` / `FAILED`。
- unsupported handler type -> task failed with controlled failure reason。
- runner 不执行 terminal task。
- runner 不访问 Kubernetes / ClickHouse / Prometheus。
- runner failure reason 不包含 stack trace。
- runner failure reason 不包含 password / secret / token / kubeconfig。
- runner 不抢占执行中的 Java handler。
- startup orphan reconciler 在 polling 前执行。
- startup orphan reconciler 失败时 startup gate 保持关闭，并记录 error 日志。
- startup orphan reconciler 收口 task 时同步收口 steps。

### 8.5 Command Service Tests

Must cover:

- 无 active task -> 创建 task 和 planned steps。
- 空 params 写入 `{}`。
- same cluster same type active task -> 返回已有 task，不比较 params。
- same cluster different type active task -> `-409101`。
- insert 撞 active_task_guard 后同 type -> 返回已有 task。
- insert 撞 active_task_guard 后异 type -> `-409101`。
- 创建入口拒绝没有 registered handler 的 task。
- 创建入口不允许敏感 params。

---

## 9. Acceptance Gates

Before implementation commit:

```bash
./mvnw verify
bun run typecheck
bun run lint
bun run test
bun run build
```

Manual review:

- 确认只新增 2 个 task GET 业务接口。
- 确认没有新增 task 写接口。
- 确认没有新增 DB migration。
- 确认没有新增生产依赖或测试依赖。
- 确认没有新增真实业务 handler。
- 确认 runner 不访问 Kubernetes / ClickHouse / Prometheus。
- 确认 `workerConcurrency` 通过 bounded worker pool 表达真实单实例 handler 并发。
- 确认 timeout sweep 在 worker handler 阻塞期间仍可由后续 poll 周期执行。
- 确认实现期只读取 `docs/design/DataModeling.md` 中的 task 语义相关段落，未主动读取其他 `docs/design/` 文档。
- 确认没有读取或提交 `docs/ai-usage.md`。
- 确认响应 DTO 没有后端生成的展示文案字段。
- 确认 task / step 状态机有穷举测试。
- 确认本阶段没有新增 `(status, deadline)` 索引或 schema migration。
- 确认 orphan `PENDING` / `RUNNING` 均按 Master sealed decision 收口为 terminal 状态。

---

## 10. Next-phase Handoff

后续 phase 接管点：

- 02.03 Kubernetes operation primitives：为后续 business handler 提供 K8s 写原语。
- 后续任务量上升后，增加 `operation_tasks(status, deadline)` 索引 migration，降低 timeout sweep 扫描成本。
- 02.04 cluster create：注册 `CREATE` handler，并通过 TaskCommandService 创建 create task；按真实创建耗时设置 per-task deadline，不直接沿用 `defaultTimeout`。
- 02.05 cluster delete：注册 `DELETE` handler。
- 02.06 credential：注册 `CREDENTIAL_RESET` handler 或复用 task runtime 记录 reset 步骤。
- 02.07 diagnosis：注册 `HEALTH_DIAGNOSIS` handler。
- 02.09 rolling restart：注册 `ROLLING_RESTART` handler。
- 02.10 scale up：注册 `SCALE_OUT` handler。

---

## 11. Current Conclusion

Phase 02.02 只交付任务运行时底座。

它让后续业务 phase 能创建、执行、观察 task，并通过 bounded in-process worker pool 并发执行 handler；本阶段不实现任何具体运维动作。
