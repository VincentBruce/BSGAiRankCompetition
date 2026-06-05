# PHASE 02.07 SPEC - 凭据后端纵切

- Version: `v1.1`
- Status: `implemented`
- Changelog:
  - `v1.1` (2026-06-05, implemented): 落地 credential metadata/audit、view/copy/reset API、Secret read 原语与 SQL-first `CREDENTIAL_RESET` handler；验证 `./mvnw verify` 通过。
  - `v1.0` (2026-06-05, confirmed): 用户确认接受 SQL-first reset 的安全失败策略、OUT_OF_SYNC 人工介入态与本阶段 API 边界，进入实现。
  - `v0.3` (2026-06-05, draft): 补齐 reset 中途失败的 final audit 责任；明确 final audit 由 handler catch / 收口路径写入，不依赖顺序 step 继续执行。
  - `v0.2` (2026-06-05, draft): 按复审意见收紧 reset 状态机、失败审计事务、view/copy 时间字段与 ClickHouse 原语复用；澄清 CONFIG_INJECTION 下 config-template 保存 `secretRead + sha256sum` 表达式，reset 成功路径不重写 ConfigMap。
  - `v0.1` (2026-06-05, draft): 初版草案；定义 credential metadata/audit、view/copy/reset API、Secret read 原语、CREDENTIAL_RESET handler 与敏感数据边界。

## 1. Purpose

交付集群凭据后端闭环：

- 凭据元数据持久化。
- 凭据临时查看与复制。
- 凭据重置任务。
- 凭据审计记录。

本阶段不新增前端，不修改创建/删除核心语义。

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
- `docs/02_04_credential_bootstrap_validation.md`
- `docs/02_06_cluster_delete_backend.md`

不读取 `docs/design/`。

## 3. Scope

### 3.1 In Scope

- 新增凭据表与审计表 migration。
- 新增 credential repository / service / controller / DTO。
- 新增 K8s Secret 指定 key 读取原语。
- 创建集群时写入凭据元数据。
- 临时查看凭据。
- 复制凭据。
- 提交凭据重置任务。
- 实现 `CREDENTIAL_RESET` task handler。
- 实现 credential reset lifecycle reconciler。
- 复用现有 ClickHouse SQL executor / connection target / exception mapper。
- 凭据操作审计。
- 凭据敏感数据防泄漏测试。

### 3.2 Non-goals

- 不实现前端页面。
- 不实现 RBAC、多用户、登录态或真实操作者身份识别。
- 不存储 password 明文、密文、hash、历史密码。
- 不新增 credential history。
- 不新增业务 Secret 创建策略。
- 不修改 02.04 的 CONFIG_INJECTION 初始凭据策略。
- 不新增 ConfigMap 重写、ClickHouse config reload 或 Pod restart 型密码轮换。
- 不修改 cluster create/delete API contract。
- 不做真实 K8s / ClickHouse 集成测试。
- 不处理 `docs/ai-usage.md`。

## 4. Sealed Facts Inlined

### 4.1 Password Storage

- K8s Secret 是唯一 password store。
- DB 只保存 credential ref 与非敏感元数据。
- DB 不保存 password plaintext、ciphertext、hash、history。
- task params、step result、audit、日志、异常、API 错误不得包含 password。

### 4.2 Initial Credential

- 02.04 选择 `CONFIG_INJECTION`。
- 初始 admin password 由 Secret 注入 ClickHouse config-template。
- 不使用 `ALTER USER default` 作为初始凭据方案。

### 4.3 Reset Consistency

重置使用 SQL-first 双写策略。

CONFIG_INJECTION 下，admin 用户来自 ClickHouse config。SQL reset 成功路径不是 02.04 已验证事实；若 ClickHouse 拒绝修改配置用户，本阶段必须安全失败，且不得写 Secret。

SQL reset 成功路径仅在所有副本均接受 SQL 修改 admin password 时成立：

1. 任务内读取旧 password，仅保存在内存。
2. 生成新 password，仅保存在内存。
3. 先用 SQL 将 ClickHouse admin password 改为新 password。
4. SQL 全部成功后才写 K8s Secret。
5. Secret 写失败时，用任务内旧/新 password 尽力 SQL rollback。
6. rollback 成功：任务 `FAILED`，净状态未变。
7. rollback 失败：credential `OUT_OF_SYNC`，任务 `FAILED`，转人工处理。

若 ClickHouse 返回配置用户不可 SQL 修改，任务失败且不写 Secret；此时不进入 `OUT_OF_SYNC`。

### 4.4 Config-template Persistence

02.04 的 ClickHouse config-template 保存 `secretRead + sha256sum` 模板表达式，不保存 password 或固定 password hash。

因此 reset 成功时不需要重写 config-template ConfigMap：

- SQL 修改当前运行态 password。
- Secret 写入新 password。
- 后续 Unit 重启或重新渲染时，config-template 通过同一 Secret 读取新 password 并生成新 hash。

若实现发现当前 config-template 已退化为固定 hash 或无法从 Secret 重新渲染，则本阶段不得继续 reset 成功路径，必须使 task `FAILED` 且 Secret 不变。

## 5. Data Model

### 5.1 `credentials`

新增 migration：`backend/src/main/resources/db/migration/V2__credential_backend.sql`

字段：

| Column | Rule |
| --- | --- |
| `id` | varchar(64), primary key |
| `cluster_id` | varchar(64), not null |
| `username` | varchar(64), not null |
| `secret_namespace` | varchar(128), not null |
| `secret_name` | varchar(128), not null |
| `secret_key` | varchar(64), not null |
| `status` | varchar(32), not null |
| `last_viewed_at` | datetime(3), nullable |
| `last_copied_at` | datetime(3), nullable |
| `last_reset_at` | datetime(3), nullable |
| `created_at` | datetime(3), not null |
| `updated_at` | datetime(3), not null |

Constraints:

- `status` CHECK：`ACTIVE` / `RESETTING` / `OUT_OF_SYNC`
- `cluster_id` unique。
- no physical FK。
- no password-like column。
- no DB default for business columns。

Repository rule:

- 插入 credential 前必须以 `clusters.id` 主键 `SELECT ... FOR UPDATE` 锁父行。
- 父 cluster 不存在或 `deleted_at` 非空时拒绝插入。
- `status` 迁移必须走 credential repository guarded update，不允许直接覆盖。

### 5.2 `credential_audit_logs`

字段：

| Column | Rule |
| --- | --- |
| `id` | varchar(64), primary key |
| `cluster_id` | varchar(64), not null |
| `credential_id` | varchar(64), nullable |
| `action` | varchar(32), not null |
| `result` | varchar(32), not null |
| `actor` | varchar(64), not null |
| `message` | varchar(512), nullable |
| `created_at` | datetime(3), not null |

Constraints:

- `action` CHECK：`VIEW` / `COPY` / `RESET_REQUESTED` / `RESET_SUCCEEDED` / `RESET_FAILED` / `RESET_OUT_OF_SYNC`
- `result` CHECK：`SUCCEEDED` / `FAILED`
- no physical FK。
- no password-like column。
- `message` 必须脱敏。

Actor:

- 本阶段无登录态，统一写 `system-admin`。

## 6. API Contract

所有接口沿用 01.02 的 4 字段响应包装。

### 6.1 Query Credential Metadata

`GET /api/clusters/{clusterId}/credential`

成功 `returnMessage`：

```json
{
  "clusterId": "clu_xxx",
  "username": "admin",
  "status": "ACTIVE",
  "secretRef": {
    "namespace": "clickhouse-demo",
    "name": "demo-credentials",
    "key": "password"
  },
  "lastViewedAt": null,
  "lastCopiedAt": null,
  "lastResetAt": null
}
```

Rules:

- 不返回 password。
- 不返回 Secret data。
- `OUT_OF_SYNC` 必须原样返回。
- metadata GET 只读 DB，不读取 K8s Secret；该接口的 `-404104` 只表示 credential metadata 缺失。

### 6.2 View Credential

`POST /api/clusters/{clusterId}/credential/view`

成功 `returnMessage`：

```json
{
  "clusterId": "clu_xxx",
  "username": "admin",
  "credentialStatus": "ACTIVE",
  "password": "runtime-password"
}
```

Rules:

- 只允许 cluster `RUNNING`。
- 允许 `ACTIVE` credential。
- 不允许存在 active `CREDENTIAL_RESET` task。
- `OUT_OF_SYNC` 不允许查看，返回凭据状态冲突。
- 成功必须更新 `last_viewed_at`。
- 成功必须写 `VIEW/SUCCEEDED` audit。
- 失败必须写 `VIEW/FAILED` audit；失败 audit 不写 password。
- password 只出现在成功 API response body。

### 6.3 Copy Credential

`POST /api/clusters/{clusterId}/credential/copy`

成功 `returnMessage` 与 view 相同。

Rules:

- 后端不操作剪贴板。
- copy 与 view 的差异仅是 audit action。
- 成功必须更新 `last_copied_at`。
- 成功必须写 `COPY/SUCCEEDED` audit。
- 失败必须写 `COPY/FAILED` audit。

### 6.4 Reset Credential

`POST /api/clusters/{clusterId}/credential/reset`

成功 `returnMessage`：

```json
{
  "taskId": "task_xxx",
  "type": "CREDENTIAL_RESET",
  "status": "PENDING"
}
```

Rules:

- 只允许 cluster `RUNNING`。
- 只允许 credential `ACTIVE`。
- 不允许存在 active `CREDENTIAL_RESET` task，除非按 same-type 幂等规则返回已有 reset task。
- 不返回新 password。
- 不把新 password 写入 task params。
- reset 提交阶段不把 credential status 改为 `RESETTING`；handler 在首次 SQL mutation 前执行该迁移。
- 使用 02.02 single-active-task 规则：
  - 同 cluster 已有 active `CREDENTIAL_RESET`：返回已有 task。
  - 同 cluster 已有其他 active task：返回 `-409101`。
- 提交成功必须写 `RESET_REQUESTED/SUCCEEDED` audit。
- 提交失败必须写 `RESET_REQUESTED/FAILED` audit。

### 6.5 List Audit Logs

`GET /api/clusters/{clusterId}/credential/audits`

成功 `returnMessage`：

```json
{
  "items": [
    {
      "id": "audit_xxx",
      "action": "VIEW",
      "result": "SUCCEEDED",
      "actor": "system-admin",
      "message": null,
      "createdAt": "2026-06-05 10:30:00"
    }
  ]
}
```

Rules:

- 按 `created_at desc` 排序。
- 不返回 password、Secret data、SQL、JDBC URL。

## 7. Error Contract

新增业务错误码：

| Code | Name | HTTP | Meaning |
| --- | --- | --- | --- |
| `-404104` | `CREDENTIAL_NOT_FOUND` | 404 | 凭据不存在或 Secret 不可安全读取 |
| `-409105` | `CREDENTIAL_STATE_CONFLICT` | 409 | cluster 或 credential 当前状态不允许该凭据操作 |

复用错误码：

| Code | Use |
| --- | --- |
| `-404101` | cluster 不存在或已删除 |
| `-409101` | active task 冲突 |
| `-502101` | K8s Secret read/apply 失败 |
| `-620` | 未预期内部异常 |

Mapping rules:

- cluster `DELETED` / `deleted_at != null`：`-404101`。
- cluster 非 `RUNNING`：`-409105`。
- credential 不存在：`-404104`。
- credential `OUT_OF_SYNC`：`-409105`。
- view/copy 中 Secret 不存在、key 不存在、ownership mismatch：`-404104`。
- K8s API 调用失败：`-502101`。

## 8. Kubernetes Contract

### 8.1 Secret Read Primitive

新增 adapter 原语：读取 Secret 指定 key。

Input:

- namespace
- name
- key
- expected clusterId

Output:

- decoded value
- Secret resourceVersion 或 observed metadata

Rules:

- 读取前校验 Secret ownership labels：
  - `app.kubernetes.io/managed-by=clickhouse-ops`
  - `clickhouse-ops.upm.io/cluster-id={clusterId}`
- ownership mismatch 按不可安全读取处理，不暴露目标存在性。
- 只返回指定 key。
- 缺 key 按不可安全读取处理。
- result / request `toString()` 必须脱敏。
- adapter 日志不得包含 value、Secret data、base64 data。

### 8.2 Secret Apply Reuse

重置写 Secret 复用 02.03 / 02.04 的 Secret apply 原语。

Rules:

- apply 前仍执行 ownership guard。
- 写入失败不得吞掉异常。
- service 层将失败转入 reset compensation。

## 9. Reset Task Contract

Task type：`CREDENTIAL_RESET`

### 9.1 Task Params

允许字段：

- `clusterId`
- `clusterName`
- `namespace`
- `username`
- `credentialSecretName`
- `credentialSecretKey`
- `replicas`

禁止字段：

- password
- oldPassword
- newPassword
- passwordHash
- JDBC URL with credential
- SQL text containing password

### 9.2 Steps

| Order | Step code | Rule |
| --- | --- | --- |
| 1 | `READ_CURRENT_CREDENTIAL` | 从 Secret 读取旧 password，仅内存持有 |
| 2 | `GENERATE_NEW_CREDENTIAL` | 生成新 password，仅内存持有 |
| 3 | `MARK_CREDENTIAL_RESETTING` | `ACTIVE -> RESETTING` guarded update |
| 4 | `UPDATE_CLICKHOUSE_CREDENTIAL` | 逐副本 SQL 更新 admin password |
| 5 | `UPDATE_CREDENTIAL_SECRET` | SQL 全成功后 apply Secret |
| 6 | `VERIFY_NEW_CREDENTIAL` | 用新 password 逐副本 `SELECT 1` |
| 7 | `WRITE_SUCCESS_AUDIT` | 成功路径写 `RESET_SUCCEEDED/SUCCEEDED` |

Failure final audit 不依赖 step 7；由 §9.8 的 catch / 收口路径负责。

Step result:

- 不写 password。
- 不写 SQL。
- 不写 JDBC URL。
- 允许写脱敏计数：`{"replicasVerified":3}`。

### 9.3 SQL Update

Rules:

- 必须复用现有 `ClickHouseSqlExecutor`、`ClickHouseConnectionTarget`、`ClickHouseExceptionMapper`。
- 不新增第二套 JDBC client。
- 逐副本连接目标派生规则复用 create credential verification：
  - `unitName={clusterName}-clickhouse-{index}`
  - `headlessService={clusterName}-clickhouse-headless-svc`
  - `namespace` 来自 task params
  - JDBC URL 模板来自现有 cluster create properties
  - `username=admin`
- SQL text 只能在 executor 调用栈内生成和使用。
- SQL text 不得进入 task params、step result、audit、日志。
- SQL 异常必须经 01.04 sanitizer。
- 若任一副本 SQL 更新失败：
  - 对已更新副本尝试 rollback。
  - Secret 不写。
  - rollback 全成功：task `FAILED`，credential 仍 `ACTIVE`。
  - rollback 有失败：credential `OUT_OF_SYNC`，task `FAILED`。
- 若 SQL 报告用户不可修改：
  - Secret 不写。
  - credential `RESETTING -> ACTIVE`。
  - task `FAILED`。
  - final audit 按 §9.8 写 `RESET_FAILED/FAILED`。

### 9.4 Secret Update Failure

SQL 全成功后 Secret apply 失败：

1. 使用新 password 连接 ClickHouse。
2. 尝试将 admin password rollback 到旧 password。
3. rollback 全成功：task `FAILED`，credential `ACTIVE`。
4. rollback 有失败：task `FAILED`，credential `OUT_OF_SYNC`。

### 9.5 Verification

Secret apply 成功后：

- 用新 password 对每个 ClickHouse replica 执行 `SELECT 1`。
- 全部成功：task `SUCCEEDED`，credential `ACTIVE`，更新 `last_reset_at`。
- 任一失败：credential `OUT_OF_SYNC`，task `FAILED`。

### 9.6 Credential Status State Machine

Allowed transitions:

| From | To | Trigger |
| --- | --- | --- |
| `ACTIVE` | `RESETTING` | handler 即将执行第一次 SQL mutation |
| `RESETTING` | `ACTIVE` | reset 成功 |
| `RESETTING` | `ACTIVE` | SQL 失败但没有持久化变更，或 rollback 全成功 |
| `RESETTING` | `OUT_OF_SYNC` | rollback 失败、verify 失败、或 orphan reset 收口 |

Forbidden:

- `OUT_OF_SYNC -> ACTIVE` 不在本阶段实现。
- `OUT_OF_SYNC -> RESETTING` 不在本阶段实现。
- controller 不得直接修改 credential status。

`RESETTING` semantics:

- 表示 running password、Secret、后续 config render 三者可能处于过渡态。
- view/copy/reset 必须拒绝。
- 只有 reset handler 或 reset lifecycle reconciler 可以迁移该状态。
- 若进程在 `ACTIVE -> RESETTING` 后、第一次 SQL mutation 前崩溃，reconciler 仍按 `OUT_OF_SYNC` 收口；这是安全优先的保守语义。

### 9.7 Reset Lifecycle Reconciler

新增 credential reset lifecycle reconciler。

Startup order:

- 必须在 02.02 `OrphanTaskReconciler` 之后执行。
- 目标是收口 orphan reset 对 credential status 的影响。

Rules:

- 扫描 `status=RESETTING` 的 credentials。
- 若同 cluster 仍存在 active `CREDENTIAL_RESET` task，不处理。
- 若不存在 active `CREDENTIAL_RESET` task：
  - credential `RESETTING -> OUT_OF_SYNC`。
  - 写 `RESET_OUT_OF_SYNC/FAILED` audit。
  - message 使用脱敏 reason code，例如 `ORPHAN_RESET_RECONCILED`。

### 9.8 Final Audit

Final audit 是 reset handler 的收口责任，不依赖顺序 step 7 继续执行。

Rules:

- 成功路径：
  - `VERIFY_NEW_CREDENTIAL` 成功；
  - credential `RESETTING -> ACTIVE`；
  - 写 `RESET_SUCCEEDED/SUCCEEDED`。
- 安全失败路径：
  - SQL 用户不可修改；
  - SQL 失败且没有持久化变更；
  - SQL 部分成功但 rollback 全成功；
  - Secret apply 失败但 rollback 全成功；
  - 写 `RESET_FAILED/FAILED`。
- 不一致路径：
  - SQL rollback 失败；
  - Secret apply 失败且 rollback 失败；
  - verify 失败；
  - orphan `RESETTING` 收口；
  - credential `OUT_OF_SYNC`；
  - 写 `RESET_OUT_OF_SYNC/FAILED`。
- audit message 只允许脱敏 reason code。
- handler catch / finally 路径必须尽力写 final audit；不得因为 task 中途失败而跳过 final audit。

## 10. Create Flow Extension

创建集群提交成功时，必须写入 credential metadata：

- `cluster_id` 来自新 cluster。
- `username=admin`。
- `secret_namespace` 来自 cluster namespace。
- `secret_name` 来自 02.04_A planner 的 credential Secret name。
- `secret_key=password`。
- `status=ACTIVE`。

Rules:

- credential metadata 与 cluster row 在同一 create command transaction 内写入。
- 不写 password。
- create task failure 不删除 credential metadata；cluster delete 后 credential API 按 cluster 不存在处理。

## 11. Audit Rules

审计必须覆盖：

- view success / failure。
- copy success / failure。
- reset requested success / failure。
- reset final success / failure / out-of-sync。

审计禁止：

- password。
- Secret data。
- SQL。
- JDBC URL。
- kubeconfig。
- token。

失败 audit message：

- 只写脱敏 reason code 或通用描述。
- 不写 exception stack。

Transaction:

- 成功 audit 可与业务状态更新同事务提交。
- 失败 audit 必须在失败事务之外提交，或使用独立事务语义。
- 不得因业务操作抛异常而丢失失败 audit。

## 12. Tests

### 12.1 Migration / Repository

- schema 不含 password-like column。
- status / action / result CHECK 生效。
- cluster_id unique 生效。
- 无 physical FK。
- 插入 credential 前锁父 cluster。
- 父 cluster 不存在或 deleted 时拒绝插入。

### 12.2 API Contract

- metadata 不返回 password。
- view success 返回 password 且写 audit。
- view success 更新 `last_viewed_at`。
- copy success 返回 password 且写 audit。
- copy success 更新 `last_copied_at`。
- audit list 不返回 password。
- non-RUNNING cluster 返回 `-409105`。
- missing credential 返回 `-404104`。
- OUT_OF_SYNC credential 禁止 view/copy/reset。
- active reset task 存在时禁止 view/copy。
- reset endpoint 返回 task，不返回 password。
- active same-type reset 返回已有 task。
- active different-type task 返回 `-409101`。

### 12.3 K8s Adapter

- Secret ownership match 时读取指定 key。
- ownership mismatch 不返回 Secret data。
- key missing 不返回 Secret data。
- adapter result / exception / `toString()` 不含 value。
- K8s API failure 映射 `-502101`。

### 12.4 Reset Handler

- SQL 全成功 + Secret apply 成功 + verify 成功：task `SUCCEEDED`。
- reset 成功写 `RESET_SUCCEEDED/SUCCEEDED` final audit。
- handler 首次 SQL mutation 前执行 `ACTIVE -> RESETTING`。
- SQL 第一副本失败：Secret 不写，task `FAILED`，credential `ACTIVE`。
- SQL 部分成功后失败 + rollback 成功：Secret 不写，credential `ACTIVE`。
- SQL 部分成功后失败 + rollback 失败：credential `OUT_OF_SYNC`。
- Secret apply 失败 + rollback 成功：credential `ACTIVE`。
- Secret apply 失败 + rollback 失败：credential `OUT_OF_SYNC`。
- verify 失败：credential `OUT_OF_SYNC`。
- SQL 用户不可修改：Secret 不写，credential `ACTIVE`，task `FAILED`。
- SQL / Secret apply 失败且最终 credential 为 `ACTIVE` 时写 `RESET_FAILED/FAILED` final audit。
- rollback / verify / orphan 导致 credential `OUT_OF_SYNC` 时写 `RESET_OUT_OF_SYNC/FAILED` final audit。
- reset lifecycle reconciler 将无 active reset task 的 `RESETTING` 收口为 `OUT_OF_SYNC`。
- reset 成功路径不 apply config-template ConfigMap。
- task params / step result / audit / logs 不含旧 password 或新 password。

### 12.5 Sensitive Data

测试必须覆盖 staged code paths 中以下敏感数据不进入持久化输出：

- password plaintext。
- base64 Secret data。
- SQL text containing password。
- JDBC URL containing credential。
- raw external exception message containing credential。

## 13. Acceptance Gates

- `./mvnw verify` 通过。
- 新增 migration 可 replay。
- API wrapper contract 不变。
- OpenAPI 端点仍可用。
- staged diff 无真实敏感信息。
- `docs/02_07_credential_backend.md` 状态更新为 `implemented` 只能在实现完成后执行。

## 14. Next-phase Handoff

- 诊断 phase 可读取 credential metadata，但不得读取 password。
- 监控 phase 不依赖 credential password。
- 滚动重启 / 扩容如需 ClickHouse SQL，必须通过受控 credential read 原语读取 Secret，不得新增 password store。
- 若真实环境证明 CONFIG_INJECTION admin 不支持 SQL reset，本阶段 reset 会安全失败且不写 Secret；后续可新增配置重载或重启型 reset phase。
- `OUT_OF_SYNC` 是人工介入态，本阶段无程序化退出路径。
- `OUT_OF_SYNC` 人工恢复可通过 Kubernetes 权限读取 Secret 并核对 ClickHouse 实际密码；不得通过本系统 API 绕过该状态读取 password。

## 15. Current Conclusion

`implemented`。

本阶段交付 credential metadata/audit、view/copy/reset API、Secret read 原语与 `CREDENTIAL_RESET` handler。

已确认的关键取舍：

- SQL-first reset 是“可成功则闭环、不可 SQL 修改则安全失败”的策略。
- `OUT_OF_SYNC` 是人工介入态，本阶段不允许 view/copy/reset，也不提供程序化退出路径。
- API 只服务后续前端凭据按钮，不额外增加无意义实体。
