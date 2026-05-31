# ClickHouse 运维管理软件 数据建模设计

版本：v1.0
日期：2026-05-27
状态：已定稿
关联文档：`PRD.md`

---

## 1. 范围与设计基线

本文档定义控制面的**逻辑数据模型**，覆盖 `PRD.md` 的 4 个核心场景所需的持久化实体、字段语义、实体关系与逻辑约束。

本文档只描述逻辑层，**不绑定具体数据库产品，不写物理 DDL / 索引语法 / 主键生成策略**；这些留给技术设计文档。

### 1.1 四条基线

1. **关系型数据库 = 控制面元数据的事实来源**；**Kubernetes = 运行态资源的事实来源**，默认实时查询、不做全量落库。
2. **Cluster 是控制面聚合根**，在 DB 持久化；运行态状态实时查 K8s，组合成 `ClusterView` 返回前端。K8s 资源打统一标签用于反查与残留识别，但标签**不是**集群实体的主事实来源。
3. **全历史留存**：数据模型支持多份历史（任务、诊断、审计）。保留 / 清理 / 归档周期由技术设计文档定义。
4. **密码只进 K8s Secret**：DB 仅存 `CredentialRef` 与非敏感元数据，**绝不保存任何密码明文、密文、hash 或历史密码**。

### 1.2 持久化边界

| 数据 | 归属 | 说明 |
|---|---|---|
| 集群身份、期望规格、监控开关 | DB | 控制面聚合根 |
| 操作任务、任务步骤、操作记录 | DB | 异步任务状态与历史 |
| 健康诊断结果、检查项明细 | DB | 全历史留存 |
| 凭据引用与元数据 | DB | 不含密码本体 |
| 控制面自建 K8s 资源引用 | DB | 顶层资源，用于残留识别 |
| 离散审计事件 | DB | 离散安全审计事件（查看/复制等） |
| UnitSet / Unit / Pod / PVC / Service / Event | K8s | 实时查询，不落库 |
| 监控指标、PodMonitor 状态 | Prometheus / ClickHouse 系统表 / K8s | 实时查询，不落库；来源见 8.1 |
| ClickHouse 临时验证表 | ClickHouse 运行时 | 不落库，清理状态记入诊断 |
| 密码本体 | K8s Secret | 不进 DB |

---

## 2. 实体总览

```
Cluster ──1:N── OperationTask ──1:N── OperationTaskStep
   │                  │
   │                  └──1:N── HealthDiagnosis ──1:N── HealthCheckItem
   ├──1:N── Credential        (当前凭据引用; 同 type 唯一一条)
   ├──1:N── ClusterResource   (仅控制面自建顶层资源)
   └──1:N── AuditLog          (离散安全审计事件)
```

| 实体 | 中文 | 角色 |
|---|---|---|
| Cluster | 集群 | 聚合根 |
| OperationTask | 操作任务 | 异步运维动作；已结束的任务即"操作记录" |
| OperationTaskStep | 任务步骤 | 任务分步进度与结构化输出 |
| HealthDiagnosis | 健康诊断 | 一次诊断结果，必由某个 OperationTask 触发 |
| HealthCheckItem | 检查项 | 诊断的单项结论与证据 |
| Credential | 凭据引用 | 指向 K8s Secret 的引用与元数据 |
| ClusterResource | 资源引用 | 控制面自建顶层 K8s 资源 |
| AuditLog | 审计事件 | 查看/复制密码等离散安全审计事件 |

---

## 3. 实体定义

类型为逻辑类型：`string` / `enum` / `int` / `bool` / `timestamp` / `json`。`nullable` 表示可空。

### 3.1 Cluster（集群）

| 字段 | 类型 | 语义 |
|---|---|---|
| id | string | 集群标识（clusterId），全局唯一 |
| name | string | 集群名称 |
| namespace | string | 所在 Namespace |
| ch_version | string | ClickHouse 版本，默认 `26.3.9.8` |
| ch_replicas | enum(2,3) | ClickHouse replica 数（期望值） |
| keeper_replicas | int | Keeper replica 数，固定 `3` |
| ch_cpu | string | ClickHouse Unit CPU 规格 |
| ch_memory | string | ClickHouse Unit 内存规格 |
| ch_disk_size | string | ClickHouse Unit 数据盘大小 |
| storage_class | string, nullable | 为空时用集群默认 StorageClass |
| monitoring_enabled | bool | 是否启用监控采集，默认 `true` |
| lifecycle_phase | enum | 控制面生命周期阶段，见 4.1 |
| created_at | timestamp | 创建时间 |
| updated_at | timestamp | 更新时间 |
| deleted_at | timestamp, nullable | 软删除时间，非空表示已删除 |

说明：
- Keeper Unit 规格使用系统预设小规格、预设小容量数据盘，**不**由用户填写、**不**在 Cluster 上单列；预设值由技术设计文档定义。
- `ch_replicas` 表示控制面**已提交的期望规格**，非创建后只读：`SCALE_OUT` 在向 UnitSet **提交** replica 规格变更后即更新为 `3`；扩容任务失败仅表示 ClickHouse 层验收未通过，**不回滚**该期望值（与 PRD 6.4「保留当前资源状态、不自动回滚到 2 replica」一致——此时 K8s 已是 3，DB 期望值也须为 3，二者不背离）。`PRE_SCALE` 诊断阶段失败、尚未提交规格变更的，仍为 `2`。具体更新时机/事务由技术设计文档定义。
- **就绪状态、监控实际生效状态、Unit/Pod 数量**等运行态信息一律实时查 K8s，不落库。
- 集群列表的"最近操作状态"由该集群最近一条 OperationTask 的 `status` 得出；"就绪状态""监控状态"由 K8s 实时查询得出。

### 3.2 OperationTask（操作任务）

| 字段 | 类型 | 语义 |
|---|---|---|
| id | string | 任务标识（taskId） |
| cluster_id | string | 所属集群 |
| type | enum | 操作类型，见 4.2 |
| status | enum | 任务执行状态，见 4.3 |
| failure_reason | string, nullable | 失败原因（人可读，非异常堆栈） |
| params | json | 操作参数，如 `{"targetReplicas": 3}` |
| deadline | timestamp, nullable | 超时截止时刻；超时后任务转 TIMEOUT |
| started_at | timestamp, nullable | 开始时间 |
| finished_at | timestamp, nullable | 结束时间 |
| created_at | timestamp | 创建时间 |

说明：
- **"操作记录"= 已结束（SUCCEEDED/FAILED/TIMEOUT）OperationTask 的查询视图**，不单独建表。
- 任务状态与诊断结论的耦合关系见第 6 节；并发与幂等约束见 5.3。
- 临时验证表的清理失败记入对应 HealthDiagnosis 的 `temp_table_cleanup_status`，不影响本任务的成功结论。

### 3.3 OperationTaskStep（任务步骤）

| 字段 | 类型 | 语义 |
|---|---|---|
| id | string | 步骤标识 |
| task_id | string | 所属任务 |
| seq | int | 步骤顺序 |
| step_code | string | 步骤机器键（稳定，用于前端逻辑/国际化） |
| name | string | 步骤展示名（仅展示用） |
| status | enum | 步骤状态，见 4.4 |
| failure_reason | string, nullable | 步骤失败原因（人可读） |
| target | string, nullable | 步骤作用对象，如滚动重启针对的 Unit 名 |
| result_json | json, nullable | 步骤通用结构化输出，见下 |
| started_at | timestamp, nullable | 开始时间 |
| finished_at | timestamp, nullable | 结束时间 |

`result_json` 承载步骤的结构化产出，按约定键组织，例如：
- 删除结果与残留资源清单
- 扩容验证摘要（拓扑副本数、临时表写读结论）
- 创建资源摘要
- 步骤内健康验证摘要（约定键 `healthVerification`，覆盖 Pod 就绪、SQL 可用等轻量验证；**不**等同于完整健康诊断）

> 注：步骤内健康验证统一并入 `result_json.healthVerification`，不单设独立列。

步骤可进入 `TIMEOUT` 状态，但**不**落 `deadline` 字段：步骤超时阈值靠配置 + 运行时判定（阈值取值见第 10 节，留给技术设计），不在数据模型中为每步存储截止时刻。

### 3.4 HealthDiagnosis（健康诊断）

| 字段 | 类型 | 语义 |
|---|---|---|
| id | string | 诊断标识 |
| cluster_id | string | 所属集群 |
| trigger_task_id | string | 触发本次诊断的 OperationTask，**非空** |
| trigger_source | enum | 触发来源，见 4.5 |
| overall_conclusion | enum(PASS, WARN, FAIL), nullable | 总结论；运行期间为空，诊断完成时写入 |
| temp_table_cleanup_status | enum, nullable | 临时验证表清理状态，见下 |
| started_at | timestamp | 开始时间 |
| finished_at | timestamp, nullable | 结束时间 |
| created_at | timestamp | 创建时间 |

说明：
- **完成判定**：诊断行在运行期间即创建（以便逐项写入 HealthCheckItem 与展示实时进度，PRD 6.2），此时 `overall_conclusion` 为空；以 `finished_at` 非空作为诊断完成标志，完成时写入总结论。
- `temp_table_cleanup_status` 语义：`null` = 尚未到清理步骤；`NOT_APPLICABLE` = 该诊断不含 SQL 写读项、无临时表需清理；`SUCCEEDED`/`FAILED` = 清理结果。
- 所有诊断都由 OperationTask 触发；手动诊断对应一条 `HEALTH_DIAGNOSIS` 类型任务。
- 一个任务可触发多条诊断（1:N）：`SCALE_OUT` 任务可同时挂 `PRE_SCALE` 与 `POST_SCALE` 两条。
- 总结论聚合规则（PRD 6.2）：任一检查项 FAIL → FAIL；无 FAIL 但有 WARN → WARN；全 PASS → PASS。

### 3.5 HealthCheckItem（检查项）

| 字段 | 类型 | 语义 |
|---|---|---|
| id | string | 检查项标识 |
| diagnosis_id | string | 所属诊断 |
| layer | enum(K8S, NETWORK, SQL, KEEPER) | 检查层 |
| check_key | string | 检查项机器键，如 `unitset_ready`、`system_clusters` |
| name | string | 检查项展示名 |
| conclusion | enum(PASS, WARN, FAIL) | 单项结论 |
| detail | string, nullable | 人可读说明 / 失败原因 |
| evidence_json | json, nullable | 结构化证据，含标量度量（如 `{"restartCount": 5}`） |
| timed_out | bool | 该项是否超时（超时按 WARN/FAIL 呈现，不阻断其他项） |

说明：
- HealthCheckItem 行**在单项检查完成时插入**，故 `conclusion` 非空、无单项 RUNNING 态；诊断实时进度由"已完成检查项数 + 按层的 OperationTaskStep"表达，不为未完成项建占位行。

### 3.6 Credential（凭据引用）

| 字段 | 类型 | 语义 |
|---|---|---|
| id | string | 凭据记录标识 |
| cluster_id | string | 所属集群 |
| secret_name | string | K8s Secret 名称 |
| secret_namespace | string | K8s Secret 所在 Namespace |
| username_key | string | Secret 中用户名对应的 key |
| password_key | string | Secret 中密码对应的 key |
| username | string | 管理账号用户名（非敏感） |
| credential_type | enum | 凭据类型，如 `INITIAL_ADMIN` |
| status | enum(ACTIVE, ROTATING, OUT_OF_SYNC) | 生命周期态；ROTATING 为重置执行期瞬态；OUT_OF_SYNC 为 SQL 与 Secret 补偿失败后的不一致态，需人工重新重置 |
| created_at | timestamp | 创建时间 |
| rotated_at | timestamp, nullable | 最近一次轮转时间 |

说明：
- **绝不保存密码明文、密文、hash 或历史密码。**
- 收敛为**当前凭据引用**：每个 `(cluster_id, credential_type)` 仅一条当前记录，本期**不建** SUPERSEDED 历史凭据行。
- 查看 / 复制：后端按引用读取 K8s Secret，按安全策略返回，并写一条 AuditLog（不含密码）。
- 重置：生成新密码 → 经 SQL 更新 ClickHouse 账号 → 成功后更新 K8s Secret 与本记录 `rotated_at`/`status`（SQL 失败则任务失败、Secret 不变；SQL 成功但 Secret 写失败则任务内经 SQL 回退旧密码，回退失败置 `OUT_OF_SYNC` 转人工），以一条 `CREDENTIAL_RESET` 类型 OperationTask 承载流程与结果。轮转历史**以该 OperationTask 为权威来源**；同时写一条 `action=CREDENTIAL_RESET` 的 AuditLog 记录发起者与时间（不含密码），与查看/复制保持一致的审计口径。

### 3.7 ClusterResource（资源引用）

仅记录**控制面自建的顶层 K8s 资源**，用于删除按序清理与残留识别；**不是**完整 K8s 资源快照。operator 派生的 PVC / Pod 等通过 K8s 标签实时发现。

| 字段 | 类型 | 语义 |
|---|---|---|
| id | string | 记录标识 |
| cluster_id | string | 所属集群 |
| kind | string | 资源类型，如 `UnitSet`、`Secret`（仅控制面**直建**的顶层资源；operator 派生的 PodMonitor/ConfigMap/PVC 等不在此列，监控开关在 UnitSet 创建时一次性配置） |
| api_version | string | 资源 apiVersion，用于精确寻址 CRD |
| name | string | 资源名称 |
| namespace | string | 资源所在 Namespace |
| component | enum, nullable | 拓扑归属：`clickhouse` / `keeper` / `cluster`（集群级共享） |
| created_at | timestamp | 创建时间 |

> 本表所有记录按定义均为控制面自建，故不设 `created_by_control_plane` 列；删除时的"是否本控制面纳管"安全校验以 K8s 侧 `managedBy` 标签为准（见第 7 节）。
> PVC 由底座随 Unit 拆除一并删除，控制面不设删除参数或静态删除策略；`role`/`deletion_policy` 字段不设，未来如需细分用途再引入 `purpose`。

### 3.8 AuditLog（审计事件）

承载**离散安全审计事件**（如查看/复制密码）；有流程的运维动作历史仍以 OperationTask 为**权威来源**，AuditLog 至多额外记一条审计摘要（如 `CREDENTIAL_RESET` 的发起者与时间，不含密码）。

| 字段 | 类型 | 语义 |
|---|---|---|
| id | string | 事件标识 |
| cluster_id | string | 所属集群 |
| action | enum | 动作类型，如 `CREDENTIAL_VIEW`、`CREDENTIAL_COPY`、`CREDENTIAL_RESET` |
| actor | string | 操作者（本版本为单一管理员视角） |
| message | string, nullable | 备注（**不含密码**） |
| created_at | timestamp | 发生时间 |

---

## 4. 枚举

### 4.1 Cluster.lifecycle_phase
`CREATING` / `RUNNING` / `DELETING` / `CREATE_FAILED` / `DELETE_FAILED` / `DELETED`
（由创建/删除任务维护；反映控制面视角的生命周期阶段，非 K8s 实时就绪态。）

### 4.2 OperationTask.type
`CREATE` / `DELETE` / `HEALTH_DIAGNOSIS` / `ROLLING_RESTART` / `SCALE_OUT` / `CREDENTIAL_RESET`

### 4.3 OperationTask.status
`PENDING` / `RUNNING` / `SUCCEEDED` / `FAILED` / `TIMEOUT`

### 4.4 OperationTaskStep.status
`PENDING` / `RUNNING` / `SUCCEEDED` / `FAILED` / `TIMEOUT` / `SKIPPED`
（`SKIPPED` 仅用于：前置步骤失败导致后续已规划步骤未执行；**不**承载"按条件主动跳过"语义。）

### 4.5 HealthDiagnosis.trigger_source
`MANUAL` / `POST_CREATE` / `POST_RESTART` / `PRE_SCALE` / `POST_SCALE`

---

## 5. 逻辑约束

本节只描述**逻辑约束**，物理索引实现（含是否用部分唯一索引等）留给技术设计文档。

### 5.1 唯一性

- **集群命名**：在所有 active（`deleted_at` 为空）的 Cluster 中，`(name, namespace)` 唯一。已 DELETED 的集群**不**阻止在同 Namespace 重建同名集群；创建前仍须对 K8s 同名残留资源单独校验。
- **凭据**：每个 `(cluster_id, credential_type)` 至多一条当前记录。
- **任务步骤**：每个 OperationTask 内 `(task_id, seq)` 唯一。
- **检查项**：每次诊断内 `(diagnosis_id, check_key)` 唯一（同一诊断同一检查项只出现一次）。

### 5.2 删除真相的权威字段

- `deleted_at` 是"集群是否已逻辑删除"的**权威字段**，5.1 的 active 判定以它为准。
- `lifecycle_phase=DELETED` 与之表达同一事实，二者必须同步维护，不变量：`phase=DELETED ⟺ deleted_at 非空`。`DELETING`（删除进行中）、`DELETE_FAILED`（删除失败、仍有残留）等阶段对应 `deleted_at` 仍为空。

### 5.3 并发与幂等（OperationTask）

- **单活跃任务**：同一 Cluster 同一时间最多一个处于 `PENDING`/`RUNNING` 的顶层 OperationTask。该约束对**所有 `type` 一视同仁**——变更类与诊断类不并行，凭据重置也与其它任务互斥。
- **幂等**：当集群已存在 active 任务时：
  - 请求 `type` **相同** → 返回该已有任务，**不比较 params，不修改在途任务参数**；
  - 请求 `type` **不同** → 返回冲突，并携带当前 active 任务信息，不创建新任务。
- 删除请求可重复发起：因 `DELETE` 与在途删除任务同类型，按上面规则返回该删除任务，由其按当前资源状态继续清理。
- 本版本不支持主动取消进行中的任务，只能等待自然结束、失败或超时。

**设计决策（PRD 未覆盖，本文档明确）**：
- **跨 `type` 硬冲突的处置**：PRD 第 8 节已定义变更类任务之间、以及变更类与健康诊断之间的互斥；但未规定"已存在 active 任务时再发起异类请求"该如何处置。本模型选择直接返回冲突（不排队、不抢占）。
- **`CREDENTIAL_RESET` 纳入单活跃任务不变量**（支撑型能力，非核心 Demo 场景）：PRD 6.1 仅要求密码可"查看/复制/重置"，未将重置列为操作任务。本模型有意将其建为顶层 OperationTask（以获得分步、状态、失败原因与审计），因此它**与扩容/重启等互斥**——重置进行中不可发起其它变更，反之亦然。重置耗时短，此互锁可接受且可避免在拓扑变更期间轮转凭据。`CREDENTIAL_RESET` 的步骤粒度由技术设计文档细化。

---

## 6. 任务状态与诊断结论分离

`OperationTask.status` 表示"操作是否执行完成"，`HealthDiagnosis.overall_conclusion` 表示"诊断查出了什么"，两者**独立**。诊断 FAIL 是否令任务 FAILED，取决于 `trigger_source`：

| trigger_source | 诊断 FAIL 是否令任务 FAILED | 依据 |
|---|---|---|
| `MANUAL` | 否（任务执行完即 SUCCEEDED） | PRD 6.2：任务=执行进度，结论独立呈现 |
| `POST_CREATE` | 否（CREATE 仍 SUCCEEDED） | PRD 6.1：初始诊断不改变创建任务成败 |
| `PRE_SCALE` | **是**（拒绝扩容，SCALE_OUT FAILED） | PRD 6.4：存在 FAIL 结论时拒绝启动扩容 |
| `POST_SCALE` | **是**（ClickHouse 层验收不通过，SCALE_OUT FAILED） | PRD 6.4：ClickHouse 层验证不通过则扩容失败 |
| `POST_RESTART` | 否（不改变 ROLLING_RESTART 状态） | 逐 Unit 步骤内验证已门控；末尾诊断为复检/附带信息 |

---

## 7. Kubernetes 标签约定

控制面自建的 K8s 资源统一打以下标签，用于反查、残留识别、故障排查与删除安全校验：

- `clusterId`：集群标识
- `clusterName`：集群名称
- `component`：拓扑归属（`clickhouse` / `keeper` / `cluster`）
- `managedBy`：标识由本控制面纳管

说明：
- `component` 仅表达**拓扑归属**，不承载资源用途；资源用途（凭据 / 配置 / 监控等）如需打标，另用独立用途标签表达，避免语义重载。
- 标签是 K8s 侧的反查与归组依据，**不是**集群实体的主事实来源。
- 具体 label key 命名（含用途标签）留给技术设计文档。
- 删除与残留识别以 `managedBy` + `clusterId` 标签实时发现资源；operator 派生的 PVC/Pod 按此发现，不依赖 ClusterResource 表的静态清单。

---

## 8. 不落库的数据（再申明）

- K8s 运行态资源：UnitSet / Unit / Pod / PVC / Service / Event —— 实时查询。
- 监控指标、PodMonitor 状态 —— 实时查询；DB 仅存 `Cluster.monitoring_enabled`。来源区分见 8.1。
- ClickHouse 临时验证表 —— 运行在专用数据库（库名与表名前缀由技术设计定义），清理状态记入 `HealthDiagnosis.temp_table_cleanup_status`。
- 密码本体 —— 仅在 K8s Secret。

### 8.1 监控指标来源区分

| 指标 | 来源 | 系统表兜底 |
|---|---|---|
| Pod CPU / 内存 | Prometheus | 无（无系统表兜底） |
| ClickHouse 业务指标 | Prometheus | 有：Prometheus 不可用时可查 ClickHouse 系统表 |
| Pod / Unit 运行态、就绪 | K8s 运行态实时查询 | 不适用 |

---

## 9. PRD 覆盖对照

| PRD 场景 | 涉及实体 |
|---|---|
| 6.1 创建集群 | Cluster + OperationTask(CREATE) + OperationTaskStep + Credential + ClusterResource + HealthDiagnosis(POST_CREATE) |
| 6.1 查询集群 | Cluster（DB）+ K8s 实时查询（UnitSet/Unit/Pod/PVC/Service/Event）+ OperationTask 视图 |
| 6.1 删除集群 | OperationTask(DELETE) + OperationTaskStep(result_json 残留清单) + 标签实时发现 |
| 6.2 健康诊断 | OperationTask(HEALTH_DIAGNOSIS) + HealthDiagnosis + HealthCheckItem |
| 6.3 监控对接 | Cluster.monitoring_enabled + Prometheus / ClickHouse 系统表 / K8s 实时查询 |
| 6.4 滚动重启 | OperationTask(ROLLING_RESTART) + 逐 Unit OperationTaskStep(result_json.healthVerification) + HealthDiagnosis(POST_RESTART) |
| 6.4 副本扩容 | OperationTask(SCALE_OUT) + OperationTaskStep + HealthDiagnosis(PRE_SCALE, POST_SCALE) |
| 第 8 节 并发/幂等 | OperationTask 5.3 约束 |
| 凭据查看/复制/重置 | Credential + AuditLog + OperationTask(CREDENTIAL_RESET) |

---

## 10. TechDesign 落地输入（本文件范围外）

> 本节不表示未完成项，仅用于明确职责边界：本文件给出逻辑建模与语义；下面内容交由 `TechDesign.md`/Phase spec 落地。

- 具体数据库产品、物理表结构、字段物理类型、主键与 ID 生成策略。
- 唯一性与并发约束的物理实现（索引、锁、事务隔离）。
- 历史数据的保留周期、清理与归档策略（任务、诊断、审计）。
- 各类超时阈值与判定阈值（例如 Pod 重启次数、Warning Event 时间窗口、单项检查超时）。
- K8s label key 的具体命名（含用途类标签）。
- 临时验证库名与临时表前缀。
- Keeper Unit 的预设规格与预设数据盘容量。
