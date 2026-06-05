# PHASE 02.01 SPEC - 集群只读模型

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_02_backend_contract_foundation.md`
  - `docs/01_03_persistence_foundation.md`
  - `docs/01_04_external_contract_foundation.md`
  - `docs/01_06_backend_package_organization.md`
- Changelog:
  - `v0.1` (2026-06-04, draft): 初版草案；定义集群列表、详情、资源快照与事件快照的 backend-only 只读聚合链路。
  - `v0.2` (2026-06-04, draft): 收紧 DTO 文案边界、K8s 标签发现规则、readiness 优先级、业务错误码约定、外部异常映射落点、列表批量查询与 next-phase handoff。
  - `v0.3` (2026-06-04, draft): 明确 label key 来源于 TechDesign、派生资源发现采用标签优先 + owner/name 兜底、补齐 component 大小写映射与跳过 mutation testing 的理由。
  - `v0.4` (2026-06-04, draft): 补齐 CR status 不可读时的 readiness 映射、Event 时间戳兜底与 PVC 归属不明信号。
  - `v1.0` (2026-06-05, confirmed): 确认 02.01 集群只读模型边界、API 契约、K8s 发现规则、错误语义、测试范围与验收门禁可执行，进入实现。
  - `v1.1` (2026-06-05, implemented): 完成集群列表、详情摘要、资源快照、Event 快照、只读聚合、错误映射与契约测试，实现边界与 02.01 confirmed spec 对齐。

---

## 0. 目的

Phase 02.01 的目标是交付第一条后端业务只读纵切。

本阶段完成后，后端必须提供：

1. 集群列表 API；
2. 集群详情摘要 API；
3. 集群资源快照 API；
4. Kubernetes Event 快照 API；
5. MySQL 元数据 + Kubernetes 实时只读状态的 service 聚合层。

本阶段不交付前端页面。

---

## 1. Scope

### 1.1 In

- 新增 `ClusterController`。
- 新增 cluster read DTO。
- 新增 cluster read service。
- 为现有 repository 补只读查询方法。
- 为 Kubernetes adapter 补只读查询方法。
- 新增最小业务错误映射。
- 新增 API / service / repository / adapter contract tests。

### 1.2 Out

- 不新增前端代码。
- 不新增 DB table。
- 不新增 migration。
- 不新增持久化实体。
- 不新增生产依赖。
- 不新增测试依赖。
- 不新增任务类型。
- 不新增任务运行时。
- 不新增创建、删除、诊断、监控、凭据、滚动重启、扩容接口。
- 不新增 K8s 写操作。
- 不读取 `docs/design/`。
- 不处理 `docs/ai-usage.md`。

---

## 2. Design Decisions

### 2.1 Backend-only

Phase 02 全部为后端接口阶段。02.01 只交付 REST API 与后端聚合能力。

### 2.2 必要设计事实已内联

本 spec 已内联本阶段需要的设计事实：

- 集群列表与详情需要 UnitSet / Unit / Pod / PVC / Service / Event 只读状态。
- DB 是集群身份、期望规格、生命周期、最近任务的事实来源。
- Kubernetes 是 UnitSet / Unit / Pod / PVC / Service / Event 运行态事实来源。
- `cluster_resources` 只记录控制面自建顶层资源，不是完整 K8s 资源快照。
- operator 派生资源优先通过 K8s 标签实时发现；若基座未传播标签，使用 ownerReference 或名称派生兜底。
- 页面展示文案归前端；后端返回稳定状态码、结构化证据和必要错误原因。

实现线程不得主动读取 `docs/design/`。若本 spec 与实现中发现的既有代码或 Master Spec 冲突，停止并回报用户。

### 2.3 最小接口

本阶段只允许新增 4 个读接口：

```text
GET /api/clusters
GET /api/clusters/{clusterId}
GET /api/clusters/{clusterId}/resources
GET /api/clusters/{clusterId}/events
```

禁止新增任何 `POST` / `PUT` / `PATCH` / `DELETE` 业务接口。

### 2.4 路径主键

详情类接口使用 DB `clusters.id` 作为路径主键。

列表 API 返回 `id` / `name` / `namespace`；前端后续通过 `id` 进入详情。

### 2.5 读模型边界

本阶段建立读聚合模型，不建立写模型。

数据来源：

- MySQL：集群规格、生命周期状态、顶层资源引用、最近任务摘要。
- Kubernetes：UnitSet / Unit / Pod / PVC / Service / Event 实时只读快照。

禁止：

- 从 Kubernetes 反向创建 DB 集群记录；
- 用 K8s 资源推导新需求；
- 将实时运行态落库；
- 在 controller 中直接拼 repository 与 adapter；
- 在后端 DTO 内返回展示文案字段。

### 2.6 前端交互边界

API 只服务以下后续前端区域：

- 集群列表；
- 查看详情；
- Overview 摘要；
- Unit / Pod Tab；
- Event Tab。

以下区域后续 phase 再提供后端能力：

- 创建集群；
- 删除集群；
- 健康诊断；
- 监控指标；
- 运维操作；
- 凭据。

---

## 3. API Contract

所有接口沿用 01.02 的统一响应包装：

```json
{
  "time": "yyyy-MM-dd HH:mm:ss",
  "tid": "tid-999-...",
  "returnMessage": {},
  "returnCode": "0"
}
```

禁止在响应 DTO 中返回 `label`、`displayName`、`displayText` 等展示文案字段。

### 3.1 `GET /api/clusters`

Query:

- `keyword`: 非必填，按 `name` / `namespace` 模糊匹配。
- `phase`: 非必填，值为 `CREATING` / `RUNNING` / `DELETING` / `CREATE_FAILED` / `DELETE_FAILED`。
- `page`: 非必填 int，默认 `1`，最小 `1`。
- `size`: 非必填 int，默认 `20`，范围 `1..100`。

Response `returnMessage`:

```json
{
  "items": [
    {
      "id": "cluster-id",
      "name": "ch-prod-olap",
      "namespace": "analytics-prod",
      "clickHouseReplicas": 2,
      "keeperReplicas": 3,
      "lifecyclePhase": "RUNNING",
      "readiness": {
        "status": "READY",
        "reasonCode": "ALL_EXPECTED_REPLICAS_READY",
        "evidence": {
          "clickHouseExpected": 2,
          "clickHouseReady": 2,
          "keeperExpected": 3,
          "keeperReady": 3
        }
      },
      "monitoring": {
        "enabled": true,
        "status": "NOT_CHECKED"
      },
      "lastOperation": {
        "taskId": "task-id",
        "type": "HEALTH_DIAGNOSIS",
        "status": "SUCCEEDED",
        "createdAt": "yyyy-MM-dd HH:mm:ss"
      },
      "createdAt": "yyyy-MM-dd HH:mm:ss"
    }
  ],
  "page": 1,
  "size": 20,
  "total": 1
}
```

Rules:

- 本阶段列表不返回 `DELETED` 集群。
- `readiness` 由生命周期 + K8s 只读快照派生，不落库。
- 单个 cluster 的 K8s readiness 查询失败时，该 cluster 的 `readiness.status` 为 `UNKNOWN`，接口整体仍返回成功。
- 单个 cluster 的 K8s readiness 查询成功但 CR status 不可读时，该 cluster 的 `readiness.status` 为 `UNKNOWN`，`reasonCode` 为 `K8S_STATUS_UNREADABLE`。
- `lastOperation` 取该 cluster 最近一条 `operation_tasks.created_at` 最大记录；没有则为 `null`。
- `monitoring.status` 本阶段只允许返回 `DISABLED` / `NOT_CHECKED`，不查询 Prometheus 或 PodMonitor。
- 列表页 K8s 查询必须按当前分页结果批量执行；禁止对每个 cluster 单独发起完整 K8s 查询链路。

### 3.2 `GET /api/clusters/{clusterId}`

Response `returnMessage`:

```json
{
  "id": "cluster-id",
  "name": "ch-prod-olap",
  "namespace": "analytics-prod",
  "version": "26.3.9.8",
  "spec": {
    "clickHouseReplicas": 2,
    "keeperReplicas": 3,
    "cpu": "2",
    "memory": "4Gi",
    "diskSize": "100Gi",
    "storageClass": "standard",
    "monitoringEnabled": true
  },
  "lifecyclePhase": "RUNNING",
  "readiness": {
    "status": "READY",
    "reasonCode": "ALL_EXPECTED_REPLICAS_READY",
    "evidence": {
      "clickHouseExpected": 2,
      "clickHouseReady": 2,
      "keeperExpected": 3,
      "keeperReady": 3
    }
  },
  "monitoring": {
    "enabled": true,
    "status": "NOT_CHECKED"
  },
  "unitSets": [
    {
      "component": "CLICKHOUSE",
      "name": "ch-prod-olap-clickhouse",
      "namespace": "analytics-prod",
      "desiredReplicas": 2,
      "readyReplicas": 2,
      "readinessStatus": "READY",
      "observedStatus": "Running",
      "reasonCode": "ALL_EXPECTED_REPLICAS_READY"
    }
  ],
  "lastOperation": null,
  "createdAt": "yyyy-MM-dd HH:mm:ss",
  "updatedAt": "yyyy-MM-dd HH:mm:ss"
}
```

Rules:

- `clusterId` 不存在或已 `DELETED` 时返回业务 404。
- `unitSets` 来自 `cluster_resources` 顶层资源引用 + Kubernetes 实时查询。
- UnitSet 查询失败时返回空数组，并将 `readiness.status` 置为 `UNKNOWN`。
- UnitSet 查询成功但 CR status 不可读时，将 `readiness.status` 置为 `UNKNOWN`，`reasonCode` 置为 `K8S_STATUS_UNREADABLE`。
- `monitoring` 与 `lastOperation` 的派生规则必须与列表一致。
- 不返回诊断报告、监控指标、凭据、任务步骤。

### 3.3 `GET /api/clusters/{clusterId}/resources`

Response `returnMessage`:

```json
{
  "clusterId": "cluster-id",
  "unitSets": [],
  "units": [],
  "pods": [],
  "services": [],
  "pvcs": [],
  "unattributedPvcCount": 0
}
```

Required item fields:

- `unitSets[]`: `component`, `name`, `namespace`, `desiredReplicas`, `readyReplicas`, `readinessStatus`, `observedStatus`, `reasonCode`
- `units[]`: `component`, `name`, `namespace`, `podName`, `readinessStatus`, `observedStatus`, `reasonCode`
- `pods[]`: `component`, `name`, `namespace`, `phase`, `ready`, `restartCount`, `nodeName`, `reasonCode`
- `services[]`: `component`, `name`, `namespace`, `type`, `ports[]`, `clusterIp`
- `pvcs[]`: `component`, `name`, `namespace`, `phase`, `capacity`, `storageClass`, `volumeName`

Rules:

- 本接口只读 Kubernetes。
- 不返回 CPU / Memory 指标；监控 phase 负责指标。
- 不查询 ClickHouse SQL。
- K8s 读取失败时返回业务错误，不返回部分资源。
- `unattributedPvcCount` 表示本次查询发现但无法可靠归属到该 cluster 的 PVC 数量；这些 PVC 不进入 `pvcs[]`。
- `unattributedPvcCount` 是发现降级信号，不等同于 K8s 读取失败。

### 3.4 `GET /api/clusters/{clusterId}/events`

Query:

- `limit`: 非必填 int，默认 `20`，范围 `1..100`。

Response `returnMessage`:

```json
{
  "clusterId": "cluster-id",
  "items": [
    {
      "type": "Warning",
      "reason": "FailedScheduling",
      "message": "0/3 nodes are available",
      "involvedObjectKind": "Pod",
      "involvedObjectName": "clickhouse-0",
      "firstSeenAt": "yyyy-MM-dd HH:mm:ss",
      "lastSeenAt": "yyyy-MM-dd HH:mm:ss",
      "count": 3
    }
  ],
  "limit": 20
}
```

Rules:

- `lastSeenAt` 派生优先级：core/v1 `lastTimestamp` -> events.k8s.io/v1 `eventTime` -> events.k8s.io/v1 `series.lastObservedTime` -> `metadata.creationTimestamp`。
- `firstSeenAt` 派生优先级：core/v1 `firstTimestamp` -> `metadata.creationTimestamp`。
- `count` 派生优先级：core/v1 `count` -> events.k8s.io/v1 `series.count` -> `null`。
- 按派生后的 `lastSeenAt` 倒序返回；仍为 `null` 的事件排在末尾。
- `message` 来自 K8s Event，必须脱敏和截断；不由后端生成 UI 文案。
- 不落库。
- K8s 读取失败时返回业务错误。

---

## 4. Status Values

### 4.1 ReadinessStatus

Allowed values:

- `READY`
- `NOT_READY`
- `CREATING`
- `DELETING`
- `FAILED`
- `UNKNOWN`

Mapping priority:

1. `lifecyclePhase=CREATING` -> `CREATING`
2. `lifecyclePhase=DELETING` -> `DELETING`
3. `lifecyclePhase in (CREATE_FAILED, DELETE_FAILED)` -> `FAILED`
4. `lifecyclePhase=RUNNING` and K8s query failed -> `UNKNOWN`
5. `lifecyclePhase=RUNNING` and ready replica counts cannot be read from UnitSet / Unit CR status -> `UNKNOWN`
6. `lifecyclePhase=RUNNING` and ClickHouse ready replicas equals `Cluster.ch_replicas` and Keeper ready replicas equals `Cluster.keeper_replicas` -> `READY`
7. `lifecyclePhase=RUNNING` and expected replicas are not fully ready -> `NOT_READY`

`DELETED` cluster must not return a readiness value; detail APIs return business 404, list API excludes it.

### 4.2 ReadinessReasonCode

Allowed values:

- `LIFECYCLE_CREATING`
- `LIFECYCLE_DELETING`
- `LIFECYCLE_FAILED`
- `K8S_READ_FAILED`
- `K8S_STATUS_UNREADABLE`
- `ALL_EXPECTED_REPLICAS_READY`
- `EXPECTED_REPLICAS_NOT_READY`

### 4.3 ResourceReadinessStatus

Allowed values:

- `READY`
- `NOT_READY`
- `UNKNOWN`

Rules:

- UnitSet / Unit 使用 `ResourceReadinessStatus`。
- Pod 使用 K8s 原始 `phase` + boolean `ready`，不把 Pod `phase` 重写为业务枚举。
- PVC 使用 K8s 原始 `phase`。
- Service 使用 K8s 原始 `type`。
- `observedStatus` 可透传底座 CR status 中可识别的稳定字段；不可识别时为 `null`。

### 4.4 MonitoringStatus

Allowed values:

- `DISABLED`
- `NOT_CHECKED`

Mapping:

- `monitoring_enabled=false` -> `DISABLED`
- `monitoring_enabled=true` -> `NOT_CHECKED`

---

## 5. Backend Modules

### 5.1 Controller

Package:

- `controller`

New class:

- `ClusterController`

Responsibilities:

- 声明 4 个 GET endpoint。
- 做参数校验。
- 调用 service。
- 不拼接业务响应。
- 不直接访问 repository / Kubernetes adapter。

### 5.2 DTO

Package:

- `dto.cluster`

DTO 只表达本阶段 API 响应与查询参数。

禁止：

- 新增未来 phase 的占位 DTO。
- 返回展示文案字段。
- 返回密码、Secret data、token、kubeconfig。

### 5.3 Service

Package:

- `service.cluster`

New class:

- `ClusterReadService`

Responsibilities:

- 聚合 MySQL 与 Kubernetes 只读数据。
- 派生 `readiness` / `monitoring` / `lastOperation`。
- 列表查询按当前分页结果批量读取 K8s 资源并在内存中按 clusterId 归组。
- 捕获 Kubernetes adapter 抛出的 `ExternalSystemException`，转换为本阶段业务错误或只读降级状态。

Forbidden:

- 将 `ExternalSystemException` 直接漏到 `GlobalExceptionHandler` 的 `Exception -> -620` 路径。
- 在业务错误中保留原始 cause。

### 5.4 Repository

Allowed changes:

- `ClusterRepository` 增加分页查询。
- `ClusterRepository` 增加 active-by-id 查询。
- `OperationTaskRepository` 增加按 cluster 查询最近任务。
- `ClusterResourceRepository` 增加按 cluster 查询资源引用。

Forbidden:

- 不改 schema。
- 不新增 repository 异常层级，除非已有异常无法表达实际错误。
- 不读取或写入密码。

### 5.5 Kubernetes Adapter

Package:

- `client.kubernetes`

Allowed methods:

- 查询 UnitSet 快照。
- 查询 Unit 快照。
- 查询 Pod 快照。
- 查询 Service 快照。
- 查询 PVC 快照。
- 查询 Event 快照。
- 为列表 readiness 提供按 namespace + clusterId 集合的批量只读查询。

Forbidden methods:

- create / apply UnitSet
- delete UnitSet
- create / update / delete Secret
- delete Pod
- patch scale

### 5.6 Kubernetes Resource Resolution

Label keys:

以下 label key 来自 TechDesign 固定配置。本阶段引用它们，不重新定义 label 契约。

```text
clickhouse-ops.upm.io/cluster-id
clickhouse-ops.upm.io/cluster-name
clickhouse-ops.upm.io/component
app.kubernetes.io/managed-by=clickhouse-ops
```

Implementation must verify these keys remain compatible with the current `unit-operator` behavior. If implementation finds a mismatch, stop and report; do not silently change label keys in this phase.

Reference behavior already checked:

- `unit-operator` copies UnitSet labels to Unit.
- `unit-operator` copies Unit labels into Pod labels.
- `unit-operator` copies Unit labels into PVC labels.
- `unit-operator` copies UnitSet labels into generated Service labels.
- Unit ownerReference points to UnitSet.
- Pod ownerReference points to Unit.
- Service ownerReference points to UnitSet.
- PVC has no reliable ownerReference.

Top-level resources:

- `UnitSet` 从 `cluster_resources` 精确寻址。
- 本阶段不返回 `Secret`。

Derived resources:

- `Unit` / `Pod` / `PersistentVolumeClaim` / `Service` 标签优先发现。
- 标签优先策略使用 `managed-by + cluster-id` 过滤。
- 若标签不可用或缺失，使用兜底策略：
  - `Unit`: 通过 Unit 的 ownerReference 指向 UnitSet 归组。
  - `Pod`: 通过 Pod 的 ownerReference 指向 Unit，再由 Unit 归属的 UnitSet 归组。
  - `Service`: 通过 Service 的 ownerReference 指向 UnitSet，或通过 UnitSet status 中的 service name 归组。
  - `PersistentVolumeClaim`: PVC 无可靠 ownerReference；标签缺失时，基于已发现 Unit 的 volume claim template / deterministic PVC name 归组，无法确认归属则不返回该 PVC，并计入 `unattributedPvcCount`。
- 不依赖 `cluster_resources` 静态清单发现派生资源。
- 不因某类派生资源标签缺失而在本阶段改写创建期 label 规则；创建期统一写标签由 02.04 接管。

Component normalization:

| Source value | API value |
| --- | --- |
| `clickhouse` | `CLICKHOUSE` |
| `keeper` | `KEEPER` |
| `cluster` | `CLUSTER` |

Rules:

- DB `cluster_resources.component` 与 K8s component label value 使用小写 source value。
- API DTO 一律返回大写 API value。
- K8s label selector 必须使用小写 source value；不得用大写 API value 过滤 label。

读取方式：

- `Pod` / `Service` / `PersistentVolumeClaim` / `Event` 使用 fabric8 typed API。
- `UnitSet` / `Unit` 使用 fabric8 generic custom resource API。
- generic resource 缺少可识别 status 字段时，对应 snapshot 字段置为 `null` 或 `UNKNOWN`，不得臆造状态。
- readiness 依赖的 CR status 不可读时，cluster readiness 必须返回 `UNKNOWN / K8S_STATUS_UNREADABLE`；不得把缺失 ready count 当作 `0`。

列表批量查询：

- 先从 MySQL 获取当前页 cluster 列表。
- 按 namespace 分组。
- 每个 namespace 尽量用 `managed-by + cluster-id in (...)` 批量 list。
- 若 fabric8 调用形态不支持 `in`，允许按 namespace + `managed-by` list 后在内存过滤当前页 clusterId。
- 禁止每个 cluster 分别完整 list UnitSet / Unit / Pod。

Event 过滤：

- 只返回该 cluster namespace 内的相关 Event。
- 相关对象名称来自顶层资源引用以及标签发现出的派生资源名称。
- 不做 namespace 全量 Event 原样透出。

---

## 6. Error Contract

### 6.1 Business Error Code Rule

本阶段首次定义业务错误码约定：

- 所有业务错误码必须以 `-` 开头。
- 格式为 `-<HTTP状态码><三位业务序号>`。
- 三位序号 `001-099` 保留给 01.02 的通用框架错误。
- 业务错误从 `101` 起。
- 本规则不重写 01.02 已有通用错误码和 `-620` Java 内部系统异常码。

### 6.2 New Business Errors

本阶段只新增真实需要的业务错误：

| HTTP | returnCode | Message |
| --- | --- | --- |
| 404 | `-404101` | 集群不存在 |
| 502 | `-502101` | Kubernetes 资源读取失败 |

Rules:

- 不定义业务错误全集。
- 不暴露异常栈。
- K8s 原始异常 message 必须先经 01.04 脱敏工具处理，才能进入响应和日志。

### 6.3 Exception Mapping

Implementation rule:

- Extend `ApiErrorCode` with this phase's two business errors.
- Add a minimal business exception entry only if needed to let service return controlled business errors through `GlobalExceptionHandler`.
- `BusinessException` must not keep raw external cause.
- `BusinessException` handler must not log stack trace as internal error.
- `ClusterReadService` catches Kubernetes `ExternalSystemException`.

Mapping:

- list/detail readiness aggregation: caught K8s exception -> `readiness.status=UNKNOWN`, `reasonCode=K8S_READ_FAILED`。
- resources/events detail: caught K8s exception -> `-502101`。
- missing or deleted cluster -> `-404101`。

### 6.4 Degrade vs Fail

列表与详情摘要：

- 单个 cluster 的 K8s readiness 查询失败时，不让整个列表失败。
- 对应 cluster `readiness.status=UNKNOWN`，`reasonCode=K8S_READ_FAILED`。
- K8s 查询成功但 readiness 所需 CR status 不可读时，不让整个列表失败。
- 对应 cluster `readiness.status=UNKNOWN`，`reasonCode=K8S_STATUS_UNREADABLE`。

资源与事件明细：

- K8s 查询失败时返回 `-502101`。
- 不返回半截资源数组。
- 资源读取成功但部分 PVC 无法可靠归属时，接口仍返回成功，并通过 `unattributedPvcCount` 暴露降级信号。

---

## 7. Tests

### 7.1 API Contract Tests

Must cover:

- 4 个 GET endpoint 都使用统一响应包装。
- `clusterId` 不存在返回 `404 / -404101`。
- query 参数非法返回现有 `400` 通用错误。
- resources 与 events 分离。
- 响应不包含 `label` / `displayName` / `displayText`。
- 不存在任何本阶段禁止的写接口。

### 7.2 Service Tests

Must cover:

- DB cluster + K8s ready -> `READY`。
- DB cluster + K8s not ready -> `NOT_READY`。
- `CREATING` / `DELETING` / failed lifecycle 优先级高于 K8s 查询结果。
- `RUNNING` + K8s 查询失败 -> `UNKNOWN`。
- `RUNNING` + K8s 查询成功但 ready replica status 不可读 -> `UNKNOWN / K8S_STATUS_UNREADABLE`。
- readiness 使用 `Cluster.ch_replicas` 与 `Cluster.keeper_replicas` 作为期望值。
- 列表中单个 K8s 查询失败只降级该项为 `UNKNOWN`。
- resources/events 明细 K8s 查询失败返回业务错误。
- `lastOperation` 取最近任务，没有时为 `null`。
- 列表 K8s 查询不按 cluster N+1 逐个完整查询。

Readiness 映射必须使用参数化穷举测试覆盖 lifecycle × K8s 状态组合。

不为本阶段新增 property-based 或 mutation testing 依赖。理由：readiness 输入空间有限，参数化穷举测试必须覆盖 lifecycle × K8s query result × expected/ready replica combinations；该覆盖在本阶段等价于对核心映射表的穷举锁定。若仓库后续已配置 mutation testing 命令，再按 AGENTS.md 在 phase 收尾运行。

### 7.3 Repository Tests

Must cover:

- 分页查询默认不返回 `DELETED`。
- `keyword` 匹配 `name` / `namespace`。
- `phase` 过滤准确。
- 最近任务按 `created_at` 最大值返回。
- active-by-id 不返回 `DELETED`。

### 7.4 Kubernetes Adapter Tests

Must use fake / mocked Kubernetes client.

Must cover:

- UnitSet 通过 `cluster_resources` 精确寻址。
- Unit / Pod / Service / PVC 标签优先发现。
- 标签缺失时，Unit / Pod / Service 使用 ownerReference 兜底。
- PVC 标签缺失时，使用 Unit volume claim template / deterministic PVC name 兜底；无法确认归属时不返回该 PVC，并递增 `unattributedPvcCount`。
- component 小写 source value 正确映射为 API 大写枚举。
- generic CR status 不可读时 snapshot 字段为 `null` / `UNKNOWN`，不得把缺失 ready count 当作 `0`。
- Event timestamp 兼容 core/v1 与 events.k8s.io/v1 字段，并按派生后的 `lastSeenAt` 倒序。
- Event 只返回相关对象事件，不原样透出 namespace 全量事件。
- K8s 异常映射为已脱敏外部异常。
- 不产生真实网络调用。

### 7.5 Security Tests

Must cover:

- API response 不包含 password / secret / token / kubeconfig。
- K8s 异常响应不包含原始 kubeconfig path content、token、password。
- 业务异常 handler 不把 K8s 外部异常打到 `-620` 的内部异常日志路径。

---

## 8. Acceptance Gates

Before implementation commit:

```bash
./mvnw verify
bun run typecheck
bun run lint
bun run test
bun run build
```

Manual review:

- 确认只新增 4 个 GET 业务接口。
- 确认没有新增 DB migration。
- 确认没有新增 K8s 写方法。
- 确认没有新增前端代码。
- 确认没有读取或提交 `docs/ai-usage.md`。
- 确认实现期未主动读取 `docs/design/`。
- 确认响应 DTO 没有后端生成的展示文案字段。
- 确认派生资源按标签实时发现，不依赖 `cluster_resources` 静态清单。

---

## 9. Next-phase Handoff

后续 phase 接管点：

- 02.02 task runtime：任务中心查询、任务步骤、orphan task 处理。
- 02.03 Kubernetes operation primitives：UnitSet / Secret / Pod delete 等写原语。
- 02.04 cluster create：写入 Cluster、创建 UnitSet、Secret、资源引用与创建任务闭环。
- 02.05 cluster delete：删除任务、残留资源展示、重复删除。
- 02.06 credential：查看、复制、重置、审计、OUT_OF_SYNC。
- 02.07 diagnosis：健康诊断 API 与诊断历史。
- 02.08 monitoring：Prometheus / system table fallback 与 PodMonitor 状态。
- 02.09 rolling restart：Unit-by-Unit 重启任务。
- 02.10 scale up：2 -> 3 副本扩容任务。

---

## 10. Current Conclusion

Phase 02.01 只交付集群只读模型。

它建立后端业务聚合入口，但不启动任何长耗时任务，不改变 Kubernetes 资源，不实现前端页面。
