# PHASE 03.02 SPEC - 集群只读前端

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/02_01_cluster_read_model.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v0.1` (2026-06-06, draft): 初版草案；定义集群列表、集群详情、概览、Unit / Pod 与集群事件的前端只读纵切。
  - `v0.2` (2026-06-06, draft): 补齐 lastOperation 状态展示、clusters 容器归属、readiness evidence 防御读取与资源级状态测试口径。
  - `v1.0` (2026-06-06, confirmed): 确认 03.02 可进入实现；范围锁定为集群只读前端纵切，不包含写操作、监控图表、任务中心或凭据页面。
  - `v1.1` (2026-06-06, implemented): 完成集群只读前端纵切；接入列表、详情、资源与事件 API，补齐 contract / component / security tests，并保持无后端、无新增 REST API、无生产依赖变更。

## 1. Purpose

Phase 03.02 的目标是把 02.01 集群只读后端接入前端。

本阶段完成后，前端必须支持：

- 集群列表真实数据加载。
- 集群搜索、状态筛选、分页。
- 从列表进入集群详情。
- 集群详情顶部摘要。
- 概览 Tab。
- Unit / Pod Tab。
- 集群事件 Tab。
- 各区域 loading / empty / error 状态。

本阶段只做只读页面。

## 2. Scope

### 2.1 In Scope

- 扩展 03.01 app shell 的 `clusters` route。
- 新增 cluster read API methods。
- 新增 cluster read DTO / view model types。
- 新增前端状态展示映射。
- 替换 `ClusterListPlaceholder` 为真实集群列表页。
- 新增集群详情页。
- 新增详情内部 Tab 状态：
  - `overview`
  - `resources`
  - `events`
- 新增概览内容。
- 新增 UnitSet / Unit / Pod / Service / PVC 只读表格。
- 新增 Kubernetes Event 只读表格。
- 新增 contract / component tests。

### 2.2 Non-goals

- 不新增后端代码。
- 不新增 REST API。
- 不新增生产依赖。
- 不新增测试依赖，除非现有 Vitest / Testing Library 无法覆盖本阶段契约。
- 不引入 `react-router`、query/cache library、UI component library、OpenAPI codegen。
- 不实现创建集群。
- 不实现删除集群。
- 不展示创建按钮。
- 不展示删除按钮。
- 不展示 disabled 的创建 / 删除假按钮。
- 不实现健康诊断 Tab。
- 不实现监控指标 Tab。
- 不实现运维操作 Tab。
- 不实现凭据 Tab。
- 不实现任务中心真实数据。
- 不实现图表。
- 不访问真实 Kubernetes / Prometheus / ClickHouse。
- 不直接读取 K8s Secret。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/` 中未列入 Depends on 的其它文件。
- 不修改 `docs/design/` 或 `docs/reference/`。

## 3. Design Decisions

### 3.1 Frontend-only

本阶段只改 `frontend/` 与本文档。

02.01 API 已实现，03.02 不允许为了前端展示修改后端字段、路径或错误码。

### 3.2 Route Model

继续使用 03.01 的轻量 route key，不引入 URL router。

允许扩展内部状态：

```ts
type AppRoute = 'clusters' | 'tasks' | 'reference';
type ClusterView = 'list' | 'detail';
type ClusterDetailTab = 'overview' | 'resources' | 'events';
```

Rules:

- `clusters` route 内部维护 `ClusterView`。
- 列表点击集群进入 `detail`。
- 详情返回回到 `list`，保留当前 keyword / phase / page。
- 不实现浏览器深链。

### 3.3 Design Authority

页面范围、信息层级和客户可读文案以 `FrontendDesign.md` 为准。

`prototype.html` 只作为视觉布局参考，不作为新增需求来源。

### 3.4 Backend Contract Authority

字段、API 路径、查询参数、错误码以 `02_01_cluster_read_model.md` 和实际后端 DTO 为准。

若 `FrontendDesign.md` 与 02.01 API 能力不一致，本阶段遵守 02.01 API，不补后端、不伪造数据。

### 3.5 Metrics Boundary

FrontendDesign 的 Unit / Pod 表包含 CPU / 内存，但 02.01 `resources` API 明确不返回 CPU / Memory 指标。

本阶段 Unit / Pod Tab 不显示 CPU / Memory 列。

CPU / Memory 展示由后续 03.08 监控前端接管。

### 3.6 Operation Buttons

本阶段不展示创建、删除或其它写操作按钮。

原因：

- 03.02 只读。
- 显示 disabled 假按钮会制造错误交互预期。
- 创建 / 删除分别由 03.04 / 03.05 接管。

## 4. API Contract

所有 API 通过 03.01 `ApiClient` 调用，并沿用 envelope parser、tid、error model。

### 4.1 Methods

新增 API methods：

```text
listClusters(query)
getCluster(clusterId)
getClusterResources(clusterId)
getClusterEvents(clusterId, limit)
```

对应后端：

```text
GET /api/clusters
GET /api/clusters/{clusterId}
GET /api/clusters/{clusterId}/resources
GET /api/clusters/{clusterId}/events
```

### 4.2 List Query

```ts
interface ClusterListQuery {
  keyword?: string;
  phase?: ClusterLifecyclePhase;
  page: number;
  size: 20;
}
```

Rules:

- `keyword` 为空字符串时不发送。
- `phase` 为空时不发送。
- `page` 最小为 `1`。
- 本阶段固定 `size=20`。
- 点击“查询”后请求列表。
- 点击“重置”后清空 keyword / phase，page 回到 `1` 并重新请求。
- 切换分页只改变 page 并请求列表。
- 不做输入即时请求。
- 不实现 debounce。

### 4.3 Events Query

Events Tab 固定请求：

```text
GET /api/clusters/{clusterId}/events?limit=50
```

本阶段不提供 limit 输入控件。

## 5. Display Contract

### 5.1 Lifecycle Phase

Allowed values:

- `CREATING`
- `RUNNING`
- `DELETING`
- `CREATE_FAILED`
- `DELETE_FAILED`

Display mapping:

| Value | Text | Tone |
| --- | --- | --- |
| `CREATING` | 创建中 | running |
| `RUNNING` | 运行中 | success |
| `DELETING` | 删除中 | running |
| `CREATE_FAILED` | 创建失败 | danger |
| `DELETE_FAILED` | 删除失败 | danger |

Unknown value:

- text: `未知状态`
- tone: `neutral`

### 5.2 Readiness

Allowed values:

- `READY`
- `NOT_READY`
- `CREATING`
- `DELETING`
- `FAILED`
- `UNKNOWN`

Display mapping:

| Value | Text | Tone |
| --- | --- | --- |
| `READY` | 已就绪 | success |
| `NOT_READY` | 未就绪 | warning |
| `CREATING` | 创建中 | running |
| `DELETING` | 删除中 | running |
| `FAILED` | 失败 | danger |
| `UNKNOWN` | 状态未知 | neutral |

Reason code 可以在 evidence / hint 中展示为机器码；不得翻译成新后端事实。

### 5.3 Monitoring Summary On List / Detail

02.01 只允许：

- `DISABLED`
- `NOT_CHECKED`

Display mapping:

| Value | Text | Tone |
| --- | --- | --- |
| `DISABLED` | 未启用 | neutral |
| `NOT_CHECKED` | 等待采集 | neutral |

真实监控指标状态由 03.08 接管。

### 5.4 Last Operation

显示字段：

- `type`
- `status`
- `createdAt`

Status display mapping:

| Value | Text | Tone |
| --- | --- | --- |
| `PENDING` | 待执行 | neutral |
| `RUNNING` | 进行中 | running |
| `SUCCEEDED` | 成功 | success |
| `FAILED` | 失败 | danger |
| `TIMEOUT` | 超时 | danger |

Unknown status:

- text: `未知任务状态`
- tone: `neutral`

Rules:

- 不在本阶段发起任务详情查询。
- `taskId` 可作为技术追踪值展示。
- `type` 保持机器码；任务类型友好文案由 03.03 接管。
- `status` 使用本节映射。
- `lastOperation === null` 时显示 `暂无最近任务`。

## 6. Page Contract

### 6.1 Cluster List

Must show:

- 集群名称。
- 所属环境。
- ClickHouse 副本数。
- Keeper 副本数。
- 生命周期状态。
- 就绪状态。
- 监控状态。
- 最近操作。
- 创建时间。
- 查看详情入口。

Interactions:

- keyword 输入。
- phase select。
- 查询。
- 重置。
- 上一页 / 下一页。
- 查看详情。

States:

- loading。
- empty。
- error。
- success。

Rules:

- loading 时保留页面框架。
- empty 时显示空状态，不显示假数据。
- error 时显示 03.01 error model 的 `returnCode` / `tid`。
- 列表页不得因为单个 cluster readiness `UNKNOWN` 进入 error。

### 6.2 Detail Header

Must show:

- 集群名称。
- 所属环境。
- ClickHouse 副本数。
- Keeper 副本数。
- 生命周期状态。
- 就绪状态。
- 监控状态。
- 最近任务。
- ClickHouse 版本。
- 返回列表入口。

### 6.3 Detail Tabs

Only render these tabs:

- 概览。
- Unit / Pod。
- 集群事件。

Do not render disabled tabs for:

- 健康诊断。
- 监控指标。
- 运维操作。
- 凭据。

### 6.4 Overview Tab

Must show:

- ClickHouse UnitSet 摘要。
- Keeper UnitSet 摘要。
- 规格摘要：CPU、Memory、Disk、StorageClass、monitoringEnabled。
- readiness evidence：expected / ready counts。

Rules:

- UnitSet data comes from `GET /api/clusters/{clusterId}`.
- 若 `unitSets` 为空，显示空状态。
- `desiredReplicas` / `readyReplicas` 为 `null` 时显示 `-`。
- `readiness.evidence` 必须防御读取。
- `clickHouseExpected` / `clickHouseReady` / `keeperExpected` / `keeperReady` 可能缺失或非数字。
- readiness evidence 目标键缺失或非数字时显示 `-`。
- 不得根据 evidence 缺失推导新的 readiness 事实。

### 6.5 Unit / Pod Tab

Data source:

```text
GET /api/clusters/{clusterId}/resources
```

Must show sections:

- UnitSet。
- Unit。
- Pod。
- Service。
- PVC。

Must show `unattributedPvcCount` when greater than `0`。

Rules:

- 每个 section 独立 empty state。
- resources API loading / error 只影响 Unit / Pod Tab，不清空详情 header。
- `ResourceReadinessStatus` 使用 §5.2 的 `READY` / `NOT_READY` / `UNKNOWN` 子集映射。
- Pod `phase`、UnitSet / Unit `observedStatus` 等 raw K8s 字段显示机器码和 neutral tone。
- 不显示 CPU / Memory。
- 不发 monitoring API。

### 6.6 Events Tab

Data source:

```text
GET /api/clusters/{clusterId}/events?limit=50
```

Must show:

- `lastSeenAt`
- `involvedObjectKind`
- `involvedObjectName`
- `type`
- `reason`
- `message`
- `count`

Rules:

- 首次打开 Events Tab 时加载。
- 已加载后再次切换回来可复用当前内存数据。
- 提供手动刷新按钮。
- error 只影响 Events Tab。
- Event message 作为后端已脱敏摘要展示；前端不得拼接 raw K8s object。

## 7. Module Layout

允许新增 / 调整：

```text
frontend/src/api/
  clusterApi.ts
  clusterTypes.ts

frontend/src/app/
  appRoutes.ts
  AppShell.tsx

frontend/src/pages/clusters/
  ClustersPage.tsx
  ClusterListPage.tsx
  ClusterDetailPage.tsx
  ClusterOverviewTab.tsx
  ClusterResourcesTab.tsx
  ClusterEventsTab.tsx
  clusterDisplay.ts
  clusterViewModels.ts
```

Tests 与被测文件同目录共置。

Rules:

- API method 只放 `api/`。
- `appRoutes['clusters'].component` 指向 `ClustersPage`。
- `ClustersPage` 持有 `ClusterView`、当前 `clusterId`、`ClusterDetailTab`、`keyword`、`phase`、`page`。
- `ClusterListPage` 接收查询条件、列表数据与回调；不得持有详情导航主状态。
- `ClusterDetailPage` 接收 `clusterId` 与返回回调；详情数据和 tab-local 状态可由自身或 tab 组件持有。
- 展示映射只放 cluster page 层，不放 API client。
- 页面组件不得直接调用 `fetch`。
- 页面组件不得解析 envelope。
- 不在 `App.tsx` 堆业务逻辑。
- `AppShell` 不持有 cluster-specific business state。
- 03.01 的 `ReferencePlaceholder` 和 task placeholder 保持可用。

## 8. Test Requirements

### 8.1 API Tests

必须覆盖：

- `listClusters` query 序列化。
- keyword 为空时不发送。
- phase 为空时不发送。
- page / size 正确发送。
- `getCluster` 路径编码。
- `getClusterResources` 路径编码。
- `getClusterEvents` 使用 `limit=50`。
- API methods 复用 03.01 `ApiClient`。

### 8.2 Display Mapping Tests

必须覆盖：

- lifecycle phase 映射。
- cluster-level `ReadinessStatus` 映射。
- resource-level `ResourceReadinessStatus` 映射。
- monitoring status 映射。
- lastOperation status 映射。
- Pod `phase` / `observedStatus` raw machine code 使用 neutral display。
- unknown value 使用 neutral fallback。

### 8.3 List Page Tests

必须覆盖：

- 首次加载列表。
- loading 状态。
- empty 状态。
- error 显示 `returnCode` / `tid`。
- keyword + phase 查询。
- 重置查询。
- 分页切换。
- 点击查看详情进入详情页。
- 不渲染创建 / 删除按钮。

### 8.4 Detail Page Tests

必须覆盖：

- 加载详情 header。
- 渲染概览 Tab。
- 切换 Unit / Pod Tab 并加载 resources。
- resources error 不清空 header。
- readiness evidence 缺失或非数字时显示 `-`。
- `unattributedPvcCount > 0` 时展示归属不明 PVC 提示。
- 切换 Events Tab 后首次加载 events。
- Events Tab 可手动刷新。
- events error 不清空 header。
- 返回列表保留原查询条件。
- 不渲染健康诊断 / 监控指标 / 运维操作 / 凭据 disabled tabs。

### 8.5 Security Tests

必须覆盖：

- 页面不渲染 `password`、`secret`、`token`、`kubeconfig` key。
- API error 不渲染 raw response body。
- API error 不渲染 stack。

## 9. Acceptance Gates

必须执行：

```text
./mvnw verify
bun run typecheck
bun run lint
bun run test
bun run build
git diff --check
```

提交前必须执行 staged 敏感词扫描：

```text
git diff --cached --name-only -z | xargs -0 rg -n "password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY" --
```

如果当前环境没有 `rg`，必须使用：

```text
git diff --cached --name-only | while IFS= read -r f; do
  [ -f "$f" ] && grep -nHiE "password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY" "$f" || true
done
```

Rules:

- 任一 gate 失败不得提交。
- 敏感词扫描命中必须逐项判断；真实 secret / token / kubeconfig / private key 不得提交。
- `docs/ai-usage.md` 不进入本阶段提交。

## 10. Next-phase Handoff

03.03 接管：

- 任务中心真实 API 接入。
- 任务详情。
- 任务步骤。
- 长任务轮询。

03.04 接管：

- 创建集群按钮。
- 创建表单。
- 创建任务提交与进度入口。

03.05 接管：

- 删除集群按钮。
- 删除确认弹窗。
- 删除任务提交与残留展示。

03.08 接管：

- CPU / Memory 指标。
- 监控指标 Tab。
- 图表与指标来源标记。

## 11. Current Conclusion

03.02 只交付集群只读前端纵切。

它接入 02.01 的集群列表、详情、资源和事件 API；它不新增后端能力、不实现任何写操作、不展示 disabled 假按钮、不引入新依赖。它的价值是让 Phase 03 从前端壳进入第一条真实业务读页面，并为后续任务、创建、删除、诊断、监控、运维和凭据页面提供页面级接入模式。
