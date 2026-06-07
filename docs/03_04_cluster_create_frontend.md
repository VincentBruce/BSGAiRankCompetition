# PHASE 03.04 SPEC - 创建集群前端

- Version: `v1.2`
- Status: `implemented`
- Depends on:
  - `docs/02_04_b_cluster_create_execution_contract.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/03_03_task_center_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v0.1` (2026-06-07, draft): 初版草案；定义创建集群表单、提交、错误展示与提交成功后跳转任务详情。
  - `v0.2` (2026-06-07, draft): 收紧 create blocker 渲染归属、共享错误组件边界与创建错误码测试口径。
  - `v0.3` (2026-06-07, confirmed): 确认创建集群前端阶段边界，可进入实现。
  - `v1.0` (2026-06-07, implemented): 完成创建集群前端纵切；接入 `POST /api/clusters`、创建表单校验、提交中保护、创建错误与 residual blocker 展示、成功后任务详情跳转，并通过前后端默认门禁。
  - `v1.1` (2026-06-07, implemented): 修正并实现 CPU / Memory / Disk 单位契约；用户只输入数值，前端显示固定单位并转换为后端 Kubernetes quantity。
  - `v1.2` (2026-06-07, implemented): 修正浏览器恢复 / autofill 可见值与 React state 不一致时的提交校验；提交以当前表单可见值为准。

## 1. Purpose

Phase 03.04 的目标是把 02.04 的创建集群后端接口接入前端。

本阶段完成后，前端必须支持：

- 从集群列表进入创建集群页面。
- 填写创建表单。
- 前端基础校验。
- 提交 `POST /api/clusters`。
- 展示创建提交错误。
- 提交成功后进入任务详情查看创建进度。

本阶段只做创建提交入口，不实现独立任务进度组件。

## 2. Scope

### 2.1 In Scope

- 扩展 03.02 `ClustersPage`，新增 `create` view。
- 新增创建集群入口按钮。
- 新增 `CreateClusterPage`。
- 新增 create cluster API method。
- 新增 create request / response frontend types。
- 新增 create form state / validation。
- 新增 create-specific error display。
- 复用 03.03 task detail 跳转入口。
- 新增 contract / component tests。

### 2.2 Non-goals

- 不新增后端代码。
- 不新增 REST API。
- 不新增生产依赖。
- 不新增测试依赖，除非现有 Vitest / Testing Library 无法覆盖本阶段契约。
- 不引入 `react-router`、query/cache library、UI component library、OpenAPI codegen。
- 不实现创建进度抽屉。
- 不在创建页内重复实现任务步骤详情。
- 不实现删除集群。
- 不实现诊断、监控、运维、凭据、滚动重启、扩容页面。
- 不展示 disabled 的未来功能按钮。
- 不允许用户输入 Keeper 副本数。
- 不允许用户输入 ClickHouse 版本。
- 不允许用户输入 password。
- 不允许用户输入 clusterId。
- 不允许用户输入 raw UnitSet / Secret manifest。
- 不读取 Kubernetes / Prometheus / ClickHouse / K8s Secret。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/` 中未列入 Depends on 的其它文件。
- 不修改 `docs/design/` 或 `docs/reference/`。

## 3. Design Decisions

### 3.1 Frontend-only

本阶段只改 `frontend/` 与本文档。

02.04 create API 已实现，03.04 不允许为了前端展示修改后端字段、路径或错误码。

### 3.2 Route Model

继续使用 03.01 的轻量 route key，不引入 URL router。

扩展 cluster 内部 view：

```ts
type ClusterView = 'list' | 'detail' | 'create';
```

Rules:

- `ClustersPage` 持有 `create` view 状态。
- `CreateClusterPage` 只负责表单、校验、提交和返回。
- `CreateClusterPage` 不持有任务详情状态。
- 创建成功后调用 03.03 已有 `onOpenTask(taskId)` 进入任务详情。
- 从创建页返回列表时保留列表原有 keyword / phase / page。
- 不实现浏览器深链。

### 3.3 Progress Handoff

创建是异步任务。

Rules:

- 创建表单只提交请求。
- `POST /api/clusters` 成功后必须跳转任务详情。
- 任务进度展示由 03.03 `TaskCenterPage` / `TaskDetailPage` 接管。
- 创建页不得轮询 task。
- 创建页不得读取 `GET /api/tasks/{taskId}`。
- 创建页不得伪造阶段进度。

### 3.4 Form Defaults

Defaults:

| Field | Default |
| --- | --- |
| `clickHouseVersion` | `26.3.9.8`，只读展示，不提交 |
| `clickHouseReplicas` | `2` |
| `keeperReplicas` | `3`，只读展示，不提交 |
| `monitoringEnabled` | `true` |
| `name` | empty |
| `namespace` | empty |
| `clickHouseCpu` | empty |
| `clickHouseMemory` | empty |
| `clickHouseDiskSize` | empty |
| `storageClass` | empty |

Rules:

- CPU / Memory / Disk 不得要求用户手工输入单位后缀。
- CPU 输入框必须展示固定单位 `m`，用户只输入 millicores 数值。
- Memory 输入框必须展示固定单位 `Gi`，用户只输入 Gi 数值。
- Disk 输入框必须展示固定单位 `Gi`，用户只输入 Gi 数值。
- StorageClass 为空表示使用默认 StorageClass。
- 不从 prototype 反推额外字段。

## 4. API Contract

所有 API 通过 03.01 `ApiClient` 调用，并沿用 envelope parser、tid、error model。

### 4.1 Method

新增 API method：

```text
createCluster(request)
```

对应后端：

```text
POST /api/clusters
```

Rules:

- `createCluster` 复用 `ApiClient.request` 发送 JSON POST。
- Request header 必须包含 `Content-Type: application/json`。
- 仍由 03.01 `ApiClient` 生成并透传 `X-Tid`。
- 不允许页面组件直接调用 `fetch`。
- 可新增 typed `post` helper；若新增，必须保持 `request` / `get` 现有契约不破坏。

### 4.2 Request Type

```ts
interface CreateClusterRequest {
  name: string;
  namespace: string;
  clickHouseReplicas: 2 | 3;
  clickHouseCpu: string;
  clickHouseMemory: string;
  clickHouseDiskSize: string;
  storageClass?: string;
  monitoringEnabled: boolean;
}
```

Rules:

- Request 不包含 `clusterId`。
- Request 不包含 `clickHouseVersion`。
- Request 不包含 `keeperReplicas`。
- Request 不包含 password。
- Request 不包含 manifest。
- Request 不包含 labels / annotations override。
- 文本字段提交前必须 trim。
- `clickHouseCpu` 必须由 CPU 数值拼接 `m` 后提交，例如用户输入 `250`，请求发送 `250m`。
- `clickHouseMemory` 必须由 Memory 数值拼接 `Gi` 后提交，例如用户输入 `1`，请求发送 `1Gi`。
- `clickHouseDiskSize` 必须由 Disk 数值拼接 `Gi` 后提交，例如用户输入 `1`，请求发送 `1Gi`。
- 请求体不得发送裸数字形式的 CPU / Memory / Disk。
- `storageClass` trim 后为空时不发送该字段。
- `monitoringEnabled` 必须发送显式 boolean。

### 4.3 Response Type

```ts
interface ClusterCreateResponse {
  clusterId: string;
  taskId: string;
  taskStatus: string;
  [key: string]: JsonValue;
}
```

Rules:

- Success HTTP status 为 `200`。
- Success `returnCode` 为 `0`。
- `taskId` 是创建成功后的唯一进度入口。
- Response 不包含 password / manifest / task params。
- 前端不得依赖 `taskStatus` 一定是 `PENDING`；只作为当前状态显示或技术值。

## 5. Form Validation

### 5.1 Name

Rules:

- required。
- trim 后长度 `1..39`。
- 必须匹配 DNS-1123 label：

```text
^[a-z0-9]([-a-z0-9]*[a-z0-9])?$
```

### 5.2 Namespace

Rules:

- required。
- trim 后长度 `1..63`。
- 必须匹配 DNS-1123 label：

```text
^[a-z0-9]([-a-z0-9]*[a-z0-9])?$
```

### 5.3 ClickHouse Replicas

Rules:

- 只能选择 `2` 或 `3`。
- UI 使用 select / segmented control。
- 不允许 free text。

### 5.4 Quantities

Fields:

- `clickHouseCpu`
- `clickHouseMemory`
- `clickHouseDiskSize`

Rules:

- required。
- 输入框展示固定单位，用户只填写数值部分。
- `clickHouseCpu` UI label 必须体现单位 `m`，例如 `ClickHouse CPU (m)`。
- `clickHouseMemory` UI label 必须体现单位 `Gi`，例如 `ClickHouse Memory (Gi)`。
- `clickHouseDiskSize` UI label 必须体现单位 `Gi`，例如 `ClickHouse 数据盘大小 (Gi)`。
- 数值 trim 后非空。
- 数值必须为正整数。
- `0`、负数、小数、非数字字符串均为前端校验失败。
- 用户输入带单位后缀时为前端校验失败；单位由 UI 固定展示，不由用户填写。
- 提交前转换为后端 quantity：CPU `${value}m`，Memory `${value}Gi`，Disk `${value}Gi`。
- 前端不实现完整 Kubernetes quantity parser。
- 后端仍是 Kubernetes quantity 合法性的最终裁决。
- 后端返回 `400 / -400001` 时按 API error 展示。

### 5.5 StorageClass

Rules:

- optional。
- trim 后为空表示不发送。
- 前端不校验 StorageClass 是否存在。

### 5.6 Monitoring

Rules:

- 使用 checkbox / switch。
- 默认 enabled。
- unchecked 时发送 `monitoringEnabled=false`。

### 5.7 Submit Guard

Rules:

- 前端校验失败时不得发起 API 请求。
- 提交校验必须读取当前表单可见值；浏览器恢复 / autofill 导致输入框已显示值但 React state 尚未同步时，不得按空值报错。
- 提交前应把当前表单可见值同步回表单 state，保证错误展示后输入框内容不丢失。
- 提交中禁用 submit，防止重复提交。
- 提交中禁用返回列表入口，避免请求已创建任务但用户未进入任务详情。
- 若组件被外部卸载，已发出的后端请求不得被前端当作可取消任务处理；回调必须防 stale state update。
- 返回列表不清空已有集群列表查询条件。

## 6. Page Contract

### 6.1 Cluster List Entry

Rules:

- 集群列表页显示“创建集群”按钮。
- 点击后进入 `ClusterView='create'`。
- 该按钮是本阶段唯一新增写操作入口。
- 不新增删除按钮。
- 不新增 disabled 的未来功能按钮。

### 6.2 Create Page Layout

Must show:

- 页面标题：`创建 ClickHouse 集群`。
- 返回列表入口。
- 基础信息区域。
- 规格区域。
- 监控区域。
- submit button。
- submit error 区域。

Fields:

- 集群名称。
- 所属环境。
- ClickHouse 版本，只读 `26.3.9.8`。
- ClickHouse 副本数。
- Keeper 副本数，只读 `3`。
- ClickHouse CPU。
- ClickHouse Memory。
- ClickHouse 数据盘大小。
- StorageClass。
- 是否启用 Prometheus 采集。

### 6.3 Successful Submit

Rules:

- `createCluster` 成功后立即调用 `onOpenTask(taskId)`。
- 不等待集群列表刷新。
- 不在当前页面展示 fake success progress。
- 不展示初始密码。
- 不展示 task params。

### 6.4 Error Display

Create page 必须展示 03.01 error model 的 `returnCode` / `tid`。

Known create errors:

| returnCode | Meaning | Required display |
| --- | --- | --- |
| `-400001` | 参数校验错误 | 显示 API error；保留表单输入 |
| `-404103` | Kubernetes Namespace 不存在 | 显示 API error；保留表单输入 |
| `-409101` | 集群已有任务执行中 | 防御性展示；创建路径通常不应专门设计交互；显示 API error；保留表单输入 |
| `-409102` | 集群名称冲突 | 显示 API error；保留表单输入 |
| `-409103` | 存在同名残留 Kubernetes 资源 | 显示 API error；若 returnMessage.blockers 存在则显示 blocker kind / namespace / name |
| `-502101` | Kubernetes 资源读取失败 | 显示 API error；保留表单输入 |
| `-620` | 内部系统异常 | 显示 API error；保留表单输入 |

Rules:

- 不展示 raw response body。
- 不展示 stack。
- 不展示 password / secret / token / kubeconfig。
- `AppErrorBanner` 只负责通用 API error 摘要：title / returnCode / tid / safe message。
- 本阶段不得为 create blocker 或 create 专属错误标题修改共享 `AppErrorBanner`。
- create 专属 returnCode title 允许走 `AppErrorBanner` 通用回退标题 `请求失败`。
- `blockers` 列表由 `CreateClusterPage` 或同目录 create 子组件读取 `error.returnMessage` 后结构化渲染。
- `blockers` 只能按后端返回的 `kind` / `namespace` / `name` 展示。
- `blockers` 缺失或形状不符合预期时，不渲染 blocker 列表。
- `blockers` 必须使用 React 纯文本渲染，不得使用 raw HTML / `dangerouslySetInnerHTML`。

## 7. Module Layout

允许新增 / 调整：

```text
frontend/src/api/
  clusterApi.ts
  clusterTypes.ts

frontend/src/pages/clusters/
  ClustersPage.tsx
  ClusterListPage.tsx
  CreateClusterPage.tsx
  CreateResidualBlockerList.tsx
  createClusterValidation.ts
```

Tests 与被测文件同目录共置。

Rules:

- API method 只放 `api/`。
- 表单校验可放 `createClusterValidation.ts`。
- `CreateClusterPage` 不直接调用 `fetch`。
- `CreateClusterPage` 不解析 envelope。
- `CreateResidualBlockerList` 只接收已通过形状守卫的 blocker display rows。
- 共享 `AppErrorBanner` 不在本阶段新增 create blocker 渲染能力。
- `ClustersPage` 只负责 view 切换与 `onOpenTask` 透传。
- 03.03 task 页面不得为创建表单做特殊分支。

## 8. Test Requirements

### 8.1 API Tests

必须覆盖：

- `createCluster` 使用 `POST /api/clusters`。
- JSON body 字段与 §4.2 一致。
- `Content-Type: application/json`。
- trim 文本字段。
- CPU / Memory / Disk 由 UI 数值转换为带单位 quantity。
- CPU 输入 `250` 时请求发送 `clickHouseCpu: "250m"`。
- Memory 输入 `1` 时请求发送 `clickHouseMemory: "1Gi"`。
- Disk 输入 `1` 时请求发送 `clickHouseDiskSize: "1Gi"`。
- request 不发送裸数字形式的 CPU / Memory / Disk。
- storageClass 为空时不发送。
- monitoringEnabled 显式发送 true / false。
- request 不包含 clusterId / clickHouseVersion / keeperReplicas / password / manifest。
- success 保持 `clusterId` / `taskId` / `taskStatus`。
- API method 复用 03.01 `ApiClient`。

### 8.2 Validation Tests

必须覆盖：

- name required。
- name 长度 39 通过，40 失败。
- name DNS-1123 失败样例。
- namespace required。
- namespace 长度 63 通过，64 失败。
- namespace DNS-1123 失败样例。
- clickHouseReplicas 只能为 2 或 3。
- CPU / Memory / Disk trim 后为空失败。
- CPU / Memory / Disk 非正整数失败。
- CPU / Memory / Disk 小数失败。
- CPU / Memory / Disk 带单位后缀失败。
- StorageClass 为空不报错。

### 8.3 Create Page Tests

必须覆盖：

- 从集群列表点击创建按钮进入创建页。
- 返回列表保留原 keyword / phase / page。
- 默认显示 ClickHouse version `26.3.9.8`。
- 默认 Keeper replicas `3` 且只读。
- 默认 monitoring enabled。
- CPU / Memory / Disk 字段显示固定单位，不要求用户手工输入单位后缀。
- 前端校验失败不调用 API。
- 输入框已有浏览器恢复 / autofill 可见值但未触发 React change event 时，提交必须按可见值校验并提交。
- 提交中禁用 submit。
- 提交中禁用返回列表入口。
- 组件卸载后的异步响应不触发 stale state update。
- 成功提交后调用 `onOpenTask(taskId)`。
- 成功提交后不渲染密码、manifest、task params。

### 8.4 Error Tests

必须覆盖：

- `-400001` 显示 returnCode / tid 并保留输入。
- `-404103` 显示 returnCode / tid 并保留输入。
- `-409101` 按防御性通用错误分支显示 returnCode / tid 并保留输入，不设计专门交互。
- `-409102` 显示 returnCode / tid 并保留输入。
- `-409103` 带 blockers 时显示 blocker kind / namespace / name。
- `-409103` blockers 缺失或形状异常时不崩溃。
- `-409103` blocker 列表由 create-local 组件渲染，不修改共享 `AppErrorBanner`。
- `-409103` blocker 值使用纯文本渲染，不使用 `dangerouslySetInnerHTML`。
- `-502101` 按通用错误分支显示 returnCode / tid 并保留输入。
- `-620` 按通用错误分支显示 returnCode / tid 并保留输入。
- error 不渲染 raw response body。
- error 不渲染 stack。

### 8.5 Security Tests

必须覆盖：

- 页面不渲染 password / secret / token / kubeconfig key 的值。
- request body 不包含 password。
- request body 不包含 raw UnitSet / Secret manifest。
- request body 不包含 labels / annotations override。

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

03.05 接管：

- 删除集群按钮。
- 删除确认弹窗。
- 删除任务提交。
- 删除提交后跳转任务详情。
- 删除失败残留展示。

03.06+ 接管：

- 诊断、监控、凭据、滚动重启、扩容页面。
- 若需要任务抽屉，可从 03.03 task detail 抽象；本阶段不做。

## 11. Current Conclusion

03.04 只交付创建集群前端纵切。

它接入 02.04 的 `POST /api/clusters`；它不新增后端能力、不实现独立任务进度组件、不展示密码或底层 manifest、不引入新依赖。它的价值是让集群列表具备第一个真实写操作入口，并把长耗时进度交给 03.03 任务详情承接。

`v1.1` 是验收期发现的后置规格修正：CPU / Memory / Disk 单位由 UI 固定呈现并由前端转换为后端 quantity；当前实现已按本规格补齐单位展示、数值校验与请求转换。

`v1.2` 是验收期发现的表单状态修正：提交时以当前表单可见值为准，避免浏览器恢复 / autofill 后用户看到已填值但校验仍按空值处理。
