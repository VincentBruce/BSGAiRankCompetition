# PHASE 03.09 SPEC - 滚动重启前端

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/02_10_rolling_restart_backend.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/03_03_task_center_frontend.md`
  - `docs/03_08_credential_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v1.1` (2026-06-07, implemented): 完成滚动重启前端纵切；新增 operations Tab、滚动重启卡片、计划预览、确认弹窗、submit API、成功跳转任务详情、错误展示与敏感文本回归测试，并通过前端门禁验证。
  - `v1.0` (2026-06-07, confirmed): 确认滚动重启前端阶段规格；锁定 operations Tab、滚动重启卡片、确认弹窗、submit API、成功跳转任务详情、错误展示与安全测试要求，可进入实现。
  - `v0.2` (2026-06-07, draft): 修正模块路径，明确 `taskStatus` 不在 operations Tab 渲染，并收紧 `-409107` lifecycle refresh 边界。
  - `v0.1` (2026-06-07, draft): 初版草案；定义滚动重启前端 contract、operations Tab shell、submit flow、display rules 和 tests。

## 1. Purpose

把 02.10 滚动重启后端能力接入前端。

本阶段只交付集群详情页的运维操作入口与滚动重启提交流程。

## 2. Scope

### 2.1 In Scope

- 新增集群详情页 `operations` Tab。
- 新增 `ClusterOperationsTab`。
- 新增滚动重启操作卡片。
- 新增滚动重启确认弹窗。
- 新增滚动重启 API client、类型、展示映射与测试。
- 提交成功后跳转 03.03 任务详情。
- 提交前展示计划 Unit 顺序。

### 2.2 Non-goals

- 不改后端。
- 不新增 REST API。
- 不实现扩容 UI。
- 不展示禁用的扩容按钮。
- 不在运维 Tab 内复制任务进度。
- 不实现取消、暂停、重试、强制重启。
- 不重启 Keeper。
- 不直接访问 K8s、ClickHouse、Secret。
- 不读取或修改 `docs/reference/`。
- 不处理 `docs/ai-usage.md`。

## 3. Page Contract

### 3.1 Detail Tabs

`ClusterDetailTab` 增加：

```ts
'operations'
```

Tab 顺序：

1. overview
2. resources
3. diagnosis
4. monitoring
5. operations
6. events
7. credential

`operations` 显示文案：

```text
运维操作
```

### 3.2 Component Boundary

`ClusterDetailPage` 负责传入：

```ts
ClusterOperationsTab({
  clusterId,
  lifecyclePhase,
  clickHouseReplicas,
  onOpenTask,
})
```

字段来源：

- `clusterId`: detail root
- `lifecyclePhase`: detail root
- `clickHouseReplicas`: `detail.spec.clickHouseReplicas`
- `onOpenTask`: 沿用现有 detail page task handoff

`App.tsx` 不承载滚动重启业务逻辑。

### 3.3 Operations Tab Boundary

本阶段 `operations` Tab 只包含滚动重启卡片。

03.10 扩容前端会在同一 Tab 内新增扩容卡片。

## 4. API Contract

### 4.1 Submit Rolling Restart

```http
POST /api/clusters/{clusterId}/rolling-restarts
```

Rules:

- `clusterId` 必须 path encode。
- request body 为空。
- 不发送 `Content-Type: application/json`。
- component 不直接调用 `fetch`。
- API client 复用 03.01 envelope/error handling。

Response payload:

```ts
interface RollingRestartSubmitResponse {
  clusterId: string;
  taskId: string;
  type: 'ROLLING_RESTART' | string;
  taskStatus: string;
  unitCount: number;
  [key: string]: JsonValue;
}
```

Rules:

- submit 成功后以 `taskId` 跳转任务详情。
- `taskStatus` 反映后端当前真实状态；可能是 `PENDING` 或 `RUNNING`。
- `taskStatus` 不在 operations Tab 渲染，只用于判定成功响应可跳转任务详情。
- 命中已有同类型 active rolling restart 也按成功处理。
- submit 后的 Unit 数以 response `unitCount` 为准。

## 5. Display Contract

### 5.1 Rolling Restart Card

Title:

```text
滚动重启
```

Required display facts:

- 仅重启 ClickHouse Unit。
- Keeper 不受影响。
- 按 Unit 顺序逐个执行。
- 当前 Unit 就绪并通过 SQL 验证后才进入下一个 Unit。
- 进度在任务详情中查看。

不得展示实时进度或 step 状态。

### 5.2 Plan Preview

提交前按 `clickHouseReplicas` 展示计划顺序。

`clickHouseReplicas = 2`:

```text
Unit 0: 删除 Pod -> 等待 Unit Ready -> SQL 验证
Unit 1: 删除 Pod -> 等待 Unit Ready -> SQL 验证
```

`clickHouseReplicas = 3`:

```text
Unit 0: 删除 Pod -> 等待 Unit Ready -> SQL 验证
Unit 1: 删除 Pod -> 等待 Unit Ready -> SQL 验证
Unit 2: 删除 Pod -> 等待 Unit Ready -> SQL 验证
```

Rules:

- `clickHouseReplicas` 缺失、非数字、非 2/3 时显示 `-`。
- `clickHouseReplicas` 非 2/3 时禁用提交。
- 前端不自行推导 Unit 名称。

### 5.3 Submit Availability

提交按钮启用条件：

- `lifecyclePhase === 'RUNNING'`
- `clickHouseReplicas` 为 2 或 3
- `onOpenTask` 存在
- 当前没有 submit in-flight

禁用原因使用短文本显示，不新增业务状态。

### 5.4 Confirmation Dialog

确认弹窗必须展示：

- 这是高风险运维操作。
- 只重启 ClickHouse Unit，不重启 Keeper。
- 将逐个 Unit 执行。
- 执行期间可能出现短暂连接波动。
- 提交后进入任务详情查看进度。

Rules:

- 取消不调用 API。
- 提交中禁用确认按钮。
- 关闭弹窗不丢失当前 detail/list 状态。

## 6. Error Contract

Known submit errors:

| returnCode | Meaning | UI behavior |
| --- | --- | --- |
| `-404101` | cluster missing or deleted | stay on operations tab, show error |
| `-409107` | cluster is not RUNNING | stay on operations tab, show error |
| `-409101` | another active task exists | stay on operations tab, show error |
| `-400001` | validation error | stay on operations tab, show error |
| `-620` | unexpected backend error | stay on operations tab, show sanitized error |

Rules:

- 异步 K8s/ClickHouse 失败属于 task failure，不是 submit API error。
- operations Tab 不自管 lifecycle 刷新；按钮禁用状态只跟随父组件传入的 `lifecyclePhase`。
- 若后端返回 `-409107`，本阶段只展示错误；新的 lifecycle 状态由返回详情、页面重载或后续父级刷新体现。
- error title 可走 03.01 通用回退。
- 不展示异常栈、SQL、JDBC URL、password、Secret、kubeconfig、token。

## 7. Module Layout

允许新增或调整：

```text
frontend/src/api/rollingRestartApi.ts
frontend/src/api/rollingRestartTypes.ts
frontend/src/pages/clusters/ClusterOperationsTab.tsx
frontend/src/pages/clusters/rollingRestartDisplay.ts
frontend/src/pages/clusters/ClusterDetailPage.tsx
frontend/src/pages/clusters/ClustersPage.tsx
frontend/src/pages/clusters/ClustersPage.test.tsx
frontend/src/pages/clusters/rollingRestartDisplay.test.ts
frontend/src/api/rollingRestartApi.test.ts
```

Rules:

- 可在 `ClusterOperationsTab.tsx` 同目录内拆出小组件。
- 不改 03.03 task detail contract。
- 不改 03.08 credential Tab 行为。
- 不新增依赖。

## 8. Tests

### 8.1 API Tests

Cover:

- method is `POST`
- path encodes `clusterId`
- request body is absent
- `Content-Type` is not set for empty body
- envelope success unwraps `returnMessage`
- known API errors preserve `returnCode` and `tid`

### 8.2 Display Tests

Cover:

- 2 replicas plan renders Unit 0/1.
- 3 replicas plan renders Unit 0/1/2.
- missing or invalid replica count renders `-`.
- invalid replica count disables submit.

### 8.3 Component Tests

Cover:

- `operations` Tab is visible in detail page.
- `operations` Tab renders only rolling restart operation.
- scale-up button is absent.
- RUNNING + 2/3 replicas enables submit.
- non-RUNNING disables submit.
- missing `onOpenTask` disables submit.
- cancel confirmation does not call API.
- confirm success calls `onOpenTask(taskId)`.
- existing active rolling restart response with `taskStatus=RUNNING` still opens task detail.
- submit error stays on operations tab and shows sanitized error.
- in-flight submit disables duplicate submit.

### 8.4 Security Tests

Cover:

- error display does not render exception stack.
- error display does not render SQL text.
- error display does not render JDBC URL.
- error display does not render password, Secret, kubeconfig, token.

## 9. Acceptance Gates

Run:

```bash
bun run typecheck
bun run lint
bun run test
bun run build
git diff --check
```

Before commit:

- Inspect staged diff.
- Run staged sensitive scan for `password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY`.
- Do not stage `docs/ai-usage.md`.

## 10. Next-phase Handoff

03.10 扩容前端接管：

- 在 `operations` Tab 内新增扩容卡片。
- 复用当前运维 Tab 布局。
- 不改变滚动重启提交契约。

## 11. Current Conclusion

Implemented.

本阶段已交付滚动重启前端纵切：集群详情页新增 operations Tab，并仅包含滚动重启卡片、计划预览、确认弹窗、submit API、成功跳转任务详情和错误展示；未实现扩容 UI，未新增后端接口，未改变 03.03 task detail contract 或 03.08 credential Tab 行为。
