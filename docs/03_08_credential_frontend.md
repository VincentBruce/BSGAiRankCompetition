# PHASE 03.08 SPEC - 凭据前端

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/02_07_credential_backend.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/03_03_task_center_frontend.md`
  - `docs/03_07_monitoring_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v1.1` (2026-06-07, implemented): 落地凭据 Tab、credential API methods、display mapping、临时查看 60 秒清理、copy clipboard 局部变量边界、reset task handoff、审计列表与安全脱敏测试；验证 `bun run typecheck`、`bun run lint`、`bun run test`、`bun run build` 通过。
  - `v1.0` (2026-06-07, confirmed): 确认凭据前端阶段规格；锁定凭据 Tab、临时查看、复制、重置跳转、审计列表、明文生命周期、剪贴板边界与安全测试要求，可进入实现。
  - `v0.2` (2026-06-07, draft): 收紧 secretRef 展示与 plain text 脱敏边界、ClusterCredentialTab props 契约、active reset 竞态处理和 metadata 缺失错误说明。
  - `v0.1` (2026-06-07, draft): 初版草案；定义集群详情凭据 Tab、metadata / view / copy / reset / audit API 接入、临时明文展示、剪贴板写入、安全清理与测试要求。

## 1. Purpose

Phase 03.08 的目标是把 02.07 的凭据后端接口接入前端。

本阶段完成后，前端必须支持：

- 在集群详情中打开凭据 Tab。
- 查看凭据 metadata。
- 默认掩码展示 password。
- 临时查看 password。
- 复制 password 到浏览器剪贴板。
- 提交凭据重置任务。
- 查看凭据审计列表。

本阶段只做凭据前端纵切，不新增任何后端能力。

## 2. Scope

### 2.1 In Scope

- 扩展 `ClusterDetailTab`，新增 `credential`。
- 新增凭据 Tab。
- 新增 credential API methods。
- 新增 credential response frontend types。
- 新增 credential display mapping。
- 新增临时查看交互。
- 新增复制交互。
- 新增重置确认交互。
- 重置提交成功后复用 03.03 task detail 跳转入口。
- 新增凭据审计列表。
- 新增 API / mapping / component / security tests。

### 2.2 Non-goals

- 不新增后端代码。
- 不新增 REST API。
- 不新增生产依赖。
- 不新增测试依赖，除非现有 Vitest / Testing Library 无法覆盖本阶段契约。
- 不引入 `react-router`、query/cache library、UI component library、OpenAPI codegen。
- 不实现 RBAC、登录态、真实操作者身份。
- 不实现 password history。
- 不实现 credential recovery。
- 不实现 `OUT_OF_SYNC -> ACTIVE` 程序化恢复。
- 不在前端生成新 password。
- 不展示 reset 任务步骤；任务进度由 03.03 接管。
- 不轮询 reset task。
- 不直接读取 Kubernetes / ClickHouse / K8s Secret。
- 不把 password 写入 localStorage / sessionStorage / URL / task state / error state。
- 不在 UI、日志、测试快照中泄露 password、Secret data、SQL text、JDBC URL、raw external stack。
- 不展示 disabled 的未来功能按钮。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/` 中未列入 Depends on 的其它文件。
- 不修改 `docs/design/` 或 `docs/reference/`。

## 3. Design Decisions

### 3.1 Frontend-only

本阶段只改 `frontend/` 与本文档。

02.07 credential API 已实现，03.08 不允许为了前端展示修改后端字段、路径或错误码。

### 3.2 Route Model

继续使用 03.01 的轻量 route key，不引入 URL router。

扩展 cluster detail tab：

```ts
type ClusterDetailTab =
  | 'overview'
  | 'resources'
  | 'events'
  | 'diagnosis'
  | 'monitoring'
  | 'credential';
```

Rules:

- `ClusterDetailPage` 继续持有 `activeTab`。
- `ClusterCredentialTab` 只负责 credential metadata、临时查看、复制、重置提交、audit list。
- Tab 展示顺序必须为：概览、Unit / Pod、健康诊断、监控指标、集群事件、凭据；运维操作由后续 phase 插入。
- 从其它 tab 切入 credential 时加载 metadata 与 audits。
- 从 credential tab 切出后必须清除前端内存中的 password。
- 不实现浏览器深链。

### 3.3 Backend Authority

`FrontendDesign.md` 提到 `OUT_OF_SYNC` 时“引导重新重置”，但 02.07 已确认：

- `OUT_OF_SYNC` 是人工介入态。
- 本阶段无程序化退出路径。
- `OUT_OF_SYNC` 不允许 view / copy / reset。

03.08 必须遵守 02.07：

- `OUT_OF_SYNC` 显示醒目人工介入提示。
- 禁用 view / copy / reset。
- 不展示“重新重置”按钮。
- 不通过本系统 API 绕过该状态读取 password。

### 3.4 Password Lifetime

Password 只允许短暂存在于浏览器内存。

Rules:

- Metadata load 不读取 password。
- 默认展示固定掩码，不保存真实 password。
- View 成功后，真实 password 只进入 `ClusterCredentialTab` 的临时 state。
- 临时明文最多保留 60 秒。
- 用户点击隐藏、切出 Tab、组件卸载、刷新 metadata、reset 提交成功时，必须立即清除临时 password。
- Copy 成功或失败后，password 只允许存在于 async 函数局部变量，不写入 React state。
- 不把 password 放入 props 传给与显示/复制无关的组件。

### 3.5 Clipboard Boundary

复制由浏览器剪贴板 API 完成。

Rules:

- `navigator.clipboard?.writeText` 不存在时，不调用后端 copy endpoint。
- clipboard API 不可用时显示前端错误，不写 credential audit。
- clipboard API 可用时，先调用后端 copy endpoint 获取 password，再调用 `writeText(password)`。
- `writeText` 成功后显示复制成功提示，并立即清除局部 password。
- `writeText` 失败时显示“浏览器剪贴板写入失败”，不展示 password，并立即清除局部 password。
- 若后端 copy 已成功返回但 clipboard 写入失败，前端不得伪造回滚；后端 audit 代表 password 已被读取。

### 3.6 Reset Handoff

Credential reset 是异步任务。

Rules:

- Reset 提交成功后必须调用 03.03 `onOpenTask(taskId)` 进入任务详情。
- 凭据 Tab 不轮询 task。
- 凭据 Tab 不读取 `GET /api/tasks/{taskId}`。
- 凭据 Tab 不展示 reset task steps。
- Reset 成功提交后必须清除临时 password。
- Reset 运行中状态由 task center 和后续 metadata reload 体现。

## 4. API Contract

所有 API 通过 03.01 `ApiClient` 调用，并沿用 envelope parser、tid、error model。

### 4.1 Methods

新增 API methods：

```text
getCredential(clusterId)
viewCredential(clusterId)
copyCredential(clusterId)
resetCredential(clusterId)
listCredentialAudits(clusterId)
```

对应后端：

```text
GET /api/clusters/{clusterId}/credential
POST /api/clusters/{clusterId}/credential/view
POST /api/clusters/{clusterId}/credential/copy
POST /api/clusters/{clusterId}/credential/reset
GET /api/clusters/{clusterId}/credential/audits
```

Rules:

- `clusterId` 必须 URL path segment encode。
- POST methods 不发送 body。
- POST methods 不设置 `Content-Type`。
- 页面组件不得直接调用 `fetch`。
- metadata 与 audits 可并行请求。
- 任一请求失败时，该区域显示错误；另一请求成功时仍正常展示。
- metadata / audit 请求必须具备 mounted guard。
- 被 refresh 取代的迟到响应必须丢弃。
- Tab 切出或组件卸载后的迟到响应不得触发 stale state update。

### 4.2 Shared Types

```ts
type CredentialStatus = 'ACTIVE' | 'RESETTING' | 'OUT_OF_SYNC';

type CredentialAuditAction =
  | 'VIEW'
  | 'COPY'
  | 'RESET_REQUESTED'
  | 'RESET_SUCCEEDED'
  | 'RESET_FAILED'
  | 'RESET_OUT_OF_SYNC';

type CredentialAuditResult = 'SUCCEEDED' | 'FAILED';
```

Rules:

- API response type 必须保留 `[key: string]: JsonValue` 前向兼容。
- 展示映射函数接受 `string | null | undefined`，不得只接受窄 enum。
- 未知 status/action/result 使用 fallback 展示，不得抛异常。

### 4.3 Metadata Response

```ts
interface CredentialMetadataResponse {
  clusterId: string;
  username: string;
  status: CredentialStatus | string;
  secretRef: CredentialSecretRefResponse;
  lastViewedAt: string | null;
  lastCopiedAt: string | null;
  lastResetAt: string | null;
  [key: string]: JsonValue;
}

interface CredentialSecretRefResponse {
  namespace: string;
  name: string;
  key: string;
  [key: string]: JsonValue;
}
```

Rules:

- Metadata response 不包含 password。
- `secretRef` 只作为来源说明展示。
- Credential metadata 缺失时后端返回 `-404104`。
- `status=OUT_OF_SYNC` 必须原样展示。
- `status=RESETTING` 必须原样展示。

### 4.4 View / Copy Response

```ts
interface CredentialViewResponse {
  clusterId: string;
  username: string;
  credentialStatus: CredentialStatus | string;
  password: string;
  [key: string]: JsonValue;
}
```

Rules:

- `password` 只在 view / copy 成功响应中出现。
- view 成功可以进入临时 state。
- copy 成功不得进入 React state；只允许局部变量传给 clipboard。
- 任何失败响应不得展示 password。

### 4.5 Reset Response

```ts
interface CredentialResetResponse {
  taskId: string;
  type: 'CREDENTIAL_RESET' | string;
  status: string;
  [key: string]: JsonValue;
}
```

Rules:

- Reset success 不包含新 password。
- Reset success 不包含旧 password。
- `taskId` 是唯一进度入口。
- 命中已有 active `CREDENTIAL_RESET` task 时，后端可返回已有 task；前端仍按 success 处理并跳转 `taskId`。

### 4.6 Audit Response

```ts
interface CredentialAuditListResponse {
  items: CredentialAuditItemResponse[];
  [key: string]: JsonValue;
}

interface CredentialAuditItemResponse {
  id: string;
  action: CredentialAuditAction | string;
  result: CredentialAuditResult | string;
  actor: string;
  message: string | null;
  createdAt: string;
  [key: string]: JsonValue;
}
```

Rules:

- audit list 按后端顺序展示。
- audit message 必须按安全文本展示。
- audit list 不得出现 password / Secret data / SQL / JDBC URL。

## 5. Display Contract

### 5.1 Credential Status

| Status | Text | Tone | Allowed actions |
| --- | --- | --- | --- |
| `ACTIVE` | 可用 | success | view / copy / reset |
| `RESETTING` | 重置中 | running | none |
| `OUT_OF_SYNC` | 凭据不同步 | danger | none |

Unknown status:

- text: `未知凭据状态`
- tone: `neutral`
- allowed actions: none

### 5.2 Audit Action

| Action | Text |
| --- | --- |
| `VIEW` | 临时查看 |
| `COPY` | 复制 |
| `RESET_REQUESTED` | 发起重置 |
| `RESET_SUCCEEDED` | 重置成功 |
| `RESET_FAILED` | 重置失败 |
| `RESET_OUT_OF_SYNC` | 重置后不同步 |

Unknown action:

- text: machine code

### 5.3 Audit Result

| Result | Text | Tone |
| --- | --- | --- |
| `SUCCEEDED` | 成功 | success |
| `FAILED` | 失败 | danger |

Unknown result:

- text: machine code
- tone: `neutral`

### 5.4 Password Display

Rules:

- 默认显示掩码：`••••••••••••`。
- 未调用 view 前不得显示真实 password。
- View loading 时不显示旧 password。
- View success 后显示真实 password 和剩余展示时间。
- 60 秒后自动恢复掩码。
- 用户可手动隐藏。
- 复制动作不自动展示真实 password。

### 5.5 Source Display

Must show:

- username。
- credential status。
- Secret namespace。
- Secret name。
- Secret key。
- lastViewedAt。
- lastCopiedAt。
- lastResetAt。

Rules:

- `secretRef` 是来源说明，不是浏览器直连凭据。
- `username` 与 `secretRef.namespace/name/key` 是资源坐标，必须按纯文本直出。
- `secretRef.key=password` 是合法默认字段名，不得被 plain text sanitizer 脱敏。
- `last*At=null` 显示 `-`。
- 所有文本纯文本渲染，不使用 raw HTML。

## 6. Page Contract

### 6.1 Credential Tab

Must show:

- Tab 标题：`凭据`。
- 凭据状态。
- 凭据来源。
- 用户名。
- password 掩码 / 临时明文区域。
- 临时查看按钮。
- 复制按钮。
- 重置按钮。
- 手动刷新按钮。
- 审计列表。

Rules:

- 初次进入 Tab 时加载 metadata 与 audits。
- 切出 Tab 后不继续请求。
- 用户再次进入 Tab 可重新加载。
- 刷新按钮重新请求 metadata 与 audits，并清除临时 password。
- metadata loading 不阻塞 audits 已有数据显示。
- audits loading 不阻塞 metadata 已有数据显示。

### 6.2 Action Enablement

Actions enabled only when all are true:

- cluster lifecycle is `RUNNING`。
- credential metadata load succeeded。
- credential status is `ACTIVE`。
- no current credential action is submitting。

Rules:

- cluster 非 `RUNNING`：禁用 view / copy / reset。
- credential `RESETTING`：禁用 view / copy / reset，显示重置中提示。
- credential `OUT_OF_SYNC`：禁用 view / copy / reset，显示人工介入提示。
- metadata missing / error：禁用 view / copy / reset。
- `onOpenTask` 缺失时禁用 reset；生产路径 `ClustersPage` 必须始终传递 `onOpenTask`。
- 若 credential status 仍为 `ACTIVE` 但后端已存在 active `CREDENTIAL_RESET` task，前端可能暂时放行 view / copy。
- 上述竞态由后端以 `-409105` 拒绝，前端收到后必须清除临时 password 并刷新 metadata。

### 6.3 View Flow

Steps:

1. 用户点击临时查看。
2. 清除旧 password。
3. 调用 `POST /credential/view`。
4. 成功后显示 password，启动 60 秒 timer。
5. 失败时显示错误，不展示 password。

Rules:

- 重复点击 view 时，必须清除旧 timer。
- View 请求被新 view / refresh / tab unmount 取代时，迟到响应必须丢弃。
- View error 不得把后端 returnMessage 原样 JSON dump 到页面。

### 6.4 Copy Flow

Steps:

1. 用户点击复制。
2. 检查 `navigator.clipboard?.writeText`。
3. Clipboard API 缺失：显示前端错误，不调用后端。
4. Clipboard API 可用：调用 `POST /credential/copy`。
5. 后端成功后，用返回 password 调用 `writeText`。
6. 清除局部 password。
7. 写入成功：显示复制成功提示。
8. 写入失败：显示剪贴板写入失败，不展示 password。

Rules:

- Copy 请求不改变当前 view 展示状态。
- Copy 请求不把 password 写入 React state。
- Copy loading 时禁用 view / copy / reset，避免多个明文请求并发。

### 6.5 Reset Flow

Steps:

1. 用户点击重置。
2. 展示确认对话框。
3. 用户确认后，清除临时 password。
4. 调用 `POST /credential/reset`。
5. 成功后调用 `onOpenTask(taskId)`。
6. 失败时显示错误，停留在凭据 Tab。

Confirm dialog must state:

- 重置是异步任务。
- 新密码不会在提交响应中展示。
- 进度进入任务详情查看。

Rules:

- 取消确认不调用后端。
- Reset loading 时禁用 view / copy / reset。
- Reset success 不刷新 metadata；任务完成后的状态以后端为准。

### 6.6 Audit List

Must show:

- createdAt。
- action。
- result。
- actor。
- message。

Rules:

- 空列表显示 `暂无审计记录`。
- message 为 null 时显示 `-`。
- message 命中敏感内容时显示 `[已脱敏]`。
- 不提供分页；02.07 后端返回当前列表。
- 审计 message 是后端脱敏后的说明；前端仍必须做 plain text 纵深防御。

### 6.7 Error Display

API error 使用 03.01 `AppErrorBanner`。

Known credential endpoint errors:

| Code | Meaning | Page behavior |
| --- | --- | --- |
| `-404101` | cluster 不存在或已删除 | 显示错误，不跳转 |
| `-404104` | 凭据不存在或 Secret 不可安全读取 | 显示错误，禁用 actions |
| `-409101` | active task 冲突 | 显示错误，保留页面 |
| `-409105` | 当前状态不允许凭据操作 | 显示错误，刷新 metadata |
| `-502101` | K8s Secret read / apply 失败 | 显示错误，不展示底层细节 |
| `-620` | 未预期内部异常 | 显示错误，不展示 stack |

Rules:

- Frontend clipboard failure is not a backend API error；用本地错误消息展示。
- Error display 不展示 password、Secret data、SQL、JDBC URL、stack。
- `-409105` 后应清除临时 password。

## 7. Module Layout

Expected files:

```text
frontend/src/api/credentialApi.ts
frontend/src/api/credentialApi.test.ts
frontend/src/api/credentialTypes.ts
frontend/src/pages/clusters/ClusterCredentialTab.tsx
frontend/src/pages/clusters/CredentialResetConfirmDialog.tsx
frontend/src/pages/clusters/CredentialAuditList.tsx
frontend/src/pages/clusters/credentialDisplay.ts
frontend/src/pages/clusters/credentialDisplay.test.ts
frontend/src/pages/clusters/ClusterCredentialTab.test.tsx
```

Rules:

- 可按实现需要合并小组件，但不得把 credential 业务堆进 `ClusterDetailPage.tsx`。
- `ClusterDetailPage.tsx` 只负责 tab button 与 tab component 挂载。
- `ClusterCredentialTab` props 必须包含 `clusterId`、`lifecyclePhase`、`onOpenTask?`。
- `ClusterDetailPage` 必须将 03.02 `detail.lifecyclePhase` 作为 `lifecyclePhase` 传入 `ClusterCredentialTab`。
- `lifecyclePhase === 'RUNNING'` 是本阶段唯一允许 view / copy / reset 的 cluster lifecycle 值。
- `ClustersPage.tsx` 只扩展 `ClusterDetailTab` union，不承载 credential 请求逻辑。
- `ClusterCredentialTab.tsx` 可以使用 `window.setTimeout` 管理 view 明文 TTL。
- `credentialDisplay.ts` 必须 import 03.03 `pages/tasks/safeJsonDisplay` 的 `redactedDisplayToken`，并在本阶段实现 credential-local plain text sanitizer。
- Plain text sanitizer 命中 `password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY|jdbc:` 时，必须返回 `[已脱敏]`。
- Plain text sanitizer 只用于 audit message 与 API/local error message。
- Plain text sanitizer 不得用于 `username`、`secretRef.namespace`、`secretRef.name`、`secretRef.key`、action、result、reason code、actor。
- Plain text sanitizer 不得把普通 action、result、reason code、actor 或 `secretRef.key=password` 误脱敏。
- 本阶段不得修改 03.03 task center 展示逻辑。
- 本阶段不得修改 03.07 monitoring 展示逻辑。

## 8. Test Requirements

### 8.1 API Tests

Must cover:

- metadata path。
- view path / method / no body。
- copy path / method / no body。
- reset path / method / no body。
- audits path。
- `clusterId` path encode。
- envelope parsing。
- API error propagation。
- reset response 不包含 password。

### 8.2 Mapping Tests

Must cover:

- credential status mapping。
- audit action mapping。
- audit result mapping。
- unknown status/action/result fallback。
- null time displays `-`。
- sensitive audit message displays `[已脱敏]`。
- `secretRef.key="password"` displays `password` and is not redacted。

### 8.3 Component Tests

Must cover:

- 初次进入 credential tab 加载 metadata 与 audits。
- metadata success + audits error 时 metadata 仍显示。
- audits success + metadata error 时 audits 仍显示。
- refresh 重新加载 metadata / audits 并清除 password。
- `ACTIVE` + `RUNNING` 时 view / copy / reset 可用。
- cluster 非 `RUNNING` 时 actions 禁用。
- `RESETTING` 时 actions 禁用并显示重置中提示。
- `OUT_OF_SYNC` 时 actions 禁用并显示人工介入提示。
- unknown credential status 禁用 actions。
- view success 显示 password。
- view 60 秒后自动恢复掩码。
- 手动隐藏清除 password。
- view loading 清除旧 password。
- view stale response 不覆盖新状态。
- tab unmount / 切出后清除 password 且不触发 stale state update。
- clipboard API 缺失时不调用后端 copy。
- copy success 调用 clipboard 并不展示 password。
- clipboard write failure 不展示 password。
- reset cancel 不调用后端。
- reset success 调用 `onOpenTask(taskId)`。
- `-409105` after view / copy / reset clears password and triggers metadata refresh。
- reset error 留在 credential tab。
- audit empty state。

### 8.4 Security Tests

Must cover:

- password 不进入 localStorage / sessionStorage。
- copy flow password 不进入 React state 可见 UI。
- reset response 不展示 password。
- audit message 中 password / secret / token / apikey / api_key / kubeconfig / BEGIN PRIVATE KEY / jdbc: 被脱敏。
- audit message 中普通 action / result / reason code / actor 不被误脱敏。
- error banner 不展示 password / Secret data / SQL text / JDBC URL / stack。
- test snapshots 不包含真实 password；测试示例 password 必须使用明显 fake 值。

## 9. Acceptance Gates

Implementation must pass:

```bash
bun run typecheck
bun run lint
bun run test
bun run build
git diff --check
```

Before commit:

- Inspect unstaged / staged diff.
- Confirm only `frontend/` and this spec changed.
- Run staged sensitive scan for `password|secret|token|apikey|api_key|kubeconfig|BEGIN PRIVATE KEY`.
- `docs/ai-usage.md` must not be staged。

## 10. Next-phase Handoff

Left for later phases:

- Rolling restart frontend。
- Scale-up frontend。
- Operations Tab layout。
- Credential recovery / OUT_OF_SYNC manual workflow beyond explanatory copy。
- Programmatic credential reset recovery, only if backend adds a safe exit path。
- RBAC / true actor identity。

## 11. Current Conclusion

03.08 只交付集群详情凭据 Tab。

它接入 02.07 credential API；它允许临时查看、复制、重置提交和审计查看，但不新增后端能力、不持久化 password、不绕过 `OUT_OF_SYNC` 人工介入态、不重复实现任务进度。
