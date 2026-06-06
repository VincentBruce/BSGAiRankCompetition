# PHASE 03.01 SPEC - 前端契约底座

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_01_architecture_foundation.md`
  - `docs/01_02_backend_contract_foundation.md`
  - `docs/02_12_review_phase02_backend_stabilization.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v1.1` (2026-06-06, implemented): 完成前端契约底座实现；交付 API client、envelope 解析、tid 生成与透传、错误模型与脱敏展示、health probe、app shell、三项全局导航和占位页，并通过后端与前端默认门禁。
  - `v1.0` (2026-06-06, confirmed): 定稿前端契约底座规格；锁定 API client、响应解析、tid、错误展示、应用壳、测试门禁与后续页面接入边界，进入实现。
  - `v0.2` (2026-06-06, draft): 收紧敏感词扫描可移植回退、测试文件放置、通用错误码覆盖与样式落点，减少实现期歧义。
  - `v0.1` (2026-06-06, draft): 初版草案；定义 Phase 03 前端 API 契约层、tid 传播、错误展示、应用壳、测试门禁与后续页面接入边界。

## 1. Purpose

Phase 03.01 的目标是建立前端接入后端 Phase 02 API 的最小公共底座。

本阶段完成后，前端必须具备：

- 统一 API client。
- 统一响应 envelope 解析。
- 前端 `tid` 生成、请求头透传与错误展示。
- API 错误模型与安全展示边界。
- 应用壳、全局导航与基础布局。
- 后端连接探针。
- 前端 contract tests。

本阶段不实现具体业务页面。

## 2. Scope

### 2.1 In Scope

- 重构现有 `frontend/src/App.tsx` 中性占位为应用壳。
- 新增 `frontend/src/app/` 下的 app shell、route key 与页面占位。
- 新增 `frontend/src/api/` 下的 typed API client、response envelope、error model、tid helper。
- 新增 `GET /api/system/health` 的前端 probe 方法。
- 新增全局错误展示组件。
- 新增三项全局导航入口：
  - 集群列表。
  - 任务中心。
  - 信息来源。
- 新增基础样式与响应式壳布局。
- 新增 frontend unit / contract tests。

### 2.2 Non-goals

- 不新增后端代码。
- 不新增 REST API。
- 不实现集群列表数据加载。
- 不实现集群详情。
- 不实现任务中心数据加载。
- 不实现创建、删除、凭据、诊断、监控、滚动重启、扩容交互。
- 不实现图表。
- 不实现真实登录、权限、多租户。
- 不新增生产依赖。
- 不新增测试依赖，除非现有 Vitest / Testing Library 无法覆盖本阶段契约。
- 不引入 `react-router`、query/cache library、UI component library、OpenAPI codegen。
- 不读取 `docs/design/` 中未列入 Depends on 的其它文件。
- 不修改 `docs/design/`。
- 不处理 `docs/ai-usage.md`。

## 3. Design Decisions

### 3.1 Frontend-only

本阶段只改 `frontend/` 与本文档。

后端 Phase 02 API 已由 02.12 收口，本阶段不得改后端 API 形状来适配前端。

### 3.2 Design Authority

前端页面范围、导航层级、状态展示与客户可读文案以 `FrontendDesign.md` 为准。

`prototype.html` 只作为视觉布局和交互参考，不作为新增需求来源，不反推后端 API。

### 3.3 Global Navigation

应用壳只允许出现三个全局入口：

- `clusters`：集群列表。
- `tasks`：任务中心。
- `reference`：信息来源。

健康诊断、监控指标、运维操作、凭据等功能不得作为全局入口；后续必须挂在集群详情内部。

### 3.4 Routing

本阶段不引入路由依赖。

允许实现轻量 route key 状态：

```ts
type AppRoute = 'clusters' | 'tasks' | 'reference';
```

本阶段不要求 URL 深链。后续页面 phase 如需要浏览器路由，再单独评估是否引入 routing dependency。

### 3.5 API Boundary

前端只能通过后端 `/api/**` 调用系统能力。

禁止：

- 直连 Kubernetes。
- 直连 Prometheus。
- 直连 ClickHouse。
- 读取 K8s Secret。
- 在前端保存 password。
- 在前端保存 Secret data。
- 在 localStorage / sessionStorage 持久化敏感信息。

### 3.6 Dependency Boundary

本阶段不新增生产依赖。

若实现者认为必须新增依赖，必须先停止并说明：

- 现有 React / TypeScript / Vite / Tailwind / Vitest 为什么不够；
- 候选依赖的官方最新 stable 版本；
- 不新增依赖的替代方案。

## 4. API Client Contract

### 4.1 Envelope

所有后端响应必须按 01.02 envelope 解析：

```ts
interface ApiEnvelope<T> {
  time: string;
  tid: string;
  returnMessage: T;
  returnCode: string;
}
```

Rules:

- 顶层必须且只能按前端关心的 envelope 字段处理。
- `returnMessage` 必须保持 JSON 原生类型，不得整体转为 string。
- `returnMessage` 允许为 object、array、string、number、boolean、null。
- `returnCode === '0'` 表示成功。
- `returnCode !== '0'` 表示业务或系统错误，即使 HTTP status 为 2xx 也按错误处理。

### 4.2 JSON Types

新增共享类型：

```ts
type JsonValue =
  | null
  | string
  | number
  | boolean
  | JsonValue[]
  | { [key: string]: JsonValue };
```

API client 对未知 payload 使用 `unknown` 或 `JsonValue`，不得使用 `any`。

### 4.3 Request TID

每次 API 请求由前端生成一个 `tid`，并写入请求头：

```text
X-Tid: tid-999-<32 lowercase hex>
```

Rules:

- 生成规则必须与 01.02 匹配：`^tid-999-[0-9a-f]{32}$`。
- 使用 `crypto.getRandomValues`。
- 不把一个旧请求的 `tid` 复用于新请求。
- 以前端生成值作为 request tid。
- 响应后以 body `tid` 为最终 tid；若 body 不可解析但 response header `X-Tid` 存在，则错误展示可使用 header tid。

### 4.4 API Base URL

API client 使用相对路径 `/api/**` 作为默认请求地址。

允许通过 `VITE_API_BASE_URL` 覆盖 base URL。

Rules:

- `VITE_API_BASE_URL` 为空时，请求 `/api/**`。
- `VITE_API_BASE_URL` 非空时，必须安全拼接 path，避免重复 slash。
- 不在代码中写死 localhost、生产域名、用户名、密码或 token。

### 4.5 Health Probe

本阶段只允许新增一个具体 API method：

```text
GET /api/system/health
```

用途：

- 验证 API client、envelope parser、tid 传播、错误展示能工作。
- 应用壳可显示后端连接状态。

禁止在本阶段新增其它业务 API method。

## 5. Error Contract

### 5.1 Error Model

API client 统一抛出前端错误对象：

```ts
type ApiClientErrorKind =
  | 'BACKEND_ERROR'
  | 'NETWORK_ERROR'
  | 'INVALID_RESPONSE';
```

错误对象必须包含：

- `kind`
- `returnCode`
- `tid`
- `message`
- `returnMessage`

Rules:

- `BACKEND_ERROR` 来自合法 envelope 且 `returnCode !== '0'`。
- `NETWORK_ERROR` 来自 fetch 失败、abort、CORS 或连接不可达。
- `INVALID_RESPONSE` 来自非 JSON、缺 envelope 字段或字段类型不符合 envelope。
- 不向 UI 暴露 JavaScript stack。
- 不向 UI 暴露原始 exception object。
- 不向 UI 暴露原始 response body。

### 5.2 User-facing Error Display

全局错误展示必须显示：

- 前端可读错误标题。
- `returnCode`。
- `tid`。

可显示：

- 后端 envelope 中安全的 `returnMessage.message`。
- validation fields 的安全摘要。

禁止显示：

- exception stack。
- raw response body。
- SQL text。
- JDBC URL。
- kubeconfig。
- Secret data。
- password。
- token。

### 5.3 Error Code Presentation

本阶段只建立通用 presentation 规则。

必须内置通用码：

- `-400001`
- `-400002`
- `-404001`
- `-405001`
- `-415001`
- `-620`

业务码未知时：

- 标题显示为通用请求失败文案。
- 保留 `returnCode` 与 `tid`。
- 不阻断页面渲染。

后续业务页面 phase 可按自身需要扩展错误码展示映射。

## 6. App Shell Contract

### 6.1 Layout

应用壳必须包含：

- 左侧全局导航。
- 顶部状态区域。
- 主内容区域。
- 全局错误区域。

视觉方向参考 `prototype.html`：

- 深色运维控制台。
- 信息密度偏高。
- 布局安静、克制。
- 卡片边角不超过 8px。
- 不做营销型 hero。
- 不做大面积装饰渐变或背景图。

### 6.2 Placeholder Pages

本阶段只允许三个 placeholder page：

- 集群列表占位。
- 任务中心占位。
- 信息来源占位。

Rules:

- placeholder 不调用业务 API。
- placeholder 不展示假业务数据表。
- placeholder 不实现业务按钮。
- placeholder 不创建后续页面的交互假象。
- 页面文案必须来自 `FrontendDesign.md` / `prototype.html` 的页面范围和信息层级，不新增需求。

### 6.3 Backend Status

应用壳允许通过 health probe 显示后端连接状态：

- `checking`
- `connected`
- `failed`

失败时显示 `tid`，如果没有 `tid` 则显示 `-`。

后端连接失败不得导致整个应用空白。

### 6.4 Accessibility

必须满足：

- 全局导航使用可访问按钮或链接。
- 当前 route 有明确 active 状态。
- 错误区域使用 `role="alert"`。
- loading / failed 状态有可测试文本或 ARIA label。
- 键盘可聚焦元素有可见 focus state。

## 7. Module Layout

允许的新增 / 调整范围：

```text
frontend/src/
  api/
    apiClient.ts
    apiEnvelope.ts
    apiErrors.ts
    apiTid.ts
    systemApi.ts
  app/
    AppShell.tsx
    appRoutes.ts
  components/
    AppErrorBanner.tsx
    BackendStatusBadge.tsx
  pages/
    ClusterListPlaceholder.tsx
    TaskCenterPlaceholder.tsx
    ReferencePlaceholder.tsx
  styles/
  test/
    setup.ts
```

文件名可按现有风格微调，但职责边界必须保持。

Test placement rules:

- `frontend/src/test/setup.ts` 只保留全局测试 setup。
- API client / app shell / component tests 与被测文件同目录共置，使用 `*.test.ts` / `*.test.tsx`。
- 现有 `frontend/src/App.test.tsx` 必须改写为 app shell smoke test，或删除后迁移为 `frontend/src/app/AppShell.test.tsx`；不得继续断言旧的中性占位文案。

Style placement rules:

- `frontend/src/index.css` 保留 Tailwind import 与全局 CSS 变量 / base rules。
- `frontend/src/styles/` 只放跨组件共享样式；若本阶段无需额外共享样式，可继续仅保留 `.gitkeep`。
- 不在组件内堆叠大段内联 style。

禁止：

- 在 `App.tsx` 堆叠 API client、路由、页面、错误处理全部逻辑。
- 在页面组件中直接写 `fetch`。
- 在组件中解析 envelope。
- 在 API client 中写业务展示文案。

## 8. Test Requirements

### 8.1 API Client Tests

必须覆盖：

- 成功 envelope 解析。
- object / array / string / number / boolean / null 的 `returnMessage` 类型保真。
- `returnCode !== '0'` 转为 `BACKEND_ERROR`。
- HTTP 非 2xx 但 body 是合法 envelope 时，仍按 envelope 的 `returnCode` 判断。
- fetch reject 转为 `NETWORK_ERROR`。
- 非 JSON body 转为 `INVALID_RESPONSE`。
- 缺少 `time` / `tid` / `returnMessage` / `returnCode` 任一字段转为 `INVALID_RESPONSE`。
- 请求头包含合法 `X-Tid`。
- 每次请求生成新的 `tid`。
- `VITE_API_BASE_URL` 拼接不产生双 slash。

### 8.2 App Shell Tests

必须覆盖：

- 渲染三个全局导航入口。
- 默认进入集群列表占位。
- 点击任务中心切换到任务中心占位。
- 点击信息来源切换到信息来源占位。
- health probe 成功时显示 connected。
- health probe 失败时显示 failed 且应用不空白。
- 全局错误展示包含 `returnCode` 与 `tid`。

### 8.3 Security Tests

必须覆盖：

- error banner 不渲染 stack。
- error banner 不渲染 raw response body。
- error banner 不渲染敏感 key：`password`、`secret`、`token`、`kubeconfig`。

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

如果当前环境没有 `rg`，必须使用以下可移植回退：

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

03.02 接管：

- 集群列表真实 API 接入。
- 集群详情只读页面。
- 资源 / Event Tab。

03.03 接管：

- 任务中心真实 API 接入。
- 任务详情与 step 展示。
- 长任务状态轮询。

后续业务页面必须复用本阶段 API client、error model、tid 展示与 app shell。

## 11. Current Conclusion

03.01 只交付前端契约底座。

它不交付业务页面，不新增后端能力，不新增生产依赖。它的价值是把 Phase 03 后续页面需要共用的 API 调用、响应解析、错误展示、tid、应用壳和测试门禁一次性锁住，避免后续每个页面各写一套请求和错误处理。
