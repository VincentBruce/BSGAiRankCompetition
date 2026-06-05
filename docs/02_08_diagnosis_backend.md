# PHASE 02.08 SPEC - 诊断后端纵切

- Version: `v1.2`
- Status: `implemented`
- Changelog:
  - `v1.2` (2026-06-06, implemented): 回写实现后的文档同步项：说明 diagnosis reconciler 30s 周期性兜底、`status` / `verdict` 双向不变量，以及列表在 finalize 前 `itemCounts=0/0/0`。
  - `v1.1` (2026-06-06, implemented): 完成诊断后端纵切，实现 V3 diagnosis 表、提交/历史列表/详情查询 API、`HEALTH_DIAGNOSIS` handler、6 个固定检查项与 diagnosis lifecycle reconciler，并通过 `./mvnw verify`。
  - `v1.0` (2026-06-05, confirmed): 用户确认诊断后端纵切作为单个完整 phase 实现，锁定任务化诊断、V3 诊断表、6 个固定检查项、错误语义与验收范围。
  - `v0.3` (2026-06-05, draft): 明确 credential 前置失败分支使用 `COLLECTION_FAILED` source，并统一 reconciler 终态迁移写 `finished_at`。
  - `v0.2` (2026-06-05, draft): 收紧诊断提交幂等键、credential RESETTING 判定、run 时间字段、verdict 聚合来源、Keeper 固定 3 与测试口径。
  - `v0.1` (2026-06-05, draft): 初版草案；定义诊断提交、异步 `HEALTH_DIAGNOSIS` handler、诊断结果持久化、历史/详情查询与四层诊断最小闭环。

## 1. Purpose

交付健康诊断后端纵切。

本阶段完成后，后端必须支持：

- 提交集群诊断任务。
- 查询集群诊断历史。
- 查询诊断详情与每项证据。
- 以 `PASS` / `WARN` / `FAIL` 输出诊断 verdict。
- 将 K8s、ClickHouse、Keeper、Prometheus 四层最小检查结果落库。

本阶段不交付前端页面，不交付监控图表，不执行自动修复。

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
- `docs/02_06_cluster_delete_backend.md`
- `docs/02_07_credential_backend.md`

不读取 `docs/design/`。

## 3. Scope

### 3.1 In Scope

- 新增 diagnosis run / item migration。
- 新增 diagnosis model / repository。
- 新增 diagnosis controller / service / DTO。
- 新增 `POST /api/clusters/{clusterId}/diagnoses`。
- 新增 `GET /api/clusters/{clusterId}/diagnoses`。
- 新增 `GET /api/diagnoses/{diagnosisId}`。
- 注册 `OperationTaskType.HEALTH_DIAGNOSIS` production handler。
- 实现四层最小诊断检查。
- 实现 diagnosis lifecycle reconciler。
- 补齐 API / service / repository / handler contract tests。

### 3.2 Non-goals

- 不实现前端页面。
- 不实现监控面板、曲线、区间查询或指标聚合。
- 不实现 rolling restart / scale-up 前置 gate。
- 不实现自动修复。
- 不写 K8s 资源。
- 不写 ClickHouse 数据表。
- 不创建或删除临时 ClickHouse 表。
- 不新增生产依赖。
- 不新增测试依赖。
- 不访问真实 Kubernetes / ClickHouse / Prometheus。
- 不新增 diagnosis retry / cancel API。
- 不处理 `docs/ai-usage.md`。

## 4. Design Decisions

### 4.1 Backend-only

Phase 02 全部为后端接口阶段。02.08 只交付诊断后端能力。

### 4.2 Diagnosis Is Task-backed

诊断必须通过 02.02 task runtime 执行。

Rules:

- REST 提交接口只创建 `HEALTH_DIAGNOSIS` task。
- 诊断执行在 task handler 中完成。
- 不实现同步长请求诊断。
- 不绕过 `TaskCommandService` 直接插入 task。

### 4.3 Diagnosis Result Is Not Task Step

`operation_task_steps` 是执行轨迹，不是用户可读诊断证据。

本阶段新增独立诊断表：

- `diagnosis_runs`：一次诊断运行。
- `diagnosis_items`：每个检查项 verdict 与证据。

task step 只记录执行阶段；diagnosis item 记录业务检查结果。

### 4.4 No Display Copy

API 不返回 `label`、`displayName`、`displayText`、中文展示文案。

后端只返回稳定机器码：

- `status`
- `verdict`
- `layer`
- `checkKey`
- `reasonCode`
- `source`

### 4.5 Sensitive Boundary

诊断可能读取 credential Secret 以连接 ClickHouse。

禁止把以下内容写入 DB、API response、task params、step result、audit、failureReason、日志：

- password
- Secret data
- JDBC credential
- full JDBC URL
- SQL text containing credential
- kubeconfig
- token
- raw external exception stack

## 5. Data Model

新增 migration：`backend/src/main/resources/db/migration/V3__diagnosis_backend.sql`

### 5.1 `diagnosis_runs`

| Column | Rule |
| --- | --- |
| `id` | varchar(64), primary key |
| `cluster_id` | varchar(64), not null |
| `task_id` | varchar(64), not null |
| `status` | varchar(32), not null |
| `verdict` | varchar(16), nullable |
| `summary_json` | json, nullable |
| `started_at` | datetime(3), nullable |
| `finished_at` | datetime(3), nullable |
| `created_at` | datetime(3), not null |
| `updated_at` | datetime(3), not null |

Constraints:

- `status` CHECK：`PENDING` / `RUNNING` / `SUCCEEDED` / `FAILED` / `TIMEOUT`
- `verdict` CHECK：`PASS` / `WARN` / `FAIL`
- `status` / `verdict` CHECK：`status=SUCCEEDED` 时 `verdict` 必须非空；`status<>SUCCEEDED` 时 `verdict` 必须为空。
- `task_id` unique。
- index：`(cluster_id, created_at)`。
- no physical FK。
- no DB default for business columns。

Rules:

- `verdict` 仅在 `status=SUCCEEDED` 时非空；所有非 `SUCCEEDED` 状态必须保持 `verdict=null`。
- `summary_json` 只保存计数与 reason summary，不保存 raw external response。
- 插入 run 前必须以 `clusters.id` 主键 `SELECT ... FOR UPDATE` 锁父行。
- 父 cluster 不存在或 `deleted_at` 非空时拒绝提交新诊断。

### 5.2 `diagnosis_items`

| Column | Rule |
| --- | --- |
| `id` | varchar(64), primary key |
| `diagnosis_id` | varchar(64), not null |
| `seq` | int, not null |
| `layer` | varchar(32), not null |
| `check_key` | varchar(64), not null |
| `status` | varchar(16), not null |
| `source` | varchar(32), not null |
| `reason_code` | varchar(64), nullable |
| `evidence_json` | json, nullable |
| `created_at` | datetime(3), not null |

Constraints:

- `layer` CHECK：`KUBERNETES` / `CLICKHOUSE` / `KEEPER` / `PROMETHEUS`
- `status` CHECK：`PASS` / `WARN` / `FAIL`
- `source` CHECK：`KUBERNETES` / `CLICKHOUSE_SQL` / `CLICKHOUSE_SYSTEM_TABLE` / `PROMETHEUS` / `COLLECTION_FAILED` / `NO_DATA`
- unique key：`(diagnosis_id, check_key)`。
- index：`(diagnosis_id, seq)`。
- no physical FK。

Rules:

- `evidence_json` 必须是脱敏后的结构化摘要。
- 不保存完整 K8s object、完整 Prometheus response、完整 ClickHouse row dump。
- 不保存 SQL text。

## 6. API Contract

所有接口沿用 01.02 统一响应包装。

### 6.1 Submit Diagnosis

`POST /api/clusters/{clusterId}/diagnoses`

成功 `returnMessage`：

```json
{
  "diagnosisId": "diag_xxx",
  "taskId": "task_xxx",
  "status": "PENDING"
}
```

Rules:

- 只允许 cluster `RUNNING`。
- cluster 不存在或已删除：`-404101`。
- cluster 非 `RUNNING`：`-409106`。
- 同 cluster 已有 active `HEALTH_DIAGNOSIS` task：返回已有 diagnosis run。
- 同 cluster 已有其他 active task：返回 `-409101`。
- 不访问 K8s / ClickHouse / Prometheus。
- 不读取 credential Secret。

Submission flow:

1. 生成 `diagnosisId`。
2. 构造 task params，包含 `diagnosisId`、`clusterId`、`clusterName`、`namespace`、`clickHouseReplicas`、`keeperReplicas`。
3. 调用 `TaskCommandService.createTask(... HEALTH_DIAGNOSIS ...)`。
4. 以返回 task 的 `task_id` 查询 `diagnosis_runs`。
5. 若 run 已存在，返回该 run；本次生成的 `diagnosisId` 丢弃。
6. 若 run 不存在，以返回 task 的 `params.diagnosisId` 作为权威 diagnosis id，在同一事务中插入 `diagnosis_runs`。

Idempotency:

- 幂等键是 `diagnosis_runs.task_id`。
- `TaskCommandService.createTask` 不返回“是否新建”标志，实现不得基于返回值猜测分支。
- 命中已有 active `HEALTH_DIAGNOSIS` task 时，必须以已有 task params / 已有 run 为准。
- MySQL 下 `TaskCommandService` 处理 active guard collision 后外层事务仍可继续；本阶段允许 createTask 返回后在同一事务插入 run。

### 6.2 List Cluster Diagnoses

`GET /api/clusters/{clusterId}/diagnoses`

Query:

- `page`: 非必填 int，默认 `1`，最小 `1`。
- `size`: 非必填 int，默认 `20`，范围 `1..100`。

成功 `returnMessage`：

```json
{
  "items": [
    {
      "id": "diag_xxx",
      "clusterId": "cluster_xxx",
      "taskId": "task_xxx",
      "status": "SUCCEEDED",
      "verdict": "WARN",
      "itemCounts": {
        "pass": 4,
        "warn": 1,
        "fail": 0
      },
      "startedAt": "2026-06-05 10:30:00",
      "finishedAt": "2026-06-05 10:30:03",
      "createdAt": "2026-06-05 10:29:59"
    }
  ],
  "page": 1,
  "size": 20,
  "total": 1
}
```

Rules:

- 默认按 `createdAt desc, id desc` 排序。
- 不返回 item 明细。
- 不返回 task params。
- 列表为避免 N+1 不加载 item 明细；run finalize 前 `summary_json` 为空时，`itemCounts` 返回 `0/0/0`。
- cluster 不存在或已删除：`-404101`。
- list 是活动 cluster 视图，已删除 cluster 返回 `-404101`。

### 6.3 Get Diagnosis Detail

`GET /api/diagnoses/{diagnosisId}`

成功 `returnMessage`：

```json
{
  "id": "diag_xxx",
  "clusterId": "cluster_xxx",
  "taskId": "task_xxx",
  "status": "SUCCEEDED",
  "verdict": "WARN",
  "summary": {
    "pass": 4,
    "warn": 1,
    "fail": 0
  },
  "items": [
    {
      "seq": 1,
      "layer": "KUBERNETES",
      "checkKey": "K8S_UNITSET_READY",
      "status": "PASS",
      "source": "KUBERNETES",
      "reasonCode": null,
      "evidence": {
        "expectedClickHouseUnits": 2,
        "readyClickHouseUnits": 2
      }
    }
  ],
  "startedAt": "2026-06-05 10:30:00",
  "finishedAt": "2026-06-05 10:30:03",
  "createdAt": "2026-06-05 10:29:59"
}
```

Rules:

- diagnosis 不存在：`-404105`。
- item 按 `seq asc` 排序。
- detail 是历史记录视图，可返回已删除 cluster 的历史 diagnosis detail。
- 不返回 password、Secret data、SQL、JDBC URL、raw external response。

## 7. Error Contract

新增业务错误码：

| Code | Name | HTTP | Meaning |
| --- | --- | --- | --- |
| `-404105` | `DIAGNOSIS_NOT_FOUND` | 404 | 诊断记录不存在 |
| `-409106` | `CLUSTER_DIAGNOSIS_STATE_CONFLICT` | 409 | 当前集群状态不允许诊断 |

复用错误码：

| Code | Use |
| --- | --- |
| `-404101` | cluster 不存在或已删除 |
| `-409101` | active task 冲突 |
| `-620` | 未预期内部异常 |

External call failures:

- 不在提交 API 同步返回 `-502101`。
- task handler 内的 K8s / ClickHouse / Prometheus 失败必须转为 diagnosis item `WARN` 或 `FAIL`。
- 只有未预期 Java 内部异常才使 task `FAILED`。

## 8. Diagnosis Checks

### 8.1 Check Set

本阶段固定 6 个检查项：

| Seq | Layer | Check key | Source |
| --- | --- | --- | --- |
| 1 | `KUBERNETES` | `K8S_UNITSET_READY` | `KUBERNETES` |
| 2 | `KUBERNETES` | `K8S_POD_READY` | `KUBERNETES` |
| 3 | `CLICKHOUSE` | `CLICKHOUSE_LOGIN` | `CLICKHOUSE_SQL` |
| 4 | `CLICKHOUSE` | `CLICKHOUSE_REPLICA_STATUS` | `CLICKHOUSE_SYSTEM_TABLE` |
| 5 | `KEEPER` | `KEEPER_UNITSET_READY` | `KUBERNETES` |
| 6 | `PROMETHEUS` | `PROMETHEUS_AVAILABLE` | `PROMETHEUS` |

禁止本阶段临时增加其他检查项。

### 8.2 K8s Checks

Reuse:

- 复用 02.01 `KubernetesAdapter.readResources(...)` / `readReadiness(...)`。
- 不新增 K8s 写方法。

Rules:

- `K8S_UNITSET_READY`：
  - ClickHouse UnitSet 期望数与 ready 数均可读且全部 ready：`PASS`。
  - 存在未 ready UnitSet：`FAIL`。
  - K8s 读取失败或 status 不可读：`FAIL`，source=`COLLECTION_FAILED`。
- `K8S_POD_READY`：
  - ClickHouse Pods 全部 ready：`PASS`。
  - 任一 Pod not ready：`FAIL`。
  - Pod 列表为空或归属不可判定：`WARN`，source=`NO_DATA`。
- `KEEPER_UNITSET_READY`：
  - Keeper 期望副本固定为 3。
  - `keeperReplicas != 3` 是数据不变量破坏，输出 `FAIL`，reasonCode=`KEEPER_EXPECTED_REPLICA_INVALID`。
  - Keeper ready units = expected keeper replicas：`PASS`。
  - Keeper 未 ready：`FAIL`。
  - K8s 读取失败或 status 不可读：`FAIL`，source=`COLLECTION_FAILED`。

Evidence examples:

```json
{
  "expectedClickHouseUnits": 2,
  "readyClickHouseUnits": 2,
  "expectedKeeperUnits": 3,
  "readyKeeperUnits": 3
}
```

### 8.3 ClickHouse Checks

Credential:

- 通过 02.07 credential metadata 和 K8s Secret read 原语读取 admin password。
- password 只允许存在于 handler 内存。
- credential 缺失、Secret 不可读、credential `OUT_OF_SYNC`：`CLICKHOUSE_LOGIN=FAIL`，source=`COLLECTION_FAILED`。
- credential `RESETTING`：`CLICKHOUSE_LOGIN=WARN`，source=`COLLECTION_FAILED`，reasonCode=`CREDENTIAL_RESET_IN_PROGRESS`，不读取 Secret，不执行 ClickHouse SQL。

Connection targets:

- 复用 02.04/02.07 的 ClickHouse connection target 派生规则。
- 每个 replica 都必须检查。
- 不新增第二套 JDBC client。

Checks:

- `CLICKHOUSE_LOGIN`：
  - 每个 replica 执行 `SELECT 1` 成功：`PASS`。
  - 任一 replica 登录或查询失败：`FAIL`。
- `CLICKHOUSE_REPLICA_STATUS`：
  - 每个 replica 执行：

```sql
SELECT count() AS unhealthy
FROM system.replicas
WHERE is_readonly = 1 OR is_session_expired = 1
```

  - `unhealthy=0`：`PASS`。
  - `unhealthy>0`：`FAIL`。
  - 查询失败但 login 已成功：`WARN`。

SQL rules:

- SQL text 不进入 DB、API response、task params、step result、failureReason 或日志。
- ClickHouse 外部异常必须经 01.04 sanitizer。

### 8.4 Prometheus Check

`PROMETHEUS_AVAILABLE` only checks Prometheus endpoint availability.

Query:

```text
up
```

Rules:

- query 成功、body `status=success` 且 `data.result` 非空：`PASS`。
- query 成功但 `data.result` 为空：`WARN`，source=`NO_DATA`。
- Prometheus 未配置、超时、连接失败、响应不可解析：`WARN`，source=`COLLECTION_FAILED`。
- Prometheus failure 不得使 task `FAILED`。
- 本阶段不判断 ClickHouse target scrape health。
- 本阶段不写具体业务 PromQL。

### 8.5 Overall Verdict

仅当 task handler 完整执行并写完所有 items 时，diagnosis run `status=SUCCEEDED`。

Verdict aggregation:

- 必须存在本阶段固定的 6 个 check items。
- FINALIZE 与 lifecycle reconciler 都必须从已落库 `diagnosis_items` 聚合 verdict，不得使用 handler 内存临时结果作为唯一来源。
- 任一 item `FAIL` → run `verdict=FAIL`。
- 否则任一 item `WARN` → run `verdict=WARN`。
- 否则 run `verdict=PASS`。

若 task `FAILED` 或 `TIMEOUT`：

- run `status=FAILED` 或 `TIMEOUT`。
- run `verdict=null`。
- 已写入 items 保留。

## 9. Task Contract

Task type：`HEALTH_DIAGNOSIS`

### 9.1 Task Params

允许字段：

- `diagnosisId`
- `clusterId`
- `clusterName`
- `namespace`
- `clickHouseReplicas`
- `keeperReplicas`

禁止字段：

- password
- Secret data
- JDBC credential
- full JDBC URL
- SQL text
- raw K8s object
- raw Prometheus response

### 9.2 Steps

| Order | Step code | Rule |
| --- | --- | --- |
| 1 | `MARK_DIAGNOSIS_RUNNING` | run `PENDING -> RUNNING`，写 `started_at` |
| 2 | `CHECK_KUBERNETES` | 写 K8s / Keeper items |
| 3 | `CHECK_CLICKHOUSE` | 写 ClickHouse items |
| 4 | `CHECK_PROMETHEUS` | 写 Prometheus item |
| 5 | `FINALIZE_DIAGNOSIS` | 从已落库 items 聚合 verdict，run `RUNNING -> SUCCEEDED`，写 `finished_at` |

Step result:

- 只写脱敏计数与 check keys。
- 不写 password、SQL、JDBC URL、raw external response。

### 9.3 Handler Failure

Expected external failures:

- 写 diagnosis item `WARN` 或 `FAIL`。
- handler 继续执行剩余 checks。

Unexpected internal failures:

- task `FAILED`。
- diagnosis run `FAILED`，写 `finished_at`。
- `verdict=null`。
- 已写入 items 保留。
- failure reason 必须脱敏。

Task timeout:

- task `TIMEOUT`。
- diagnosis run `TIMEOUT`，写 `finished_at`。
- `verdict=null`。
- 已写入 items 保留。

## 10. Diagnosis Lifecycle Reconciler

新增 diagnosis lifecycle reconciler。

Startup order:

- 必须在 02.02 `OrphanTaskReconciler` 之后执行。

Cadence:

- 除 startup 执行外，还必须通过 `TaskRuntimeStartupGate` 闸控做 30s 周期性兜底 reconcile；startup gate 未完成时跳过。

Rules:

- 扫描 `diagnosis_runs.status in (PENDING, RUNNING)`。
- 若对应 task 仍 active，不处理。
- 若 task `SUCCEEDED` 但 run 未 finalize，且 6 个固定 items 均存在，按现有 items 聚合 verdict 并置 `SUCCEEDED`，写 `finished_at`。
- 若 task `SUCCEEDED` 但 items 不完整，run 置 `FAILED`，`verdict=null`，写 `finished_at`，summary reason=`DIAGNOSIS_ITEMS_INCOMPLETE`。
- 若 task `FAILED`，run 置 `FAILED`，`verdict=null`，写 `finished_at`。
- 若 task `TIMEOUT`，run 置 `TIMEOUT`，`verdict=null`，写 `finished_at`。
- 若 task 缺失，run 置 `FAILED`，`verdict=null`，写 `finished_at`，summary reason=`TASK_MISSING`。

## 11. Module Boundaries

Production packages:

- `controller`: `DiagnosisController`
- `dto.diagnosis`: diagnosis request/response DTOs
- `model.diagnosis`: run/item enums and records
- `repository.diagnosis`: run/item repositories
- `service.diagnosis`: command/read service, handler, reconciler, check evaluators

Rules:

- controller 不直接调用 repository、K8s、ClickHouse、Prometheus。
- check evaluator 只返回 item result，不写 API response。
- repository 必须使用 `RepositorySensitiveDataGuard` 检查 JSON payload。
- 不改 02.01 cluster read API contract。
- 不改 02.02 task API contract。
- 不改 02.07 credential API contract。

## 12. Tests

### 12.1 Migration / Repository

- V1、V2、V3 migration replay 通过。
- `diagnosis_runs.task_id` unique 生效。
- enum CHECK 生效。
- no physical FK。
- parent cluster lock 存在。
- `evidence_json` / `summary_json` 敏感信息 guard 生效。

### 12.2 API Contract

- submit diagnosis for RUNNING cluster returns `diagnosisId` + `taskId`。
- non-RUNNING cluster returns `-409106`。
- missing/deleted cluster returns `-404101`。
- same active `HEALTH_DIAGNOSIS` returns existing run。
- different active task returns `-409101`。
- list pagination and order correct。
- detail missing returns `-404105`。
- responses contain no display labels。
- responses contain no password、Secret data、SQL、JDBC URL。

### 12.3 Handler Contract

- all PASS items → run `SUCCEEDED/PASS`。
- WARN only → run `SUCCEEDED/WARN`。
- any FAIL → run `SUCCEEDED/FAIL`。
- K8s read failure writes item `FAIL` and task continues。
- ClickHouse login failure writes `CLICKHOUSE_LOGIN=FAIL` and task continues。
- ClickHouse replica query failure after login writes `WARN`。
- Prometheus unavailable writes `WARN` and task continues。
- unexpected internal failure marks run `FAILED`。
- timeout marks run `TIMEOUT`。
- partial items remain after failure/timeout。

### 12.4 Sensitive Data

Tests must prove the following never enter persisted output:

- password plaintext。
- Secret data。
- JDBC credential。
- full JDBC URL。
- SQL text。
- raw external exception stack。
- raw Prometheus response。

### 12.5 Mapping Tests

- Verdict aggregation uses exhaustive parameterized tests over item statuses × task terminal statuses.
- Verdict aggregation input space is finite; exhaustive table tests are the required gate for this phase.
- Do not add property-based or mutation testing dependencies solely for verdict aggregation.

## 13. Acceptance Gates

- `./mvnw verify` 通过。
- OpenAPI endpoint generation still works。
- API wrapper contract unchanged。
- staged diff 无真实敏感信息。
- `docs/02_08_diagnosis_backend.md` 状态更新为 `implemented` 只能在实现完成后执行。

## 14. Next-phase Handoff

- 02.09 monitoring 可复用 Prometheus adapter，但不得复用 diagnosis item 作为 time-series 数据源。
- rolling restart / scale-up 可在后续 phase 读取最近 diagnosis verdict，但本阶段不把 diagnosis 作为强制 gate。
- 诊断检查项如需扩展，后续 phase 必须新增 check key，不得重写本阶段已落库 check key 含义。
- AI usage 文档仍留到项目末尾集中补。

## 15. Current Conclusion

`implemented`。

本阶段已作为单个完整 phase 实现：范围是后端诊断任务闭环，不包含监控图表、高风险写操作或自动修复。

已确认的关键边界：

- 诊断通过 `HEALTH_DIAGNOSIS` task 异步执行。
- 诊断结果使用 V3 `diagnosis_runs` / `diagnosis_items` 独立持久化。
- 本阶段只实现 6 个固定 check keys，不临时扩展检查项。
- 外部系统失败转为 diagnosis item `WARN` / `FAIL`，不让提交 API 同步返回外部错误。
