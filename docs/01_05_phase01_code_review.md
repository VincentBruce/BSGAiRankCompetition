# PHASE 01.05 SPEC - Phase 01 代码走查

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_01_architecture_foundation.md`
  - `docs/01_02_backend_contract_foundation.md`
  - `docs/01_03_persistence_foundation.md`
  - `docs/01_04_external_contract_foundation.md`
- Changelog:
  - `v0.1` - 初版草案；定义 Phase 01 已交付代码的整体走查、稳定化修正、门禁复核与剩余风险收口。
  - `v0.2` - 收紧 P0/P1 阻断口径、跨层一致性检查、review 报告落盘、跨 phase 修复记录规则与分支纪律。
  - `v1.0` - 确认 review runbook、落盘报告、跨层一致性与阻断口径可执行，定稿进入实现。
  - `v1.1` (2026-06-01, implemented): 完成 Phase 01.01 - 01.04 代码走查；确认无未解决 P0/P1，补充 Kubernetes kubeconfig 异常与数据库 enum CHECK 契约测试，并落盘 `docs/01_05_phase01_code_review_report.md`。

---

## 0. 目的

Phase 01.05 的目标是对 Phase 01 的全部已交付工程地基做一次代码走查与稳定化收口。

本阶段是 runbook 型 review spec：它定义审查步骤、修复边界、验收门禁与落盘报告，不定义新产品能力。

本阶段完成后，必须确认：

1. Phase 01.01 - 01.04 的实现仍符合各自 phase spec；
2. Phase 01 未引入 MVP 业务行为；
3. 后端契约、持久化边界、外部系统契约之间没有冲突；
4. 测试、依赖、配置、异常、敏感信息边界可继续承接后续业务 phase；
5. 默认门禁通过；
6. P0 / P1 问题已修复；无法在本阶段修复的 P0 / P1 已明确阻断并上报用户。

本阶段不交付新业务能力。

---

## 1. 固定事实

- 本阶段是 review / stabilization phase。
- 本阶段不新增 Phase 01 之外的产品能力。
- 本阶段不读取 `docs/design/`，除非代码与 phase spec 出现无法解释的冲突；若需要读取，必须先说明原因。
- `docs/ai-usage.md` 暂不处理、暂不提交、暂不删除。
- 已实现 phase spec 是本阶段主要验收依据。
- Master Spec sealed decisions 仍是不可突破边界。
- 本阶段 findings 必须落盘到 `docs/01_05_phase01_code_review_report.md`。

---

## 2. 范围与非目标

### 2.1 本阶段覆盖

- 根目录工程结构。
- Maven / Java / Spring Boot 后端工程。
- Bun / Vite / React / TypeScript / Tailwind 前端工程。
- 后端 REST 契约底座。
- API response / error / tid / logging / OpenAPI。
- MySQL / Flyway / Spring JDBC 持久化底座。
- repository 约束、JSON、无物理外键策略、敏感信息保护。
- Kubernetes / ClickHouse / Prometheus 外部系统契约底座。
- typed properties。
- 外部异常分类与脱敏。
- 测试覆盖与测试是否越界访问真实外部系统。
- 依赖边界与版本策略。
- 默认门禁。
- staged / unstaged diff 与敏感信息扫描。

### 2.2 本阶段不覆盖

- 集群创建、删除、查询、诊断、监控、重启、扩容、凭据流程。
- task foundation。
- K8s UnitSet / Unit / Secret / Pod / PVC / Service / Event 业务方法。
- 真实 ClickHouse SQL。
- PromQL。
- 前端产品页面。
- AI 使用说明。
- 设计文档重审。
- GitHub Actions CI。
- 大规模重构。
- 依赖升级，除非用于修复 P0 / P1。

---

## 3. Review 严重级别

### P0

必须立即修复或阻断本阶段：

- 违反 Master Spec sealed decision；
- 泄露或持久化敏感信息；
- 默认门禁失败；
- API 响应契约破坏；
- 数据库 migration 不可重放；
- 测试访问真实 Kubernetes / ClickHouse / Prometheus；
- 引入 Phase 01 明确禁止的业务能力；
- 存在会阻断后续 phase 的结构性错误。

### P1

必须在本阶段修复：

- 已实现代码与 01.01 - 01.04 phase spec 不一致；
- 契约测试缺失导致关键边界未锁定；
- adapter / repository / controller 边界被绕过；
- 异常分类、脱敏、timeout、配置校验不可执行；
- 依赖或 package 边界明显偏离 phase spec；
- 测试只验证实现细节，不验证契约。

### P2

可在本阶段修复；若不修，必须在总结中记录：

- 命名、组织、重复代码、测试可读性问题；
- 不影响当前行为的维护性问题；
- 后续 phase 首次真实外部连接前才会暴露的验证项；
- 小范围文档措辞不精确。

### P3

仅记录，不作为本阶段修复要求：

- 纯风格偏好；
- 可延后到业务 phase 的优化；
- 与当前可执行契约无关的建议。

---

## 4. Review 维度

### 4.1 架构边界

必须检查：

- 根 `pom.xml` 仍只管 Maven / Java modules；
- 前端任务仍由 `package.json` / bun scripts 管理；
- 后端仍是单体 Spring Boot module；
- `controller` / `service` / `task` / `client` / `repository` / `model` 边界未混乱；
- 未新增未定义顶层 app / service / package 目录；
- `docs/ai-usage.md` 未被纳入提交。

### 4.2 后端 API 契约

必须检查：

- 所有生产 API 响应仍只有 `time` / `tid` / `returnMessage` / `returnCode`；
- `returnMessage` 仍保留 JSON 原生类型；
- `returnMessage=null` 时键不丢失；
- tid 格式和 `X-Tid` header 一致；
- 通用错误码未漂移；
- 未新增业务错误码；
- OpenAPI `/v3/api-docs` 和 Swagger UI `/swagger-ui/index.html` 仍可用；
- API 不泄露 exception class、stack trace、SQL、password、token、secret、apikey。

### 4.3 持久化

必须检查：

- Flyway migration 可在空 MySQL schema 上重放；
- 表结构符合 01.03；
- 不存在物理外键；
- generated guard column 语义正确；
- `DATETIME(3)` 使用一致；
- enum CHECK 约束完整；
- `Cluster.lifecycle_phase=DELETED` 与 `deleted_at is not null` 的双向 CHECK 仍存在；
- repository 子记录插入使用父表主键 `SELECT ... FOR UPDATE`；
- repository contract tests 不依赖 H2；
- JSON 字段不整体字符串化；
- repository sensitive data guard 可拦截敏感键。

### 4.4 外部系统契约

必须检查：

- 底层外部 client 只在 `client` package 内部使用；
- controller / service / task / repository 未直接注入外部 client；
- 不访问真实 Kubernetes / ClickHouse / Prometheus；
- Kubernetes mapper 覆盖 timeout / unavailable / auth / forbidden / not found / conflict / misconfigured / unknown；
- ClickHouse mapper 覆盖 timeout / unavailable / auth / forbidden / invalid response / misconfigured / unknown；
- Prometheus mapper 覆盖 timeout / unavailable / auth / forbidden / not found / conflict / invalid response / misconfigured / unknown；
- `ExternalSystemException` 不保留原始外部异常 cause；
- 外部异常 message 脱敏；
- Prometheus 使用 `RestClient` 与 `MockRestServiceServer`；
- 未使用 `RestTemplate` 或 `WebClient`；
- 未引入 Kubernetes mock server；
- ClickHouse JDBC 当前依赖可被 Maven 解析；首次真实建连验证留给后续业务 phase。

### 4.5 测试质量

必须检查：

- 测试验证契约，不镜像实现细节；
- test-only fixture 不进入 production；
- 测试不需要真实 kubeconfig、ClickHouse、Prometheus；
- Testcontainers MySQL 仍使用显式 MySQL 8.4 patch tag；
- 前端最小测试链路仍可执行；
- 后端测试覆盖 API、持久化、外部契约关键边界。

### 4.6 跨层一致性

必须检查：

- `ExternalSystemException` 进入既有 `-620` 日志路径时，仍不会输出原始外部 cause 栈或敏感信息；
- repository sensitive data guard 与 external exception sanitizer 的敏感标记列表不发生实质漂移；
- 配置前缀边界清楚：既有 `api.error` 不被迁移，本阶段新增外部系统配置仍使用 `clickhouse-ops.external`；
- Jackson 使用、JSON 类型保真和 `returnMessage` 泛型响应契约不冲突；
- 01.02 展示时间 `Asia/Shanghai`、01.03 `DATETIME(3)` 应用写入、测试中的时间断言不互相矛盾；
- repository 层异常、external adapter 异常与 API 全局异常处理之间不泄露 SQL、kubeconfig、password、token、secret、apikey；
- dependency boundary tests 能覆盖 controller / service / task / repository 不直接注入底层外部 client。

---

## 5. 允许的修正

本阶段允许：

- 修复 P0 / P1；
- 修复低风险 P2；
- 增加缺失契约测试；
- 修正不符合 phase spec 的命名、package、配置或异常映射；
- 收紧敏感信息扫描或脱敏；
- 更新 01.05 spec 状态与 changelog。
- 创建或更新 `docs/01_05_phase01_code_review_report.md`。

本阶段不得：

- 新增业务 REST endpoint；
- 新增业务 service；
- 新增 task runner / task orchestrator；
- 新增 K8s 业务资源方法；
- 新增 ClickHouse 业务 SQL；
- 新增 PromQL；
- 新增数据库业务表；
- 修改 sealed decision；
- 重写 01.01 - 01.04 已实现 phase 的历史边界；
- 提交 `docs/ai-usage.md`。

若 P0 / P1 修复需要引入新能力或改变 sealed decision，必须停止并请用户重新确认。

跨 phase 修复规则：

- 本阶段可以修正 01.01 - 01.04 代码实现中的偏差。
- 不回写 01.01 - 01.04 phase spec 状态、版本或历史边界。
- 所有本阶段发现和修复的跨 phase 问题，只记录在 01.05 spec changelog 与 `docs/01_05_phase01_code_review_report.md`。
- 若修复会改变 01.01 - 01.04 已确认的交付边界，必须停止并请用户重新开新 phase。

---

## 6. 执行流程

1. 确认当前分支和未跟踪文件。
2. 从 main 创建或切换到独立分支，例如 `phase-01-05-phase01-code-review`。
3. 确认 `docs/ai-usage.md` 不进入本阶段提交。
4. 阅读 `AGENTS.md`、Master Spec 与 `Depends on` 中的 phase specs。
5. 对照 §4 做代码走查。
6. 先列 findings，按 P0 / P1 / P2 / P3 分级。
7. 将 findings 和处置结果写入 `docs/01_05_phase01_code_review_report.md`。
8. 修复 P0 / P1。
9. 低风险 P2 可修复；高风险 P2 记录为后续项。
10. 运行 §7 门禁。
11. 执行 staged diff 与敏感信息扫描。
12. 将本 spec 更新为 `implemented`，changelog 写明 review 结果和修复范围。

---

## 7. 验收

实现完成后必须通过：

```bash
./mvnw verify
bun run typecheck
bun run lint
bun run test
bun run build
```

验收时还必须确认：

- `git status` 中除明确排除的 `docs/ai-usage.md` 外，没有无关文件；
- staged diff 只包含 01.05 review / fix 范围；
- `docs/01_05_phase01_code_review_report.md` 已记录 P0 / P1 / P2 / P3 findings 与处置结果；
- staged diff 不包含真实 kubeconfig、token、password、secret、apikey、JDBC URL 凭据；
- 未新增业务 API；
- 未新增业务流程；
- 未访问真实 Kubernetes / ClickHouse / Prometheus；
- 剩余未解决 P0 / P1 findings 为零；若存在无法修复的 P0 / P1，必须已明确阻断并上报用户。

---

## 8. 输出要求

实现线程最终回复必须包含：

- 审查范围；
- P0 / P1 / P2 / P3 findings；
- 已修复项；
- 未修复但接受的剩余风险；
- `docs/01_05_phase01_code_review_report.md` 的路径；
- 执行过的门禁命令与结果；
- 是否触碰 `docs/ai-usage.md`。

若没有发现问题，必须明确说明剩余未解决 P0 / P1 为零，并列出仍存在的 P2 / P3 或说明无。

---

## 9. 下一阶段交接

01.05 完成后，Phase 01 作为工程地基收口。

后续可进入：

- task foundation；
- K8s CRD / UnitSet 语义核对；
- 集群创建最小后端闭环。

后续首次真实 ClickHouse 建连前，必须验证当前 ClickHouse JDBC driver 可由 `DriverManager` 加载并完成最小连接；如官方当前版本需要 classifier 或 companion artifact，按官方说明调整依赖。

---

## 10. 当前结论

Phase 01.05 只做 Phase 01 代码走查与稳定化。

本阶段不增加新业务能力，不处理 AI 使用说明，不读取设计文档。
