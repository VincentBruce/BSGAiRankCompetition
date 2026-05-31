# Frontend Design 前端设计

版本：v1.0
日期：2026-05-27
状态：已定稿
关联文档：`PRD.md`、`DataModeling.md`

---

## 1. 文档定位

本文档用于把 Open Design 前端交互原型交付给后续 `TechDesign.md` 与实现规格说明。

本文档只定义原型的**交互语义、页面范围、信息层级与状态表达**，不定义后端 API、数据库结构、CRD YAML、SQL、任务编排细节或最终代码实现。

后续 `TechDesign.md` 应将本文档作为前端交互输入资产，但不得从原型 HTML 中推导新的产品需求或后端实现细节。

---

## 2. 原型资产

| 项 | 内容 |
|---|---|
| 原型工具 | Open Design |
| **相对路径（相对于本文档）** | **`opendesign/prototype.html`** |
| 项目内路径（相对于项目根） | `docs/design/opendesign/prototype.html` |
| 原型状态 | 已验收，可进入 TechDesign 阶段 |
| 页面语言 | 面向客户的运维产品口吻；必要技术词只出现在详情、证据或说明中 |

**原型文件的稳定引用路径为本文档同目录下的 `opendesign/prototype.html`**，直接在浏览器中打开即可查看交互原型；该文件完全自包含（无外部 CDN / 脚本 / 字体依赖），断网亦可打开。将 `docs/design/` 文件夹整体分享给他人时，接收方只需在该文件夹内找到 `opendesign/prototype.html` 即可定位原型。本文档不再保留任何本机绝对路径，确保跨机器可用。

---

## 3. 权威优先级

当原型与其它文档存在冲突时，按以下顺序解释：

1. `PRD.md`：产品范围、MVP、非目标、验收标准的最高权威。
2. `DataModeling.md`：数据事实来源、持久化边界、逻辑实体与任务模型的最高权威。
3. `FrontendDesign.md`：前端页面范围、交互语义、状态表达的信息源。
4. `docs/design/opendesign/prototype.html`：视觉布局、页面流转、交互参考资产。

原型中若出现 PRD 未定义的能力，不自动进入 MVP；后续实现必须以 PRD 和 DataModeling 为准。

### 3.1 术语映射（面向客户文案 ↔ PRD / DataModeling）

原型为客户口吻，对部分技术术语做了改写。下表给出权威对应，`TechDesign.md` 应以右列为准建模，**左列仅为展示文案**：

| 原型/页面用词 | PRD / DataModeling 术语 | 说明 |
|---|---|---|
| 所属环境 | Namespace（`Cluster.namespace`） | 同一字段，页面以"所属环境"展示 |
| 集群资源（诊断层） | K8S 层（`HealthCheckItem.layer=K8S`） | UnitSet / Pod / PVC / Service / Event 就绪检查 |
| 网络连通（诊断层） | NETWORK 层（`layer=NETWORK`） | 端口连通性检查 |
| 读写验证（诊断层） | SQL 层（`layer=SQL`） | 连通性 + 临时验证表写读 |
| 协调组件（诊断层） | KEEPER 层（`layer=KEEPER`） | Keeper 连接与副本只读状态 |
| 平台记录 | DB（控制面元数据） | 集群规格、任务、诊断索引 |
| 最近操作 / 最近任务 | 最近一条 `OperationTask.status` | 实时由任务派生 |

### 3.2 状态词 ↔ 后端枚举 / 派生状态映射

页面的可视化状态词需对齐后端事实。**注意区分**：部分状态词直接对应 DB 枚举，部分是后端实时**派生**的（无独立枚举字段）。`TechDesign.md` / 实现阶段规范文档以右列为准。

| 页面状态词 | 后端来源 / 枚举 | 性质 |
|---|---|---|
| 任务「进行中 / 待执行 / 成功 / 失败 / 超时」 | `OperationTask.status` = `RUNNING` / `PENDING` / `SUCCEEDED` / `FAILED` / `TIMEOUT` | DB 枚举 |
| 步骤「执行中 / 待执行 / 完成 / 失败 / 跳过 / 超时」 | `OperationTaskStep.status` = `RUNNING` / `PENDING` / `SUCCEEDED` / `FAILED` / `SKIPPED` / `TIMEOUT` | DB 枚举 |
| 「最近操作」文案（如「诊断中」「重启完成」「创建集群」） | 最近一条 `OperationTask` 的 `type` + `status` 组合 | 派生，无独立字段 |
| 诊断「通过 / 需关注 / 不通过」 | `HealthDiagnosis.overall_conclusion` = `PASS` / `WARN` / `FAIL` | DB 枚举 |
| 检查项结论（同上三态） | `HealthCheckItem.conclusion` = `PASS` / `WARN` / `FAIL` | DB 枚举 |
| 「就绪 / 就绪·需关注 / 创建中」 | K8s 运行态实时判定（UnitSet/Pod 就绪） | 派生，**非 DB 枚举**、不落库 |
| 监控「指标完整 / 部分指标缺失 / 等待采集 / 采集失败」 | 6 项指标的来源状态聚合（有数据 / 暂无数据 / 采集失败，见 `TechDesign.md` §9） | 派生，**非 DB 枚举** |
| 凭据「掩码 / 临时查看 / 不同步提示」 | 前端展示态；密码来自 K8s Secret，`OUT_OF_SYNC` 来自 `Credential.status` | 展示态不落库 |

---

## 4. 原型约束与推导边界

原型约束以下内容：

- 页面范围与导航层级。
- 用户从创建、查看、诊断、监控、运维、删除到凭据查看的主流程。
- 长耗时操作的进度展示方式。
- 健康诊断、监控指标、删除、扩容等状态的页面表达。
- 前端信息来源说明与"前端只展示后台聚合结果"的边界。
- 面向客户的主要文案方向。

原型不约束、且 `TechDesign.md` / 实现规格说明 / 实现阶段规范文档 **不得从原型推导**以下内容（应在 `TechDesign.md` 或后续实现阶段规范文档中按各自职责定义）：

- 后端 API endpoint、路径、请求/响应字段结构。
- 数据库表结构、物理索引、事务实现。
- Kubernetes CRD YAML、Operator 调用细节、PodMonitor 创建细节。
- ClickHouse SQL 全文。
- Prometheus 查询表达式。
- 前端组件名称与拆分、状态管理库、路由实现。
- 任务执行器/调度器实现、重试次数、超时阈值。
- 凭据重置实现细节。
- 最终 UI 的逐像素布局。

实现阶段可以调整视觉细节、组件布局和局部交互，但不得改变 PRD / DataModeling / TechDesign 定义的功能边界、数据来源边界和核心流程。

---

## 5. 页面范围

### 5.1 全局导航

左侧全局导航只保留三个入口：

- 集群列表。
- 任务中心。
- 信息来源。

健康诊断、监控指标、运维操作、凭据等功能不作为全局入口，它们位于集群详情内部。

### 5.2 集群列表

用途：

- 展示 ClickHouse 集群的生命周期摘要。
- 提供创建集群、查看详情、删除集群入口。

页面展示：

- 集群名称。
- 所属环境。
- ClickHouse 副本数。
- Keeper 副本数。
- 就绪状态。
- 监控状态。
- 最近操作。
- 创建时间。

交互：

- 搜索集群名或所属环境。
- 按状态筛选。
- 进入创建集群页。
- 进入集群详情页。
- 打开删除确认弹窗。

### 5.3 创建集群

用途：

- 提交创建 ClickHouse 集群的表单。
- 展示分阶段创建进度。

表单字段：

- 集群名称。
- 所属环境。
- ClickHouse 版本，默认 `26.3.9.8`。
- ClickHouse 副本数，支持 2 或 3。
- Keeper 副本数，固定为 3，只读展示。
- ClickHouse CPU。
- ClickHouse Memory。
- ClickHouse 数据盘大小。
- StorageClass，可选；为空时使用默认 StorageClass。
- 是否启用 Prometheus 采集。

创建阶段：

1. Keeper 创建中。
2. Keeper 就绪。
3. ClickHouse 创建中。
4. ClickHouse 就绪。
5. 初始健康诊断。

前端只提交创建请求；资源状态由系统后台聚合后展示。

### 5.4 集群详情

集群详情页包含以下 Tab：

- 概览。
- Unit / Pod。
- 健康诊断。
- 监控指标。
- 运维操作。
- 集群事件。
- 凭据。

详情页顶部展示：

- 集群名称。
- 所属环境。
- ClickHouse 副本数。
- Keeper 副本数。
- 就绪状态。
- 监控状态。
- 最近任务。
- ClickHouse 版本。

### 5.5 概览 Tab

用途：

- 汇总 ClickHouse 与 Keeper 的 UnitSet 状态。
- 展示 ClickHouse / Keeper Unit 与 Pod 的摘要。

页面表达：

- ClickHouse UnitSet 规格。
- Keeper UnitSet 固定 3 副本、quorum 状态。
- ClickHouse Units / Pods 就绪、资源和重启摘要。
- Keeper Units / Pods 就绪、资源和重启摘要。

### 5.6 Unit / Pod Tab

用途：

- 展示更细的 Unit / Pod 运行状态。

页面表达：

- ClickHouse UnitSet 明细。
- Keeper UnitSet 明细。
- Unit、Pod、阶段、就绪、CPU、内存、重启次数、节点、系统证据。
- Service 访问地址：Service 名称、类型、TCP / HTTP / interserver / Keeper 端口、集群内访问地址。
- PVC 信息：PVC 名称、所属 Unit、容量、StorageClass、绑定状态、所属组件。

运行状态、Service 与 PVC 均来自 Kubernetes，由系统后台归一化后返回前端；为只读快照，页面内不提供操作。

### 5.7 健康诊断 Tab

用途：

- 发起健康诊断。
- 展示四层健康诊断结果。

诊断层级：

- 集群资源。
- 网络连通。
- 读写验证。
- 协调组件。

页面表达：

- 总体结论：PASS / WARN / FAIL。
- 每层检查项的结论、原因和证据摘要。
- 健康诊断由系统后台执行，前端只展示聚合结果。

读写验证必须包含：

- 连通性检查。
- 创建临时验证表。
- 写入验证数据。
- 查询验证数据。
- 清理临时验证表。

临时验证表位于专用验证库，表名带 taskId 前缀；清理异常记录到任务或诊断结果，不改变已完成诊断任务的成功结论。

### 5.8 监控指标 Tab

用途：

- 展示基础监控指标。
- 展示监控采集状态与 PodMonitor 状态。

采集状态：

- 采集已启用。
- PodMonitor 已创建。
- Prometheus 部分可用。
- 若目标环境未安装 Prometheus Operator，系统会跳过 PodMonitor 创建。

基础指标：

- Pod CPU。
- Pod Memory。
- 查询 QPS。
- Active Parts。
- 副本状态。
- Mutation / Merge。

指标来源规则：

- Pod CPU / Pod Memory 来自 Prometheus，无 ClickHouse 系统表兜底。
- Prometheus 不可用时，Pod CPU / Pod Memory 显示采集失败。
- ClickHouse 业务指标可在 Prometheus 不可用或部分缺失时降级到 ClickHouse 系统表。
- 页面必须按指标标注来源：Prometheus、系统表兜底、采集失败。

### 5.9 运维操作 Tab

用途：

- 发起 Day2 运维动作。

仅包含两个动作：

- 滚动重启。
- 2 → 3 副本扩容。

滚动重启流程（步骤按当前 ClickHouse Unit 列表动态生成，2 或 3 个 Unit）：

1. 逐个 Unit 重启 + 步骤内健康验证（Pod Ready + SQL 可用），通过后再处理下一个。
2. 全部 Unit 完成后执行一次完整健康诊断。

滚动重启只针对 ClickHouse Unit，不重启 Keeper。

2 → 3 副本扩容流程：

1. 前置健康诊断；存在 FAIL 时拒绝扩容。
2. 提交 ClickHouse UnitSet 副本数为 3。
3. 新 Unit 就绪。
4. ClickHouse 拓扑识别。
5. 临时验证数据查询。
6. 扩容后健康诊断。

扩容验收证据必须包括：

- 平台记录与集群期望规格均为 3。
- 3 / 3 ClickHouse Unit / Pod 已就绪。
- `system.clusters` 中可见 3 个节点 / replica。
- `system.replicas` 显示 `active_replicas = 3`、`total_replicas = 3`、`is_readonly = false`、`queue_size` 在阈值内。
- 临时验证数据可在新增副本上查询到。

> 注：上述 `system.replicas` 的具体字段与 `queue_size` 阈值为原型展示的验收证据示例，PRD §6.4 只要求"`system.replicas` 中新副本状态正常"。具体校验字段、阈值与 SQL 以 `TechDesign.md` 为准，不从本原型推导为已定规格。

扩容失败时保留当前资源状态，不自动回滚到 2。

### 5.10 集群事件 Tab

用途：

- 展示 Kubernetes Event 的客户可读摘要。

页面表达：

- 时间。
- 对象。
- 类型。
- 原因。
- 系统摘要。

事件由系统后台归一化后展示，不由浏览器直连 Kubernetes。

### 5.11 凭据 Tab

用途：

- 展示初始管理账号。
- 支持临时查看、复制、重置。

页面表达：

- 凭据来源。
- 用户名。
- 密码掩码。
- 来源说明。

凭据规则：

- 密码来自 Kubernetes Secret。
- 默认掩码展示。
- 支持临时查看。
- 支持复制。
- 状态 `OUT_OF_SYNC` 时醒目提示"凭据不同步，需重新重置"，禁用复制并引导重新重置。
- 支持重置。
- 不长期明文展示。
- 不在前端或控制面数据库保存密码本体。

### 5.12 任务中心

用途：

- 展示跨集群操作任务记录。
- 说明任务执行规则。

任务类型范围：

- 创建集群。
- 删除集群。
- 健康诊断。
- 滚动重启。
- 副本扩容。
- 重置凭据。

页面表达：

- 任务 ID。
- 类型。
- 集群。
- 状态。
- 当前步骤。
- 开始时间。
- 结束时间。
- 失败原因。

任务中心不展示 `metrics-refresh` 或任何 PRD / DataModeling 未定义的操作任务类型。

### 5.13 信息来源

用途：

- 用客户可理解的方式解释页面信息来自哪里。
- 明确前端不会直接访问底层系统。

信息来源：

- 平台记录：集群规格、操作任务、任务历史、诊断报告索引。
- 集群状态：UnitSet、Unit / Pod、事件、Ready 状态。
- 凭据来源：Kubernetes Secret。
- 监控指标：Prometheus / ClickHouse 系统表。

边界：

- 前端不直接访问 Kubernetes。
- 前端不直接访问 Prometheus。
- 前端不直接访问 ClickHouse。
- 页面展示的是系统后台聚合后的状态、指标和证据摘要。

### 5.14 任务进度抽屉

用途：

- 展示当前长耗时操作的步骤进度。
- 展示任务历史摘要。

页面表达：

- 任务标题。
- 任务状态。
- 类型。
- 集群。
- 开始时间。
- 结束时间。
- 当前步骤。
- 步骤列表。
- 失败原因。

任务规则：

- 同一集群同一时间只允许一个进行中任务。
- 任务运行中，其它长耗时操作暂不可提交。
- 不提供取消按钮。
- 失败原因写入任务。

### 5.15 删除确认弹窗

用途：

- 删除集群前二次确认。

页面表达：

- 集群名称。
- 所属环境。
- 删除顺序说明。
- 失败处理说明。

删除流程：

1. 删除 ClickHouse UnitSet。
2. 等待 ClickHouse Unit / Pod 清理。
3. 删除 Keeper UnitSet。
4. 等待 Keeper Unit / Pod 清理。
5. 检查残留资源。
6. 输出清理结果。

删除失败时展示未清理残留资源和失败原因；删除请求允许重复发起，系统按当前资源状态继续清理；不提供强制删除。

### 5.16 凭据弹窗

用途：

- 临时查看和复制初始管理账号密码。

页面表达：

- 所属环境。
- Secret 名称。
- 用户名。
- 查看策略。
- 密码掩码。

交互：

- 临时查看后自动恢复掩码。
- 复制密码。
- 重置凭据。
- 状态 `OUT_OF_SYNC` 时禁用复制，提示重新重置。

---

## 6. 已确认交互

以下交互已锁定（细节见 §5 各页与 PRD），此处仅作索引：

- 创建：分阶段进度 + 任务进度抽屉。
- 删除：二次确认、ClickHouse 先于 Keeper。
- 健康诊断：可主动发起，展示 PASS / WARN / FAIL 分层结果；读写验证含临时表建 / 写 / 查 / 清。
- 监控：6 项指标按来源标注 + PodMonitor 状态。
- Day2：滚动重启逐 Unit 步骤内验证；2 → 3 扩容展示 ClickHouse 层验收证据。
- 凭据：临时查看 / 复制 / 重置。
- 任务：同一集群单活跃、不提供主动取消。

---

## 7. TechDesign 必须承接的结论

本节为 `TechDesign.md` **必须承接**的技术边界；与之对应的、**不得从原型推导**的实现细节见 §4。

`TechDesign.md` 需要从本原型承接以下技术边界：

- 前端只调用后端 API，不直连 Kubernetes / Prometheus / ClickHouse。
- 后端是运行态、指标和诊断证据的聚合入口。
- 长耗时操作统一通过操作任务展示进度。
- 任务进度需要支持步骤、当前状态、开始时间、结束时间和失败原因。
- 健康诊断是异步操作任务。
- 创建、删除、滚动重启、扩容、重置凭据均通过任务进度表达。
- 监控面板需要展示 PodMonitor 状态。
- 监控指标必须按指标粒度标注来源。
- Pod CPU / Pod Memory 无 ClickHouse 系统表兜底。
- ClickHouse 业务指标可系统表兜底。
- 密码只来自 Kubernetes Secret，前端只做临时查看和复制。
- 删除集群需要二次确认。
- 扩容仅支持 2 → 3，不支持 3 → 2。

---

## 8. 原型验收结论

本原型已覆盖 PRD 核心页面范围与主流程（集群生命周期 CRUD、健康诊断、Prometheus 监控对接、滚动重启、2 → 3 扩容），并体现 DataModeling 的核心边界（DB = 平台记录、K8s = 运行状态、Prometheus / 系统表 = 指标、Secret = 密码、操作任务表达长耗时动作、前端不直连底层）。逐项对照 PRD §4 非目标，原型均无越界。

本原型可作为 `TechDesign.md` 的已验收输入资产。
