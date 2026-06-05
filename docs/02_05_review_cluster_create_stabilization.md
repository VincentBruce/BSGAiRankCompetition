# PHASE 02.05 SPEC - 集群创建稳定化走查

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/00_Master_Spec.md`
  - `docs/02_01_cluster_read_model.md`
  - `docs/02_02_task_runtime_foundation.md`
  - `docs/02_03_kubernetes_resource_lifecycle_contract.md`
  - `docs/02_04_a_cluster_create_planning_contract.md`
  - `docs/02_04_b_cluster_create_execution_contract.md`
- Changelog:
  - `v1.1` (2026-06-05, implemented): 完成创建链路稳定化走查；修复重复 CREATE 幂等、敏感输出、startup lifecycle 收口、residual 查询去重与 PVC fallback 命名一致性，默认门禁通过。
  - `v1.0` (2026-06-05, confirmed): 用户确认走查范围与验收口径，定稿为 02.04_B 完成后的创建链路稳定化 review phase。
  - `v0.2` (2026-06-05, draft): 补齐 review 依据、readiness 全 reader 一致性、重复提交幂等、复用错误码、mutation testing 口径与 staged scan 命令。
  - `v0.1` (2026-06-05, draft): 初版草案；定义 02.04_A / 02.04_B 完成后的创建链路代码走查、稳定化修复、门禁复核与交接边界。

---

## 0. 目的

Phase 02.05 的目标是对集群创建后端纵切做一次稳定化走查。

本阶段是 runbook 型 review spec：它定义审查步骤、修复边界、验收门禁与输出要求，不定义新产品能力。

本阶段完成后，必须确认：

1. 02.04_A / 02.04_B 实现符合各自 phase spec；
2. 创建链路的 API、DB、task runtime、Kubernetes、ClickHouse credential verification、lifecycle 收口一致；
3. 失败、timeout、orphan、ownership mismatch、外部异常都能收口到可解释状态；
4. password、Secret data、AES key、rendered password hash、JDBC credential、SQL text 不泄露；
5. 创建失败残留可被后续删除 phase 接管；
6. 默认门禁通过；
7. P0 / P1 问题已修复；无法在本阶段修复的 P0 / P1 已明确阻断并上报用户。

---

## 1. 执行前置

本阶段只能在以下条件全部满足后进入 `confirmed`：

- `docs/02_04_a_cluster_create_planning_contract.md` 为 `implemented`；
- `docs/02_04_b_cluster_create_execution_contract.md` 为 `implemented`；
- 02.04_A / 02.04_B 已合并到 `main`；
- `./mvnw verify` 在 `main` 通过；
- `docs/ai-usage.md` 不进入本阶段提交。

当前 `draft` 只允许编辑本文档，不允许执行 review 修复。

---

## 2. Scope

### 2.1 In

- `POST /api/clusters`。
- create request / response DTO。
- create command / submission service。
- 02.04_A plan / preflight / builder 复用情况。
- `clusters` / `cluster_resources` / `operation_tasks` 提交事务。
- `OperationTaskType.CREATE` handler。
- runtime Secrets 写入。
- Keeper UnitSet apply / ready wait。
- ClickHouse config-template ConfigMap read / transform / apply。
- ClickHouse UnitSet apply / ready wait。
- ClickHouse credential verification。
- create lifecycle success / failure / timeout / orphan 收口。
- Kubernetes adapter readiness 字段映射。
- ConfigMap read / apply 原语。
- 敏感信息边界。
- 契约测试与默认门禁。

### 2.2 Out

- 不新增产品能力。
- 不新增 REST API。
- 不新增 DB table。
- 不新增 Flyway migration。
- 不新增生产依赖。
- 不实现删除集群。
- 不实现凭据查看、复制、重置或审计。
- 不实现诊断、监控、滚动重启、扩容。
- 不访问真实 Kubernetes。
- 不访问真实 ClickHouse。
- 不读取 `docs/design/`，除非代码与 phase spec 出现无法解释的冲突；若需要读取，必须先说明原因。
- 不处理 `docs/ai-usage.md`。
- 不交付独立 review report 文件。

---

## 3. 严重级别

### P0

必须立即修复或阻断本阶段：

- 违反 Master Spec sealed decision；
- 创建链路泄露或持久化 password、Secret data、AES key、rendered password hash、JDBC credential、SQL text；
- `POST /api/clusters` 响应契约破坏；
- 创建成功但没有形成可查询的 cluster / task / resource refs；
- 创建失败自动回滚或静默删除残留；
- 创建失败无法被后续删除流程接管；
- Kubernetes / ClickHouse 自动化测试访问真实外部环境；
- 默认门禁失败；
- 02.04_A / 02.04_B 未实现却继续 review。

### P1

必须在本阶段修复：

- 代码与 02.04_A / 02.04_B spec 不一致；
- 事务边界导致 cluster / resource refs / task 部分提交；
- active cluster name、residual resource、namespace missing 未按契约阻断；
- task params、step result、failureReason、日志含敏感信息；
- CREATE step 顺序错误；
- UnitSet readiness 仍读取 `spec.replicas` 或 `status.readyReplicas`；
- 同一 active CREATE 重复提交未返回已有 task；
- ConfigMap read / apply 绕过 `KubernetesAdapter` 或缺 ownership guard；
- external exception 未脱敏或保留 raw cause；
- lifecycle failure / timeout / orphan 未收口到 `CREATE_FAILED`；
- 契约测试缺失导致关键边界未锁定。

### P2

可在本阶段修复；若不修，必须在最终回复中记录：

- 命名、package、重复代码、测试可读性问题；
- handler 内部分解不够清晰但未破坏契约；
- 后续 delete / credential phase 首次接管时才需要补强的观察项；
- 不影响当前行为的小范围文档措辞不精确。

### P3

仅记录，不作为本阶段修复要求：

- 纯风格偏好；
- 性能优化；
- 后续真实集群 smoke test 增强；
- 与创建链路可执行契约无关的建议。

---

## 4. Review 维度

### 4.1 API 与错误契约

必须检查：

- `POST /api/clusters` 使用 01.02 统一响应包装；
- success 返回 `clusterId` / `taskId` / `taskStatus=PENDING`；
- `monitoringEnabled` 缺省为 `true`；
- 参数校验使用 `400 / -400001`；
- active cluster conflict 使用 `409 / -409102`；
- namespace missing 使用 `404 / -404103`；
- residual blockers 使用 `409 / -409103`，并返回 blocker kind / namespace / name；
- 同 cluster 不同 active task 使用 `409 / -409101`；
- Kubernetes preflight / read failure 使用 `502 / -502101`；
- 未预期内部异常使用 `500 / -620`，且不暴露 stack trace；
- response 不返回 password、manifest、task params、stack trace。

### 4.2 提交流程与事务

必须检查：

- API request 映射到 02.04_A internal command；
- plan 不包含 password / Secret data / AES key；
- preflight passed 后同一 DB transaction 插入 cluster / resource refs / task；
- transaction 任一步失败整体回滚；
- `cluster_resources` 只写 02.04_A planned top-level refs；
- `operation_tasks.params` 只保存非敏感 create params；
- DB active name unique guard 冲突映射为 `CLUSTER_NAME_CONFLICT`；
- 同 cluster 已有 active CREATE task 时返回已有 task，不新建 cluster / resource refs / task；
- 同 cluster 已有非 CREATE active task 时返回 `ACTIVE_TASK_CONFLICT`；
- duplicate residual refs 在 Kubernetes 查询前去重。

### 4.3 CREATE handler

必须检查 step 顺序：

```text
WRITE_RUNTIME_SECRETS
CREATE_KEEPER_UNITSET
WAIT_KEEPER_READY
APPLY_CLICKHOUSE_CONFIG_TEMPLATE
CREATE_CLICKHOUSE_UNITSET
WAIT_CLICKHOUSE_READY
VERIFY_CLICKHOUSE_CREDENTIAL
MARK_CLUSTER_RUNNING
```

必须检查：

- 任一步失败后不执行后续步骤；
- 任一步失败不触发 Kubernetes delete；
- `WRITE_RUNTIME_SECRETS` 同时写 credential Secret 与 unit-agent AES Secret；
- Credential Secret data key 为 `password`；
- Unit-agent AES Secret data key 为 `AES_SECRET_KEY`，value 为 32 字符 hex string；
- step result 不包含 Secret values；
- `MARK_CLUSTER_RUNNING` 使用 lifecycle guard。

### 4.4 Kubernetes 写读边界

必须检查：

- handler / service 不直接调用 fabric8；
- UnitSet / Secret / ConfigMap 写操作都通过 `KubernetesAdapter`；
- apply UnitSet / Secret / ConfigMap 均执行 ownership guard；
- `OWNERSHIP_MISMATCH` 使 step failed、task failed、cluster `CREATE_FAILED`；
- Kubernetes write exception 脱敏后收口；
- ConfigMap source read 使用 `cluster-create.package-namespace`；
- source ConfigMap missing / read failure 不继续 apply ClickHouse；
- target config-template ConfigMap 写入 ownership labels 与 `kubectl.kubernetes.io/default-container-version=26.3.9.8`；
- 不新增 ConfigMap delete 原语；
- residual resource discovery 不依赖 DB 静态清单。

### 4.5 Readiness 与凭据验证

必须检查：

- UnitSet desired 读取 `spec.units`；
- UnitSet ready 读取 `status.readyUnits`；
- create ready-wait 与 02.01 cluster read model 的 UnitSet 字段映射一致；
- 缺少 `spec.replicas` / `status.readyReplicas` 不影响任何 UnitSet reader；
- CR status 缺失时继续等待到 deadline；
- `NOT_FOUND` 在 ready wait 中按未 ready 处理；
- `UNAUTHORIZED` / `FORBIDDEN` / `MISCONFIGURED` 立即失败；
- task deadline 到期后 task `TIMEOUT`，cluster 最终 `CREATE_FAILED`；
- ClickHouse ready 后逐副本验证 generated password success；
- ClickHouse ready 后逐副本验证 empty password rejected；
- verification 不记录完整 JDBC URL、credential、SQL text 或 password。

### 4.6 Lifecycle 收口

必须检查：

- normal path 只允许 `CREATING -> RUNNING`；
- failure path 收口为 `CREATING -> CREATE_FAILED`；
- timeout task 对应 cluster 最终为 `CREATE_FAILED`；
- orphan reconciliation 后 terminal failed / timeout CREATE task 能驱动 cluster `CREATE_FAILED`；
- `CREATING` + active CREATE task 不被错误收口；
- `RUNNING` / `DELETED` cluster 不被 create-specific reconciler 改动；
- `CREATE_FAILED` cluster 仍视为 active，阻断同名创建直到删除流程接管。

### 4.7 敏感信息

必须检查以下内容不进入 DB、API response、task params、step result、failureReason、日志：

- password；
- Secret data；
- AES key；
- rendered password hash；
- JDBC credential；
- 完整 JDBC URL；
- SQL text；
- kubeconfig；
- token；
- exception stack trace。

必须检查：

- `toString` 不输出敏感值；
- test fake 使用的敏感 marker 不进入生产默认配置；
- staged diff 敏感词命中均为规则文本、字段名、测试伪值或脱敏断言。

### 4.8 越界能力

必须检查未实现：

- delete cluster；
- credential view / copy / reset / audit；
- diagnosis；
- monitoring；
- rolling restart；
- scale-up；
- new migration；
- new production dependency；
- frontend code。

---

## 5. 允许的修正

本阶段允许：

- 修复 P0 / P1；
- 修复低风险 P2；
- 增加缺失契约测试；
- 修正 02.04_B 与 02.04_A 的集成偏差；
- 修正 readiness 字段映射；
- 修正 ConfigMap read / apply 原语实现；
- 收紧敏感信息脱敏和测试。

本阶段不得：

- 新增业务能力；
- 改变 02.04_A / 02.04_B 已确认的交付边界；
- 修改 sealed decision；
- 新增迁移或生产依赖；
- 把后续 delete / credential / diagnosis / monitoring / restart / scale-up 的实现提前放入本阶段；
- 提交 `docs/ai-usage.md`。

若 P0 / P1 修复需要改变 sealed decision 或新增后续业务能力，必须停止并请用户确认。

---

## 6. 执行流程

1. 确认 02.04_A / 02.04_B 已 implemented 且合并到 `main`。
2. 确认当前分支和未跟踪文件。
3. 从 `main` 创建独立分支，例如 `phase-02-05-review-cluster-create-stabilization`。
4. 确认 `docs/ai-usage.md` 不进入本阶段提交。
5. 阅读 `AGENTS.md`、Master Spec 与 `Depends on` 中的 phase specs。
6. 对照 §4 做代码走查。
7. 先列 findings，按 P0 / P1 / P2 / P3 分级。
8. 修复 P0 / P1。
9. 低风险 P2 可修复；高风险 P2 记录为后续项。
10. 运行 §7 门禁。
11. 执行 staged diff 与敏感信息扫描。
12. 将本文档状态更新为 `implemented` 并追加 changelog。
13. 最终回复列出 findings、修复、未修风险与验证结果。

---

## 7. Acceptance Gates

必须通过：

```bash
./mvnw verify
git diff --check
```

必须执行：

```bash
files=$(git diff --cached --name-only)
test -z "$files" || rg -n "password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY" $files
```

Mutation testing:

- 若仓库执行时已有 mutation testing 命令或插件，必须对 create / task / readiness 核心逻辑运行。
- 若仓库执行时仍未配置 mutation testing，不在本 review phase 新增依赖；最终回复必须记录豁免原因与剩余风险。

通过标准：

- 无未解决 P0 / P1，或 P0 / P1 已明确阻断并上报用户；
- `./mvnw verify` 通过；
- `git diff --check` 通过；
- staged 敏感词检查无真实敏感材料；
- 本阶段未提交 `docs/ai-usage.md`；
- 本阶段未新增 out-of-scope 能力。

---

## 8. Next-phase Handoff

后续 phase 接管：

- 删除集群：清理 `RUNNING` / `CREATE_FAILED` cluster 的 UnitSet、Secret、ConfigMap、PVC 与残留展示。
- 凭据：Credential metadata、临时查看 / 复制 / 重置 / audit / OUT_OF_SYNC。
- 诊断：创建后四层诊断。
- 监控：Prometheus 与 system table fallback。
- 滚动重启。
- 扩容。

若本阶段发现但未修复 P2 / P3，必须在最终回复中标明接管 phase。

---

## 9. Current Conclusion

当前为 implemented。

本阶段已完成 02.04_A / 02.04_B 之后的集群创建后端纵切稳定化 review。已修复 P1 与低风险 P2 问题；未新增产品能力、REST API、DB migration 或生产依赖。
