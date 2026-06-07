# PHASE 03.07 SPEC - 监控指标前端

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/02_09_monitoring_backend.md`
  - `docs/03_01_frontend_contract_foundation.md`
  - `docs/03_02_cluster_read_frontend.md`
  - `docs/03_06_diagnosis_frontend.md`
  - `docs/design/FrontendDesign.md`
  - `docs/design/opendesign/prototype.html`
- Changelog:
  - `v1.1` (2026-06-07, implemented): 完成监控指标前端纵切；接入 02.09 summary / series API，新增 6 项指标展示、来源/降级/原因映射、轻量趋势展示、labels 脱敏复用、summary / series 独立错误与迟到响应防护，并补齐 API / mapping / component tests。
  - `v1.0` (2026-06-07, confirmed): 确认监控指标前端阶段规格；锁定 summary / series 接入、指标展示、降级语义、脱敏复用与请求竞态防护，可进入实现。
  - `v0.2` (2026-06-07, draft): 收紧 labels 脱敏复用边界、summary / series 陈旧响应防护、未知 unit fallback 与组件测试落点。
  - `v0.1` (2026-06-07, draft): 初版草案；定义集群详情监控指标 Tab、summary / series API 接入、6 项指标展示、来源标注、降级状态与前端测试要求。

## 1. Purpose

Phase 03.07 的目标是把 02.09 的监控后端读接口接入前端。

本阶段完成后，前端必须支持：

- 在集群详情中打开监控指标 Tab。
- 查询监控当前摘要。
- 查询固定时间范围的监控序列。
- 展示 6 个固定指标族。
- 按指标展示采集状态、数据来源、降级原因和样本时间。
- 手动刷新监控数据。

本阶段只做监控前端只读纵切，不实现告警、阈值或自动轮询。

## 2. Scope

### 2.1 In Scope

- 扩展 `ClusterDetailTab`，新增 `monitoring`。
- 新增监控指标 Tab。
- 新增 monitoring API methods。
- 新增 monitoring response frontend types。
- 新增 monitoring display mapping。
- 新增 summary metric cards。
- 新增 series trend display。
- 新增 `window` / `range` 固定选项控件。
- 新增手动刷新。
- 新增 API / mapping / component tests。

### 2.2 Non-goals

- 不新增后端代码。
- 不新增 REST API。
- 不新增生产依赖。
- 不新增测试依赖，除非现有 Vitest / Testing Library 无法覆盖本阶段契约。
- 不引入 chart library、query/cache library、UI component library、OpenAPI codegen。
- 不引入 `react-router`。
- 不实现自动刷新。
- 不实现监控阈值、告警、通知。
- 不实现自定义 PromQL。
- 不支持前端选择任意 metric。
- 不支持前端传 `from` / `to` / `step`。
- 不把 diagnosis item 当作 monitoring time-series 数据源。
- 不直接读取 Kubernetes / Prometheus / ClickHouse / K8s Secret。
- 不展示 password、Secret data、SQL text、JDBC URL、raw Prometheus response、raw ClickHouse row、raw external stack。
- 不实现滚动重启 / 扩容 gate。
- 不实现凭据页面。
- 不展示独立 PodMonitor 资源状态；当前后端未提供专用字段。
- 不展示 disabled 的未来功能按钮。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/` 中未列入 Depends on 的其它文件。
- 不修改 `docs/design/` 或 `docs/reference/`。

## 3. Design Decisions

### 3.1 Frontend-only

本阶段只改 `frontend/` 与本文档。

02.09 monitoring API 已实现，03.07 不允许为了前端展示修改后端字段、路径或错误码。

### 3.2 Route Model

继续使用 03.01 的轻量 route key，不引入 URL router。

扩展 cluster detail tab：

```ts
type ClusterDetailTab =
  | 'overview'
  | 'resources'
  | 'events'
  | 'diagnosis'
  | 'monitoring';
```

Rules:

- `ClusterDetailPage` 继续持有 `activeTab`。
- `ClusterMonitoringTab` 只负责监控 summary / series 数据加载与展示。
- Tab 展示顺序必须为：概览、Unit / Pod、健康诊断、监控指标、集群事件；运维操作与凭据由后续 phase 插入。
- 从其它 tab 切入 monitoring 时加载 summary 与 series。
- 从 monitoring tab 切出后允许丢弃 tab 内本地状态。
- 不实现浏览器深链。

### 3.3 Data Source Boundary

前端只能读取 02.09 后端聚合结果。

Rules:

- 不直连 Prometheus。
- 不直连 ClickHouse。
- 不读取 K8s Secret。
- 不根据前端计算补齐缺失指标。
- 不混合 Prometheus 曲线与 system table fallback 单点。

### 3.4 Chart Boundary

本阶段不新增图表库。

Rules:

- 趋势展示使用轻量 SVG / CSS / table 实现。
- 空 series 不渲染假曲线。
- 单点 fallback 可以显示为单点或当前值，不得伪造成连续曲线。
- 若现有栈无法稳定实现折线，可降级为时间点表格；不得新增生产依赖。

### 3.5 PodMonitor Boundary

`FrontendDesign.md` 提到 PodMonitor 状态，但 02.09 monitoring API 不返回独立 PodMonitor 资源状态。

Rules:

- 本阶段不伪造 PodMonitor 状态。
- 本阶段不从 02.01 resources API 反查 PodMonitor。
- 监控采集状态只由每个 metric 的 `status` / `source` / `reasonCode` 表达。
- 未来如需展示 PodMonitor 资源状态，必须由后端新增专用契约后再接入。

## 4. API Contract

所有 API 通过 03.01 `ApiClient` 调用，并沿用 envelope parser、tid、error model。

### 4.1 Methods

新增 API methods：

```text
getMonitoringSummary(clusterId, query)
getMonitoringSeries(clusterId, query)
```

对应后端：

```text
GET /api/clusters/{clusterId}/monitoring/summary?window=5m
GET /api/clusters/{clusterId}/monitoring/series?range=1h
```

Rules:

- `clusterId` 必须 URL path segment encode。
- 页面组件不得直接调用 `fetch`。
- summary 与 series 可并行请求。
- 任一请求失败时，该区域显示错误；另一请求成功时仍正常展示。
- 不允许因为 series 失败隐藏 summary。
- 不允许因为 summary 失败隐藏 series。
- summary 与 series 必须分别具备 request-id / mounted guard。
- 被后续 `window` / `range` / refresh 请求取代的迟到响应必须丢弃。
- Tab 切出或组件卸载后的迟到响应不得触发 stale state update。

### 4.2 Query Options

Summary `window`：

```ts
type MonitoringWindow = '5m' | '15m';
```

Default: `5m`

Series `range`：

```ts
type MonitoringRange = '15m' | '1h' | '6h';
```

Default: `1h`

Rules:

- 切换 `window` 只重新请求 summary。
- 切换 `range` 只重新请求 series。
- 点击刷新同时重新请求当前 `window` 与当前 `range`。
- 不实现 debounce。
- 不实现自动轮询。

### 4.3 Shared Types

```ts
type MonitoringMetric =
  | 'POD_CPU'
  | 'POD_MEMORY'
  | 'QUERY_QPS'
  | 'ACTIVE_PARTS'
  | 'REPLICA_STATUS'
  | 'MUTATION_MERGE';

type MonitoringStatus =
  | 'OK'
  | 'DEGRADED'
  | 'NO_DATA'
  | 'FAILED'
  | 'DISABLED'
  | 'NOT_APPLICABLE';

type MonitoringSource =
  | 'PROMETHEUS'
  | 'SYSTEM_TABLE_FALLBACK'
  | 'COLLECTION_FAILED'
  | 'NO_DATA_YET'
  | 'DISABLED'
  | 'NOT_APPLICABLE';

type MonitoringReasonCode =
  | 'MONITORING_DISABLED'
  | 'CLUSTER_NOT_RUNNING'
  | 'PROMETHEUS_UNAVAILABLE'
  | 'PROMETHEUS_ENDPOINT_INVALID_RESPONSE'
  | 'PROMETHEUS_METRIC_INVALID_RESPONSE'
  | 'PROMETHEUS_NO_SAMPLES'
  | 'SYSTEM_TABLE_NO_SAMPLES'
  | 'SYSTEM_TABLE_COLLECTION_FAILED'
  | 'PARTIAL_REPLICA_COLLECTION'
  | 'CREDENTIAL_UNAVAILABLE'
  | 'REQUEST_BUDGET_EXCEEDED';
```

Rules:

- API response type 必须保留 `[key: string]: JsonValue` 前向兼容。
- 展示映射函数接受 `string | null | undefined`，不得只接受窄 enum。
- 未知 metric/status/source/reasonCode 使用 fallback 展示，不得抛异常。

### 4.4 Summary Response

```ts
interface MonitoringSummaryResponse {
  clusterId: string;
  clusterName: string;
  window: MonitoringWindow | string;
  generatedAt: string;
  metrics: MonitoringSummaryMetric[];
  [key: string]: JsonValue;
}

interface MonitoringSummaryMetric {
  metric: MonitoringMetric | string;
  unit: string;
  status: MonitoringStatus | string;
  source: MonitoringSource | string;
  reasonCode: MonitoringReasonCode | string | null;
  current: MonitoringCurrentPoint[];
  [key: string]: JsonValue;
}

interface MonitoringCurrentPoint {
  labels: Record<string, string>;
  value: number;
  at: string;
  [key: string]: JsonValue;
}
```

Rules:

- 必须按固定 6 项 metric 顺序展示。
- 后端缺少某项 metric 时，前端显示该指标为 `NO_DATA` 风格，不伪造 value。
- `current` 为空时显示 `-`。
- `current` 多点时，metric card 显示可读聚合摘要；不得丢弃明细入口。

### 4.5 Series Response

```ts
interface MonitoringSeriesResponse {
  clusterId: string;
  clusterName: string;
  range: MonitoringRange | string;
  stepSeconds: number;
  startAt: string;
  endAt: string;
  metrics: MonitoringSeriesMetric[];
  [key: string]: JsonValue;
}

interface MonitoringSeriesMetric {
  metric: MonitoringMetric | string;
  unit: string;
  status: MonitoringStatus | string;
  source: MonitoringSource | string;
  reasonCode: MonitoringReasonCode | string | null;
  series: MonitoringSeriesLine[];
  [key: string]: JsonValue;
}

interface MonitoringSeriesLine {
  labels: Record<string, string>;
  points: MonitoringSeriesPoint[];
  [key: string]: JsonValue;
}

interface MonitoringSeriesPoint {
  at: string;
  value: number;
  [key: string]: JsonValue;
}
```

Rules:

- `series` 为空时显示 `暂无趋势数据`。
- `points` 为空的 line 不渲染为曲线。
- `value` 非有限 number 时按缺失处理。
- 系统表 fallback 单点必须标注来源，不得和 Prometheus 历史点连线。

## 5. Display Contract

### 5.1 Metric Names

| Metric | Text | Default summary |
| --- | --- | --- |
| `POD_CPU` | Pod CPU | Pod 维度 CPU 当前值 |
| `POD_MEMORY` | Pod Memory | Pod 维度内存当前值 |
| `QUERY_QPS` | 查询 QPS | 查询吞吐当前值 |
| `ACTIVE_PARTS` | Active Parts | 活跃 part 数 |
| `REPLICA_STATUS` | 副本状态 | 异常副本数 |
| `MUTATION_MERGE` | Mutation / Merge | 未完成 mutation 与运行中 merge |

Unknown metric:

- text: machine code
- tone: `neutral`

### 5.2 Metric Status

| Status | Text | Tone |
| --- | --- | --- |
| `OK` | 指标完整 | success |
| `DEGRADED` | 系统表兜底 | warning |
| `NO_DATA` | 暂无数据 | neutral |
| `FAILED` | 采集失败 | danger |
| `DISABLED` | 未启用 | neutral |
| `NOT_APPLICABLE` | 不适用 | neutral |

Unknown status:

- text: `状态未知`
- tone: `neutral`

### 5.3 Metric Source

| Source | Text | Tone |
| --- | --- | --- |
| `PROMETHEUS` | Prometheus | success |
| `SYSTEM_TABLE_FALLBACK` | 系统表兜底 | warning |
| `COLLECTION_FAILED` | 采集失败 | danger |
| `NO_DATA_YET` | 暂无数据 | neutral |
| `DISABLED` | 未启用 | neutral |
| `NOT_APPLICABLE` | 不适用 | neutral |

Unknown source:

- text: machine code
- tone: `neutral`

### 5.4 Reason Code

Known reason display:

| Reason code | Text |
| --- | --- |
| `MONITORING_DISABLED` | 监控未启用 |
| `CLUSTER_NOT_RUNNING` | 集群未运行 |
| `PROMETHEUS_UNAVAILABLE` | Prometheus 不可用 |
| `PROMETHEUS_ENDPOINT_INVALID_RESPONSE` | Prometheus 响应不可解析 |
| `PROMETHEUS_METRIC_INVALID_RESPONSE` | 指标响应不可解析 |
| `PROMETHEUS_NO_SAMPLES` | Prometheus 暂无样本 |
| `SYSTEM_TABLE_NO_SAMPLES` | 系统表暂无样本 |
| `SYSTEM_TABLE_COLLECTION_FAILED` | 系统表采集失败 |
| `PARTIAL_REPLICA_COLLECTION` | 部分副本采集成功 |
| `CREDENTIAL_UNAVAILABLE` | 凭据不可用 |
| `REQUEST_BUDGET_EXCEEDED` | 采集预算耗尽 |

Rules:

- `reasonCode=null` 时不显示原因行。
- 未知 reasonCode 显示机器码，不翻译。
- 原因文案只描述采集状态，不推断修复建议。

### 5.5 Value Formatting

Rules:

- `cores`：小于 1 时可显示为 `m`，否则显示最多 2 位小数。
- `bytes`：显示为 KiB / MiB / GiB。
- `qps`：最多 2 位小数。
- `count`：整数显示；小数最多 2 位。
- 非有限 number、null、缺失值显示 `-`。
- labels 只显示 key/value 纯文本，不使用 raw HTML。
- labels 脱敏必须复用 03.03 `pages/tasks/safeJsonDisplay` 的 `redactedDisplayToken` / `sanitizeJsonValue` 或 `formatSafeJsonValue`，不得复制或改写敏感词正则。
- label key 命中 `password|secret|token|apikey|api_key|kubeconfig|stack` 时，该 label value 显示 `[已脱敏]`。
- label value 包含 `BEGIN PRIVATE KEY` 时，显示 `[已脱敏]`。
- 其它 label value 即使包含普通表名、metric 名或 reason 文案，也不得用泛化 `SQL-like` 启发式脱敏。
- 未知或缺失 unit：有限 number 直显并附带原 unit 文本；非有限或缺失 value 显示 `-`。

## 6. Page Contract

### 6.1 Monitoring Tab

Must show:

- Tab 标题：`监控指标`。
- Summary 生成时间 `generatedAt`。
- Summary `window` 控件。
- Series `range` 控件。
- 手动刷新按钮。
- 6 个 metric card。
- 每个 metric 的 status badge。
- 每个 metric 的 source badge。
- 每个 metric 的 reason 文案或 reasonCode fallback。
- 每个 metric 的当前值摘要。
- 每个 metric 的趋势区域。

Rules:

- 初次进入 Tab 时加载 summary 与 series。
- 切出 Tab 后不继续请求。
- 用户再次进入 Tab 可重新加载。
- 刷新按钮在任一请求进行中禁用。
- summary loading 不阻塞 series 已有数据显示。
- series loading 不阻塞 summary 已有数据显示。
- `window` / `range` 快速切换时，只允许最新请求结果进入对应区域状态。

### 6.2 Metric Card

Each metric card must show:

- metric name。
- status badge。
- source badge。
- current value。
- sample time。
- reason。
- labels summary。

Rules:

- 多个 current points 时显示聚合摘要和明细列表。
- `POD_CPU` / `POD_MEMORY` 多点通常按 Pod labels 展示。
- `REPLICA_STATUS` value 为 `0` 时显示健康；大于 `0` 时显示异常副本数。
- `MUTATION_MERGE` 可以显示总数；如 labels 区分 mutation / merge，展示分项。
- 后端未返回展示文案时，前端只能使用本 spec 映射。

### 6.3 Trend Display

Trend display must show:

- series range。
- step seconds。
- startAt / endAt。
- 每条 line 的 label。
- points。

Rules:

- Prometheus series 可用时渲染轻量趋势。
- Fallback 单点只显示单点，不连成曲线。
- `NO_DATA` / `FAILED` / `DISABLED` / `NOT_APPLICABLE` 不渲染假点。
- 趋势图不需要 tooltip；可用表格或点列表补足可读性。

### 6.4 Error Display

API error 使用 03.01 `AppErrorBanner`。

Known monitoring endpoint errors:

| Condition | Code | Page behavior |
| --- | --- | --- |
| cluster missing / deleted | `-404101` | 显示错误，不跳转 |
| invalid `window` / `range` | `-400001` | 显示错误，保留当前控件值 |
| request format error | `-400002` | 显示错误，保留当前控件值 |
| unexpected internal error | `-620` | 显示错误，不展示 stack |

Rules:

- Prometheus / ClickHouse / K8s Secret 采集失败不作为 API error 展示；它们由每个 metric 的 status/source/reasonCode 表达。
- 一个区域 API error 不得清空另一区域成功数据。
- 不展示 raw response body。

## 7. Module Layout

Expected files:

```text
frontend/src/api/monitoringApi.ts
frontend/src/api/monitoringApi.test.ts
frontend/src/api/monitoringTypes.ts
frontend/src/pages/clusters/ClusterMonitoringTab.tsx
frontend/src/pages/clusters/MonitoringMetricCard.tsx
frontend/src/pages/clusters/MonitoringTrend.tsx
frontend/src/pages/clusters/ClusterMonitoringTab.test.tsx
frontend/src/pages/clusters/monitoringDisplay.ts
frontend/src/pages/clusters/monitoringDisplay.test.ts
```

Rules:

- 可按实现需要合并小组件，但不得把 monitoring 业务堆进 `ClusterDetailPage.tsx`。
- `ClusterDetailPage.tsx` 只负责 tab button 与 tab component 挂载。
- `ClustersPage.tsx` 只扩展 `ClusterDetailTab` union，不承载 monitoring 请求逻辑。
- `monitoringDisplay.ts` 可以 import 03.03 `pages/tasks/safeJsonDisplay` 的 `redactedDisplayToken` / `sanitizeJsonValue` / `formatSafeJsonValue`，并在外层增加 label-specific wrapper。
- 本阶段不得复制或改写 `pages/tasks/safeJsonDisplay.ts`。
- 组件与安全测试落点优先使用 `ClusterMonitoringTab.test.tsx`；若少量 tab wiring 断言更适合现有 `ClustersPage.test.tsx`，允许追加到该文件。
- 不修改 03.06 diagnosis 展示逻辑。
- 不修改 03.03 task center 展示逻辑。

## 8. Test Requirements

### 8.1 API Tests

Must cover:

- summary path / query 组装。
- series path / query 组装。
- `clusterId` path encode。
- default `window=5m`。
- default `range=1h`。
- envelope parsing。
- API error propagation。

### 8.2 Mapping Tests

Must cover:

- 6 个 metric name mapping。
- 6 个 status mapping。
- 6 个 source mapping。
- 11 个 reasonCode mapping。
- unknown metric/status/source/reasonCode fallback。
- `reasonCode=null` 不显示原因。
- value formatting for `cores` / `bytes` / `qps` / `count`。
- unknown / missing unit fallback。
- non-finite / missing value displays `-`。
- sensitive labels display `[已脱敏]`。

### 8.3 Component Tests

Must cover:

- 初次进入 monitoring tab 加载 summary 与 series。
- window 切换只重新请求 summary。
- range 切换只重新请求 series。
- 手动刷新同时重新请求 summary 与 series。
- range 快速切换时，迟到的旧 series 响应不得覆盖最新 range。
- window 快速切换时，迟到的旧 summary 响应不得覆盖最新 window。
- 组件卸载或切出 Tab 后，异步响应不得触发 stale state update。
- summary success + series error 时 summary 仍显示。
- series success + summary error 时 series 仍显示。
- metric status/source/reason 展示。
- `POD_CPU` / `POD_MEMORY` failed 状态不显示 system-table fallback。
- fallback metric `DEGRADED` 显示系统表兜底。
- `DISABLED` / `NOT_APPLICABLE` 展示为空态，不渲染假曲线。
- `NO_DATA` 展示为空态，不渲染假曲线。
- fallback 单点不渲染为连续曲线。

### 8.4 Security Tests

Must cover:

- labels 中 key 命中 password / secret / token / apikey / api_key / kubeconfig / stack 时 value 被脱敏。
- labels 中 value 包含 BEGIN PRIVATE KEY 时 value 被脱敏。
- 普通 metric label、表名、reason 文案不得被泛化 SQL-like 规则误脱敏。
- metric reason 不展示 raw external response。
- API error 不展示 stack。
- 页面不出现 SQL text / JDBC URL / Secret data。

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
- `docs/ai-usage.md` must not be staged.

## 10. Next-phase Handoff

Left for later phases:

- Credential view / copy / reset frontend.
- Rolling restart frontend.
- Scale-up frontend.
- Monitoring auto refresh.
- Monitoring thresholds / alerting.
- Chart library evaluation, only if future UX requires it.
- PodMonitor detailed resource display, only if backend exposes a dedicated contract.

## 11. Current Conclusion

03.07 只交付集群详情监控指标 Tab。

它读取 02.09 后端聚合结果，展示 6 个固定指标族、来源、降级状态和趋势数据；不新增后端能力，不直连外部系统，不引入图表库，不实现任何写操作。
