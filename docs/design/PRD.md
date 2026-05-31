# ClickHouse 运维管理软件 PRD

版本：v1.0
日期：2026-05-26
状态：已定稿

## 1. 背景

UPMIO 是由 `unit-operator`、`compose-operator`、`upm-packages` 三个开源项目构成的云原生数据库运维底座。本项目目标是基于这一底座，开发一个 ClickHouse 运维管理控制面，覆盖集群从创建到下线的核心运维流程。

本项目不修改上述三个基础项目，而是在上层开发控制面能力，通过后端调用 Kubernetes API 和 UPMIO CRD 实现运维管理功能。

当前底座能力边界：

- `upm-packages` 已包含 `clickhouse/26.3.9.8` 和 `clickhouse-keeper/26.3.9.8` 包。
- `unit-operator` 支持 `UnitSet` / `Unit` 生命周期管理，并支持通过 UnitSet 配置创建 PodMonitor。
- `compose-operator` 当前没有 ClickHouse 专属拓扑 CRD，本项目不依赖 `compose-operator`。
- ClickHouse 包当前支持单 shard、2 或 3 个 replica；不支持多 shard、重分片和历史数据迁移。

本版本管理单个目标 Kubernetes 集群，控制面与目标集群的连接方式由部署配置确定；不做多 Kubernetes 集群纳管。

## 2. 词汇表

| 术语 | 定义 |
|---|---|
| 集群 | ClickHouse UnitSet 与 Keeper UnitSet 的组合，作为一个整体管理单元 |
| Unit | `unit-operator` 管理的副本单元，通常对应一个实际运行的 Pod |
| 节点（ClickHouse 视角） | ClickHouse 集群配置中可见的副本节点，通常与一个 ClickHouse Unit 对应 |
| 就绪 | 该资源的所有 Unit / Pod 均处于可用状态 |
| 健康诊断 | 系统对集群执行的一组完整标准化检查，覆盖 Kubernetes / 网络 / SQL / Keeper 四层，输出 PASS / WARN / FAIL 结论 |
| 步骤内健康验证 | 变更类操作中每个步骤执行后，对受影响 Unit 进行的轻量级可用性验证，通常包括 Pod 就绪和 SQL 可用，不替代完整健康诊断 |
| 操作任务 | 一次正在执行或已结束的运维动作实体，包含任务步骤、当前状态和失败原因 |
| 操作记录 | 操作任务完成后留下的历史条目，用于审计和回溯 |
| Kubernetes Event | Kubernetes 集群自动产生的资源事件，与操作记录独立 |

## 3. 产品目标

- 提供统一控制面，使运维人员可通过页面或 API 完成 ClickHouse 集群生命周期管理，无需直接操作 kubectl 或 Kubernetes 资源。
- 提供标准化健康诊断能力，输出明确可读的验收结论，而不是原始异常信息。
- 提供基础监控视图，使运维人员无需直接访问 Prometheus 即可查看关键指标。
- 提供受控的 Day2 运维动作，每步操作有状态反馈，异常时可定位原因。

## 4. 非目标

- 不做业务层数据库管理（建表、数据导入、业务查询管理）。
- 不修改 `unit-operator`、`compose-operator`、`upm-packages`。
- 不做 ClickHouse 多 shard 和重分片。
- 不做副本缩容，包括 3 → 2 replica。
- 不做历史数据迁移。
- 不做备份与恢复。
- 不做告警规则管理。
- 不做多租户、计费和审批流程。
- 不做访问权限控制，本版本以单一管理员视角访问所有资源。

## 5. 用户角色

**数据库运维人员**：负责 ClickHouse 集群部署、上线验收、日常监控、变更操作和异常定位。关注集群整体状态、操作是否成功、副本状态、Keeper 状态、写入可用性和扩容后的数据完整性。

## 6. 需求范围

本项目收敛为以下 4 个核心场景。

### 6.1 集群生命周期 CRUD

支持创建、查询和删除 ClickHouse 集群相关资源。

#### 创建集群

用户通过页面或 API 填写参数后发起创建，系统保证 Keeper 就绪后再创建 ClickHouse Unit。

创建参数：

- 集群名称
- Namespace
- ClickHouse 版本，默认 `26.3.9.8`
- ClickHouse replica 数，支持 `2` 或 `3`
- Keeper replica 数，固定为 `3`（Keeper 依赖奇数节点构成投票仲裁，3 是最小高可用配置）
- CPU / Memory，仅适用于 ClickHouse Unit；Keeper Unit 使用系统预设小规格，具体值由技术设计文档定义
- 数据盘大小，仅适用于 ClickHouse Unit；Keeper Unit 使用系统预设小容量数据盘
- StorageClass，可选；未填写时使用集群默认 StorageClass；若集群不存在默认 StorageClass，则创建前校验失败并提示用户选择
- 是否启用监控采集，默认启用

创建过程中，页面展示分阶段进度：Keeper 创建中 → Keeper 就绪 → ClickHouse 创建中 → ClickHouse 就绪 → 初始健康诊断。

系统在创建集群时自动生成初始管理账号密码并安全保存，不要求用户手动填写固定密码。创建完成后，系统提供初始连接信息查看能力。初始管理密码默认不明文长期展示，仅支持按安全策略查看、复制或重置。

创建任务的最终状态以 Kubernetes / Operator 资源就绪为标志。初始健康诊断的结论作为附带信息展示，不改变创建任务的成功或失败状态；诊断 WARN 或 FAIL 时，用户应在集群创建完成后单独排查。

创建前置条件：

- Namespace 必须已存在；若不存在，创建失败并提示用户选择已有 Namespace。
- 同一 Namespace 下集群名称必须唯一；若同名集群或同名残留资源已存在，创建失败并提示用户处理后重试。

#### 查询集群

支持查询：

- 集群列表，含名称、Namespace、ClickHouse replica 数、Keeper replica 数、就绪状态、监控状态、最近操作状态、创建时间
- UnitSet 状态（ClickHouse 与 Keeper 分别展示）
- Unit 列表与 Pod 列表
- Service 访问地址
- PVC 信息
- 最近 Kubernetes Event
- 操作任务与操作记录

#### 删除集群

用户发起删除后，系统弹出二次确认提示。确认后系统以安全顺序清理运行资源（ClickHouse 资源先于 Keeper 资源），并在完成后展示清理结果。

删除失败时，系统展示未清理的残留资源和失败原因，允许用户重复发起删除并按当前资源状态继续清理，不提供强制删除。

生命周期操作中的长耗时步骤必须有超时控制。超时后操作任务进入失败状态，并保留已创建或已删除的实际资源状态供用户查看。具体超时阈值由技术设计文档定义，并支持配置化调整。

若分阶段创建过程中某一步失败或超时，系统标记创建任务失败，保留已创建资源并展示失败原因；用户可通过删除集群流程清理残留资源，系统不自动回滚。

#### 验收标准

- 能通过页面或 API 创建 ClickHouse + Keeper 两类 UnitSet。
- 创建时 Keeper 就绪后再启动 ClickHouse，页面能展示分阶段进度。
- 能查看 UnitSet、Unit、Pod、PVC、Service、Kubernetes Event 状态。
- 能删除集群并展示资源清理结果。

---

### 6.2 健康诊断

支持对新建或运行中的集群执行健康诊断，输出结构化的验收结论。

健康诊断常用于新集群上线验收，也可用于运行中集群的日常检查和变更后复检。

健康诊断作为异步操作任务执行，页面通过任务状态查询能力展示实时进度与最终结果。

#### 检查项

**Kubernetes / Operator 层**：

- Keeper UnitSet 和 ClickHouse UnitSet 是否就绪
- 所有 Unit 和 Pod 是否就绪
- Pod 重启次数
- PVC 绑定状态
- Service 是否存在
- 近期是否存在 Warning Event

**网络层**：

- ClickHouse TCP、HTTP、interserver 端口连通性
- Keeper 端口连通性

**ClickHouse SQL 层**：

- 基础连通性验证
- 集群拓扑可见性验证（`system.clusters`）
- 副本状态验证（`system.replicas`）
- 写入与读取可用性验证（创建临时验证表、写入、查询、清理）

**Keeper 层**：

- ClickHouse 到 Keeper 连接可用
- 副本表未进入只读状态

#### 诊断结论

| 结论 | 含义 |
|---|---|
| PASS | 所有关键检查通过 |
| WARN | 存在非阻断问题，例如 Pod 重启次数偏高、监控采集暂不可用 |
| FAIL | 核心能力不可用，例如 UnitSet 未就绪、SQL 不通、Keeper 不可用、副本只读 |

判定阈值由技术设计文档定义，并支持配置化调整，包括 Pod 重启次数、Warning Event 时间窗口和单项检查超时阈值。本 PRD 只定义 PASS / WARN / FAIL 的语义边界，不锁定具体数值。

总结论按以下规则聚合：任意检查项为 FAIL，总结论为 FAIL；无 FAIL 但存在 WARN，总结论为 WARN；所有检查项 PASS，总结论为 PASS。

#### 验收标准

- 页面能发起一次健康诊断，健康诊断以异步操作任务形式执行。
- 后端返回每个检查项的结论和失败原因（人可读，非异常堆栈）。
- 页面展示总状态和明细列表。
- 任意单项检查超时后，该检查项以 WARN 或 FAIL 形式呈现，不阻断其他检查项执行，最终结论包含该项。
- 健康诊断任务的实时进度与最终结果可通过任务状态查询接口获取。

健康诊断和扩容验证使用的临时表创建于专用数据库，表名带操作任务 ID 前缀以避免冲突，验证完成后由系统自动清理。清理失败时记录到操作任务中，但不影响任务成功结论；具体数据库名与表名前缀由技术设计文档定义。

---

### 6.3 Prometheus 监控对接

支持在创建集群时启用监控采集，并在集群详情页展示基础指标面板。

#### 监控采集

创建 ClickHouse UnitSet 时可配置启用监控采集。若目标集群已安装 Prometheus Operator，`unit-operator` 会创建对应 PodMonitor，Prometheus 自动开始采集 ClickHouse 指标。

#### 指标面板

集群详情页提供基础指标面板，展示：

- Pod CPU 使用率
- Pod Memory 使用率
- ClickHouse 查询 QPS
- Active Parts 数量
- 副本状态
- Mutation / Merge 基础状态

#### 指标来源

优先从 Prometheus 查询。若 Prometheus 不可用，后端仅对 ClickHouse 业务指标降级至系统表获取等效指标，页面展示当前指标来源和 Prometheus 不可用原因。

Prometheus 连接失败、请求超时、认证失败或返回非成功响应时，视为 Prometheus 不可用。若 Prometheus 可用但单个指标结果为空，则仅该指标视为暂无数据；若部分指标缺失，则按指标粒度降级到系统表兜底，不做整页全局降级。

系统表兜底仅适用于 ClickHouse 业务指标，包括查询 QPS、Active Parts、副本状态、Mutation / Merge。Pod CPU / Memory 属于 Kubernetes 层指标，无系统表兜底；Prometheus 不可用时这两项展示为采集失败，并展示具体原因。

#### 验收标准

- 创建集群时可配置启用监控采集。
- 若环境支持 PodMonitor，能看到 PodMonitor 被创建。
- 页面能展示指标面板定义的全部基础指标。
- Prometheus 不可用时，页面明确展示原因；ClickHouse 业务指标展示系统表兜底结果，Pod CPU / Memory 展示采集失败。
- Prometheus 整体可用但部分指标缺失时，仅缺失指标降级至系统表，其他指标继续从 Prometheus 查询；页面按指标粒度标注当前来源。

---

### 6.4 运维变更闭环

支持两个 Day2 运维动作：滚动重启和副本扩容。

#### 滚动重启

面向 ClickHouse Unit 的逐个顺序重启，不允许同时重启所有 Unit。

流程要求：

1. 用户发起滚动重启。
2. 系统逐个对 ClickHouse Unit 执行重启。
3. 每个 Unit 重启后，系统执行步骤内健康验证，确认该 Unit 恢复健康后，再处理下一个 Unit。
4. 全部 Unit 重启完成后，自动执行一次健康诊断。
5. 页面全程展示当前处理的 Unit、每步状态和最终结果。

若某个 Unit 重启后未恢复健康，系统停止后续 Unit 重启，标记操作任务失败并保留失败原因，不跳过失败 Unit，不自动回滚。

#### 副本扩容

扩容范围：ClickHouse 单 shard 内 replica 数从 `2` 扩到 `3`。

扩容前置条件：

- 当前 ClickHouse replica 数必须为 `2`。
- 集群不存在正在执行的变更类操作。
- 系统在扩容启动时自动执行一次健康诊断；存在 FAIL 结论时拒绝启动扩容，并展示具体失败检查项。

流程要求：

1. 用户发起扩容。
2. 系统更新 ClickHouse UnitSet 副本数配置。
3. 系统等待新 Unit 创建并就绪。
4. 系统确认新 Unit 已加载集群配置（`system.clusters` 中可见该节点）。
5. 若原有 Unit 尚未识别新副本拓扑，系统自动触发配置同步，不提供用户手动入口。
6. 系统执行扩容后健康诊断。

若新 Unit 长时间未就绪，或 ClickHouse 层验证始终不通过，系统标记扩容任务失败，保留当前资源状态并展示失败原因，不自动回滚到 2 replica。

扩容验收不能仅依赖 Pod 就绪，必须包含 ClickHouse 层验证：

- 确认集群拓扑已变为 3 个 replica（`system.clusters`）
- 系统在扩容前创建临时验证副本表并写入哨兵数据；扩容后确认新增 Unit 可查询到该扩容前已写入的数据，并确认 `system.replicas` 中新副本状态正常；验证完成后清理。临时表约束复用 6.2 的定义

#### 验收标准

- 滚动重启不同时中断所有 Unit，每个重启步骤有状态记录。
- 扩容后 Kubernetes 层显示 3 个 ClickHouse Unit / Pod。
- 扩容后 ClickHouse 层能识别 3 个 replica。
- 新增 replica 可查询已有数据。

滚动重启和副本扩容中的等待步骤必须有超时控制。具体超时阈值由技术设计文档定义，并支持配置化调整。

---

## 7. 页面范围

### 7.1 集群列表

展示：集群名称、Namespace、ClickHouse replica 数、Keeper replica 数、就绪状态、监控状态、最近操作状态、创建时间。

操作入口：创建集群、查看详情、删除集群。

### 7.2 创建集群

表单字段：集群名称、Namespace、ClickHouse 版本、ClickHouse replica 数（可选 2 或 3）、ClickHouse CPU / Memory、ClickHouse 数据盘大小、StorageClass、启用监控采集；Keeper replica 数固定为 3，页面只读展示；初始管理账号密码由系统自动生成。

提交后展示分阶段创建进度（见 6.1 创建集群）。

### 7.3 集群详情

分区展示：

- 基本信息
- UnitSet / Unit / Pod 状态
- Service / PVC 信息
- 健康诊断结果
- 监控指标面板
- 操作任务与操作记录
- Kubernetes Event

### 7.4 运维操作

支持以下操作，所有操作均展示：操作开始时间、当前步骤、每步状态、失败原因、最终结果。

- 执行健康诊断
- 滚动重启
- 2 → 3 replica 扩容

删除集群的入口在集群列表页，不在运维操作页。

## 8. 后端能力范围

后端作为控制面，需提供以下能力：

- 连接目标 Kubernetes 集群
- 创建、查询、更新、删除 UnitSet
- 查询 Unit、Pod、PVC、Service、Kubernetes Event
- 检测 PodMonitor 是否存在并查询其状态
- 查询 Prometheus 指标
- 执行 ClickHouse SQL 检查
- 维护操作任务状态（任务步骤、当前状态、失败原因），支持长耗时操作的异步状态查询
- 为前端提供统一 REST API

任务并发与幂等约束：

- 同一集群同一时间只允许一个变更类操作运行，变更类操作包括删除、滚动重启和副本扩容。
- 同一集群同一时间只允许一个健康诊断任务运行；重复发起时返回当前进行中的健康诊断任务状态，不创建新任务。
- 健康诊断可在无变更类操作时独立执行；当变更类操作运行中时，页面优先展示该操作自带的步骤内健康验证结果。
- 用户重复发起同一变更类操作时，系统不创建新任务，返回当前进行中的操作任务状态。
- 删除请求允许重复发起，系统按当前资源状态继续清理。
- 本版本不支持主动取消进行中的操作任务，用户只能等待任务自然结束、失败或超时。

## 9. 典型使用流程

以下为端到端主线流程，覆盖核心场景的完整路径。

1. **创建集群**：数据库运维人员填写参数，系统分阶段创建 Keeper 和 ClickHouse，展示就绪进度。
2. **执行健康诊断**：系统对新建集群执行健康诊断，逐项展示检查结果，输出 PASS / WARN / FAIL 结论。
3. **查看监控面板**：数据库运维人员查看集群详情页的基础指标，页面按指标展示 Prometheus、系统表兜底或采集失败状态。
4. **执行滚动重启**：数据库运维人员发起重启，系统逐 Unit 执行并实时反馈进度，完成后自动复检健康状态。
5. **执行副本扩容**：数据库运维人员将 replica 从 2 扩到 3，系统等待新 Unit 就绪并完成 ClickHouse 层验证。
6. **删除集群**：数据库运维人员发起删除，系统以安全顺序清理资源并展示结果。

## 10. 风险

### 10.1 PodMonitor 环境依赖

**风险**：目标 Kubernetes 环境可能未安装 Prometheus Operator，导致 PodMonitor 无法创建。

**应对**：系统在创建集群时检测 PodMonitor CRD 是否存在，若不存在则跳过创建并在页面展示明确说明；ClickHouse 业务指标降级至系统表兜底，Pod CPU / Memory 展示采集失败，不阻断其余功能。

### 10.2 ClickHouse 指标采集完整性

**风险**：ClickHouse 默认暴露的 `/metrics` 端点可能不包含所有业务指标。

**应对**：监控面板优先从 Prometheus 查询，若业务指标缺失，降级至系统表获取等效数据；上线前须验证指标采集是否满足面板需求。

### 10.3 扩容后拓扑同步

**风险**：新副本 Pod 就绪后，原有 Unit 可能尚未识别新的副本拓扑，导致 ClickHouse 层验证不通过。

**应对**：扩容验收流程强制包含 ClickHouse 层检查；若原 Unit 未识别新副本，系统提供明确提示并支持触发配置同步。

### 10.4 监控指标语义一致性

**风险**：Prometheus 指标与 ClickHouse 系统表兜底指标的统计口径可能不一致，例如查询 QPS 在 Prometheus 中通常按速率计算，而系统表可能需要基于累计值计算差分，导致同一指标在不同来源下数值存在差异。

**应对**：页面展示当前指标来源；兜底指标使用独立标签或说明，不与 Prometheus 指标混用为同一条连续曲线。本版本只保证兜底指标可用于趋势参考，不承诺与 Prometheus 指标完全等价。

### 10.5 ClickHouse 拓扑能力边界

**风险**：当前底座仅支持单 shard、2 或 3 replica，不支持更复杂的拓扑变更。

**应对**：需求范围明确只做 2 → 3 replica 扩容，超出范围的拓扑需求留待后续扩展底座能力后支持。

## 11. 成功标准

以下条件同时满足，视为本版本达到交付目标：

- 能完成两阶段集群创建（Keeper 先于 ClickHouse 就绪）和删除，UnitSet、Unit、Pod、Service、PVC、Event 状态均可查。
- 对一个正常运行的集群执行健康诊断，所有 Kubernetes 层、网络层、ClickHouse SQL 层、Keeper 层检查项均有明确结论返回，总结论为 PASS。
- Prometheus 可用时，集群详情页能展示 6.3 指标面板定义的全部 6 项基础指标；Prometheus 不可用时，Pod CPU / Memory 展示采集失败原因，ClickHouse 业务指标降级系统表；各指标按三态呈现（有数据 / 暂无数据 / 采集失败），低流量或空库的"暂无数据"亦为合法结果。
- 对一个 2 replica 集群执行滚动重启，两个 Unit 按顺序逐一重启完成，操作任务状态最终为成功，任务记录包含每个 Unit 的开始时间、结束时间和健康验证结果。
- 对一个 2 replica 集群执行扩容，Kubernetes 层显示 3 个 ClickHouse Unit / Pod 就绪，`system.clusters` 中可见 3 个节点，新增副本在 `system.replicas` 中状态正常，且扩容前写入的临时验证数据可在新增副本上查询到。
