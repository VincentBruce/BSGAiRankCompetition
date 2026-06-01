# PHASE 01.03 SPEC - 持久化底座

- Version: `v1.2`
- Status: `implemented`
- Depends on:
  - `docs/01_02_backend_contract_foundation.md`
- Changelog:
  - `v0.1` - 初版草案；定义 MySQL / Flyway / Spring JDBC 持久化底座、核心表、任务表持久化形态、DB 级约束与 repository 契约测试。
  - `v0.2` - 移除设计文档依赖；本 phase 执行所需事实改为在本文内闭合。
  - `v0.3` - 收紧无物理外键策略、MySQL 8.4 LTS 版本线、Docker/Testcontainers 前置、时间列类型、generated guard column 与默认值写入规则。
  - `v0.4` - 明确 guard column 生成规则、父行主键锁定规则、无 FK 引用完整性边界与 Flyway MySQL 模块制品名。
  - `v1.0` - 确认并发锁测试不作为强制项；以主键 `FOR UPDATE` 实现要求和验收 SQL 审查闭合风险，定稿进入实现。
  - `v1.1` - 验收通过，确认 Phase 01.03 持久化底座已实现。
  - `v1.2` - Review 修正：将持久化访问技术表述收正为 Spring JDBC / `NamedParameterJdbcTemplate`，与显式 SQL repository 实现保持一致。

---

## 0. 目的

Phase 01.03 的目标是建立后端持久化底座。

本阶段完成后，后端必须具备：

1. MySQL 数据源配置；
2. Flyway migration 入口；
3. Spring JDBC / `NamedParameterJdbcTemplate` 持久化访问；
4. `Cluster` / `ClusterResource` 持久化模型；
5. `OperationTask` / `OperationTaskStep` 持久化模型；
6. 关键 DB 级约束；
7. 基于 MySQL 的 repository 契约测试。

本阶段不交付任何 MVP 业务行为。

---

## 1. 固定事实

- MySQL 是控制面元数据事实来源。
- 目标数据库版本线固定为 MySQL 8.4 LTS。
- Kubernetes 是运行态资源事实来源；UnitSet / Unit / Pod / PVC / Service / Event 不做全量落库。
- 密码只进 K8s Secret；DB 不保存密码明文、密文、hash 或历史密码。
- 本阶段数据库访问技术固定为 Spring JDBC / `NamedParameterJdbcTemplate`。
- 本阶段 schema migration 固定由 Flyway 管理。
- 本阶段不得引入 JPA / Hibernate ORM / MyBatis / jOOQ。
- 本阶段不得启用 Spring 自动建表。
- 本阶段 repository 测试必须使用真实 MySQL 兼容执行环境，不使用 H2 替代。
- 从本阶段开始，`./mvnw verify` 需要 Docker daemon 或 Testcontainers 兼容容器运行时。
- 任务表只落持久化形态，不实现任务执行语义。

---

## 2. 范围与非目标

### 2.1 本阶段覆盖

- 后端新增 MySQL JDBC driver。
- 后端新增 Spring JDBC。
- 后端新增 Flyway。
- 后端新增 MySQL Testcontainers。
- 后端 datasource / flyway / jdbc 基础配置。
- `clusters` 表。
- `cluster_resources` 表。
- `operation_tasks` 表。
- `operation_task_steps` 表。
- `ClusterLifecyclePhase` enum。
- `ClusterResourceComponent` enum。
- `OperationTaskType` enum。
- `OperationTaskStatus` enum。
- `OperationTaskStepStatus` enum。
- 对应 persistence model。
- 对应 repository。
- repository contract tests。

### 2.2 本阶段不覆盖

- REST 业务 API。
- service 层业务编排。
- 创建、删除、诊断、重启、扩容、凭据重置流程。
- 异步线程池。
- task runner。
- task orchestrator。
- 任务状态推进器。
- orphan task 启动清理。
- 单活跃任务的幂等返回逻辑。
- K8s client。
- ClickHouse JDBC 执行入口。
- Prometheus client。
- `Credential` / `AuditLog` / `HealthDiagnosis` / `HealthCheckItem` 表。
- 历史数据清理策略。
- 生产数据库账号、密码、连接串。

---

## 3. 依赖与配置

### 3.1 后端依赖

实现阶段新增依赖前必须按 `AGENTS.md` 核对官方最新 stable 版本。

允许新增：

- `spring-boot-starter-jdbc`;
- `flyway-core`;
- `flyway-mysql`;
- MySQL Connector/J；
- Testcontainers MySQL；
- Spring Boot Testcontainers integration。

版本规则：

- MySQL Connector/J 使用实现阶段核对到的最新官方 stable 版本。
- Testcontainers MySQL 镜像必须使用 MySQL 8.4 LTS 的显式 patch tag。
- 实现阶段先核对 Docker Hub 官方 `mysql` 镜像支持的最新 8.4 patch tag，再把完整 tag 写入测试代码；不得提交 `mysql:8.4.x` 这类占位 tag。
- Testcontainers MySQL 镜像不得使用 `latest`、`lts`、`8` 或 `8.4` 浮动 tag。

不得新增：

- ORM 框架；
- SQL 代码生成框架；
- 数据库连接池替代框架；
- 业务无关 persistence helper library。

### 3.2 配置

生产配置必须通过环境变量或部署配置注入：

- JDBC URL；
- DB username；
- DB password。

仓库内不得提交真实数据库连接信息。

`application.yml` 只能提供非敏感默认结构和本地占位值。

### 3.3 Migration

Flyway migration 文件放在：

```text
backend/src/main/resources/db/migration/
```

首个 migration 文件固定为：

```text
V1__persistence_foundation.sql
```

规则：

- 所有表由 Flyway 创建。
- 测试也必须执行同一套 migration。
- 不使用 `schema.sql` / `data.sql` 建业务表。
- 不依赖 Hibernate DDL auto。

---

## 4. 物理表

### 4.1 通用规则

- 表名使用复数 snake_case。
- 列名使用 snake_case。
- 主键统一为业务 ID 字符串，不使用数据库自增 ID。
- ID 长度上限固定为 `64`。
- enum 以字符串持久化。
- JSON 字段使用 MySQL JSON 类型。
- 时间列使用 MySQL `DATETIME(3)`。
- created / updated / deleted 时间由应用写入，不以数据库时间作为业务事实。
- 不建立物理外键。
- 父子关系使用引用字段 + 索引表达。
- 不使用 `ON DELETE CASCADE`。
- 不建立物理外键的理由：本项目保留任务、资源引用和失败历史，父实体以软删除为主；避免物理外键带来的隐式删除约束、迁移 / 修复阻塞和锁放大。
- 本阶段引用完整性由 repository 层校验，并由 repository contract test 覆盖；后续 service 层不得绕过 repository 直接写表。
- 插入子记录前必须在同一事务内以父表主键锁定父行：cluster 子记录使用 `clusters.id` 执行 `SELECT ... FOR UPDATE`，task step 使用 `operation_tasks.id` 执行 `SELECT ... FOR UPDATE`。
- 父行不存在时拒绝插入；父 cluster 已删除时拒绝插入 `cluster_resources` 或 `operation_tasks`。
- 任何会影响子记录可插入性的父状态变更，必须对同一父行执行写操作；软删除必须更新 `clusters.deleted_at` / `clusters.lifecycle_phase`。
- 不对 JSON 内部字段建立唯一约束或外键约束。
- enum 列必须有 DB CHECK 约束。
- 除 generated column 外，业务列不使用 DB default；应用必须显式写入默认值。

### 4.2 clusters

字段：

| Column | Rule |
| --- | --- |
| `id` | PK, string, clusterId |
| `name` | not null |
| `namespace` | not null |
| `ch_version` | not null |
| `ch_replicas` | not null, only `2` or `3` |
| `keeper_replicas` | not null, fixed value `3` |
| `ch_cpu` | not null |
| `ch_memory` | not null |
| `ch_disk_size` | not null |
| `storage_class` | nullable |
| `monitoring_enabled` | not null |
| `lifecycle_phase` | not null |
| `created_at` | not null |
| `updated_at` | not null |
| `deleted_at` | nullable |

DB 级约束：

- `ch_replicas in (2, 3)`;
- `keeper_replicas = 3`;
- `lifecycle_phase in ('CREATING', 'RUNNING', 'DELETING', 'CREATE_FAILED', 'DELETE_FAILED', 'DELETED')`;
- active 集群在 `(namespace, name)` 上唯一；
- 已删除集群不阻止同 namespace 下同名重建；
- `lifecycle_phase = DELETED` 与 `deleted_at is not null` 的一致性必须由 DB CHECK 约束强制，并由 repository contract test 覆盖。
- `ch_version`、`keeper_replicas`、`monitoring_enabled` 不设置 DB default；应用写入 `26.3.9.8`、`3`、`true`。

active 集群唯一约束必须使用 MySQL 可执行方案，不能使用 partial unique index。

固定落地：

- 使用 generated guard column：`active_name_guard`；
- `active_name_guard` 必须定义为 `GENERATED ALWAYS AS (...) STORED`；
- `active_name_guard` 生成规则固定为：`deleted_at is null` → `ACTIVE`，否则 → `DELETED:{id}`；
- unique key 覆盖 `namespace`、`name`、`active_name_guard`；
- `active_name_guard` 不映射到 Java persistence model。

### 4.3 cluster_resources

仅记录控制面自建的顶层 K8s 资源。

字段：

| Column | Rule |
| --- | --- |
| `id` | PK, string |
| `cluster_id` | indexed reference to `clusters.id`, not null |
| `kind` | not null |
| `api_version` | not null |
| `name` | not null |
| `namespace` | not null |
| `component` | nullable, enum string: `clickhouse` / `keeper` / `cluster` |
| `created_at` | not null |

规则：

- 不建立指向 `clusters` 的物理外键。
- `component` 为非空时必须满足 `component in ('clickhouse', 'keeper', 'cluster')`。
- 不记录 Unit / Pod / PVC / Service / Event 的运行态快照。
- 不记录 operator 派生资源。
- 不设置 `created_by_control_plane` 列。

### 4.4 operation_tasks

字段：

| Column | Rule |
| --- | --- |
| `id` | PK, string, taskId |
| `cluster_id` | indexed reference to `clusters.id`, not null |
| `type` | not null |
| `status` | not null |
| `failure_reason` | nullable |
| `params` | not null, MySQL JSON |
| `deadline` | nullable |
| `started_at` | nullable |
| `finished_at` | nullable |
| `created_at` | not null |

enum 值：

- `type`: `CREATE` / `DELETE` / `HEALTH_DIAGNOSIS` / `ROLLING_RESTART` / `SCALE_OUT` / `CREDENTIAL_RESET`
- `status`: `PENDING` / `RUNNING` / `SUCCEEDED` / `FAILED` / `TIMEOUT`

DB 级约束：

- 同一 cluster 同一时间最多一条 `PENDING` 或 `RUNNING` task；
- `type in ('CREATE', 'DELETE', 'HEALTH_DIAGNOSIS', 'ROLLING_RESTART', 'SCALE_OUT', 'CREDENTIAL_RESET')`;
- `status in ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'TIMEOUT')`;
- `failure_reason` 不得用于保存异常堆栈；
- `params` 不得用于保存密码、token、secret、apikey、kubeconfig。
- 无参数 task 的 `params` 由应用写入空 JSON object。
- 不建立指向 `clusters` 的物理外键。

单活跃任务约束必须使用 MySQL 可执行方案。

固定落地：

- 使用 generated guard column：`active_task_guard`；
- `active_task_guard` 必须定义为 `GENERATED ALWAYS AS (...) STORED`；
- `active_task_guard` 生成规则固定为：`status in ('PENDING', 'RUNNING')` → `ACTIVE:{cluster_id}`，`status in ('SUCCEEDED', 'FAILED', 'TIMEOUT')` → `ENDED:{id}`；
- unique key 覆盖 `active_task_guard`；
- `active_task_guard` 不映射到 Java persistence model。

本阶段只测试 DB 约束，不实现“同 type 返回已有任务、异 type 返回冲突”的应用语义。

### 4.5 operation_task_steps

字段：

| Column | Rule |
| --- | --- |
| `id` | PK, string |
| `task_id` | indexed reference to `operation_tasks.id`, not null |
| `seq` | not null |
| `step_code` | not null |
| `name` | not null |
| `status` | not null |
| `failure_reason` | nullable |
| `target` | nullable |
| `result_json` | nullable, MySQL JSON |
| `started_at` | nullable |
| `finished_at` | nullable |

enum 值：

- `status`: `PENDING` / `RUNNING` / `SUCCEEDED` / `FAILED` / `TIMEOUT` / `SKIPPED`

DB 级约束：

- `(task_id, seq)` 唯一；
- `status in ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'TIMEOUT', 'SKIPPED')`;
- `SKIPPED` 只表示前置失败导致后续已规划步骤未执行；
- `result_json` 不得用于保存密码、token、secret、apikey、kubeconfig。
- 不建立指向 `operation_tasks` 的物理外键。

---

## 5. Java 边界

### 5.1 Package

持久化相关代码只能放入既有后端 package：

```text
com.bsgai.clickhouseops.model
com.bsgai.clickhouseops.repository
com.bsgai.clickhouseops.config
```

规则：

- persistence model 放 `model`。
- repository 接口放 `repository`。
- datasource / JDBC / Flyway 配置放 `config`。
- 不新增 controller。
- 不新增业务 service。
- 不新增 task executor。

### 5.2 Repository

本阶段 repository 只提供下列方法：

- cluster 插入；
- cluster 按 id 查询；
- cluster active name 查询；
- cluster soft delete；
- cluster resource 插入与按 cluster 查询；
- cluster resource 插入时在同一事务内以 `clusters.id` 锁定父 cluster，并拒绝不存在或已删除 cluster；
- task 插入；
- task 按 id 查询；
- task 按 cluster 查询 active task；
- task 插入时在同一事务内以 `clusters.id` 锁定父 cluster，并拒绝不存在或已删除 cluster；
- task 状态更新；
- task step 批量插入或逐条插入；
- task step 插入时在同一事务内以 `operation_tasks.id` 锁定父 task，并拒绝不存在 task；
- task step 按 task 查询并按 `seq` 排序。

不得覆盖：

- 创建集群业务编排；
- 删除续清逻辑；
- 诊断结果聚合；
- 凭据审计；
- K8s 资源实时查询。

---

## 6. 契约测试

### 6.1 测试环境

repository contract tests 必须：

- 使用 MySQL Testcontainers；
- 使用 MySQL 8.4 LTS 显式 patch tag；
- 运行 Flyway migrations；
- 不使用 H2；
- 不连接开发者机器上的真实 MySQL；
- 运行环境必须有 Docker daemon 或 Testcontainers 兼容容器运行时；
- 纳入 `./mvnw verify`。

### 6.2 必测项

Cluster：

- 插入并按 id 读取，字段完整保真；
- active `(namespace, name)` 重复插入失败；
- soft delete 后同 `(namespace, name)` 可重建；
- `ch_replicas` 只能为 `2` 或 `3`；
- `keeper_replicas` 只能为 `3`；
- `DELETED` 与 `deleted_at` 不一致时由 DB CHECK 拒绝。

ClusterResource：

- 可按 cluster 查询；
- repository 拒绝不存在 cluster 的 resource；
- repository 拒绝已删除 cluster 的 resource；
- repository 在同一事务内锁定父 cluster 后插入 resource；
- schema 不包含物理外键；
- `component` 允许 `clickhouse` / `keeper` / `cluster` / `null`。

OperationTask：

- 插入并按 id 读取，`params` JSON 类型保真；
- 同一 cluster 第二条 active task 写入失败；
- 同一 cluster 已结束 task 不阻止新 active task；
- task 状态更新后释放 active guard；
- repository 拒绝不存在 cluster 的 task；
- repository 拒绝已删除 cluster 的 task；
- repository 在同一事务内锁定父 cluster 后插入 task；
- schema 不包含物理外键。

OperationTaskStep：

- 按 `seq` 升序读取；
- 同一 task 重复 `seq` 写入失败；
- `result_json` JSON 类型保真；
- repository 拒绝不存在 task 的 step；
- repository 在同一事务内锁定父 task 后插入 step；
- schema 不包含物理外键。

Sensitive data：

- 测试数据不得包含真实敏感值；
- repository 测试至少覆盖 JSON 字段不会被整体字符串化。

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

- Flyway migration 在空 MySQL schema 上可重放；
- `./mvnw verify` 运行时 Docker daemon 或 Testcontainers 兼容容器运行时可用；
- repository 插入子记录的父行锁定 SQL 必须用父表主键执行 `SELECT ... FOR UPDATE`；
- staged diff 不包含真实 DB 凭据；
- 未新增业务 REST endpoint；
- 未新增外部系统 client；
- `Credential` / `AuditLog` / `HealthDiagnosis` / `HealthCheckItem` 未在本阶段落表。

---

## 8. 下一阶段交接

下一阶段建议进入 `01_04_task_foundation`。

`01_04` 可在本阶段基础上实现：

- task submission service；
- 单活跃任务幂等返回；
- active task 冲突错误；
- in-process task executor；
- task step 状态推进；
- 控制面重启后的 orphan task 标记失败。

---

## 9. 当前结论

Phase 01.03 只交付持久化底座。

本阶段把核心元数据和任务记录写入 MySQL，并用 repository contract tests 锁定 DB 约束。

本阶段不启动任何业务流程，不访问 Kubernetes / ClickHouse / Prometheus，不暴露新的业务 API。
