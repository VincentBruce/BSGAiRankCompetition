# PHASE 03.10 SPEC - 扩容前端

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/02_11_scale_up_backend.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/03_03_task_center_frontend.md`
  - `docs/03_09_rolling_restart_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v1.1` (2026-06-07, implemented): 完成扩容前端纵切；新增 scale-up API client、展示映射、operations Tab 扩容卡片、确认弹窗、成功跳转任务详情、双操作状态隔离与敏感文本回归测试，并通过前端门禁验证。
  - `v1.0` (2026-06-07, confirmed): 确认扩容前端阶段规格；锁定 operations Tab 扩容卡片、`2 -> 3` 提交边界、确认弹窗、成功跳转任务详情、双操作状态隔离、错误展示与安全测试要求，可进入实现。
  - `v0.2` (2026-06-07, draft): 收紧 operations Tab 双操作状态隔离测试、response 字段渲染边界、禁用原因求值顺序、样式复用与错误展示复用口径。
  - `v0.1` (2026-06-07, draft): 初版草案；定义扩容前端 contract、operations Tab 扩展、scale-up submit API、扩容确认弹窗、成功跳转任务详情、错误展示与测试要求。

## 1. Purpose

把 02.11 ClickHouse `2 -> 3` 扩容后端能力接入前端。

本阶段只在 03.09 已实现的 `operations` Tab 中新增扩容操作卡片。

## 2. Scope

### 2.1 In Scope

- 在 `ClusterOperationsTab` 新增扩容卡片。
- 新增扩容确认弹窗。
- 新增扩容 API client、类型、展示映射与测试。
- 提交成功后跳转 03.03 任务详情。
- 展示固定 `2 -> 3` 扩容计划与风险提示。
- 保持 03.09 滚动重启能力可用。

### 2.2 Non-goals

- 不改后端。
- 不新增 REST API。
- 不实现任意副本数输入。
- 不支持 `3 -> 2` 缩容。
- 不展示扩容 task 的实时 step 进度。
- 不复制 pre-check、sentinel、topology verify、post-check 的内部细节。
- 不直接访问 K8s、ClickHouse、Prometheus、Secret。
- 不读取或修改 `docs/reference/`。
- 不处理 `docs/ai-usage.md`。

## 3. Page Contract

### 3.1 Operations Tab

03.10 复用 03.09 的 `operations` Tab。

Tab 内卡片顺序：

1. 滚动重启
2. 扩容到 3 副本

Rules:

- 不新增页面级 Tab。
- 不改变 03.09 滚动重启 copy、确认弹窗、API 或成功跳转语义。
- `App.tsx` 不承载扩容业务逻辑。

### 3.2 Component Boundary

`ClusterDetailPage` 继续向 `ClusterOperationsTab` 传入：

```ts
ClusterOperationsTab({
  clusterId,
  lifecyclePhase,
  clickHouseReplicas,
  onOpenTask,
})
```

字段来源不变：

- `clusterId`: detail root
- `lifecyclePhase`: detail root
- `clickHouseReplicas`: `detail.spec.clickHouseReplicas`
- `onOpenTask`: existing task handoff

## 4. API Contract

### 4.1 Submit Scale-up

```http
POST /api/clusters/{clusterId}/scale-up
```

Rules:

- `clusterId` 必须 path encode。
- request body 为空。
- 不发送 `Content-Type: application/json`。
- component 不直接调用 `fetch`。
- API client 复用 03.01 envelope/error handling。

Response payload:

```ts
interface ScaleUpSubmitResponse {
  clusterId: string;
  taskId: string;
  type: 'SCALE_OUT' | string;
  taskStatus: string;
  fromReplicas: number;
  targetReplicas: number;
  [key: string]: JsonValue;
}
```

Rules:

- submit 成功后以 `taskId` 跳转任务详情。
- `taskStatus` 反映后端当前真实状态；可能是 `PENDING` 或 `RUNNING`。
- `taskStatus` 不在 operations Tab 渲染，只用于判定成功响应可跳转任务详情。
- 命中已有同类型 active `SCALE_OUT` 也按成功处理。
- `fromReplicas` / `targetReplicas` 不在 operations Tab 渲染；成功后只使用 `taskId` 跳转任务详情。

## 5. Display Contract

### 5.1 Scale-up Card

Title:

```text
扩容到 3 副本
```

Required display facts:

- 只支持 ClickHouse `2 -> 3` 副本扩容。
- Keeper 固定 3 副本，不在本操作中扩容。
- 扩容任务会执行扩容前检查。
- 扩容任务会写入 sentinel 数据并在新副本验证追平。
- 扩容任务会执行扩容后检查。
- 进度在任务详情中查看。

不得展示实时进度或 step 状态。

### 5.2 Plan Preview

`clickHouseReplicas = 2` 时展示：

```text
当前 ClickHouse 副本: 2
目标 ClickHouse 副本: 3
流程: 扩容前检查 -> 写入 sentinel -> 提交 UnitSet 扩容 -> 等待 3 副本 Ready -> 验证新副本数据追平 -> 扩容后检查
```

`clickHouseReplicas = 3` 时展示：

```text
当前 ClickHouse 副本: 3
目标 ClickHouse 副本: -
状态: 已是目标副本数
```

Rules:

- `clickHouseReplicas` 缺失、非数字、非 2/3 时显示 `-`。
- 前端不展示或编辑任意副本数输入。
- 前端不自行推导 Unit / Pod 名称。

### 5.3 Submit Availability

提交按钮启用条件：

- `lifecyclePhase === 'RUNNING'`
- `clickHouseReplicas === 2`
- `onOpenTask` 存在
- scale-up 当前没有 submit in-flight

禁用原因：

| Condition | Text |
| --- | --- |
| `lifecyclePhase !== 'RUNNING'` | `集群未运行` |
| `clickHouseReplicas === 3` | `已是 3 副本` |
| other invalid replica value | `仅支持 2 -> 3 扩容` |
| missing `onOpenTask` | `任务详情入口不可用` |
| submit in-flight | `提交中` |

Rules:

- 禁用原因求值顺序固定为：submit in-flight -> lifecycle -> replica state -> task handoff。
- replica state 分支内先判定 `clickHouseReplicas === 3`，再判定其他无效值。
- 已是 3 副本时不为了附着既有 active `SCALE_OUT` task 而放开提交。
- 已提交 task 由任务中心或成功跳转后的任务详情承接。

### 5.4 Confirmation Dialog

确认弹窗必须展示：

- 这是高风险运维操作。
- 只支持 ClickHouse `2 -> 3` 扩容。
- 提交后控制面期望副本会变为 3。
- 后续失败不会自动回滚到 2。
- 扩容会执行前置检查、sentinel 验证和扩容后检查。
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
| `-409108` | cluster lifecycle or replica state does not allow scale-up | stay on operations tab, show error |
| `-409101` | another active task exists | stay on operations tab, show error |
| `-400001` | validation error | stay on operations tab, show error |
| `-620` | unexpected backend error | stay on operations tab, show sanitized error |

Rules:

- 异步 K8s / ClickHouse / diagnosis check 失败属于 task failure，不是 submit API error。
- operations Tab 不自管 lifecycle / replica refresh；按钮禁用状态只跟随父组件传入的 `lifecyclePhase` 与 `clickHouseReplicas`。
- 若后端返回 `-409108`，本阶段只展示错误；新的 cluster state 由返回详情、页面重载或后续父级刷新体现。
- error title 可走 03.01 通用回退。
- 错误展示直接复用 `AppErrorBanner`，不新增 scale-up 专用 sanitizer。
- 不展示异常栈、SQL、JDBC URL、password、Secret、kubeconfig、token。

## 7. State Boundary

`ClusterOperationsTab` 必须隔离两类操作状态：

- rolling restart confirm / submitting / error
- scale-up confirm / submitting / error

Rules:

- 点击扩容不得打开滚动重启确认弹窗。
- 点击滚动重启不得打开扩容确认弹窗。
- 扩容错误不得覆盖滚动重启错误。
- 滚动重启错误不得覆盖扩容错误。
- 两个操作同时只允许各自按钮按自身 in-flight 状态禁用；不新增全 Tab 全局锁。

## 8. Module Layout

允许新增或调整：

```text
frontend/src/api/scaleUpApi.ts
frontend/src/api/scaleUpTypes.ts
frontend/src/api/scaleUpApi.test.ts
frontend/src/pages/clusters/ClusterOperationsTab.tsx
frontend/src/pages/clusters/scaleUpDisplay.ts
frontend/src/pages/clusters/scaleUpDisplay.test.ts
frontend/src/pages/clusters/ClustersPage.test.tsx
```

Rules:

- 可在 `ClusterOperationsTab.tsx` 同目录内拆出小组件。
- 若 `ClusterOperationsTab.tsx` 因两个操作变长，允许抽出 `RollingRestartOperationCard` 与 `ScaleUpOperationCard`。
- 抽出的组件仍留在 `pages/clusters/`，不新建全局 operation framework。
- 样式复用 03.09 已有 `operation-*`、`section-block`、`modal-*` 类；本阶段不新增或修改 `frontend/src/index.css`。
- 不改 03.03 task detail contract。
- 不改 03.09 rolling restart API contract。
- 不新增依赖。

## 9. Tests

### 9.1 API Tests

Cover:

- method is `POST`
- path encodes `clusterId`
- request body is absent
- `Content-Type` is not set for empty body
- envelope success unwraps `returnMessage`
- known API errors preserve `returnCode` and `tid`

### 9.2 Display Tests

Cover:

- 2 replicas renders `2 -> 3` plan.
- 3 replicas renders already-at-target state.
- missing or invalid replica count renders `-`.
- invalid replica count disables submit.
- `taskStatus` is not rendered in operations Tab.
- `fromReplicas` / `targetReplicas` are not rendered in operations Tab after submit success.
- disabled reason mapping covers lifecycle, replica state, missing task handoff, and in-flight.
- disabled reason mapping follows `isSubmitting -> lifecycle -> replica state -> task handoff`.

### 9.3 Component Tests

Cover:

- `operations` Tab renders rolling restart card and scale-up card.
- scale-up button is enabled for RUNNING + 2 replicas.
- scale-up button is disabled for non-RUNNING.
- scale-up button is disabled for 3 replicas.
- scale-up button is disabled when `onOpenTask` is missing.
- cancel scale-up confirmation does not call API.
- confirm scale-up success calls `onOpenTask(taskId)`.
- existing active `SCALE_OUT` response with `taskStatus=RUNNING` still opens task detail.
- scale-up submit error stays on operations tab and shows sanitized error.
- scale-up in-flight disables duplicate scale-up submit.
- scale-up error does not remove rolling restart card.
- clicking scale-up opens only scale-up confirmation, not rolling restart confirmation.
- clicking rolling restart opens only rolling restart confirmation, not scale-up confirmation.
- scale-up error does not overwrite an existing rolling restart error.
- rolling restart error does not overwrite an existing scale-up error.
- rolling restart behavior covered by 03.09 remains green.

### 9.4 Security Tests

Cover:

- error display does not render exception stack.
- error display does not render SQL text.
- error display does not render JDBC URL.
- error display does not render password, Secret, kubeconfig, token.

## 10. Acceptance Gates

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

## 11. Next-phase Handoff

03.11 前端稳定化 / review 接管：

- 检查 Phase 03 所有前端 API contract 是否与后端一致。
- 检查 operations Tab 两类高风险操作是否互不干扰。
- 检查敏感信息展示策略是否一致。
- 检查 build / test / lint / typecheck 全量门禁。

## 12. Current Conclusion

Confirmed.

本阶段只交付扩容前端纵切，可进入实现。
