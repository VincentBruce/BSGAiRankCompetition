# AI 使用说明

- 日期：2026-06-07
- 项目：BSGAiRankCompetition
- 说明范围：从需求理解、设计评审、仓库初始化、phase spec 编写、后端实现、前端实现、稳定化 review 到最终交付收口的 AI 使用情况

---

## 1. 总体声明

本项目在需求理解、设计评审、架构收敛、阶段规范编写、代码实现、验收检查、Git 提交和交付收口过程中使用了 AI 辅助工具。

AI 的主要作用是提高上下文整理、方案比较、代码生成、反例审查、测试补齐和验证效率。项目范围、关键技术取舍、是否采纳 AI 建议、是否进入下一阶段、是否合并代码，均由人工确认。

本项目没有把 AI 输出直接作为最终结论使用。所有重要设计、phase spec、代码变更和验收结论都经过人工阅读、筛选、修正或交叉核验。

整个过程持续遵循奥卡姆剃刀原则：**如非必要，勿增实体**。设计、spec 和代码都避免为了“看起来完整”提前增加无当前用途的抽象、接口、模型或流程。

---

## 2. 使用的 AI 工具与分工

本项目主要交叉使用以下 AI 工具：

| 工具 | 主要职责 |
| --- | --- |
| Codex | 编写和修改仓库文件；生成 phase spec；执行 confirmed spec；运行本地验证；处理 Git 提交与合并收口 |
| Claude Code | 以 reviewer 视角检查 spec / 代码缺陷；提出反例；复核跨文档、跨 phase 和实现边界 |
| OpenDesign | 生成前端交互原型，用于表达信息架构、页面层级和交互语义 |
| ChatGPT | 参与 Master Spec、AGENTS.md、phase spec 的收敛讨论与核验 |

实际流程不是单一 AI 工具一路到底，而是让编码工具和审核工具分离：

1. Codex 根据人工要求生成设计草案、phase spec 或代码实现。
2. Claude Code 从审核角度检查遗漏、冲突、不可执行点和越界实现。
3. 人工判断哪些意见采纳、哪些不采纳。
4. Codex 按人工确认后的核验清单修复或收口。
5. Codex 或 Claude Code 再做验收检查。
6. 人工决定是否确认、提交、合并或进入下一阶段。

这种协作方式的目的不是让 AI 替代人工判断，而是降低单一模型自证正确的风险。

---

## 3. 开发方法

本项目采用 phase spec driven development：

- substantial change 必须先写 phase spec；
- phase spec 必须从 `draft` 进入 `confirmed` 后才能实现；
- 实现线程必须读取 `AGENTS.md` 和 `docs/00_Master_Spec.md`；
- 当前 phase 只读取明确依赖的前置 spec / 设计文档；
- 每个 phase 结束后必须运行对应门禁并更新 spec 状态；
- 后端、前端分别经过整体稳定化 review 后再进入最终收口。

`docs/00_Master_Spec.md` 是项目宪法，沉淀 sealed decisions、MVP 边界、数据来源、前后端边界、凭据安全、监控降级和 AI 操作规则。

`AGENTS.md` 是 AI 执行规则，约束读文档顺序、分支纪律、提交规范、默认门禁、敏感信息扫描和 GitHub 操作。

---

## 4. AI 参与的主要阶段

### 4.1 设计文档阶段

AI 用于读取比赛资料、ClickHouse 运维需求、UPMIO reference 和设计文档，并从多个维度审查 PRD、DataModeling、FrontendDesign、TechDesign。

重点发现和推动修复的问题包括：

- PVC 默认保留语义与底座行为冲突；
- 凭据生成、Secret、ClickHouse 认证之间缺少闭环；
- 滚动重启缺少可执行 K8s 原语；
- 扩容验收不能证明旧数据被新副本追平；
- 监控降级语义需要区分 Prometheus、系统表兜底、暂无数据、采集失败；
- “不读取底座源码”的表述需要改为“不修改、不复制实现代码，可只读核对 CRD 与行为语义”。

人工对每一项 AI 建议逐项判断，明确哪些必须修、哪些不改、哪些留给后续 phase spec。

### 4.2 OpenDesign 原型阶段

OpenDesign 用于生成 `docs/design/opendesign/prototype.html`，表达前端页面层级和交互语义。

原型覆盖：

- 集群列表；
- 集群详情；
- 任务中心；
- 健康诊断；
- 监控；
- 凭据；
- 运维操作。

人工明确要求：原型只是交互和信息架构参考，不得反向推导新需求。若原型与 PRD、FrontendDesign、DataModeling、TechDesign 或 Master Spec 冲突，以已确认文档为准。

### 4.3 Master Spec 与 AGENTS.md 阶段

AI 辅助把设计文档中稳定结论收敛成 `docs/00_Master_Spec.md`，并把 AI 开发纪律沉淀到 `AGENTS.md`。

人工重点控制：

- Master Spec 只保留项目宪法级内容；
- AGENTS.md 只写可执行的仓库级规则；
- 不把解释性说明堆进后续 LLM 必读文档；
- 不机械照搬开发范式文档，而是保留其核心精神；
- phase 路线主要通过文件命名表达，不在 Master Spec 维护大路线图。

### 4.4 GitHub 与仓库初始化阶段

AI 辅助完成：

- 初始化 Git 仓库；
- 创建私有 GitHub 仓库；
- 推送 AGENTS、Master Spec、设计文档、prototype、reference；
- 检查 `.DS_Store`、临时文件和敏感信息；
- 补充提交架构图。

人工确认仓库范围、提交内容和 GitHub 私有仓库地址。

---

## 5. Phase 实现中的 AI 使用

### 5.1 Phase 01：工程地基

Phase 01 建立项目工程底座。

AI 参与完成：

- Java / Spring Boot / Maven 后端骨架；
- React / TypeScript / Vite / Tailwind 前端骨架；
- Maven Wrapper 与根目录结构；
- 后端统一响应、tid、错误码、OpenAPI；
- MySQL / Flyway / Spring Data JDBC 持久化底座；
- K8s、ClickHouse、Prometheus 外部契约底座；
- Java package 结构整理；
- Phase 01 代码走查与稳定化。

人工重点控制：

- 根目录结构按标准 Java / frontend 工程组织；
- 不提前加入业务实体之外的无用抽象；
- 不使用物理外键；
- API 不引入 URL 版本号；
- `returnMessage` 保持 JSON 原生类型；
- Java 内部系统异常统一为 `-620`。

### 5.2 Phase 02：后端业务闭环

Phase 02 实现 PRD 中所有后端能力。

AI 参与完成：

- 集群读模型；
- task runtime、task step、状态机、orphan / timeout 收口；
- K8s UnitSet / Secret / ConfigMap / Pod delete 等资源生命周期契约；
- 集群创建 planning 与 execution；
- 集群创建稳定化 review；
- 集群删除；
- 凭据查看、复制、重置、审计；
- 健康诊断；
- 监控 summary / series；
- ClickHouse rolling restart；
- ClickHouse `2 -> 3` scale-up；
- Phase 02 后端整体稳定化 review。

后端实现过程中，AI 重点用于：

- 设计和复核异步任务状态机；
- 校验 Secret / password 不进入 DB、task params、step result、audit、日志、错误响应；
- 用 contract tests 锁定外部 adapter 与异常映射；
- 用 review phase 修复跨功能不一致；
- 对 ClickHouse 凭据引导进行 disposable runtime 验证，最终确认 CONFIG_INJECTION 策略。

人工重点控制：

- 不修改 UPMIO base source；
- 创建失败不自动回滚；
- 删除随底座清理 PVC 和数据；
- reset 凭据采用安全失败 / OUT_OF_SYNC 策略；
- rolling restart 与 scale-up 均通过 task 执行，不在同步 API 中做长操作；
- scale-up 必须用 sentinel 数据证明新副本追平。

### 5.3 Phase 03：前端业务闭环

Phase 03 实现 PRD 中所有前端能力。

AI 参与完成：

- 前端契约底座；
- 集群列表 / 详情；
- 任务中心；
- 集群创建；
- 集群删除；
- 健康诊断；
- 监控指标；
- 凭据管理；
- rolling restart 入口；
- scale-up 入口；
- Phase 03 前端整体稳定化 review。

前端实现过程中，AI 重点用于：

- 对齐后端 API contract；
- 处理 loading / empty / error / success 状态；
- 保持 task handoff 一致；
- 防止 unmount 后 setState 和迟到响应覆盖；
- 统一错误展示和敏感文本脱敏；
- 检查高风险操作的确认弹窗、禁用条件和状态隔离；
- 用组件测试覆盖关键交互。

人工重点控制：

- 前端不直接访问 Kubernetes、ClickHouse、Prometheus 或 Secret；
- prototype 只作为交互参考；
- 不新增 spec 外页面能力；
- operations Tab 中 rolling restart 与 scale-up 必须各自隔离提交状态；
- 凭据明文只能临时显示，错误后必须清理。

---

## 6. 关键人工决策

以下决策由人工确认，不是 AI 自动决定：

- MVP 范围只覆盖 ClickHouse 运维闭环，不扩展到备份恢复、权限、多租户等非目标。
- 项目基于 UPMIO，但不修改底座源码。
- 单目标 Kubernetes 集群、单管理员视图。
- 使用 Java 21 + Spring Boot、MySQL + Flyway、React + TypeScript + Vite + Tailwind。
- Password 只保存在 K8s Secret，DB 不保存明文、密文、hash 或历史。
- 删除集群顺应底座行为删除 PVC 和数据。
- 扩容只做单 shard 内 `2 -> 3`。
- 扩容验收必须证明新副本能读到扩容前写入的 sentinel 数据。
- 后端同步 API 不执行长耗时外部操作，统一通过 task。
- 不建立物理外键。
- API 不引入 URL 版本号。
- 后端统一响应体固定为 `time`、`tid`、`returnMessage`、`returnCode`。
- 通用错误码使用负数，Java 内部系统异常固定为 `-620`。
- phase spec 不默认读取所有设计文档，只读取当前 phase 明确依赖。

---

## 7. 质量控制方式

本项目把 AI 同时用于生成和审查，但所有完成结论必须有验证证据。

主要质量控制包括：

- 设计文档多轮交叉审查；
- confirmed phase spec 之后才实现；
- 每个 phase 对照 spec 验收；
- 后端执行 `./mvnw verify`；
- 前端执行 `bun run typecheck`、`bun run lint`、`bun run test`、`bun run build`；
- 提交前检查 staged diff；
- 提交前扫描敏感信息；
- 后端 Phase 02 和前端 Phase 03 分别做整体稳定化 review；
- review 阶段按 P0 / P1 / P2 / P3 分级，先修阻断问题，不顺手扩大范围。

本项目的敏感信息边界贯穿所有阶段：

- password；
- Secret data；
- token；
- kubeconfig；
- private key；
- JDBC URL；
- JDBC credential；
- SQL text；
- exception stack。

这些内容不得进入 DB、API response、task params、step result、audit、日志、前端展示、测试快照或提交内容。

---

## 8. 关键 Prompt 方式

本项目没有依赖一次性大而全 Prompt，而是使用可复用的短 Prompt 推动设计、实现、审核和验收。

### 8.1 设计文档评审

```text
评审 docs/design/ 下所有设计文档。
结合比赛介绍、运维需求文档和 docs/reference/ 底座能力，从产品范围、数据模型、技术架构、前后端边界、任务语义、安全边界、验收可执行性等维度审查。
优先输出问题、风险和跨文档不一致，不要只做摘要。
```

### 8.2 修复后核验

```text
我已按核验清单修复问题。
请逐项验证修复是否真的落到相关文档，并重新审查是否引入新的冲突。
如果没有问题，明确说明可以收口；如果仍有问题，按严重程度列出。
```

### 8.3 Phase Spec 讨论

```text
我们开始讨论下一个 phase。
每个细节都和我讨论，不要擅自决定。
先明确本 phase 的目标、范围、非目标、依赖、契约、测试和验收，再写 phase spec。
如非必要，勿增实体。
```

### 8.4 Confirmed Spec 实现

```text
执行当前 confirmed phase spec。
不要重复描述 AGENTS.md 和 Master Spec 的内容。
严格按 spec 范围实现，不新增非目标能力。
先补契约测试，再实现最小代码。
完成后运行门禁，更新 spec 状态，检查 staged diff 和敏感信息，用中文 Conventional Commit 提交并推送。
```

### 8.5 实现验收

```text
Phase 已完成并合并主分支。
请验收代码是否符合对应 phase spec。
重点检查：是否实现所有必需项、是否越界实现非目标、是否有不符合 Master Spec / AGENTS.md 的地方、门禁是否通过、是否存在敏感信息或不应提交文件。
```

### 8.6 Review / Stabilization

```text
执行 review / stabilization phase。
先按 P0 / P1 / P2 / P3 列 findings。
修复 P0 / P1 和低风险 P2；高风险 P2 先记录并上报。
不要新增产品能力，不生成独立 review report 文件，不处理 docs/ai-usage.md。
```

---

## 9. Skills / 工作流约束

Codex 侧使用 Skills / 工作流约束来减少目标漂移。

| Skill / 能力 | 使用场景 | 项目作用 |
| --- | --- | --- |
| `brainstorming` | 讨论 phase 边界、拆分功能、写草案前 | 先收敛目标、范围和取舍 |
| Codex `/goal` | confirmed phase spec 实现 | 锁定单阶段目标，持续推进实现和验证 |
| `receiving-code-review` | 处理 Claude Code 或人工审核意见 | 先验证建议，再决定采纳或反驳 |
| `test-driven-development` | 新增行为或修 bug | 先用测试锁定契约，再写实现 |
| `verification-before-completion` | 声称完成、提交、推送、合并前 | 强制运行验证命令，避免未验证就收口 |
| `finishing-a-development-branch` | phase 实现后合并与收口 | 规范 merge、验证和分支清理 |

这些流程让 AI 从“回答问题”转为“按工程规则交付”：

- 讨论阶段先明确边界；
- 实现阶段按 spec 和测试推进；
- 审核阶段优先找问题；
- 完成阶段必须给验证证据；
- 外部反馈必须经过技术判断，不盲目采纳。

---

## 10. AI 使用边界

本项目对 AI 使用设定了明确边界：

- AI 不能绕过 `docs/00_Master_Spec.md` 的 sealed decisions；
- AI 不能在 phase spec 未 confirmed 前实现 substantial change；
- AI 不能凭空扩大 MVP；
- AI 不能把 prototype 反向推导成新需求；
- AI 不能复制或修改 UPMIO 底座源码；
- AI 不能把敏感信息写入仓库；
- AI 不能把测试通过等同于产品决策完成；
- AI 生成的设计、代码和验收结论必须接受人工确认。

---

## 11. 当前交付状态

截至本文更新时：

- 设计文档已定稿并经过多轮交叉审查；
- Master Spec 与 AGENTS.md 已沉淀项目宪法和 AI 执行规则；
- Phase 01 工程地基已完成；
- Phase 02 后端能力已完成并通过整体稳定化 review；
- Phase 03 前端能力已完成并通过整体稳定化 review；
- PRD 中创建、查询、删除、诊断、监控、凭据、任务中心、滚动重启、扩容等 MVP 功能均已完成代码闭环；
- 最终仍需以 GitHub main 分支和门禁验证结果作为交付状态依据。
