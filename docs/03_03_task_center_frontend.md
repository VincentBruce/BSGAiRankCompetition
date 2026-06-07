# PHASE 03.03 SPEC - 任务中心前端

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/02_02_task_runtime_foundation.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v0.1` (2026-06-07, draft): 初版草案；定义任务中心列表、任务详情、步骤展示、详情轮询与集群最近任务跳转入口。
  - `v0.2` (2026-06-07, draft): 收紧 step.result 递归脱敏、脱敏 token 一致性与未来枚举值防御式展示口径。
  - `v1.0` (2026-06-07, confirmed): 确认 03.03 可进入实现；范围锁定为任务中心只读前端、active task 详情轮询与集群最近任务跳转入口。
  - `v1.1` (2026-06-07, implemented): 完成任务中心只读前端纵切；接入任务列表与详情 API、任务展示映射、active task 详情轮询、集群最近任务跳转、step.result 递归脱敏与 task params 不展示测试，并通过前后端默认门禁。

## 1. Purpose

Phase 03.03 的目标是把 02.02 任务中心只读 API 接入前端。

本阶段完成后，前端必须支持：

- 任务中心真实列表。
- 任务类型筛选。
- 任务状态筛选。
- 分页。
- 手动刷新列表。
- 任务详情。
- 任务步骤展示。
- active task 详情轮询。
- 从集群最近任务进入任务详情。

本阶段只做任务只读页面。

## 2. Scope

### 2.1 In Scope

- 新增 task read API methods。
- 新增 task read DTO / view model types。
- 新增任务类型、任务状态、步骤状态展示映射。
- 替换 `TaskCenterPlaceholder` 为真实任务中心页。
- 新增任务列表。
- 新增任务详情。
- 新增步骤表格。
- 新增 `step.result` 安全 JSON 展示。
- 扩展 03.02 集群列表 / 详情最近任务入口，支持跳转任务详情。
- 新增 contract / component tests。

### 2.2 Non-goals

- 不新增后端代码。
- 不新增 REST API。
- 不新增生产依赖。
- 不新增测试依赖，除非现有 Vitest / Testing Library 无法覆盖本阶段契约。
- 不引入 `react-router`、query/cache library、UI component library、OpenAPI codegen。
- 不实现任务取消。
- 不实现任务重试。
- 不实现任务创建。
- 不实现创建 / 删除 / 诊断 / 监控 / 运维 / 凭据页面。
- 不展示 disabled 的未来功能按钮。
- 不为任务列表逐条请求详情补当前步骤。
- 不展示 task `params`。
- 不读取 Kubernetes / Prometheus / ClickHouse / K8s Secret。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/` 中未列入 Depends on 的其它文件。
- 不修改 `docs/design/` 或 `docs/reference/`。

## 3. Design Decisions

### 3.1 Frontend-only

本阶段只改 `frontend/` 与本文档。

02.02 API 已实现，03.03 不允许为了前端展示修改后端字段、路径或错误码。

### 3.2 Route Model

继续使用 03.01 的轻量 route key，不引入 URL router。

允许扩展任务中心内部状态：

```ts
type TaskCenterView = 'list' | 'detail';
```

允许 `AppShell` 持有跨页面导航意图：

```ts
interface TaskRouteIntent {
  taskId: string;
  nonce: number;
}
```

Rules:

- `appRoutes` 仍只表达导航元数据。
- `AppShell` 可以从静态 component 渲染改为显式 render active page，以便给 `ClustersPage` / `TaskCenterPage` 传递回调。
- `AppShell` 只持有 `activeRoute` 和 `TaskRouteIntent`，不得持有 task list、task detail、step 数据。
- 点击全局“任务中心”入口时进入任务列表。
- 从集群最近任务点击进入 `tasks` route 的 detail view。
- `TaskRouteIntent.nonce` 用于同一 `taskId` 重复点击时触发 detail 刷新。
- `TaskCenterPage` 接收到新的 `TaskRouteIntent` 后进入 detail view，并以 `taskId` 为唯一数据加载依据。
- 用户点击全局“任务中心”导航时必须清空当前 `TaskRouteIntent`。
- 任务详情返回只回到任务中心列表，不负责返回原集群页。
- 不实现浏览器深链。

### 3.3 Polling

任务列表不自动轮询。

任务详情轮询规则：

- 当前 task `status` 为 `PENDING` 或 `RUNNING` 时，每 `3s` 重新请求 `GET /api/tasks/{taskId}`。
- 当前 task 进入 `SUCCEEDED` / `FAILED` / `TIMEOUT` 后停止轮询。
- 离开详情页或切换 taskId 时停止旧轮询。
- 详情页提供手动刷新按钮。
- 轮询错误只影响详情区域，不清空已成功加载过的详情。

### 3.4 Current Step

`GET /api/tasks` 不返回 step 明细。

Rules:

- 任务列表不得展示“当前步骤”列。
- 任务列表不得 N+1 请求每条任务详情。
- 任务详情从 `steps` 推导当前步骤。
- 当前步骤推导规则：
  - 优先第一个 `RUNNING` step。
  - 否则第一个 `PENDING` step。
  - 否则显示最后一个 step。
  - `steps` 为空时显示 `-`。

### 3.5 Step Code

`stepCode` 是稳定机器键。

本阶段不维护完整 stepCode 中文映射。

Rules:

- step 表格显示 `stepCode` 原值。
- 可同时展示 `target`。
- 步骤状态必须使用 §5.3 映射。

### 3.6 Topbar Copy

03.02 实现后 `AppShell` topbar 仍可能包含 phase-specific 文案。

本阶段必须把 topbar 改为应用级文案：

- eyebrow: `Control Plane`
- title: `ClickHouse 运维控制台`

不得在 topbar 写死 `Phase 03.03` 或单一页面名称。

## 4. API Contract

所有 API 通过 03.01 `ApiClient` 调用，并沿用 envelope parser、tid、error model。

### 4.1 Methods

新增 API methods：

```text
listTasks(query)
getTask(taskId)
```

对应后端：

```text
GET /api/tasks
GET /api/tasks/{taskId}
```

### 4.2 List Query

```ts
interface TaskListQuery {
  clusterId?: string;
  type?: OperationTaskType;
  status?: OperationTaskStatus;
  page: number;
  size: 20;
}
```

Rules:

- 本阶段 UI 只提供 `type` / `status` 筛选。
- `clusterId` API 字段允许保留在 method 类型中，但本阶段不提供 cluster selector。
- `type` 为空时不发送。
- `status` 为空时不发送。
- `clusterId` 为空字符串时不发送。
- `page` 最小为 `1`。
- 本阶段固定 `size=20`。
- 点击“查询”后请求列表。
- 点击“重置”后清空 type / status，page 回到 `1` 并重新请求。
- 切换分页只改变 page 并请求列表。
- 点击“刷新”使用当前筛选条件重新请求列表。
- 不做输入即时请求。
- 不实现 debounce。

### 4.3 Detail Query

任务详情固定请求：

```text
GET /api/tasks/{taskId}
```

Rules:

- `taskId` 必须 path encode。
- `-404102` 按 03.01 error model 展示。
- 不发任何 task 写接口。

### 4.4 DTO Shape

前端类型必须匹配 02.02 响应：

```ts
interface TaskListResponse {
  items: TaskListItemResponse[];
  page: number;
  size: number;
  total: number;
  [key: string]: JsonValue;
}

interface TaskListItemResponse {
  id: string;
  clusterId: string;
  clusterName: string | null;
  namespace: string | null;
  type: OperationTaskType | string;
  status: OperationTaskStatus | string;
  failureReason: string | null;
  deadline: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
  [key: string]: JsonValue;
}

interface TaskDetailResponse extends TaskListItemResponse {
  steps: TaskStepResponse[];
}

interface TaskStepResponse {
  seq: number;
  stepCode: string;
  status: OperationTaskStepStatus | string;
  failureReason: string | null;
  target: string | null;
  result: JsonValue;
  startedAt: string | null;
  finishedAt: string | null;
  [key: string]: JsonValue;
}
```

Rules:

- 不新增 `label`、`displayName`、`displayText` 类型字段。
- 不假设 `clusterName` / `namespace` 必定存在。
- `result` 必须保持 JSON 原生类型。
- DTO 类型沿用 03.02 的索引签名与可空防御口径。
- 展示映射函数以 `string` 入参，§5 unknown fallback 用于容忍后端未来新增枚举值。

## 5. Display Contract

### 5.1 Task Type

Allowed values:

- `CREATE`
- `DELETE`
- `HEALTH_DIAGNOSIS`
- `ROLLING_RESTART`
- `SCALE_OUT`
- `CREDENTIAL_RESET`

Display mapping:

| Value | Text | Tone |
| --- | --- | --- |
| `CREATE` | 创建集群 | neutral |
| `DELETE` | 删除集群 | danger |
| `HEALTH_DIAGNOSIS` | 健康诊断 | neutral |
| `ROLLING_RESTART` | 滚动重启 | warning |
| `SCALE_OUT` | 副本扩容 | warning |
| `CREDENTIAL_RESET` | 重置凭据 | warning |

Unknown value:

- text: `未知任务类型`
- tone: `neutral`
- raw value 可在技术位置显示。

### 5.2 Task Status

Allowed values:

- `PENDING`
- `RUNNING`
- `SUCCEEDED`
- `FAILED`
- `TIMEOUT`

Display mapping:

| Value | Text | Tone |
| --- | --- | --- |
| `PENDING` | 待执行 | neutral |
| `RUNNING` | 进行中 | running |
| `SUCCEEDED` | 成功 | success |
| `FAILED` | 失败 | danger |
| `TIMEOUT` | 超时 | danger |

Unknown value:

- text: `未知任务状态`
- tone: `neutral`

### 5.3 Step Status

Allowed values:

- `PENDING`
- `RUNNING`
- `SUCCEEDED`
- `FAILED`
- `SKIPPED`
- `TIMEOUT`

Display mapping:

| Value | Text | Tone |
| --- | --- | --- |
| `PENDING` | 待执行 | neutral |
| `RUNNING` | 执行中 | running |
| `SUCCEEDED` | 完成 | success |
| `FAILED` | 失败 | danger |
| `SKIPPED` | 跳过 | neutral |
| `TIMEOUT` | 超时 | danger |

Unknown value:

- text: `未知步骤状态`
- tone: `neutral`

### 5.4 Missing Values

Rules:

- `clusterName === null` 显示 `未知集群`。
- `namespace === null` 显示 `-`。
- 时间字段为 `null` 显示 `-`。
- `failureReason === null` 显示 `-`。
- `target === null` 显示 `-`。
- 不把缺失值渲染为 `null` / `undefined`。

## 6. Page Contract

### 6.1 Task Center List

Must show:

- 任务 ID。
- 类型。
- 集群。
- 命名空间。
- 状态。
- 开始时间。
- 结束时间。
- 创建时间。
- 失败原因。
- 查看详情入口。

Interactions:

- type select。
- status select。
- 查询。
- 重置。
- 刷新。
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
- 列表页不得自动轮询。
- 列表页不得渲染取消 / 重试 / 创建任务按钮。
- 列表页不展示当前步骤。

### 6.2 Task Detail

Must show:

- 任务 ID。
- 类型。
- 集群。
- 命名空间。
- 状态。
- 当前步骤。
- deadline。
- startedAt。
- finishedAt。
- createdAt。
- failureReason。
- 手动刷新。
- 返回列表。

States:

- loading。
- error。
- success。
- polling。

Rules:

- 首次打开 detail 时加载任务详情。
- active task 轮询时保留上一份成功详情。
- active task 轮询中可以显示轻量刷新状态。
- 详情错误不清空上一份成功详情；若从未成功加载过，则显示错误状态。
- 终态任务不自动轮询。
- 返回列表保留当前 type / status / page。

### 6.3 Step Table

Must show:

- seq。
- stepCode。
- target。
- status。
- failureReason。
- startedAt。
- finishedAt。
- result。

Rules:

- `steps` 按后端返回顺序展示。
- 不在前端重新排序。
- `steps` 为空时显示空状态。
- `stepCode` 显示机器码。
- `result` 使用 §6.4 安全 JSON 展示。

### 6.4 Step Result JSON

Rules:

- `result === null` 显示 `-`。
- string / number / boolean 按 JSON 原生值展示。
- object / array 使用格式化 JSON 展示。
- 不整体强转为普通 string 后丢失类型。
- 不使用 `dangerouslySetInnerHTML`。
- key 名命中敏感词时，value 必须替换为 `[已脱敏]`。
- string value 含 `BEGIN PRIVATE KEY` 时，该 string 必须替换为 `[已脱敏]`。
- 敏感 key 脱敏与 `BEGIN PRIVATE KEY` 字符串脱敏必须对嵌套 object / array 递归应用。
- JSON key 脱敏与 03.02 `sanitizeDisplayText` 共享 `[已脱敏]` 展示 token。
- `stack` 作为 JSON key 命中敏感词；API error stack 仍由 03.01 error model 拦截。

Sensitive key match is case-insensitive and includes:

```text
password|secret|token|apikey|api_key|kubeconfig|stack
```

### 6.5 Cluster Last Operation Entry

03.02 已展示 `lastOperation.taskId`。

本阶段必须把有 `taskId` 的最近任务变为任务详情入口。

Rules:

- `LastOperation` 可扩展 `onOpenTask(taskId)` prop。
- 点击最近任务进入 `tasks` route detail view。
- `lastOperation === null` 时不渲染任务入口。
- 最近任务入口不得发起任务写操作。
- 集群列表 / 详情仍保持自身查询和 tab 状态边界。

## 7. Module Layout

允许新增 / 调整：

```text
frontend/src/api/
  taskApi.ts
  taskTypes.ts

frontend/src/app/
  appRoutes.ts
  AppShell.tsx

frontend/src/pages/tasks/
  TaskCenterPage.tsx
  TaskListPage.tsx
  TaskDetailPage.tsx
  TaskStepTable.tsx
  taskDisplay.ts
  taskViewModels.ts
  safeJsonDisplay.ts

frontend/src/pages/clusters/
  ClustersPage.tsx
  ClusterListPage.tsx
  ClusterDetailPage.tsx
```

Tests 与被测文件同目录共置。

Rules:

- API method 只放 `api/`。
- 展示映射只放 task page 层，不放 API client。
- `TaskCenterPage` 持有 `TaskCenterView`、当前 `taskId`、`type`、`status`、`page`。
- `TaskListPage` 接收查询条件、列表数据与回调；不得持有详情导航主状态。
- `TaskDetailPage` 接收 `taskId` 与返回回调；负责详情加载和轮询。
- `AppShell` 只负责 route 与 cross-page task intent，不持有 task data。
- 页面组件不得直接调用 `fetch`。
- 页面组件不得解析 envelope。
- 03.02 集群页面只允许为最近任务入口增加 `onOpenTask` 透传。

## 8. Test Requirements

### 8.1 API Tests

必须覆盖：

- `listTasks` query 序列化。
- type 为空时不发送。
- status 为空时不发送。
- clusterId 为空字符串时不发送。
- page / size 正确发送。
- `getTask` 路径编码。
- API methods 复用 03.01 `ApiClient`。
- `result` 保持 JSON 原生类型。

### 8.2 Display Mapping Tests

必须覆盖：

- task type 映射。
- task status 映射。
- step status 映射。
- unknown value 使用 neutral fallback。
- null / missing 值显示 `-` 或指定 fallback。

### 8.3 List Page Tests

必须覆盖：

- 首次加载任务列表。
- loading 状态。
- empty 状态。
- error 显示 `returnCode` / `tid`。
- type + status 查询。
- 重置查询。
- 手动刷新。
- 分页切换。
- 点击查看详情进入详情页。
- 不自动轮询列表。
- 不渲染取消 / 重试 / 创建任务按钮。
- 不逐条请求 task detail 补当前步骤。

### 8.4 Detail Page Tests

必须覆盖：

- 加载任务详情。
- 渲染任务基础信息。
- 渲染步骤表格。
- 推导当前步骤。
- active task 每 `3s` 轮询详情。
- terminal task 不轮询。
- 轮询错误保留上一份成功详情。
- 手动刷新。
- `-404102` 使用错误模型展示。
- 返回列表保留原查询条件。

### 8.5 Cluster Integration Tests

必须覆盖：

- 集群列表最近任务点击进入任务详情。
- 集群详情最近任务点击进入任务详情。
- `lastOperation === null` 时不渲染任务入口。
- 集群页面不因任务入口引入写操作按钮。

### 8.6 Security Tests

必须覆盖：

- 页面不渲染 `password`、`secret`、`token`、`kubeconfig` key 的值。
- `step.result` 中敏感 key value 被替换为 `[已脱敏]`。
- `step.result` 中嵌套 object / array 内的敏感 key value 被递归替换为 `[已脱敏]`。
- `step.result` 中含 `BEGIN PRIVATE KEY` 的 string value 被替换为 `[已脱敏]`。
- API error 不渲染 raw response body。
- API error 不渲染 stack。
- 页面不渲染 task `params`。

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

03.04 接管：

- 创建集群按钮。
- 创建表单。
- 创建任务提交。
- 创建提交后跳转任务详情。

03.05 接管：

- 删除集群按钮。
- 删除确认弹窗。
- 删除任务提交。
- 删除提交后跳转任务详情。

03.06+ 接管：

- 诊断、监控、凭据、滚动重启、扩容页面的任务入口复用。

## 11. Current Conclusion

03.03 只交付任务中心只读前端纵切。

它接入 02.02 的任务列表与任务详情 API；它不新增后端能力、不实现任何写操作、不展示 disabled 假按钮、不引入新依赖。它的价值是为后续所有长耗时写操作建立统一的前端任务查看与 active task 轮询入口。
