# PHASE 03.06 SPEC - 健康诊断前端

- Version: `v1.0`
- Status: `implemented`
- Depends on:
  - `docs/02_08_diagnosis_backend.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/03_03_task_center_frontend.md`
  - `docs/03_05_cluster_delete_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v0.1` (2026-06-07, draft): 初版草案；定义健康诊断 Tab、诊断提交、历史列表、详情展示、错误展示与任务详情跳转。
  - `v0.2` (2026-06-07, draft): 收紧 evidence 脱敏复用边界、错误码端点归属与诊断提交跳转不变量。
  - `v0.3` (2026-06-07, confirmed): 确认健康诊断前端阶段边界，可进入实现。
  - `v1.0` (2026-06-07, implemented): 完成健康诊断前端纵切；接入 diagnosis 提交、历史、详情 API，新增诊断 Tab、展示映射、safe evidence 展示与诊断提交后任务详情跳转，并通过前后端默认门禁。

## 1. Purpose

Phase 03.06 的目标是把 02.08 的健康诊断后端接口接入前端。

本阶段完成后，前端必须支持：

- 在集群详情中打开健康诊断 Tab。
- 查询诊断历史。
- 查询诊断详情与 6 个固定检查项。
- 发起健康诊断任务。
- 发起成功后进入任务详情查看执行进度。

本阶段只做诊断前端纵切，不实现监控图表或自动修复。

## 2. Scope

### 2.1 In Scope

- 扩展 `ClusterDetailTab`，新增 `diagnosis`。
- 新增健康诊断 Tab。
- 新增 diagnosis API methods。
- 新增 diagnosis response frontend types。
- 新增 diagnosis display mapping。
- 新增诊断历史列表。
- 新增诊断详情面板。
- 新增诊断提交入口。
- 诊断提交成功后复用 03.03 task detail 跳转入口。
- 新增 API / mapping / component tests。

### 2.2 Non-goals

- 不新增后端代码。
- 不新增 REST API。
- 不新增生产依赖。
- 不新增测试依赖，除非现有 Vitest / Testing Library 无法覆盖本阶段契约。
- 不引入 `react-router`、query/cache library、UI component library、OpenAPI codegen。
- 不实现监控图表。
- 不实现诊断任务进度抽屉。
- 不在诊断 Tab 内重复实现任务步骤详情。
- 不轮询诊断 run。
- 不轮询 task。
- 不实现自动修复。
- 不实现诊断重试或取消。
- 不实现滚动重启 / 扩容 gate。
- 不实现凭据页面。
- 不展示 disabled 的未来功能按钮。
- 不直接读取 Kubernetes / Prometheus / ClickHouse / K8s Secret。
- 不展示 password、Secret data、SQL text、JDBC URL、raw external response、raw external stack。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/` 中未列入 Depends on 的其它文件。
- 不修改 `docs/design/` 或 `docs/reference/`。

## 3. Design Decisions

### 3.1 Frontend-only

本阶段只改 `frontend/` 与本文档。

02.08 diagnosis API 已实现，03.06 不允许为了前端展示修改后端字段、路径或错误码。

### 3.2 Route Model

继续使用 03.01 的轻量 route key，不引入 URL router。

扩展 cluster detail tab：

```ts
type ClusterDetailTab = 'overview' | 'resources' | 'events' | 'diagnosis';
```

Rules:

- `ClusterDetailPage` 继续持有 `activeTab`。
- `ClusterDiagnosisTab` 只负责诊断历史、诊断详情、诊断提交。
- `ClusterDiagnosisTab` 不持有 task detail 状态。
- `ClustersPage` 生产路径必须始终向 `ClusterDetailPage` / `ClusterDiagnosisTab` 传递 `onOpenTask`。
- 诊断提交成功后调用 03.03 已有 `onOpenTask(taskId)` 进入任务详情。
- 从其它 tab 切入 diagnosis 时加载诊断历史第一页。
- 从 diagnosis tab 切出后允许丢弃 tab 内部列表 / 详情本地状态。
- 不实现浏览器深链。

### 3.3 Progress Handoff

健康诊断是异步任务。

Rules:

- 诊断 Tab 只提交请求。
- `POST /api/clusters/{clusterId}/diagnoses` 成功后必须跳转任务详情。
- 任务进度展示由 03.03 `TaskCenterPage` / `TaskDetailPage` 接管。
- 诊断 Tab 不轮询 task。
- 诊断 Tab 不读取 `GET /api/tasks/{taskId}`。
- 诊断 Tab 不伪造阶段进度。
- 用户返回诊断 Tab 后，可通过手动刷新重新读取诊断历史。

### 3.4 Diagnosis Check Set

03.06 只展示 02.08 已实现的 6 个固定检查项：

| Seq | Layer | Check key |
| --- | --- | --- |
| 1 | `KUBERNETES` | `K8S_UNITSET_READY` |
| 2 | `KUBERNETES` | `K8S_POD_READY` |
| 3 | `CLICKHOUSE` | `CLICKHOUSE_LOGIN` |
| 4 | `CLICKHOUSE` | `CLICKHOUSE_REPLICA_STATUS` |
| 5 | `KEEPER` | `KEEPER_UNITSET_READY` |
| 6 | `PROMETHEUS` | `PROMETHEUS_AVAILABLE` |

Rules:

- 前端不得新增静态检查项。
- 前端不得把 task step 当作 diagnosis item。
- 前端不得凭空展示临时表 create / write / read / cleanup 子项。
- 如果后端未来新增 check key，映射函数必须 fallback 到机器码 + neutral tone。

## 4. API Contract

所有 API 通过 03.01 `ApiClient` 调用，并沿用 envelope parser、tid、error model。

### 4.1 Methods

新增 API methods：

```text
submitDiagnosis(clusterId)
listClusterDiagnoses(clusterId, query)
getDiagnosis(diagnosisId)
```

对应后端：

```text
POST /api/clusters/{clusterId}/diagnoses
GET /api/clusters/{clusterId}/diagnoses
GET /api/diagnoses/{diagnosisId}
```

Rules:

- `clusterId` / `diagnosisId` 必须 URL path segment encode。
- `submitDiagnosis` 复用 `ApiClient.request`。
- `submitDiagnosis` method 必须为 `POST`。
- `submitDiagnosis` 不发送 body。
- `submitDiagnosis` 不设置 `Content-Type`。
- `listClusterDiagnoses` 和 `getDiagnosis` 复用 `ApiClient.get`。
- 不允许页面组件直接调用 `fetch`。

### 4.2 Shared Types

```ts
type DiagnosisRunStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'TIMEOUT';

type DiagnosisVerdict = 'PASS' | 'WARN' | 'FAIL';
type DiagnosisItemStatus = DiagnosisVerdict;

type DiagnosisLayer =
  | 'KUBERNETES'
  | 'CLICKHOUSE'
  | 'KEEPER'
  | 'PROMETHEUS';

type DiagnosisSource =
  | 'KUBERNETES'
  | 'CLICKHOUSE_SQL'
  | 'CLICKHOUSE_SYSTEM_TABLE'
  | 'PROMETHEUS'
  | 'COLLECTION_FAILED'
  | 'NO_DATA';
```

Rules:

- API response type 必须保留 `[key: string]: JsonValue` 前向兼容。
- 展示映射函数接受 `string | null | undefined`，不得只接受窄 enum。

### 4.3 Submit Response

```ts
interface DiagnosisSubmitResponse {
  diagnosisId: string;
  taskId: string;
  status: DiagnosisRunStatus | string;
  [key: string]: JsonValue;
}
```

Rules:

- Success HTTP status 为 `200`。
- Success `returnCode` 为 `0`。
- `taskId` 是诊断提交成功后的唯一进度入口。
- Response 不包含 password / Secret data / SQL / JDBC URL / task params。
- 命中已有 active `HEALTH_DIAGNOSIS` task 时，后端可返回已有 diagnosis run；前端仍按 success 处理并跳转 `taskId`。

### 4.4 List Query

```ts
interface DiagnosisListQuery {
  page: number;
  size: 20;
}
```

Rules:

- 本阶段固定 `size=20`。
- `page` 最小为 `1`。
- 点击分页时重新请求列表。
- 点击刷新时使用当前 page 重新请求列表。
- 不做自动刷新。
- 不做诊断状态筛选。
- 不做 verdict 筛选。

### 4.5 List Response

```ts
interface DiagnosisListResponse {
  items: DiagnosisListItemResponse[];
  page: number;
  size: number;
  total: number;
  [key: string]: JsonValue;
}

interface DiagnosisListItemResponse {
  id: string;
  clusterId: string;
  taskId: string;
  status: DiagnosisRunStatus | string;
  verdict: DiagnosisVerdict | string | null;
  itemCounts: DiagnosisItemCounts;
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
  [key: string]: JsonValue;
}

interface DiagnosisItemCounts {
  pass: number;
  warn: number;
  fail: number;
  [key: string]: JsonValue;
}
```

Rules:

- 列表不展示 item 明细。
- 列表不得为每条 run N+1 请求 detail。
- run finalize 前 `itemCounts` 可能为 `0/0/0`。
- `verdict=null` 时显示 `-`。

### 4.6 Detail Response

```ts
interface DiagnosisDetailResponse {
  id: string;
  clusterId: string;
  taskId: string;
  status: DiagnosisRunStatus | string;
  verdict: DiagnosisVerdict | string | null;
  summary: DiagnosisItemCounts | null;
  items: DiagnosisItemResponse[];
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
  [key: string]: JsonValue;
}

interface DiagnosisItemResponse {
  seq: number;
  layer: DiagnosisLayer | string;
  checkKey: string;
  status: DiagnosisItemStatus | string;
  source: DiagnosisSource | string;
  reasonCode: string | null;
  evidence: JsonValue;
  [key: string]: JsonValue;
}
```

Rules:

- item 按后端返回顺序展示；若实现层排序，必须按 `seq asc`。
- detail 可展示已删除 cluster 的历史诊断，但本阶段入口来自 active cluster detail。
- `evidence` 必须用安全 JSON 展示，不做 raw HTML。
- `evidence=null` 时显示 `-`。

## 5. Display Mapping

展示映射函数必须以 `string | null | undefined` 入参，支持未知未来枚举 fallback。

### 5.1 Run Status

| Value | Text | Tone |
| --- | --- | --- |
| `PENDING` | 待执行 | neutral |
| `RUNNING` | 进行中 | running |
| `SUCCEEDED` | 完成 | success |
| `FAILED` | 失败 | danger |
| `TIMEOUT` | 超时 | danger |
| unknown | 未知状态 | neutral |

### 5.2 Verdict / Item Status

| Value | Text | Tone |
| --- | --- | --- |
| `PASS` | 通过 | success |
| `WARN` | 需关注 | warning |
| `FAIL` | 不通过 | danger |
| `null` | - | neutral |
| unknown | 未知结论 | neutral |

### 5.3 Layer

| Value | Text | Tone |
| --- | --- | --- |
| `KUBERNETES` | 集群资源 | neutral |
| `CLICKHOUSE` | ClickHouse 检查 | neutral |
| `KEEPER` | 协调组件 | neutral |
| `PROMETHEUS` | 监控采集 | neutral |
| unknown | 机器码原值 | neutral |

Rules:

- 不新增前端-only `NETWORK` layer。
- `CLICKHOUSE_LOGIN` 显示为连通性检查；不需要新增 `NETWORK` 枚举。

### 5.4 Check Key

| Value | Text |
| --- | --- |
| `K8S_UNITSET_READY` | UnitSet 就绪 |
| `K8S_POD_READY` | Pod 就绪 |
| `CLICKHOUSE_LOGIN` | ClickHouse 连通性 |
| `CLICKHOUSE_REPLICA_STATUS` | ClickHouse 副本健康 |
| `KEEPER_UNITSET_READY` | Keeper 就绪 |
| `PROMETHEUS_AVAILABLE` | Prometheus 可用性 |
| unknown | 机器码原值 |

### 5.5 Source

| Value | Text |
| --- | --- |
| `KUBERNETES` | Kubernetes |
| `CLICKHOUSE_SQL` | ClickHouse SQL |
| `CLICKHOUSE_SYSTEM_TABLE` | ClickHouse system table |
| `PROMETHEUS` | Prometheus |
| `COLLECTION_FAILED` | 采集失败 |
| `NO_DATA` | 暂无数据 |
| unknown | 机器码原值 |

## 6. Page Contract

### 6.1 Cluster Detail Tab Entry

Rules:

- 集群详情 tablist 新增 `健康诊断` tab。
- 点击 `健康诊断` 后加载诊断历史第一页。
- `健康诊断` tab 不影响 `概览` / `Unit / Pod` / `集群事件` 现有行为。
- `健康诊断` tab 不改变 03.05 删除按钮行为。

### 6.2 Diagnosis Tab Layout

Must show:

- 总标题：`健康诊断`。
- 发起诊断按钮。
- 手动刷新按钮。
- 诊断历史列表。
- 诊断详情区域。
- API error 区域。

Rules:

- 默认先展示历史列表。
- 历史列表为空时显示空状态。
- 选择历史项后加载并展示详情。
- 刷新列表不自动清空已加载详情；若详情对应 run 不在当前页，仍可保留当前详情。
- 本阶段不自动选择最新一条详情，避免首次进入时额外请求 detail。

### 6.3 Submit Diagnosis

Rules:

- 只有 cluster `RUNNING` 时显示发起诊断按钮。
- cluster 非 `RUNNING` 时不显示发起诊断按钮，可展示历史列表。
- 点击发起诊断只调用 `submitDiagnosis(clusterId)`。
- 提交中禁用发起诊断按钮和刷新按钮。
- 提交成功后立即调用 `onOpenTask(taskId)`。
- 提交失败保留在诊断 Tab，不清空历史列表或当前详情。
- 若组件被外部卸载，已发出的后端请求不得被前端当作可取消任务处理；回调必须防 stale state update。

### 6.4 Diagnosis History

History list columns:

- 创建时间。
- 状态。
- 总体结论。
- PASS / WARN / FAIL 计数。
- 开始时间。
- 结束时间。
- 任务入口。
- 详情入口。

Rules:

- `taskId` 可调用 03.03 `onOpenTask(taskId)` 进入任务详情。
- `详情入口` 调用 `getDiagnosis(diagnosisId)`。
- `status` 使用 §5.1。
- `verdict` 使用 §5.2。
- counts 缺失或非 number 时显示 `-`。
- 不展示 task params。

### 6.5 Diagnosis Detail

Detail summary must show:

- diagnosisId。
- taskId。
- status。
- verdict。
- pass / warn / fail summary。
- startedAt / finishedAt / createdAt。

Item table columns:

- seq。
- layer。
- checkKey。
- status。
- source。
- reasonCode。
- evidence。

Rules:

- status / verdict / layer / checkKey / source 使用 §5 映射。
- reasonCode 为 null 时显示 `-`。
- evidence 使用 03.03 `safeJsonDisplay` 同等脱敏规则，并增加 diagnosis-local value 防线。
- evidence 不得使用 `dangerouslySetInnerHTML`。
- evidence 不得展示 password / Secret data / SQL / JDBC URL / raw external response / raw external stack。

Diagnosis-local evidence guard:

- 必须对嵌套 object / array 递归生效。
- 字符串 trim 后以 `jdbc:` 开头时，替换为 03.03 `redactedDisplayToken`：`[已脱敏]`。
- 字符串包含 `BEGIN PRIVATE KEY` 时，替换为 `[已脱敏]`。
- 字符串命中敏感赋值模式 `password=` / `secret=` / `token=` / `apikey=` / `api_key=` 时，替换为 `[已脱敏]`。
- 不实现泛化 `SQL-like` 字符串识别；后端已保证 evidence 不含 SQL text，前端只做确定模式纵深防御。

## 7. Error Display

诊断 Tab 必须展示 03.01 error model 的 `returnCode` / `tid`。

Known diagnosis errors:

| returnCode | Endpoint | Trigger | Required display |
| --- | --- | --- | --- |
| `-404101` | submit / list | cluster 不存在或已删除 | 显示 API error；保留当前 tab 状态 |
| `-404105` | detail | diagnosis 不存在 | 显示 API error；保留历史列表 |
| `-409101` | submit | 同 cluster 已有其他 active task | 显示 API error；保留历史列表 |
| `-409106` | submit | 当前 cluster 状态不允许诊断 | 显示 API error；保留历史列表 |
| `-620` | submit / list / detail | 内部系统异常 | 显示 API error；保留当前 tab 状态 |

Rules:

- 不展示 `-502101` 作为提交 API 的已知错误；外部系统失败应表现为 diagnosis item `WARN` / `FAIL`。
- 不展示 raw response body。
- 不展示 stack。
- 不展示 password / secret / token / kubeconfig。
- 不展示 SQL text / JDBC URL。
- 不展示 raw external response。
- 本阶段不扩展共享 `AppErrorBanner` 的 title map；未知 diagnosis code 可走通用 `请求失败`。

## 8. Module Layout

允许新增 / 调整：

```text
frontend/src/api/
  diagnosisApi.ts
  diagnosisTypes.ts

frontend/src/pages/clusters/
  ClusterDetailPage.tsx
  ClustersPage.tsx
  ClusterDiagnosisTab.tsx
  DiagnosisRunList.tsx
  DiagnosisDetailPanel.tsx
  diagnosisDisplay.ts
  diagnosisEvidenceDisplay.ts
```

Tests 与被测文件同目录共置。

Rules:

- Diagnosis API methods 只放 `api/`。
- Diagnosis DTO / response types 放 `api/diagnosisTypes.ts`。
- 展示映射放 `diagnosisDisplay.ts`。
- evidence 展示 wrapper 放 `diagnosisEvidenceDisplay.ts`。
- `diagnosisEvidenceDisplay.ts` 可以 import 03.03 `pages/tasks/safeJsonDisplay` 的 `formatSafeJsonValue` / `redactedDisplayToken`，并在外层增加 §6.5 的 diagnosis-local value 防线。
- 本阶段不得复制或改写 `pages/tasks/safeJsonDisplay.ts`。
- `ClusterDiagnosisTab` 不直接调用 `fetch`。
- `ClusterDiagnosisTab` 不解析 envelope。
- `ClusterDiagnosisTab` 只通过 props 接收 `clusterId`、`lifecyclePhase`、`onOpenTask`。
- `onOpenTask` 在生产路径中是必传；若测试或隔离渲染中缺失 `onOpenTask`，必须隐藏发起诊断按钮，不得提交后静默停留。
- 03.03 task 页面不得为 diagnosis 任务做特殊分支。
- 03.05 delete dialog / delete rules 不得被本阶段改写。

## 9. Test Requirements

### 9.1 API Tests

必须覆盖：

- `submitDiagnosis` 使用 `POST /api/clusters/{clusterId}/diagnoses`。
- `submitDiagnosis` path encode。
- `submitDiagnosis` 不发送 body。
- `submitDiagnosis` 不设置 `Content-Type`。
- `listClusterDiagnoses` 使用 `GET /api/clusters/{clusterId}/diagnoses?page=&size=20`。
- `listClusterDiagnoses` page 最小为 1。
- `getDiagnosis` 使用 `GET /api/diagnoses/{diagnosisId}`。
- success 保持 `diagnosisId` / `taskId` / `status`。
- API method 复用 03.01 `ApiClient`。

### 9.2 Display Mapping Tests

必须覆盖：

- run status 全量映射与 unknown fallback。
- verdict / item status 全量映射、null 与 unknown fallback。
- layer 全量映射与 unknown fallback。
- checkKey 全量映射与 unknown fallback。
- source 全量映射与 unknown fallback。

### 9.3 Diagnosis Tab Tests

必须覆盖：

- 集群详情显示 `健康诊断` tab。
- 点击 tab 后请求诊断历史第一页。
- 历史 loading / empty / error / success 状态。
- 分页请求使用当前 page。
- 刷新按钮重新请求当前 page。
- 历史列表不 N+1 请求 diagnosis detail。
- 点击详情入口后请求并显示 diagnosis detail。
- 切换到其它 tab 不破坏已有概览 / resources / events 行为。
- 03.05 删除入口仍可显示并打开删除弹窗。

### 9.4 Submit Tests

必须覆盖：

- `RUNNING` cluster 显示发起诊断按钮。
- 非 `RUNNING` cluster 不显示发起诊断按钮。
- `onOpenTask` 缺失时不显示发起诊断按钮。
- 点击发起诊断调用 `submitDiagnosis(clusterId)`。
- 提交中禁用发起诊断按钮和刷新按钮。
- 提交成功后调用 `onOpenTask(taskId)`。
- 提交成功后不在 diagnosis tab 伪造进度。
- 提交失败保留历史列表与当前详情。
- 组件卸载后的异步响应不触发 stale state update。

### 9.5 Detail Tests

必须覆盖：

- detail summary 显示 diagnosisId / taskId / status / verdict / counts / time fields。
- item table 按 seq 展示。
- `verdict=null` 显示 `-`。
- `reasonCode=null` 显示 `-`。
- `itemCounts=0/0/0` 可正常显示。
- evidence object / array / string / number / boolean / null 均可显示。
- evidence 缺失或 null 显示 `-`。

### 9.6 Error Tests

必须覆盖：

- `-404101` 显示 returnCode / tid 并保留当前 tab 状态。
- `-404105` 仅作为 detail 错误用例显示 returnCode / tid 并保留历史列表。
- `-409101` 仅作为 submit 错误用例显示 returnCode / tid 并保留历史列表。
- `-409106` 仅作为 submit 错误用例显示 returnCode / tid 并保留历史列表。
- `-620` 显示 returnCode / tid 并保留当前 tab 状态。
- 不把 `-502101` 作为 submit diagnosis 已知错误分支。
- error 不渲染 raw response body。
- error 不渲染 stack。

### 9.7 Security Tests

必须覆盖：

- 页面不渲染 password / secret / token / kubeconfig key 的值。
- 页面不渲染 Secret data。
- 页面不渲染 SQL text。
- 页面不渲染 JDBC URL。
- 页面不渲染 raw external response。
- evidence 递归脱敏复用 03.03 safe JSON 口径。
- evidence 中嵌套 `jdbc:` 字符串、`BEGIN PRIVATE KEY` 字符串、敏感赋值字符串必须显示为 `[已脱敏]`。
- evidence 中普通表名 / reason 文案不得因泛化 `SQL-like` 启发式被脱敏。
- 不使用 `dangerouslySetInnerHTML` 渲染 error、reasonCode 或 evidence。

## 10. Acceptance Gates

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

## 11. Next-phase Handoff

03.07+ 接管：

- 监控指标 Tab。
- 凭据页面。
- 滚动重启与扩容页面。
- 若需要展示临时表 create / write / read / cleanup 子项，必须先由后端新增稳定 check key；本阶段不在前端伪造这些子项。
- 若后续滚动重启 / 扩容需要使用最近 diagnosis verdict 作为 gate，可读取 03.06 的历史展示能力；本阶段不实现 gate。

## 12. Current Conclusion

03.06 只交付健康诊断前端纵切。

它接入 02.08 的 diagnosis API；它不新增后端能力、不实现监控图表、不展示敏感信息、不实现自动修复、不重复实现任务进度。它的价值是让集群详情具备可主动发起、可查询历史、可查看分项证据的健康诊断页面，并把异步执行进度交给 03.03 任务详情承接。
