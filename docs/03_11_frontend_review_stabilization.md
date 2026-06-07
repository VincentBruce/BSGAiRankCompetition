# PHASE 03.11 SPEC - Phase 03 前端整体稳定化走查

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/03_03_task_center_frontend.md`
  - `docs/03_04_cluster_create_frontend.md`
  - `docs/03_05_cluster_delete_frontend.md`
  - `docs/03_06_diagnosis_frontend.md`
  - `docs/03_07_monitoring_frontend.md`
  - `docs/03_08_credential_frontend.md`
  - `docs/03_09_rolling_restart_frontend.md`
  - `docs/03_10_scale_up_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v1.1` (2026-06-07, implemented): 完成 Phase 03 前端整体稳定化走查；修复 task/error 敏感文本脱敏、写操作 task handoff 缺失防御、任务详情与事件刷新迟到响应防护、operations dialog `aria-modal`，并通过前端门禁与 staged sensitive scan。
  - `v1.0` (2026-06-07, confirmed): 确认 Phase 03 前端整体稳定化走查规格；锁定 P0-P3 分级、审查维度、允许修复范围、implemented spec 编辑边界、门禁与收口要求，可进入执行。
  - `v0.2` (2026-06-07, draft): 收紧 implemented spec changelog 编辑边界，改用引用式审查表述避免 runbook 成为第二权威，并补充前后端契约来源与 dialog aria 选检项。
  - `v0.1` (2026-06-07, draft): 初版草案；定义 Phase 03 前端整体 review / stabilization 的审查维度、分级规则、允许修复范围、门禁与收口要求。

## 1. Purpose

Phase 03.11 的目标是对 Phase 03 已交付前端能力做一次整体稳定化走查。

本阶段是 runbook 型 review spec：它定义审查步骤、修复边界、验收门禁与输出要求，不定义新产品能力。

本阶段完成后，必须确认：

- 03.01 - 03.10 实现仍符合各自 phase spec。
- 前端 API、页面流、任务跳转、错误展示、敏感信息展示、请求竞态与高风险操作状态之间没有冲突。
- 默认前端门禁通过。
- P0 / P1 问题已修复；无法在本阶段修复的 P0 / P1 已明确阻断并上报用户。

## 2. Preconditions

进入 `confirmed` 前必须满足：

- 03.01 - 03.10 均为 `implemented`。
- 03.01 - 03.10 已合并到 `main`。
- `main` 与 `origin/main` 已同步，或已明确本阶段从当前本地 `main` 开始。
- 当前工作树中 `docs/ai-usage.md` 不进入本阶段提交。

`draft` 状态下只允许编辑本文档，不允许执行 review 修复。

## 3. Scope

### 3.1 In Scope

- Frontend app shell / navigation。
- API client、envelope parsing、error model、tid handling。
- Cluster list / detail / create / delete。
- Task center / task detail / step result display。
- Diagnosis submit / list / detail。
- Monitoring summary / series。
- Credential metadata / view / copy / reset / audit。
- Operations Tab: rolling restart / scale-up。
- Shared display mapping。
- Sensitive display policy。
- Loading / empty / error / stale request state。
- Frontend tests。
- Frontend styles directly required to fix P0 / P1 / low-risk P2。
- Staged diff 与敏感信息扫描。

### 3.2 Non-goals

- 不新增产品能力。
- 不新增后端代码。
- 不新增 REST API。
- 不新增前端 route / page。
- 不引入前端依赖。
- 不做大规模视觉改版。
- 不重构整个前端目录。
- 不实现权限、多租户、告警、备份恢复、缩容。
- 不直接访问 Kubernetes / ClickHouse / Prometheus / Secret。
- 不修改 `docs/reference/`。
- 不读取其他 `docs/design/` 文件，除非当前 listed dependencies 与实现出现无法解释的冲突；若需要读取，必须先说明原因。
- 不处理 `docs/ai-usage.md`。
- 不交付独立 review report 文件。

## 4. Severity

### 4.1 P0

必须立即修复或阻断本阶段：

- 违反 Master Spec sealed decision。
- 前端直接访问 Kubernetes / ClickHouse / Prometheus / Secret。
- UI、测试、console、错误展示或 task display 泄露 password、Secret data、token、kubeconfig、JDBC URL、SQL text、private key、exception stack。
- API 统一响应、`tid`、error model 被破坏。
- 默认前端门禁失败。
- 03.01 - 03.10 任一核心 happy path 无法从 UI 触发或展示。
- 高风险操作误触发错误后端接口，例如删除、重置、滚动重启、扩容按钮串线。
- 已实现 spec 状态与代码明显不一致。

### 4.2 P1

必须在本阶段修复：

- 代码与 03.01 - 03.10 phase spec 不一致。
- API path、method、body、`Content-Type`、path encode、response unwrap 或 known error handling 漂移。
- 前端把后端机器码误当客户文案权威，或绕过 FrontendDesign 的展示责任边界。
- 页面流中 list/detail/create/task handoff 出现不可恢复断点。
- loading / empty / error state 缺失导致页面崩溃或操作无反馈。
- unmount 后 setState、迟到响应覆盖当前选择、重复提交未防护。
- credential password 生命周期、clipboard 边界、reset 跳转或 audit 展示不符合 03.08。
- operations Tab 中 rolling restart / scale-up 的 confirm、submitting、error state 未隔离。
- 安全展示测试缺失，导致敏感文本可回归泄露。

### 4.3 P2

可在本阶段修复；若不修，必须在最终回复中记录：

- 命名、模块边界、重复 display helper、测试可读性问题。
- 小范围样式或移动端布局问题。
- 不影响当前行为的性能或维护性问题。
- 文档与实现措辞不同步。
- 缺少低风险边界测试。

### 4.4 P3

仅记录：

- 纯风格偏好。
- 可延后到 Phase 04 或项目收尾的事项。
- `docs/ai-usage.md` 相关事项。
- 不影响当前 frontend contract 的优化建议。

## 5. Review Dimensions

Rules:

- 涉及前后端契约一致性时，以对应 03.x phase spec 为直接审查依据。
- 只有当 03.x phase spec 与实现或后端行为出现无法解释的冲突时，才按 §3.2 扩读其他设计文档或后端 phase spec。

### 5.1 Phase Status And Scope

必须检查：

- 03.01 - 03.10 均为 `implemented`。
- 03.01 - 03.10 changelog 描述与代码能力一致。
- 未新增 spec 外业务能力。
- 未提交 `docs/ai-usage.md`。
- 未修改 `docs/reference/`。
- 未引入新 dependency 或 lockfile drift。

### 5.2 API Contract

必须检查：

- API client 均复用 03.01 envelope/error/tid 模型。
- path 参数均 encode。
- 无 body 的 POST / DELETE 不设置 `Content-Type: application/json`。
- `returnMessage` JSON 类型保真，不把 object / array 字符串化。
- known error code 映射未漂移。
- unknown error code 有安全 fallback。
- `AppErrorBanner` 不展示 stack、SQL、JDBC URL、password、Secret、kubeconfig、token。
- component 不直接调用 `fetch`；业务页面只调用 API client。

### 5.3 Navigation And Page State

必须检查：

- App shell routes 与 nav 文案符合 03.01。
- Cluster list 筛选、分页、返回 detail 后状态保持符合 03.02 / 03.05。
- Cluster detail tabs 顺序与 03.02 - 03.10 一致。
- create / delete / diagnosis / credential reset / rolling restart / scale-up submit 成功后 task handoff 一致。
- `onOpenTask` 缺失时写操作入口不会静默成功后无跳转。
- 返回 list / detail 不丢失必要状态。
- 既有 dialog 的 `role` / `aria-labelledby` / `aria-label` 标注未因本阶段修复而回归。

### 5.4 Cluster Read And Resources

必须检查：

- lifecycle / readiness / monitoring / lastOperation 显示映射符合 03.02。
- evidence、resource status、raw K8s fields 均防御读取。
- list / detail 对 deleted cluster 的可见性符合 03.02。
- resources / events tab 不假设缺失字段必定存在。
- 客户可读文案不从后端 label 派生。

### 5.5 Task Center

必须检查：

- task type / status / step status mapping 覆盖 CREATE / DELETE / HEALTH_DIAGNOSIS / ROLLING_RESTART / SCALE_OUT / CREDENTIAL_RESET。
- unknown type / status 有 fallback。
- task detail 不渲染 raw unsafe JSON。
- step result nested object / array 递归脱敏。
- `BEGIN PRIVATE KEY`、JDBC URL、SQL-like sensitive value 不在 UI 中展示。
- terminal task 与 active step 显示不制造矛盾文案。

### 5.6 Create And Delete

必须检查：

- Create form validation 与 03.04 一致。
- Create residual blockers 结构化展示只在 create 页面局部处理，不改共享 error banner 语义。
- Create submit success 跳任务详情。
- Delete confirm 可从 list 与 detail 发起。
- Delete cancel 保留来源页面状态。
- Delete submit success 跳任务详情。
- Delete known errors 不误用 create-only 错误文案。

### 5.7 Diagnosis

必须检查：

- Submit diagnosis 无 body、不设置 JSON `Content-Type`。
- Submit success 跳 task detail。
- Diagnosis list / detail 字段、summary、itemCounts、summary/detail 命名差异符合 03.06。
- PASS / WARN / FAIL / RUNNING / FAILED / TIMEOUT 映射一致。
- evidence display 复用安全 JSON 口径。
- credential / ClickHouse collection failure 的 source / reasonCode 展示不误导。

### 5.8 Monitoring

必须检查：

- Summary / series 请求按 03.07 独立执行。
- window / range 切换不会被迟到响应覆盖。
- Tab unmount 后不 setState。
- 单侧 failure 不清空另一侧成功结果。
- OK / DEGRADED / FAILED / NO_DATA / NO_DATA_YET / NOT_APPLICABLE 显示一致。
- Prometheus / SYSTEM_TABLE / COLLECTION_FAILED / NO_DATA source 显示一致。
- NaN / Inf / missing unit 有安全 fallback。
- labels 脱敏复用既有 sanitizer。

### 5.9 Credential

必须检查：

- Password 默认掩码。
- Temporary view 清理时长符合 03.08。
- Copy 不把 password 存入 React state 之外的长期变量。
- Reset success 跳 task detail。
- `RESETTING` / `OUT_OF_SYNC` / inactive 状态禁用规则符合 03.08。
- Audit list 不展示 password 或 Secret data。
- `secretRef.key=password` 作为资源坐标不被误脱敏。
- view / copy / reset 错误后清理明文。

### 5.10 Operations Tab

必须检查：

- Rolling restart 与 scale-up 两张卡片符合 03.09 / 03.10 的 operations Tab 契约。
- 两个操作各自 confirm / submitting / error state 隔离。
- 点击滚动重启不会打开扩容弹窗，反向同理。
- 滚动重启提交前置符合 03.09。
- 扩容提交前置符合 03.10。
- 扩容已达目标副本时的禁用语义符合 03.10。
- 两个操作成功后都只用 `taskId` 跳 task detail。
- `taskStatus`、`fromReplicas`、`targetReplicas` 不在 operations Tab 渲染。
- 高风险提示不承诺后端未保证的即时成功或自动回滚。

### 5.11 Sensitive Display Policy

必须检查以下内容不会出现在 UI、test snapshot、console、error banner、safe JSON display：

- password
- Secret data
- token
- kubeconfig
- private key
- JDBC URL
- JDBC credential
- SQL text
- exception stack
- raw K8s object
- raw Prometheus response
- raw ClickHouse row dump

### 5.12 Tests

必须检查：

- API tests 覆盖 method / path / body / header / envelope / errors。
- Component tests 覆盖 loading / empty / error / success。
- Display mapping tests 覆盖 known values 与 unknown fallback。
- Security tests 覆盖 sensitive marker。
- 关键 bug fix 必须先补失败测试。
- 不新增真实外部环境依赖。

## 6. Allowed Fixes

允许：

- 修复 P0 / P1。
- 修复低风险 P2。
- 增加缺失测试。
- 修正 API path / method / header / error mapping / display mapping。
- 小范围拆分过长组件。
- 小范围样式修复，限于已交付页面的可用性问题。
- 同步 03.x implemented spec changelog 中明确错误的客观事实性措辞。

Implemented spec edit rules:

- 只允许修正客观错误的事实性措辞。
- 不得修改 sealed decision、contract、Status 或已交付行为认定。
- 每一处 implemented spec 编辑必须在 §8 输出中列明：文件、位置、原问题、修改原因。
- 若发现的是实现与 spec 行为不符，必须按 P1 修代码或上报用户，不得修改 spec 去迁就实现。

不允许：

- 新增后端代码。
- 新增 REST API。
- 新增产品能力。
- 新增前端依赖。
- 大规模重写页面结构。
- 新建 review report 文件。
- 修改 `docs/ai-usage.md`。

若 P0 / P1 需要超出允许范围，停止并上报用户。

## 7. Execution Flow

1. 确认 03.01 - 03.10 都是 `implemented`。
2. 确认本阶段从最新 `main` 开始。
3. 创建 phase branch。
4. 阅读本 spec 与 Depends on 中列出的 phase specs。
5. 按 §5 维度走查代码与测试。
6. 先列出 P0 / P1 / P2 / P3 findings。
7. 修复 P0 / P1。
8. 修复低风险 P2。
9. 对每个 bug fix 先补测试或说明无法自动化的原因。
10. 运行 §9 gates。
11. 更新本文档为 `implemented` 并追加 changelog。
12. staged diff review。
13. staged sensitive scan。
14. commit / push phase branch。

## 8. Output Requirements

最终回复必须包含：

- P0 / P1 / P2 / P3 findings 摘要。
- 已修复项。
- 未修 P2 / P3 与原因。
- 若编辑了 03.x implemented spec changelog，逐条列明文件、位置、原问题、修改原因。
- 运行过的 gates 与结果。
- staged sensitive scan 结论。

Rules:

- 不生成独立 review report 文件。
- P0 / P1 未清零时不得标记本阶段完成；若 P0 / P1 无法在本阶段修复，必须标记 blocked 并上报用户。
- P2 可以留存，但必须说明风险。

## 9. Acceptance Gates

Run:

```bash
bun run typecheck
bun run lint
bun run test
bun run build
git diff --check
```

Before commit:

- Inspect staged diff.
- Run staged sensitive scan for `password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY`.
- Do not stage `docs/ai-usage.md`.

## 10. Next-phase Handoff

Phase 03 完成后，项目进入最终收尾阶段。

后续接管点：

- AI 使用说明：`docs/ai-usage.md`。
- 最终全仓 review / demo readiness。
- 如需真实环境 smoke test，另开运行验证 phase，不在本阶段混入。

## 11. Current Conclusion

Implemented.

本阶段已完成 Phase 03 前端整体 review / stabilization；P0 / P1 已清零，低风险 P2 已修复，前端门禁、diff check 与 staged sensitive scan 已通过。
