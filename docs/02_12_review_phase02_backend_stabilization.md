# PHASE 02.12 SPEC - Phase 02 后端整体稳定化走查

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_01_architecture_foundation.md`
  - `docs/01_02_backend_contract_foundation.md`
  - `docs/01_03_persistence_foundation.md`
  - `docs/01_04_external_contract_foundation.md`
  - `docs/01_06_backend_package_organization.md`
  - `docs/02_01_cluster_read_model.md`
  - `docs/02_02_task_runtime_foundation.md`
  - `docs/02_03_kubernetes_resource_lifecycle_contract.md`
  - `docs/02_04_credential_bootstrap_validation.md`
  - `docs/02_04_a_cluster_create_planning_contract.md`
  - `docs/02_04_b_cluster_create_execution_contract.md`
  - `docs/02_05_review_cluster_create_stabilization.md`
  - `docs/02_06_cluster_delete_backend.md`
  - `docs/02_07_credential_backend.md`
  - `docs/02_08_diagnosis_backend.md`
  - `docs/02_09_monitoring_backend.md`
  - `docs/02_10_rolling_restart_backend.md`
  - `docs/02_11_scale_up_backend.md`
- Changelog:
  - `v1.1` (2026-06-06, implemented): 完成 Phase 02 后端整体 review / stabilization；补强 private key / AES key / JDBC credential 敏感标记在外部异常脱敏、task failure reason 与 repository guard 中的覆盖，确认 P0 / P1 清零并通过默认门禁、staged diff 与敏感词扫描。
  - `v1.0` (2026-06-06, confirmed): 定稿 Phase 02 后端整体稳定化走查规格；作为 02.01 - 02.11 全量实现后的 review / stabilization 执行入口。
  - `v0.2` (2026-06-06, draft): 修正 `-502101` 为 Kubernetes 资源读取失败口径，补充 monitoring 外部采集失败审查点、01.01 溯源依赖与 task handler 注册完备性检查。
  - `v0.1` (2026-06-06, draft): 初版草案；定义 Phase 02 后端功能完成后的整体代码走查、跨功能稳定化修复、默认门禁与收口规则。

## 1. Purpose

Phase 02.12 的目标是对 Phase 02 已交付后端能力做一次整体稳定化走查。

本阶段是 runbook 型 review spec：它定义审查步骤、修复边界、验收门禁与输出要求，不定义新产品能力。

本阶段完成后，必须确认：

- 02.01 - 02.11 实现仍符合各自 phase spec。
- Phase 02 后端 API、task runtime、DB、K8s、ClickHouse、Prometheus、credential、diagnosis、monitoring、restart、scale-up 之间没有冲突。
- 敏感信息边界仍成立。
- 默认门禁通过。
- P0 / P1 问题已修复；无法在本阶段修复的 P0 / P1 已明确阻断并上报用户。

## 2. Preconditions

进入 `confirmed` 前必须满足：

- 02.01 - 02.11 均为 `implemented`。
- 02.01 - 02.11 已合并到 `main`。
- 当前工作树中 `docs/ai-usage.md` 不进入本阶段提交。

当前 `draft` 只允许编辑本文档，不允许执行 review 修复。

## 3. Scope

### 3.1 In Scope

- Cluster read APIs。
- Task center APIs 与 task runtime。
- Kubernetes read / write adapter。
- Cluster create / delete。
- Credential view / copy / reset / audit。
- Diagnosis APIs 与 `HEALTH_DIAGNOSIS` handler。
- Monitoring summary / series APIs。
- Rolling restart。
- Scale-up `2 -> 3`。
- MySQL migrations / repositories。
- External exception mapping / sanitization。
- API response / error code / tid contract。
- Typed properties。
- Contract tests。
- Package boundary / dependency boundary。
- Staged diff 与敏感信息扫描。

### 3.2 Non-goals

- 不新增产品能力。
- 不新增 REST API。
- 不新增前端页面。
- 不新增 DB table。
- 不新增 migration，除非修复 P0 / P1 且不改变业务范围。
- 不新增生产依赖。
- 不新增测试依赖，除非修复 P0 / P1 且现有测试能力无法覆盖。
- 不实现 force delete、retry/cancel/pause/resume、缩容、告警、备份恢复、多租户、权限控制。
- 不访问真实 Kubernetes / ClickHouse / Prometheus。
- 不修改 `docs/reference/`。
- 不读取 `docs/design/`，除非代码与 phase specs 出现无法解释的冲突；若需要读取，必须先说明原因。
- 不处理 `docs/ai-usage.md`。
- 不交付独立 review report 文件。

## 4. Severity

### 4.1 P0

必须立即修复或阻断本阶段：

- 违反 sealed decision。
- 泄露或持久化 password、Secret data、AES key、JDBC credential、SQL text、kubeconfig、token、exception stack。
- 默认门禁失败。
- API 统一响应契约破坏。
- Migration 不可重放。
- 自动化测试访问真实外部环境。
- task active guard / lifecycle 收口失效，导致同 cluster 多 active task 或 terminal task 挂 active step。
- 创建、删除、凭据、诊断、重启、扩容任一核心 happy path 无法按已实现 spec 完成。
- 已实现 spec 状态与代码明显不一致。

### 4.2 P1

必须在本阶段修复：

- 代码与 02.01 - 02.11 phase spec 不一致。
- API 错误码、HTTP status、returnMessage shape 漂移。
- handler step 顺序、failure reason、timeout、orphan 收口不符合契约。
- external adapter timeout / failure mapping / fallback 不可执行。
- repository guard、schema CHECK、JSON 类型保真、敏感信息 guard 缺测试。
- credential reset / view / copy / audit 任一失败路径缺闭环。
- diagnosis / monitoring / scale-up 复用 ClickHouse / Secret 时泄漏敏感信息或绕过统一执行入口。
- rolling restart / scale-up 执行了未授权的隐式 Pod restart、rollback、cleanup 或新业务动作。
- 契约测试缺失导致关键边界未锁定。

### 4.3 P2

可在本阶段修复；若不修，必须在最终回复中记录：

- 命名、package、重复代码、测试可读性问题。
- 小范围文档与实现措辞不同步。
- 不影响当前行为的性能或维护性问题。
- 后续真实环境 smoke test 才能确认的风险。

### 4.4 P3

仅记录：

- 纯风格偏好。
- 可延后到前端或 AI usage 收尾的事项。
- 不影响当前 backend contract 的优化建议。

## 5. Review Dimensions

### 5.1 Phase Status And Scope

必须检查：

- 02.01 - 02.11 均为 `implemented`。
- 已实现 phase specs changelog 描述与代码能力一致。
- 未新增 spec 外业务能力。
- 未提交 `docs/ai-usage.md`。
- 未修改 `docs/reference/`。

### 5.2 API Contract

必须检查：

- 所有 API 使用 01.02 统一响应包装。
- `returnMessage` 保持 JSON 类型保真。
- 不返回后端中文 label / display text。
- `tid` 与 response/header 一致。
- OpenAPI 端点仍可用。
- 业务错误码唯一、负数、语义未漂移。
- `-409101` active task conflict、`-502101` Kubernetes 资源读取失败、`-620` internal error 使用边界清楚。
- 404/409/502/500 不暴露 stack trace 或底层 exception class。

### 5.3 Task Runtime

必须检查：

- `TaskCommandService` 同 cluster active task 同 type 返回已有、异 type 冲突。
- `TaskHandlerRegistry` 覆盖 `CREATE` / `DELETE` / `HEALTH_DIAGNOSIS` / `ROLLING_RESTART` / `SCALE_OUT` / `CREDENTIAL_RESET`。
- 每个 `OperationTaskType` 必须有且只有一个 production handler；不得存在未注册 type 或重复 handler 导致 task orphan / registry ambiguity。
- startup orphan reconciliation fail-closed。
- timeout sweep 能收口过期 active task。
- task terminal 后不留下 active step。
- handler failure reason 使用固定安全 reason code。
- task params / step result 不含敏感信息。
- 不存在 nested task 导致 active guard 互斥被绕过。

### 5.4 Persistence

必须检查：

- Flyway migrations 可在空 MySQL schema 重放。
- MySQL 8.4 Testcontainers tag 显式。
- 不存在物理外键。
- generated guard columns 语义正确。
- enum CHECK 覆盖 task type、task status、cluster lifecycle、credential status、diagnosis status/source/verdict。
- `clusters.deleted_at` 与 `DELETED` lifecycle 双向约束仍成立。
- `operation_tasks.active_task_guard` 只把 `PENDING` / `RUNNING` 视为 active。
- repository 插入子记录前仍按主键锁父行。
- JSON 字段不被整体字符串化。
- DB 不保存 password、hash、ciphertext、Secret data、SQL text。

### 5.5 Kubernetes Boundary

必须检查：

- service / task 不直接依赖 fabric8。
- 所有 K8s 访问经 `KubernetesAdapter`。
- read model 的 UnitSet desired / ready 使用 `spec.units` / `status.readyUnits` 映射。
- resource discovery 使用标签优先 + 约定兜底，不只依赖 DB static refs。
- apply / delete 操作都有 ownership guard。
- Pod delete fail-closed。
- ConfigMap read / apply / delete 脱敏且受归属保护。
- Secret read 不写 audit，credential view/copy/reset 自己写 audit。
- K8s adapter tests 不访问真实 kubeconfig。

### 5.6 ClickHouse Boundary

必须检查：

- 所有 SQL 经 `ClickHouseSqlExecutor`。
- 不新增第二套 JDBC 入口。
- `ClickHouseConnectionTarget` 与日志不输出完整 credential。
- handler / fallback / checker 不记录 SQL text。
- create credential verification、diagnosis login、monitoring fallback、rolling restart verify、scale-up topology/sentinel 语义互不冲突。
- CONFIG_INJECTION 下 credential reset 的安全失败与 OUT_OF_SYNC 路径仍成立。
- scale-up sentinel 不使用 `ON CLUSTER`，且不依赖旧 Pod `remote_servers` 热重载。

### 5.7 Prometheus And Monitoring

必须检查：

- Monitoring 仍是同步读模型，不新增后台采集或入库。
- Prometheus-first、per-metric fallback 语义未漂移。
- Pod CPU / Memory 无 system table fallback。
- ClickHouse business metrics fallback 不合并 Prometheus 曲线缺口。
- reasonCode / status / source 封闭枚举一致。
- Monitoring summary / series 的 Prometheus / ClickHouse 采集失败不得误映射为 `-502101`；应按 02.09 契约降级为 per-metric `DEGRADED` / `FAILED` / `NO_DATA` 与对应 reasonCode，只有 cluster 不存在或参数非法等同步业务错误才返回业务错误码。
- NaN / Inf / non-finite sample 处理符合 parser contract。
- request-level collection budget 未导致无界串行外部调用。

### 5.8 Cluster Lifecycle Features

必须检查：

- Create：失败不自动回滚，残留可由 delete 接管。
- Delete：ClickHouse 先删、Keeper 后删，PVC/data 随底座 teardown，残留实时发现。
- Credential：view/copy/reset/audit 不泄漏；reset failure/out-of-sync 有 final audit。
- Diagnosis：六项检查、`PASS/WARN/FAIL` 聚合、history/detail 可查。
- Rolling restart：Unit by Unit，当前 Unit verify 通过后才处理下一 Unit。
- Scale-up：只做 `2 -> 3`，pre/post checks，DB expected replicas apply 后变 3，失败不回滚。

### 5.9 Cross-feature Consistency

必须检查：

- create / delete / restart / scale-up 对同 cluster active task 的处理一致。
- lifecycle phase 与 task status 不互相矛盾。
- read model 对 failed / deleting / deleted cluster 的可见性与各 API 一致。
- diagnosis checker 被 scale-up 复用后，02.08 diagnosis API 输出不漂移。
- monitoring fallback 和 diagnosis check 的 ClickHouse replica-status 口径差异有意且不互相改写。
- credential Secret read 在 monitoring / diagnosis / restart / scale-up 中不写审计。
- `ClusterCreateNamePlanner` / UnitSet naming 在 create / delete / restart / scale-up 中一致。

### 5.10 Security

必须检查以下内容不出现在 DB、API response、task params、step result、audit、logs、failureReason：

- password
- Secret data
- AES key
- rendered password hash
- JDBC credential
- full JDBC URL
- SQL text
- kubeconfig
- token
- private key
- raw external exception stack
- raw K8s object
- raw Prometheus response
- raw ClickHouse row dump

## 6. Allowed Fixes

允许：

- 修复 P0 / P1。
- 修复低风险 P2。
- 增加缺失契约测试。
- 修正 package / naming / DTO / error mapping / typed properties 与 specs 的偏差。
- 收紧脱敏和敏感信息 guard。
- 更新本 spec 状态与 changelog。

禁止：

- 新增业务能力。
- 新增 REST API。
- 新增前端。
- 新增外部运行时依赖。
- 修改 sealed decision。
- 改写已实现 phase 的历史边界。
- 提交 `docs/ai-usage.md`。

若 P0 / P1 修复需要改变 sealed decision 或引入新业务能力，停止并上报用户。

## 7. Execution Flow

1. 确认当前分支与未跟踪文件。
2. 从 `main` 创建 review 分支，例如 `phase-02-12-review-phase02-backend-stabilization`。
3. 确认 `docs/ai-usage.md` 不进入本阶段提交。
4. 阅读 `AGENTS.md`、Master Spec 与 `Depends on`。
5. 对照 §5 做代码走查。
6. 列出 P0 / P1 / P2 / P3 findings。
7. 修复 P0 / P1。
8. 修复低风险 P2；高风险 P2 记录在最终回复。
9. 运行 §8 gates。
10. 执行 staged diff 与敏感信息扫描。
11. 更新本文档为 `implemented` 并补 changelog。
12. 中文 Conventional Commit。
13. push 分支；按用户要求合并或等待验收。

## 8. Gates

必须执行：

```text
./mvnw verify
git diff --cached --check
git diff --cached --name-only
git diff --cached --name-only -z | xargs -0 rg -n "password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY" --
```

Rules:

- `./mvnw verify` 失败不得提交。
- 敏感词扫描命中必须逐项判断；真实 secret / token / kubeconfig / private key 不得提交。
- docs-only 小修仍需 staged diff 与敏感词扫描。

## 9. Output

本阶段不交付独立 review report 文件。

最终回复必须包含：

- P0 / P1 是否已清零；若阻断，说明阻断原因。
- 已修复项摘要。
- 未修 P2 / P3 摘要。
- 执行过的 gates 与结果。
- commit hash 与 push 状态。

## 10. Current Conclusion

本阶段只做 Phase 02 后端整体 review / stabilization。

它不新增业务能力；它的价值是把 02.01 - 02.11 的后端实现作为一个整体收口，确认 API、task、DB、K8s、ClickHouse、Prometheus、credential、diagnosis、monitoring、restart、scale-up 的契约一致、可测试、可继续接前端。
