# ClickHouse 运维管理软件 技术设计（契约级）

版本：v1.0
日期：2026-05-27
状态：已定稿
关联文档：`PRD.md`、`DataModeling.md`、`FrontendDesign.md`、`opendesign/prototype.html`（均同目录 / 子目录）

---

## 1. 文档定位与权威优先级

### 1.1 定位

本文档是**契约级技术设计文档**。它定义技术路线、模块边界、外部系统契约、数据事实来源、任务模型、降级策略和不可违反的技术约束。

**本文档不写**：

- 完整 REST endpoint 路径与请求 / 响应 JSON 结构。
- 数据库物理 DDL、字段物理类型、索引名。
- Java 类名、方法签名、包结构。
- Kubernetes CRD YAML、字段全集。
- 完整 ClickHouse SQL 全文。
- 完整 PromQL 表达式。
- 前端组件拆分、状态管理库、路由实现、逐像素布局。

**写作纪律**：本文档固定技术路线和系统级契约；依赖外部底座实际字段或实现细化的内容只定义契约。

### 1.2 权威优先级

冲突解释顺序按**层面**区分，不是一刀切：

- **产品范围 / 数据事实来源 / 前端交互语义**层面：`PRD.md` > `DataModeling.md` > `FrontendDesign.md` > `prototype.html` > 本文档。本文档不得引入 PRD 未定义的产品能力，不得改写 DataModeling 的数据真相边界。
- **技术选型、技术机制、以及上游文档明确「留给技术设计文档」的配置项**层面：本文档是权威，下游实现不得推翻第 3 节的技术决策与第 14 节的配置决策。

---

## 2. 输入资产与只读参考上下文

### 2.1 上游设计文档

`PRD.md`（产品需求）、`DataModeling.md`（逻辑数据模型）、`FrontendDesign.md`（前端交互语义）、`opendesign/prototype.html`（视觉与流转参考，只读）。

### 2.2 UPMIO 底座（外部契约，不可修改）

UPMIO 由三个开源项目构成，一律按**外部契约**对待；本项目不修改、不复制其实现代码，可只读核对 CRD 与行为语义：

| 项目 | 本项目使用方式 |
|---|---|
| `unit-operator` | 通过 `UnitSet` / `Unit` CRD 管理副本生命周期；通过 UnitSet 配置触发 PodMonitor 创建。本项目的核心依赖。 |
| `upm-packages` | 提供 `clickhouse/26.3.9.8` 与 `clickhouse-keeper/26.3.9.8` 包。决定可用版本与拓扑能力。 |
| `compose-operator` | **本项目不依赖**（无 ClickHouse 专属拓扑 CRD）。 |

底座能力边界（继承 PRD §1，作为不可逾越的技术约束）：单 shard；ClickHouse 2 或 3 replica；Keeper 固定 3；不支持多 shard、重分片、副本缩容、历史数据迁移。

> **外部契约对齐项**：`UnitSet` 的精确字段名、`apiVersion`、副本规格 / 存储 / 监控开关的具体配置路径由实现阶段对齐 `unit-operator` / `upm-packages` 的实际 CRD；本文档只定义所需能力（见 §6）。

### 2.3 原型资产

`opendesign/prototype.html` 为已验收的视觉与交互参考。前端实现承接其**信息层级与交互语义**，不把其 HTML class / id、颜色具体数值、布局像素当作技术规格（见 §12）。

---

## 3. 技术决策索引

本节是技术结论。每条编号稳定，后续实现只能细化，不得改写。

| 编号 | 决策 |
|---|---|
| **D01** | 控制面后端：**Java 21 LTS + Spring Boot 3.x**；构建工具使用 **Maven**。 |
| **D02** | 控制面元数据库：**MySQL**；schema 变更由 **Flyway** 管理。 |
| **D03** | 前端：**React + TypeScript + Vite + Tailwind**；包管理使用 **bun**；迁移原型的深色 + Neon Volt 设计 token。 |
| **D04** | Kubernetes 访问：**fabric8 Kubernetes Client**（CRD / 动态资源友好、informer/watch 支持完善、社区主流）。理由见 §3.1。 |
| **D05** | ClickHouse 访问：**ClickHouse JDBC driver**（clickhouse-java 项目）；SQL 统一走 JDBC 接口，不走 HTTP client / native client 路线。底层 wire 协议（native/HTTP）与 Maven 坐标由实现阶段定义。 |
| **D06** | Prometheus 访问：后端 **HTTP client** 调 Prometheus HTTP API；前端不直连。 |
| **D07** | 前端**不直连** Kubernetes / Prometheus / ClickHouse；后端是运行态、指标、诊断证据的**唯一聚合入口**。 |
| **D08** | 所有长耗时动作必须建模为 **OperationTask**；进度通过任务状态查询接口暴露。 |
| **D09** | 同一 Cluster 任意时刻最多一个 active（`PENDING`/`RUNNING`）OperationTask，**对所有 type 一视同仁**（含 `CREDENTIAL_RESET`）；DB 级强制。 |
| **D10** | 控制面只纳管**单个**目标 K8s 集群；连接方式由部署配置确定，支持 **in-cluster ServiceAccount** 与 **out-of-cluster kubeconfig** 两种。 |
| **D11** | **MySQL = 控制面元数据事实来源；K8s = 运行态事实来源**。运行态（UnitSet/Unit/Pod/PVC/Service/Event）与监控指标实时查询，不落库。 |
| **D12** | 密码只进 **K8s Secret**；DB 只存凭据引用与非敏感元数据；**绝不存**密码明文 / 密文 / hash / 历史密码。 |
| **D13** | **不修改** UPMIO 底座（`unit-operator` / `compose-operator` / `upm-packages`）。 |
| **D14** | **不依赖** `compose-operator`。 |
| **D15** | 本版本**无访问权限控制**（PRD 非目标），单一管理员视角；API 不做 authn/authz。 |
| **D16** | 异步任务执行：**进程内托管线程池**（Spring `TaskExecutor`）+ MySQL 持久化任务状态；**不引入**外部消息队列 / 调度中间件。本版本控制面**仅支持单实例部署**；多副本下进程内线程池需引入 leader 选举 / 分布式锁，不在本期范围内（见 §15.1）。 |
| **D17** | 任务**不可主动取消**（PRD）；只能自然结束、失败或超时。 |

### 3.1 D04 选型理由（fabric8 vs 官方 Java client）

选 fabric8：对 CRD（`UnitSet`）的动态 / 类型化操作更顺手，informer 缓存与 watch 重连成熟，DSL 简洁。官方 `kubernetes-client/java` 亦可用，但 CRD 操作更繁琐。后续实现不切换 Kubernetes 客户端。

---

## 4. 总体架构与数据流

### 4.1 组件架构图

```
┌─────────────────────────────────────────────────────────┐
│  Browser — React SPA (Vite + Tailwind)                   │
│  只调后端 REST；不直连任何底层系统                          │
└───────────────────────────┬─────────────────────────────┘
                            │ REST (JSON)
┌───────────────────────────▼─────────────────────────────┐
│  控制面后端 — Java / Spring Boot                          │
│                                                          │
│  在线请求路径          异步任务执行路径                     │
│  (REST handlers)       (TaskOrchestrator + 线程池)        │
│       │                       │                          │
│  ┌────┴───────────────────────┴────┐                     │
│  │ 适配层（每个外部系统唯一入口）      │                     │
│  │  K8sAdapter   ClickHouseSqlExec  │                     │
│  │  PrometheusClient  Persistence   │                     │
│  └──┬─────────┬──────────┬──────┬───┘                     │
└─────┼─────────┼──────────┼──────┼────────────────────────┘
      │fabric8  │JDBC      │HTTP  │JDBC
 ┌────▼───┐ ┌───▼────┐ ┌────▼───┐ ┌▼────────┐
 │ K8s API│ │ClickHouse│Prometheus│ MySQL    │
 │ + CRD  │ │ Units   │ │        │ │(元数据)  │
 │(UnitSet│ │(per-Unit│ │        │ │         │
 │ /Unit/ │ │ + 集群   │ │        │ │         │
 │ Pod...)│ │ Service)│ │        │ │         │
 └────────┘ └─────────┘ └────────┘ └─────────┘
   运行态      SQL/系统表    指标      事务性元数据
   (只读实时)  (只读实时)   (只读实时) (读写, 事实来源)
```

### 4.2 数据信任等级与访问路径

| 数据 | 信任 / 性质 | 来源 | 访问 |
|---|---|---|---|
| 集群身份、期望规格、任务、诊断、凭据引用、审计 | 事务性，事实来源 | MySQL | 读写 |
| UnitSet/Unit/Pod/PVC/Service/Event、就绪态 | 运行态，事实来源 | K8s API | 只读实时 |
| 监控指标 | 派生，可降级 | Prometheus / ClickHouse 系统表 | 只读实时 |
| 密码本体 | 敏感 | K8s Secret | 受控读写 |
| 临时验证表 | 瞬态 | ClickHouse 运行时 | 任务内创建即清理 |

**两条路径分离**：在线请求路径（列表 / 详情 / 指标查询，同步、低延迟）与异步任务执行路径（创建 / 删除 / 诊断 / 重启 / 扩容 / 重置，长耗时、经 OperationTask）。在线路径绝不阻塞在长耗时动作上。

---

## 5. 后端模块边界

模块划分原则：**每个外部系统只有一个适配模块；编排 / 业务模块不直接触达外部系统，统一经适配模块。**

| 模块 | 职责 | 触达的外部系统 |
|---|---|---|
| ClusterService | 集群聚合根 CRUD；组合 DB 元数据 + K8s 实时态为 `ClusterView` | 经 Persistence + K8sAdapter |
| TaskOrchestrator | OperationTask 生命周期、状态机、并发门控、超时、步骤推进、幂等 | Persistence；调度各业务执行器 |
| DiagnosisEngine | 四层健康诊断检查项编排与结论聚合 | 经 K8sAdapter / ClickHouseSqlExecutor / PrometheusClient |
| MonitoringAggregator | 6 项指标聚合，Prometheus 优先、按指标降级系统表 | PrometheusClient / ClickHouseSqlExecutor / K8sAdapter |
| CredentialService | 初始密码生成、查看 / 复制 / 重置、审计写入 | K8sAdapter（Secret）+ ClickHouseSqlExecutor + Persistence |
| K8sAdapter | fabric8 封装：UnitSet 创建 / 更新 / 删除、按 label 资源发现、Event/Pod/PVC/Service 查询、Pod 删除（滚动重启）、Secret 读写、PodMonitor CRD 探测 | K8s API |
| ClickHouseSqlExecutor | SQL 连通性检查、系统表查询、临时验证表写读清理 | ClickHouse Units |
| PrometheusClient | 指标查询、Prometheus 可用性判定 | Prometheus |
| Persistence | MySQL 元数据读写、约束与事务边界 | MySQL |

---

## 6. Kubernetes / UPMIO Operator 集成契约

### 6.1 连接与鉴权

按 D10，控制面连接单个目标集群，支持两种模式，由部署配置选择：**in-cluster ServiceAccount**（控制面跑在目标集群内）或 **out-of-cluster kubeconfig**（控制面在集群外）。后端启动时按配置初始化 fabric8 client，不在运行时切换集群。

### 6.2 我们需要从 UnitSet 得到的能力

控制面为每个集群创建**两个 UnitSet**：ClickHouse 与 Keeper。所需能力：

- 设定 replica 数（ClickHouse 2/3；Keeper 固定 3）。
- 设定容器规格（CPU / 内存）——ClickHouse 用用户输入值，Keeper 用预设小规格（§14）。
- 设定数据盘大小与 StorageClass——ClickHouse 用用户输入，Keeper 用预设小容量盘。
- 配置是否启用监控采集（触发 unit-operator 创建 PodMonitor）。
- 创建时设 `externalService.type=ClusterIP`，生成集群级 ClusterIP Service（`<unitset>-svc`）供集群级 SQL 访问。
- 读取 UnitSet / Unit / Pod 就绪态。

> 具体字段名 / apiVersion / 配置路径由实现阶段对齐实际 CRD。

### 6.3 创建顺序（PRD 强约束）

`Keeper UnitSet 创建 → Keeper 就绪 → ClickHouse UnitSet 创建 → ClickHouse 就绪 → 应用初始凭据 → 初始健康诊断`。任一步失败 / 超时 → 标记任务失败、保留已建资源、不自动回滚。

### 6.4 删除顺序（PRD 强约束）

`删除 ClickHouse UnitSet → 等 ClickHouse Unit/Pod 清理 → 删除 Keeper UnitSet → 等 Keeper Unit/Pod 清理 → 残留检查`。PVC 由底座随 Unit 拆除一并删除，控制面不提供保留选项。删除可重复发起，按当前资源状态续清，不提供强制删除。

### 6.5 标签体系（承接 DataModeling §7）

控制面自建资源统一打：`clusterId`、`clusterName`、`component`（`clickhouse`/`keeper`/`cluster`）、`managedBy`。具体 label key 命名见 §14。

### 6.6 资源发现与残留识别

删除与残留识别以 **`managedBy` + `clusterId` 标签实时发现**资源；operator 派生的 PVC / Pod / PodMonitor / ConfigMap 等按标签发现，**不依赖** `ClusterResource` 表的静态清单（该表仅记录控制面直建顶层资源）。删除安全校验以 K8s 侧 `managedBy` 标签为准。

### 6.7 PodMonitor 探测

创建集群时检测 **PodMonitor CRD 是否存在**：存在 → 在 UnitSet 配置中启用监控采集，由 unit-operator 派生 PodMonitor；不存在 → 跳过并在页面明确说明，ClickHouse 业务指标降级系统表、Pod CPU/内存展示采集失败，不阻断其余功能。控制面**不直接创建** PodMonitor。

### 6.8 就绪判定

UnitSet / Unit / Pod 就绪一律以 K8s status 实时判定，不落库。

### 6.9 Unit 地址构造约定

控制面使用 **Headless Service DNS** 构造逐 Unit 访问地址（格式：`<unit-name>.<unitset-name>-headless-svc.<namespace>.svc.cluster.local`），集群级 SQL 连集群 ClusterIP Service（`<unitset-name>-svc`，见 §6.2）。Unit 名称实时从 K8s 列举，**不落库**。

> **强制对齐项**：Headless Service 的精确名称、各端口号（**含 §8.2 集群拓扑检查所用的集群 Service 端口**），由实现阶段对齐 unit-operator 实际创建的 Service 资源和 CRD 端口字段后确认。若 unit-operator 不创建 Headless Service 而是按 Unit 创建独立 Service，地址格式随之调整，**须同步修订本节**，不得在实现阶段中静默调整（§1.2）。

### 6.10 滚动重启原语

逐 ClickHouse Unit 顺序执行（不重启 Keeper）：`delete 该 Unit 的 Pod → 底座 podAutoRecovery 重建（Unit 已启用 FailedPodRecoveryPolicy）→ 等 Pod/Unit 重新 Ready → ClickHouseSqlExecutor SQL 健康校验 → 下一个`；全部完成后执行一次健康诊断。原语只用 K8sAdapter（Pod 删除、就绪查询）+ ClickHouseSqlExecutor（SQL），不调用 unit-agent / GrpcCall（其 action 枚举无 restart）。

> 强制对齐项：Pod 重建的触发条件与时延（`FailedPodRecoveryPolicy.ReconcileThreshold` 等）在实现阶段对齐 unit-operator 实际行为后确认。

---

## 7. 异步任务与并发模型

### 7.1 状态机

- OperationTask：`PENDING → RUNNING → {SUCCEEDED | FAILED | TIMEOUT}`。
- OperationTaskStep：`PENDING / RUNNING / SUCCEEDED / FAILED / TIMEOUT / SKIPPED`（`SKIPPED` 仅表示前置失败导致后续未执行，不承载「按条件主动跳过」）。
- task type：`CREATE / DELETE / HEALTH_DIAGNOSIS / ROLLING_RESTART / SCALE_OUT / CREDENTIAL_RESET`。

### 7.2 执行模型（D16）

提交任务 = 在 MySQL 写入 `PENDING` 任务行（含规划好的步骤）+ 提交到进程内托管线程池；worker 推进步骤、实时更新 DB 中步骤状态与 `result_json`。前端轮询任务状态接口获取进度。无外部 MQ / 调度中间件。

### 7.3 并发门控（D09）与幂等（承接 DataModeling §5.3）

**单活跃任务**在 DB 级强制：提交任务时，在事务内获取目标 Cluster 级互斥，并检查是否已存在 active 任务——

- 无 active 任务 → 插入新任务。
- 已有 active 任务且请求 type **相同** → 返回该已有任务，**不比较 params、不修改在途参数**（删除请求据此可重复发起，由在途删除任务续清）。
- 已有 active 任务且请求 type **不同** → 返回冲突，携带当前 active 任务信息，不创建新任务（不排队、不抢占）。

> DB 级强制的具体实现（行锁 vs 独立 `active_task` 唯一表）由实现阶段定义。

### 7.4 超时

- 任务级：`deadline` 字段，超时 → `TIMEOUT`，保留已变更的实际资源状态。
- 步骤级：靠配置 + 运行时判定，**不**为每步存 `deadline`。
- 各类超时阈值默认值配置化，见 §14。

### 7.5 失败语义

失败不自动回滚，保留当前资源状态，写人可读 `failure_reason`（非异常堆栈）。滚动重启中某 Unit 未恢复健康则停止后续、不跳过、不回滚；扩容失败保留资源、不回滚到 2 replica。

### 7.6 任务与诊断的 1:N

`SCALE_OUT` 任务在扩容前触发 `PRE_SCALE` 诊断、扩容验收阶段触发 `POST_SCALE` 诊断，同一任务先后挂载两条诊断（1:N，顺序执行，不并发）。`PRE_SCALE` 于临时验证副本表写入哨兵数据，`POST_SCALE` 验证新增 Unit 可查询到该扩容前哨兵数据，以证明已有数据已在新副本追平。

### 7.7 进程重启与任务恢复

控制面进程重启后，进程内线程池中执行中的任务即丢失，**不自动恢复执行**。启动时扫描所有处于 `PENDING`/`RUNNING` 的孤儿任务，统一标记为 `FAILED`（`failure_reason`：控制面重启导致任务中断），保留已变更的实际资源状态，提示用户按当前状态重新发起。

> 标 `FAILED` 而非 `TIMEOUT`（后者专指 deadline 触发）。此清理是 D09「单活跃任务」正确性的前提；否则崩溃残留的 `RUNNING` 任务会永久阻塞该集群的后续操作。具体扫描逻辑在实现阶段定义。

### 7.8 扩容配置同步机制（SCALE_OUT 专属）

新 Unit 就绪后，若原有 Unit 尚未识别新拓扑，控制面对每个现有 ClickHouse Unit 执行 `SYSTEM RELOAD CONFIG`，轮询等待 `system.clusters` 可见节点数变为 3；超出可配置重试上限则任务 `FAILED`，不回滚（§7.5）。同步结果记入 `OperationTaskStep.result_json`。刷新间隔与重试次数配置化，见 §14.2；步骤编排由实现阶段定义。

**不采用的方案及理由**（防止实现阶段倒退）：

- 等待 ClickHouse 自动 watch 配置变化：依赖 `config_reload_interval`，不在控制面管控范围，时机不可预期。
- 重启 Unit Pod：引入计划外停机；重启逻辑属于 ROLLING_RESTART 路径，不应在 SCALE_OUT 内混用。
- 通过更新 UnitSet 触发 operator 重新 apply：行为透明度低，副作用不可控。

> **实现阶段对齐项**：`SYSTEM RELOAD CONFIG` 后 `system.clusters` 刷新是否同步完成，需实际环境测试确认，并据此校准重试间隔默认值。

---

## 8. 健康诊断引擎契约

### 8.1 四层与执行方式

四层：`K8S / NETWORK / SQL / KEEPER`。检查项**注册式**、各项**独立执行**，互不阻断。检查项明细见 PRD §6.2。

### 8.2 ClickHouse SQL 访问路径

- **集群拓扑检查**（`system.clusters` 可见性）：连集群 ClusterIP Service（`<unitset-name>-svc.<namespace>.svc.cluster.local:<port>`，由创建时 `externalService.type=ClusterIP` 生成；9000 为 ClickHouse native 协议已知默认端口，实现阶段与 §6.9 对齐 unit-operator 实际端口字段）。
- **逐副本状态检查**（`system.replicas`）与**端口连通**（TCP/HTTP/interserver per Unit）：连逐个 Unit 的地址 / 端口；地址构造规则见 **§6.9**。
- **Keeper 连通**（ClickHouse 到 Keeper、副本只读检测）：经 ClickHouse 侧验证。

连接经 ClickHouseSqlExecutor（ClickHouse JDBC driver）。具体 SQL 全文由实现阶段定义。

### 8.3 单项结论分类与超时不阻断

检查项按是否门控集群可用性分两类，决定其失败 / 超时的结论：

- **核心能力项**（如 UnitSet 未就绪、SQL 不通、Keeper 不可用、副本只读）：失败或超时 → **FAIL**。
- **非阻断咨询项**（如 Pod 重启次数偏高、监控采集暂不可用）：失败或超时 → **WARN**。

超时不单独定级，而是**继承该检查项的类别**。任意单项超时 → 置 `timed_out=true`，按其类别呈现 WARN/FAIL，**不阻断**其他项；最终结论包含该项。

> 每个 `check_key` 的具体类别归属、超时阈值与重试次数由实现阶段的检查项清单定义；本节只定分类原则。

### 8.4 结论聚合（PRD §6.2）

任一检查项 FAIL → 总 FAIL；无 FAIL 但有 WARN → 总 WARN；全 PASS → 总 PASS。

### 8.5 临时验证表

创建于**专用验证库**（库名 + 表名前缀见 §14），表名带 taskId 前缀避免冲突；流程：建表 → 写入 → 查询 → 清理。清理失败 → 记入 `HealthDiagnosis.temp_table_cleanup_status`，**不影响**任务成功结论。`temp_table_cleanup_status` 语义：`null`=未到清理步骤；`NOT_APPLICABLE`=无 SQL 写读项；`SUCCEEDED`/`FAILED`=清理结果。SCALE_OUT 例外：写入在 `PRE_SCALE`、查询与清理在 `POST_SCALE`（见 §7.6）。

### 8.6 实时进度与完成判定

- HealthDiagnosis 行在运行期即创建，`overall_conclusion` 此时为空；以 `finished_at` 非空作为完成标志，完成时写入总结论。
- HealthCheckItem 行在**单项完成时插入**（`conclusion` 非空、无 RUNNING 占位行）；实时进度 = 已完成检查项数 + 按层的 OperationTaskStep。

### 8.7 任务状态与诊断结论分离（承接 DataModeling §6）

诊断 FAIL 是否令任务 FAILED，取决于 `trigger_source`：

| trigger_source | 诊断 FAIL 是否令任务 FAILED |
|---|---|
| `MANUAL` / `POST_CREATE` / `POST_RESTART` | 否 |
| `PRE_SCALE` / `POST_SCALE` | 是 |

---

## 9. 监控指标聚合契约

### 9.1 指标与来源

6 项基础指标：Pod CPU、Pod 内存、查询 QPS、Active Parts、副本状态、Mutation/Merge。**Prometheus 优先**。

### 9.2 按指标粒度降级

| 指标 | Prometheus 不可用 / 未提供该指标时 |
|---|---|
| Pod CPU / 内存（K8s 层） | **无系统表兜底** → 展示采集失败 + 具体原因 |
| 查询 QPS / Active Parts / 副本状态 / Mutation/Merge（ClickHouse 业务层） | 降级到 ClickHouse 系统表 |

**降级是按指标粒度的**，不做整页全局降级。

**空结果 vs 缺该指标（可执行判定）**：Prometheus 成功返回但结果集为空（窗口内无值）→ **暂无数据，不触发降级**；降级仅由 Prometheus 不可用或未提供该指标（无该序列）触发。

**三态区分（可执行口径）**：每个指标只有三种呈现终态——

- **有数据**：来源成功返回且有可展示值（**数值 0 也算有数据**，如新建集群 QPS=0、Active Parts=0）。
- **暂无数据**：来源成功返回但结果集为空、无可导出的值（如集群尚无复制表时 `system.replicas` 为空 → 副本状态暂无数据）。
- **采集失败**：来源报错 / 超时 / 不可用（Pod CPU·内存在 Prometheus 不可用时即此态，无系统表兜底）。

低流量 / 空库下「暂无数据」为合法呈现，与 PRD §11 三态验收一致，不计为验收失败。

### 9.3 Prometheus 不可用定义

连接失败、请求超时、认证失败、返回非成功响应——任一即视为不可用。

### 9.4 来源标注与语义一致性

每个指标卡片必须标注当前来源：**Prometheus / 系统表兜底 / 采集失败**。兜底指标（系统表）与 Prometheus 指标**统计口径可能不一致**（Prometheus 多按速率、系统表多为累计值差分），用独立标签 / 说明，**不与 Prometheus 指标混为同一条连续曲线**；只承诺趋势参考，不承诺等价。

### 9.5 PodMonitor 状态

监控面板展示 PodMonitor 是否创建及采集状态（见 §6.7）。

---

## 10. 凭据与安全契约

- **初始管理账号**：创建集群时系统自动生成密码。DB 仅存 Credential 引用（secret 名 / namespace / username_key / password_key / username / type / status），不存密码本体（D12）。
- **凭据生效**：集群就绪后，控制面经后端 SQL 执行入口（底座包已开启 `access_management`）创建管理账号并应用该密码；**Secret 仅在 SQL 应用成功后写入**，保证 Secret 与 ClickHouse 一致。不修改底座包模板。
- **查看 / 复制**：后端按引用读 Secret，按安全策略返回（默认掩码、临时查看后恢复掩码），并写一条 AuditLog（不含密码）。
- **重置**：任务内持有旧 / 新密码 → 经 SQL 改为新密码 → 成功后更新 Secret 与 `rotated_at`/`status`。失败补偿：SQL 失败 → Secret 不变、任务 `FAILED`（旧密码有效）；SQL 成功但 Secret 写失败 → 任务内用旧密码经 SQL 回退，回退成功则任务 `FAILED`（净未变），回退失败则置 `OUT_OF_SYNC` + 任务 `FAILED`，需人工重新重置。以一条 `CREDENTIAL_RESET` OperationTask 承载（轮转历史以该任务为权威），同时写 `action=CREDENTIAL_RESET` 的 AuditLog。
- **当前凭据收敛**：每个 `(cluster_id, credential_type)` 仅一条当前记录，无 SUPERSEDED 历史行。
- **访问控制**：本版本无 authn/authz（D15），单一管理员视角；离散安全审计事件（查看 / 复制 / 重置）记入 AuditLog。底座内置免密 `default` 账号的禁用与网络访问控制不在本版本范围。

---

## 11. MySQL 持久化落地原则

DataModeling 的逻辑实体落 MySQL。本文档不写 DDL、字段物理类型、索引名；这些由实现阶段定义。本节只定原则。

### 11.1 JSON 字段

`OperationTask.params`、`OperationTaskStep.result_json`、`HealthCheckItem.evidence_json` 用 MySQL JSON 类型承载结构化产出。**唯一性 / 外键约束不依赖 JSON 列内容**（MySQL 无法对 JSON 内部直接建约束）。

### 11.2 必须 DB 级强制的约束

| 约束 | 落地原则 |
|---|---|
| active 集群名唯一 `(name, namespace)` where `deleted_at` 为空 | MySQL **无 partial unique index** → 用「删除标记纳入唯一键」模式（活跃行取固定哨兵值、已删除行取唯一值），使已 DELETED 集群不阻止同名重建。落地细节在实现阶段定义。 |
| 单活跃任务（每 Cluster） | §7.3 的行锁 / 独立 `active_task` 唯一表，二选一在实现阶段定。 |
| 凭据唯一 `(cluster_id, credential_type)` | DB 唯一约束。 |
| 任务步骤 `(task_id, seq)` 唯一；检查项 `(diagnosis_id, check_key)` 唯一 | DB 唯一约束。 |

### 11.3 软删除不变量

`deleted_at` 是「集群是否逻辑删除」的权威字段；不变量 `lifecycle_phase=DELETED ⟺ deleted_at 非空`，二者同步维护。`DELETING` / `DELETE_FAILED` 对应 `deleted_at` 仍为空。

---

## 12. 前端技术与交互边界

- **技术**：React + TypeScript + Vite + Tailwind（D03）。迁移原型的深色 / Neon Volt **设计 token**；HTML class/id、颜色具体数值、布局像素、组件拆分**不是技术规格**，实现可调。
- **页面范围**（承接 FrontendDesign）：全局导航三入口（集群列表 / 任务中心 / 信息来源）；集群详情 7 个 Tab（概览 / Unit·Pod / 健康诊断 / 监控指标 / 运维操作 / 集群事件 / 凭据）；创建集群分阶段进度；任务进度抽屉；删除确认弹窗；凭据弹窗。
- **数据边界**（D07）：前端只调后端 REST，不直连 K8s / Prometheus / ClickHouse；展示的是后端聚合后的状态 / 指标 / 证据摘要。
- **长耗时操作**：通过任务进度抽屉**轮询**任务状态接口展示步骤进度（本版本不假设 WebSocket；轮询间隔配置化，见 §14）。
- **承接的交互语义**：指标来源标注、凭据默认掩码 / 临时查看、删除二次确认、滚动重启逐 Unit 步骤内健康验证、扩容 ClickHouse 层验收证据。
- **不得**从原型推导 PRD 未定义的新需求。

---

## 13. REST API 资源边界

只定**资源与动作粒度**；endpoint 路径、请求 / 响应 JSON 由实现阶段定义。

| 资源 | 动作粒度 |
|---|---|
| Cluster | 创建、列表（含派生的就绪 / 监控 / 最近操作状态）、详情（ClusterView）、删除 |
| Cluster 运行态子资源 | 查询 UnitSet / Unit / Pod / PVC / Service / Event（只读，来自 K8s） |
| OperationTask | 列表（跨集群任务中心）、详情（步骤进度）、按集群发起各 type 任务（创建 / 删除 / 诊断 / 重启 / 扩容 / 重置）、状态轮询 |
| HealthDiagnosis | 发起（异步任务）、查询结果（总结论 + 分层检查项明细） |
| Monitoring | 查询 6 项指标（含来源标注与降级状态）、PodMonitor 状态 |
| Credential | 查看（受控）、复制、重置 |
| SourceInfo | 信息来源说明（静态聚合） |

**统一约束**：长耗时动作一律返回 OperationTask 引用，进度查任务状态接口；API 边界的失败信息为人可读 `failure_reason`，非异常堆栈。

---

## 14. 配置与预设值决策

本节固定全局命名和预设策略；可调阈值保持配置化，默认值由实现阶段定义。

### 14.1 固定配置

| 项 | 决策 |
|---|---|
| label key 命名 | `clickhouse-ops.upm.io/cluster-id`、`clickhouse-ops.upm.io/cluster-name`、`clickhouse-ops.upm.io/component`；纳管标识 `app.kubernetes.io/managed-by=clickhouse-ops`。实现阶段校验其与 unit-operator 既有 label 约定的兼容性。 |
| 临时验证库名 | `__upm_chops_healthcheck`（双下划线前缀，避免与业务库冲突）。 |
| 临时验证表前缀 | `verify_<taskId>_`。 |
| Keeper 预设规格 | 固定 **1 core / 2Gi 内存 / 20Gi 盘**，不暴露给用户。实现阶段仅负责验证与 upm-packages 的 clickhouse-keeper 包兼容；若不兼容，必须修订本文档，不得在实现阶段直接调整（见 §1.2）。 |

### 14.2 配置化参数

- 各类超时：Keeper 就绪、ClickHouse 就绪、删除清理、滚动重启等待、扩容新 Unit 就绪 / 拓扑识别、单项检查超时。
- 诊断判定阈值：Pod 重启次数、Warning Event 时间窗口。
- 前端任务进度轮询间隔。
- 扩容配置同步（§7.8）：`SYSTEM RELOAD CONFIG` 后等待刷新间隔（默认值由实现阶段测试确认）、单次同步最大重试次数。

---

## 15. 非显而易见约束、实现阶段事项与技术依赖排序

### 15.1 非显而易见的技术约束

- **MySQL 无 partial unique index** → active 集群名唯一需「删除标记纳入唯一键」技巧（§11.2），不能简单 `UNIQUE(name, namespace)`。
- **MySQL JSON 列不能直接建唯一 / 外键约束** → 任何唯一性不得依赖 JSON 内容。
- **扩容后原 Unit 可能未识别新拓扑**（PRD §10.3）→ ClickHouse 层验收**强制**包含 `system.clusters` 拓扑确认；原 Unit 未识别时，系统对每个现有 ClickHouse Unit 执行 `SYSTEM RELOAD CONFIG` 并轮询重试，机制与选型依据见 **§7.8**；不提供用户手动入口。
- **ClickHouse `/metrics` 可能不含全部业务指标**（PRD §10.2）→ 上线前须验证采集完整性，否则业务指标走系统表兜底。
- **Prometheus 速率指标 vs 系统表累计差分语义不一致**（PRD §10.4）→ 兜底指标独立标注，不与 Prometheus 混为一条连续曲线。
- **Keeper 奇数仲裁**：固定 3 replica，**不可同时重启多数 Keeper**；滚动重启**只针对 ClickHouse Unit，不重启 Keeper**。
- **扩容期望值语义**：向 UnitSet 提交 replica 规格变更后 `Cluster.ch_replicas` 即更新为 3；扩容失败**不回滚**该期望值（与 K8s 实际状态保持一致，DataModeling §3.1）。
- **D16 单进程假设**：进程内线程池不跨实例。若部署**多副本**，§7.3 的 DB 行锁可跨实例保证单活跃任务，但内存线程池的任务执行需引入 leader 选举 / 分布式锁。本版本按单实例部署，多副本执行模型不在本期范围内（D16 已密封）。
- **`lifecycle_phase` 关键转换规则**（防止实现阶段误推）：CREATE 任务提交 → `CREATING`；ClickHouse 就绪且初始凭据应用成功 → `RUNNING`（**初始健康诊断结论不阻塞此转换，见 PRD §6.1**）；任一步骤失败或超时 → `CREATE_FAILED`；DELETE 任务提交（含从 `CREATE_FAILED` / `RUNNING`）→ `DELETING`；全资源清理完成 → `DELETED`；DELETE 步骤失败或超时 → `DELETE_FAILED`；`DELETE_FAILED` 重新提交 DELETE → `DELETING`。完整转换表（含触发者、前置条件、与 K8s 就绪的精确对应）由实现阶段定义。

### 15.2 实现阶段事项

DDL 与字段物理类型 / 索引名；REST endpoint 路径与请求响应 JSON；完整 ClickHouse SQL；完整 PromQL；UnitSet 精确 CRD 字段 / apiVersion；Java 类 / 方法 / 包结构；前端组件拆分与状态管理；各超时 / 诊断阈值 / 轮询间隔默认值；ID 生成策略；历史数据保留周期；单活跃任务 DB 强制的精确机制（行锁 vs 唯一表）；Keeper 预设规格兼容性校验；label key 与 unit-operator 约定的兼容性校验；`Cluster.lifecycle_phase` 完整状态转换表（触发者、前置条件、与 K8s 就绪的精确对应关系；关键规则见 §15.1）。

### 15.3 技术依赖排序（供实施路线图规划参考）

本文档**不写命名的实施路线图**（那属于上层实施规划的职责），只给技术依赖顺序：

```
基座层（一切的前提）
  └─ MySQL 持久化 + K8sAdapter + TaskOrchestrator
        │
集群生命周期 CRUD（创建 / 查询 / 删除）  ← 依赖基座
        │
健康诊断引擎  ← 依赖 K8sAdapter + ClickHouseSqlExecutor
        │
监控指标聚合  ← 依赖 K8sAdapter + PrometheusClient + ClickHouseSqlExecutor
        │
Day2 运维（滚动重启 / 2→3 扩容）  ← 依赖 TaskOrchestrator + DiagnosisEngine
        │
凭据查看 / 复制 / 重置  ← 依赖 CredentialService + Secret（与上面并行）
        │
前端 mock 开发  ← REST 资源边界确定后即可并行
        │
前端真实联调  ← 随各后端资源就绪推进
```
