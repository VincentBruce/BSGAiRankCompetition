# PHASE 03.05 SPEC - 删除集群前端

- Version: `v1.0`
- Status: `implemented`
- Depends on:
  - `docs/02_06_cluster_delete_backend.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/03_03_task_center_frontend.md`
  - `docs/03_04_cluster_create_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v0.1` (2026-06-07, draft): 初版草案；定义删除集群入口、强确认弹窗、DELETE 提交、错误展示与任务详情跳转。
  - `v0.2` (2026-06-07, draft): 收紧删除弹窗跨 list/detail 渲染、提交态归属、详情 target 派生与防御性错误码口径。
  - `v0.3` (2026-06-07, confirmed): 确认删除集群前端阶段边界，可进入实现。
  - `v1.0` (2026-06-07, implemented): 完成删除集群前端纵切；接入 `DELETE /api/clusters/{clusterId}`、列表与详情删除入口、强确认弹窗、删除错误展示与任务详情跳转，并通过前后端默认门禁。

## 1. Purpose

Phase 03.05 的目标是把 02.06 的删除集群后端接口接入前端。

本阶段完成后，前端必须支持：

- 从集群列表或集群详情发起删除。
- 删除前进行强确认。
- 提交 `DELETE /api/clusters/{clusterId}`。
- 展示删除提交错误。
- 提交成功后进入任务详情查看删除进度。

本阶段只做删除提交入口，不实现独立删除进度页。

## 2. Scope

### 2.1 In Scope

- 扩展 03.02 `ClustersPage` 删除操作状态。
- 在集群列表增加删除入口。
- 在集群详情增加删除入口。
- 新增删除确认弹窗。
- 新增 delete cluster API method。
- 新增 delete response frontend type。
- 新增 delete action visibility / label helper。
- 新增 delete submit error display。
- 删除提交成功后复用 03.03 task detail 跳转入口。
- 新增 API / helper / component tests。

### 2.2 Non-goals

- 不新增后端代码。
- 不新增 REST API。
- 不新增生产依赖。
- 不新增测试依赖，除非现有 Vitest / Testing Library 无法覆盖本阶段契约。
- 不引入 `react-router`、query/cache library、UI component library、OpenAPI codegen。
- 不实现 force-delete。
- 不实现同步删除进度。
- 不实现独立删除进度页或抽屉。
- 不在删除弹窗内重复实现任务步骤详情。
- 不直接展示 Kubernetes residual manifest。
- 不直接读取 Kubernetes / Prometheus / ClickHouse / K8s Secret。
- 不直接删除 Unit / Pod / PVC / Service。
- 不新增删除失败 residual 专用 API 展示。
- 不实现诊断、监控、运维、凭据、滚动重启、扩容页面。
- 不展示 disabled 的未来功能按钮。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/` 中未列入 Depends on 的其它文件。
- 不修改 `docs/design/` 或 `docs/reference/`。

## 3. Design Decisions

### 3.1 Frontend-only

本阶段只改 `frontend/` 与本文档。

02.06 delete API 已实现，03.05 不允许为了前端展示修改后端字段、路径或错误码。

### 3.2 Route Model

继续使用 03.01 的轻量 route key，不引入 URL router。

Rules:

- 不新增 `ClusterView` 值。
- 删除确认弹窗是 `ClustersPage` 下的 modal state，不是新页面。
- `ClustersPage` 持有当前 `deleteTarget`。
- `ClusterListPage` / `ClusterDetailPage` 只发出 `onRequestDelete(target)`。
- 删除确认弹窗必须作为 list / detail 的同级 overlay 渲染；若保留 `ClustersPage` 早返回结构，每个 list / detail 分支都必须旁挂同一个 `DeleteClusterConfirmDialog`。
- 删除确认弹窗不得只挂在 list 分支，详情页删除入口必须能打开同一弹窗。
- 删除成功后调用 03.03 已有 `onOpenTask(taskId)` 进入任务详情。
- 删除弹窗关闭后保留列表原有 keyword / phase / page。
- 从详情页打开删除弹窗后，取消或关闭必须停留在当前 detail view，不回退到 list。
- 不实现浏览器深链。

### 3.3 Progress Handoff

删除是异步任务。

Rules:

- 删除弹窗只提交请求。
- `DELETE /api/clusters/{clusterId}` 成功后必须跳转任务详情。
- 删除进度展示由 03.03 `TaskCenterPage` / `TaskDetailPage` 接管。
- 删除页不得轮询 task。
- 删除页不得读取 `GET /api/tasks/{taskId}`。
- 删除页不得伪造阶段进度。
- 删除失败 residual 通过任务失败原因与既有集群资源页承接；本阶段不新增 residual 专用展示面板。

### 3.4 Delete Action Visibility

允许发起删除的 lifecycle：

```text
RUNNING
CREATE_FAILED
DELETE_FAILED
```

Rules:

- `RUNNING` 显示删除入口，按钮文案 `删除`。
- `CREATE_FAILED` 显示删除入口，按钮文案 `删除残留`。
- `DELETE_FAILED` 显示删除入口，按钮文案 `继续删除`。
- `CREATING` 不显示删除入口。
- `DELETING` 不显示删除入口。
- 未知 lifecycle 不显示删除入口。
- 前端 visibility 只是用户体验保护；后端仍是最终状态裁决。
- 不为不可删除状态渲染 disabled 删除按钮。

### 3.5 Strong Confirmation

删除确认必须比普通二次确认更谨慎。

确认弹窗必须显示：

- 集群名称。
- 所属环境。
- 当前 lifecycle。
- ClickHouse 副本数。
- Keeper 副本数。
- 删除顺序说明：先 ClickHouse，后 Keeper。
- 数据风险说明：删除会移除 PVC 与数据。
- 失败处理说明：不提供 force-delete，失败后可再次发起删除并通过任务详情查看原因。

提交按钮启用条件：

- 用户输入的集群名称 trim 后必须等于目标集群名称。
- 用户必须勾选 `我确认删除 PVC 与数据`。
- 当前未提交中。

Rules:

- 名称匹配区分大小写；集群名本身应为小写 DNS label。
- 仅输入名称、不勾选确认，不得提交。
- 仅勾选确认、不输入正确名称，不得提交。
- 提交中禁用确认按钮、取消按钮、关闭入口和来源页面删除按钮。
- `isSubmitting` 由 `DeleteClusterConfirmDialog` 本地持有；来源页删除按钮不可重复触发由 `deleteTarget` 已置位和 overlay 遮挡保证，不要求把 submitting state 下传到列表或详情行。
- 不使用 `window.confirm`。
- 不新增 modal 库。

## 4. API Contract

所有 API 通过 03.01 `ApiClient` 调用，并沿用 envelope parser、tid、error model。

### 4.1 Method

新增 API method：

```text
deleteCluster(clusterId)
```

对应后端：

```text
DELETE /api/clusters/{clusterId}
```

Rules:

- `clusterId` 必须 URL path segment encode。
- `deleteCluster` 复用 `ApiClient.request`。
- Request method 必须为 `DELETE`。
- Request 不发送 body。
- Request 不设置 `Content-Type`。
- 仍由 03.01 `ApiClient` 生成并透传 `X-Tid`。
- 不允许页面组件直接调用 `fetch`。

### 4.2 Response Type

```ts
interface ClusterDeleteResponse {
  clusterId: string;
  taskId: string;
  taskStatus: string;
  [key: string]: JsonValue;
}
```

Rules:

- Success HTTP status 为 `200`。
- Success `returnCode` 为 `0`。
- `taskId` 是删除成功后的唯一进度入口。
- Response 不包含 password / Secret data / manifest / task params / residual manifest。
- 前端不得依赖 `taskStatus` 一定是 `PENDING`；只作为当前状态显示或技术值。

## 5. Delete Target Model

前端删除弹窗只需要稳定、非敏感的 cluster summary。

```ts
interface DeleteClusterTarget {
  id: string;
  name: string;
  namespace: string;
  lifecyclePhase: string;
  clickHouseReplicas: number;
  keeperReplicas: number;
}
```

Rules:

- List row target 从 `ClusterListItemResponse` 派生。
- Detail target 从 `ClusterDetailResponse` 派生。
- Detail target 的 `clickHouseReplicas` / `keeperReplicas` 必须从 `detail.spec.clickHouseReplicas` / `detail.spec.keeperReplicas` 派生。
- target 不包含 readiness evidence。
- target 不包含 task params。
- target 不包含 password / Secret data / manifest / raw K8s object。

## 6. Page Contract

### 6.1 Cluster List Entry

Rules:

- 集群列表每行在可删除 lifecycle 下显示删除入口。
- 删除入口与 `查看详情` 同列或相邻操作区。
- `DELETE_FAILED` 文案为 `继续删除`。
- 点击删除入口打开确认弹窗，不立即调用 API。
- 弹窗打开时不得触发列表刷新。
- 列表错误、loading、empty 状态不显示删除弹窗。

### 6.2 Cluster Detail Entry

Rules:

- 集群详情页在可删除 lifecycle 下显示删除入口。
- 删除入口放在详情页头部操作区。
- `DELETE_FAILED` 文案为 `继续删除`。
- 点击删除入口打开确认弹窗，不立即调用 API。
- 详情页 loading / error 状态不显示删除入口。

### 6.3 Confirm Dialog

确认弹窗必须是 React 组件。

Required semantics:

- `role="dialog"`。
- `aria-modal="true"`。
- 可被 title 标识。
- 取消按钮。
- 确认删除按钮。
- 名称确认输入框。
- PVC / 数据删除确认 checkbox。
- 提交错误区域。

Rules:

- 弹窗内容只渲染 target summary。
- 弹窗不查询新的 cluster detail。
- 弹窗不查询 resources。
- 弹窗不查询 task。
- 取消时清空名称输入、checkbox、error。
- 成功提交后清空本地弹窗状态并跳转 task detail。
- 若组件被外部卸载，已发出的后端请求不得被前端当作可取消任务处理；回调必须防 stale state update。

### 6.4 Successful Submit

Rules:

- `deleteCluster` 成功后立即调用 `onOpenTask(taskId)`。
- 不等待集群列表刷新。
- 不在当前页面展示 fake success progress。
- 不展示 password / Secret data。
- 不展示 residual manifest。
- 不展示 task params。

### 6.5 Error Display

删除弹窗必须展示 03.01 error model 的 `returnCode` / `tid`。

Known delete errors:

| returnCode | Meaning | Required display |
| --- | --- | --- |
| `-400001` | 通用兜底；删除端点正常不应产出 | 防御性展示；显示 API error；保留确认输入 |
| `-404101` | 集群不存在 | 显示 API error；保留确认输入 |
| `-409101` | 同 cluster 已有不同类型 active task | 显示 API error；保留确认输入 |
| `-409104` | 当前 cluster lifecycle 不允许发起删除 | 显示 API error；保留确认输入 |
| `-620` | 内部系统异常 | 显示 API error；保留确认输入 |

Rules:

- 不展示 raw response body。
- 不展示 stack。
- 不展示 password / secret / token / kubeconfig。
- 不展示 Secret data。
- 不展示 Kubernetes manifest。
- 本阶段不扩展共享 `AppErrorBanner` 的 title map；未知 delete code 可走通用 `请求失败`。
- 删除提交错误显示在确认弹窗内。
- API error 不得自动关闭弹窗。
- API error 不得清空名称输入或 checkbox。

## 7. Module Layout

允许新增 / 调整：

```text
frontend/src/api/
  clusterApi.ts
  clusterTypes.ts

frontend/src/pages/clusters/
  ClustersPage.tsx
  ClusterListPage.tsx
  ClusterDetailPage.tsx
  DeleteClusterConfirmDialog.tsx
  clusterDeleteRules.ts
```

Tests 与被测文件同目录共置。

Rules:

- API method 只放 `api/`。
- 删除可见性与按钮文案 helper 放 `clusterDeleteRules.ts`。
- `DeleteClusterConfirmDialog` 不直接调用 `fetch`。
- `DeleteClusterConfirmDialog` 不解析 envelope。
- `DeleteClusterConfirmDialog` 只接收 `DeleteClusterTarget`、submit callback、close callback。
- `ClustersPage` 负责 delete modal state 与 `onOpenTask` 透传。
- 03.03 task 页面不得为删除任务做特殊分支。

## 8. Test Requirements

### 8.1 API Tests

必须覆盖：

- `deleteCluster` 使用 `DELETE /api/clusters/{clusterId}`。
- `clusterId` URL path segment encode。
- request 不发送 body。
- request 不设置 `Content-Type`。
- success 保持 `clusterId` / `taskId` / `taskStatus`。
- response 不包含 password / Secret data / manifest / task params。
- API method 复用 03.01 `ApiClient`。

### 8.2 Delete Rules Tests

必须覆盖：

- `RUNNING` 可删除，按钮文案 `删除`。
- `CREATE_FAILED` 可删除，按钮文案 `删除残留`。
- `DELETE_FAILED` 可删除，按钮文案 `继续删除`。
- `CREATING` 不可删除。
- `DELETING` 不可删除。
- 未知 lifecycle 不可删除。

### 8.3 List / Detail Tests

必须覆盖：

- 集群列表可删除行显示删除入口。
- 集群列表不可删除行不显示删除入口。
- 集群详情可删除状态显示删除入口。
- 集群详情不可删除状态不显示删除入口。
- 点击删除入口只打开弹窗，不调用 API。
- 删除弹窗打开和关闭不清空列表 keyword / phase / page。
- 从详情页打开删除弹窗后取消 / 关闭，仍停留当前 detail view。
- 详情页删除弹窗里的副本数来自 `detail.spec.clickHouseReplicas` / `detail.spec.keeperReplicas`。
- `DELETE_FAILED` 行和详情入口显示 `继续删除`。

### 8.4 Confirm Dialog Tests

必须覆盖：

- 弹窗显示 cluster name / namespace / lifecycle / replicas。
- 弹窗显示 ClickHouse 先于 Keeper 删除说明。
- 弹窗显示 PVC 与数据删除风险。
- 弹窗显示不提供 force-delete 与失败可重试说明。
- 未输入名称时确认按钮 disabled。
- 名称输入错误时确认按钮 disabled。
- 未勾选 PVC / 数据确认时确认按钮 disabled。
- 名称匹配且 checkbox 勾选后确认按钮 enabled。
- 提交中禁用确认按钮、取消按钮和关闭入口。
- 取消时清空名称输入、checkbox、error。
- 组件卸载后的异步响应不触发 stale state update。

### 8.5 Submit Tests

必须覆盖：

- 确认条件未满足时不调用 API。
- 确认条件满足时调用 `deleteCluster(clusterId)`。
- 成功提交后调用 `onOpenTask(taskId)`。
- 成功提交后不刷新列表。
- 成功提交后不渲染 password、Secret data、manifest、task params。
- 提交期间来源页面删除按钮不可重复触发同一请求。

### 8.6 Error Tests

必须覆盖：

- `-400001` 按防御性通用错误分支显示 returnCode / tid 并保留确认输入。
- `-404101` 显示 returnCode / tid 并保留确认输入。
- `-409101` 显示 returnCode / tid 并保留确认输入。
- `-409104` 显示 returnCode / tid 并保留确认输入。
- `-620` 显示 returnCode / tid 并保留确认输入。
- error 不关闭弹窗。
- error 不渲染 raw response body。
- error 不渲染 stack。

### 8.7 Security Tests

必须覆盖：

- 页面不渲染 password / secret / token / kubeconfig key 的值。
- 页面不渲染 Secret data。
- 页面不渲染 Kubernetes manifest。
- request body 为空。
- 不使用 `dangerouslySetInnerHTML` 渲染 error 或 target summary。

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

03.06+ 接管：

- 诊断页面与诊断提交入口。
- 监控页面。
- 凭据页面。
- 滚动重启、扩容页面。
- 若后续需要更强 residual 可视化，可复用 03.02 resources tab 与 03.03 task step result；本阶段不新增专用 residual panel。

## 11. Current Conclusion

03.05 只交付删除集群前端纵切。

它接入 02.06 的 `DELETE /api/clusters/{clusterId}`；它不新增后端能力、不实现 force-delete、不实现独立删除进度、不展示密码、Secret data 或底层 manifest。它的价值是让集群列表和详情具备谨慎的破坏性操作入口，并把长耗时删除进度交给 03.03 任务详情承接。
