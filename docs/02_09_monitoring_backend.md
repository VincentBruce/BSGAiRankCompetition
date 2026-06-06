# PHASE 02.09 SPEC - 监控后端纵切

- Version: `v1.2`
- Status: `implemented`
- Changelog:
  - `v1.2` (2026-06-06, implemented): Review 后对齐 Prometheus parser 样本时间与注入 `Clock` 时区，并将 `REPLICA_STATUS` fallback intent 收敛为单一异常副本计数口径，避免扩展 by-reason API 形状。
  - `v1.1` (2026-06-06, implemented): 完成 monitoring summary / series 后端读接口、固定指标族、Prometheus parser / query catalog、per-metric system table fallback、collection budget 与 contract tests；保持无 DB migration、无 task type、无生产依赖、无前端实现。
  - `v1.0` (2026-06-06, confirmed): 用户确认进入实现；锁定监控后端 summary / series 读接口、固定指标族、同步采集预算、Prometheus-first 与 system table fallback 契约。
  - `v0.2` (2026-06-06, draft): 收紧同步采集延迟预算、封闭 reasonCode 目录、区分 Prometheus endpoint 与 metric-local 解析失败、明确 fallback round-trip 约束。
  - `v0.1` (2026-06-06, draft): 初版草案；定义监控 summary / series 两个后端读接口、固定指标族、Prometheus 优先与 ClickHouse system table fallback 规则。

## 1. Purpose

交付监控后端读模型。

本阶段完成后，后端必须支持：

- 查询集群监控当前摘要。
- 查询集群监控固定区间时间序列。
- 返回 6 个固定指标族。
- 对每个指标族独立标记数据来源与降级状态。
- Prometheus 优先；允许的 ClickHouse 业务指标按 system table fallback 降级。

本阶段不交付前端页面，不交付告警，不交付后台采集器，不持久化监控数据。

## 2. Depends on

- `docs/01_02_backend_contract_foundation.md`
- `docs/01_03_persistence_foundation.md`
- `docs/01_04_external_contract_foundation.md`
- `docs/01_06_backend_package_organization.md`
- `docs/02_01_cluster_read_model.md`
- `docs/02_03_kubernetes_resource_lifecycle_contract.md`
- `docs/02_04_a_cluster_create_planning_contract.md`
- `docs/02_04_b_cluster_create_execution_contract.md`
- `docs/02_07_credential_backend.md`
- `docs/02_08_diagnosis_backend.md`

不读取 `docs/design/`。

## 3. Scope

### 3.1 In Scope

- 新增 monitoring controller / service / DTO。
- 新增 `GET /api/clusters/{clusterId}/monitoring/summary`。
- 新增 `GET /api/clusters/{clusterId}/monitoring/series`。
- 新增固定 metric catalog。
- 新增 Prometheus response parser for vector / matrix。
- 新增 ClickHouse system table fallback reader。
- 新增 monitoring collection latency budget。
- 复用 `PrometheusAdapter`。
- 复用 `ClickHouseSqlExecutor`。
- 复用 02.07 credential metadata 与 K8s Secret read boundary。
- 补齐 API / service / parser / fallback contract tests。

### 3.2 Non-goals

- 不实现前端页面或图表组件。
- 不实现告警、阈值、通知。
- 不实现后台采集、定时入库、metric cache。
- 不新增 DB migration。
- 不新增 task type。
- 不新增 REST write API。
- 不支持任意 PromQL。
- 不支持任意 metric key。
- 不支持前端传 `from` / `to` / `step`。
- 不把 diagnosis item 当作监控 time-series 数据源。
- 不访问真实 Kubernetes / ClickHouse / Prometheus。
- 不新增生产依赖。
- 不新增测试依赖。
- 不处理 `docs/ai-usage.md`。

## 4. API Contract

所有接口沿用 01.02 统一响应包装。

### 4.1 Summary

`GET /api/clusters/{clusterId}/monitoring/summary?window=5m`

Allowed `window`:

- `5m`
- `15m`

Default `window`: `5m`

成功 `returnMessage`：

```json
{
  "clusterId": "cluster_xxx",
  "clusterName": "ch-a",
  "window": "5m",
  "generatedAt": "2026-06-06 11:30:00",
  "metrics": [
    {
      "metric": "POD_CPU",
      "unit": "cores",
      "status": "OK",
      "source": "PROMETHEUS",
      "reasonCode": null,
      "current": [
        {
          "labels": {
            "pod": "ch-a-clickhouse-0"
          },
          "value": 0.42,
          "at": "2026-06-06 11:30:00"
        }
      ]
    }
  ]
}
```

Rules:

- 返回全部固定 metric family。
- 不支持 `metrics=` 过滤。
- `generatedAt` 使用后端当前时间，格式 `yyyy-MM-dd HH:mm:ss`。
- `current[].at` 使用样本时间；system table fallback 使用 `generatedAt`。

### 4.2 Series

`GET /api/clusters/{clusterId}/monitoring/series?range=1h`

Allowed `range`:

| `range` | `stepSeconds` |
| --- | ---: |
| `15m` | 30 |
| `1h` | 60 |
| `6h` | 300 |

Default `range`: `1h`

成功 `returnMessage`：

```json
{
  "clusterId": "cluster_xxx",
  "clusterName": "ch-a",
  "range": "1h",
  "stepSeconds": 60,
  "startAt": "2026-06-06 10:30:00",
  "endAt": "2026-06-06 11:30:00",
  "metrics": [
    {
      "metric": "QUERY_QPS",
      "unit": "qps",
      "status": "DEGRADED",
      "source": "SYSTEM_TABLE_FALLBACK",
      "reasonCode": "PROMETHEUS_UNAVAILABLE",
      "series": [
        {
          "labels": {
            "replica": "0"
          },
          "points": [
            {
              "at": "2026-06-06 11:30:00",
              "value": 3.2
            }
          ]
        }
      ]
    }
  ]
}
```

Rules:

- 返回全部固定 metric family。
- 不支持 `metrics=` 过滤。
- `startAt = endAt - range`。
- `endAt` 由后端生成，不接受前端传入。
- Prometheus `query_range` 成功时返回完整 points。
- system table fallback 没有历史存储，只返回 `endAt` 单点。
- 不得用 system table fallback 补 Prometheus 曲线缺口。

## 5. Metric Catalog

### 5.1 Metric Family

| Metric | Unit | Prometheus | System-table fallback |
| --- | --- | --- | --- |
| `POD_CPU` | `cores` | yes | no |
| `POD_MEMORY` | `bytes` | yes | no |
| `QUERY_QPS` | `qps` | yes | yes |
| `ACTIVE_PARTS` | `count` | yes | yes |
| `REPLICA_STATUS` | `count` | yes | yes |
| `MUTATION_MERGE` | `count` | yes | yes |

Rules:

- Metric enum 只能包含上表 6 项。
- API 不返回展示文案。
- `labels` 是机器可读维度。
- `labels` value 不得包含 password、Secret data、token、kubeconfig、JDBC credential。

### 5.2 Metric Status

Allowed `status`:

- `OK`
- `DEGRADED`
- `NO_DATA`
- `FAILED`
- `DISABLED`
- `NOT_APPLICABLE`

Rules:

- `OK`：Prometheus 成功返回可解析样本。
- `DEGRADED`：Prometheus 不可用或无数据，且该 metric 使用 system table fallback 返回至少一个样本。
- `NO_DATA`：查询成功但没有可用样本。
- `FAILED`：采集失败且没有可用 fallback。
- `DISABLED`：cluster `monitoring_enabled=false`。
- `NOT_APPLICABLE`：cluster 当前状态不适合查询监控。

### 5.3 Metric Source

Allowed `source`:

- `PROMETHEUS`
- `SYSTEM_TABLE_FALLBACK`
- `COLLECTION_FAILED`
- `NO_DATA_YET`
- `DISABLED`
- `NOT_APPLICABLE`

Rules:

- `source` 表示本次返回数据来源，不表示 metric 本身能力。
- `status=OK` 时 `source=PROMETHEUS`。
- `status=DEGRADED` 时 `source=SYSTEM_TABLE_FALLBACK`。
- `status=NO_DATA` 时 `source=NO_DATA_YET`。
- `status=FAILED` 时 `source=COLLECTION_FAILED`。
- `status=DISABLED` 时 `source=DISABLED`。
- `status=NOT_APPLICABLE` 时 `source=NOT_APPLICABLE`。

### 5.4 Reason Code Catalog

`reasonCode` 是封闭机器码。

Allowed values:

| reasonCode | status | source | Trigger |
| --- | --- | --- | --- |
| `MONITORING_DISABLED` | `DISABLED` | `DISABLED` | cluster `monitoring_enabled=false` |
| `CLUSTER_NOT_RUNNING` | `NOT_APPLICABLE` | `NOT_APPLICABLE` | cluster lifecycle is not `RUNNING` |
| `PROMETHEUS_UNAVAILABLE` | `DEGRADED` / `FAILED` | `SYSTEM_TABLE_FALLBACK` / `COLLECTION_FAILED` | Prometheus adapter throws timeout / unavailable / misconfigured / auth / forbidden |
| `PROMETHEUS_ENDPOINT_INVALID_RESPONSE` | `DEGRADED` / `FAILED` | `SYSTEM_TABLE_FALLBACK` / `COLLECTION_FAILED` | Prometheus adapter throws invalid response before metric parsing |
| `PROMETHEUS_METRIC_INVALID_RESPONSE` | `DEGRADED` / `FAILED` | `SYSTEM_TABLE_FALLBACK` / `COLLECTION_FAILED` | Prometheus response is readable but the current metric payload cannot be parsed |
| `PROMETHEUS_NO_SAMPLES` | `DEGRADED` / `NO_DATA` | `SYSTEM_TABLE_FALLBACK` / `NO_DATA_YET` | Prometheus succeeds but returns no finite samples |
| `SYSTEM_TABLE_NO_SAMPLES` | `NO_DATA` | `NO_DATA_YET` | fallback query succeeds but returns no usable samples |
| `SYSTEM_TABLE_COLLECTION_FAILED` | `FAILED` | `COLLECTION_FAILED` | fallback query fails on all attempted replicas |
| `PARTIAL_REPLICA_COLLECTION` | `DEGRADED` | `SYSTEM_TABLE_FALLBACK` | fallback succeeds on at least one replica and fails on at least one replica |
| `CREDENTIAL_UNAVAILABLE` | `FAILED` | `COLLECTION_FAILED` | fallback requires credential but credential / Secret is unavailable or not `ACTIVE` |
| `REQUEST_BUDGET_EXCEEDED` | `FAILED` | `COLLECTION_FAILED` | monitoring collection budget is exhausted before starting a metric collection |

Rules:

- `reasonCode=null` is allowed only for `status=OK`。
- `status=OK` must use `reasonCode=null`。
- `status=DISABLED` must use `MONITORING_DISABLED`。
- `status=NOT_APPLICABLE` must use `CLUSTER_NOT_RUNNING`。
- If fallback has partial replica success, `PARTIAL_REPLICA_COLLECTION` wins over the original Prometheus reason。

## 6. Source Selection Rules

### 6.1 Cluster State

Before external calls:

- cluster 不存在：`-404101`。
- cluster `deleted_at` 非空：`-404101`。
- cluster `monitoring_enabled=false`：返回 200；所有 metric `DISABLED` / `DISABLED`，`reasonCode=MONITORING_DISABLED`；不得访问 Prometheus、ClickHouse、K8s Secret。
- cluster lifecycle 不是 `RUNNING`：返回 200；所有 metric `NOT_APPLICABLE` / `NOT_APPLICABLE`，`reasonCode=CLUSTER_NOT_RUNNING`；不得访问 Prometheus、ClickHouse、K8s Secret。

### 6.2 Latency Budget

Monitoring APIs are synchronous read APIs.

Rules:

- 本阶段不引入 task、不引入后台 collector、不引入并行采集线程池。
- 外部调用串行执行。
- 外部调用唯一硬超时来自现有 adapters 的 connect / read / query timeout。
- 新增 typed property：`clickhouse-ops.monitoring.collection-budget`。
- Default `collection-budget`: `10s`。
- collection budget 是 request-local soft budget。
- 在开始每个 metric family 的 Prometheus collection 前必须检查剩余 budget。
- 在开始 system table fallback snapshot 前必须检查剩余 budget。
- budget 已耗尽时，不再启动新的外部调用；剩余 metric 标记 `FAILED` / `COLLECTION_FAILED`，`reasonCode=REQUEST_BUDGET_EXCEEDED`。
- 已经启动的 adapter call 不做 Java 线程强制中断。
- 因此单次请求最坏耗时上界为：`collection-budget + max(single Prometheus read timeout, single ClickHouse query timeout)`。

Fan-out rules:

- Prometheus 最多执行 6 次调用，每个 metric family 一次。
- 一旦 Prometheus 出现 endpoint-level failure，跳过剩余 Prometheus 调用。
- endpoint-level failure 是 `PrometheusAdapter` 抛出的异常，包括 timeout / unavailable / misconfigured / auth / forbidden / endpoint invalid response。
- endpoint-level failure 的原因码只允许是 `PROMETHEUS_UNAVAILABLE` 或 `PROMETHEUS_ENDPOINT_INVALID_RESPONSE`。
- 被跳过的 remaining metric 必须继承触发跳过的 endpoint failure reason，再按各自 fallback rule 处理。
- metric-local parser failure 只标记当前 metric，必须继续采集后续 Prometheus metric。
- metric-local parser failure 的原因码必须是 `PROMETHEUS_METRIC_INVALID_RESPONSE`。
- System table fallback 必须按 replica 批量读取全部 fallback-capable metric snapshot。
- System table fallback 不得按 `4 metric families * N replicas` 扇出。
- 当前拓扑最多 3 个 ClickHouse replicas；fallback 最多 3 次 ClickHouse round-trip。

### 6.3 Prometheus First

For each metric family:

1. Build fixed Prometheus query from metric catalog.
2. Summary uses `PrometheusAdapter.instantQuery(...)`.
3. Series uses `PrometheusAdapter.rangeQuery(...)`.
4. Parse Prometheus vector / matrix response.
5. If parse succeeds and result has samples, return `OK` / `PROMETHEUS`.
6. If Prometheus endpoint fails, skip remaining Prometheus calls and apply metric-specific fallback rule.
7. If Prometheus query succeeds but this metric has no finite samples, apply metric-specific fallback rule.

Prometheus endpoint failures include:

- adapter `MISCONFIGURED`
- timeout
- unavailable
- authentication / forbidden
- endpoint invalid response

Prometheus failure must not fail the whole API response.

Adapter exception is endpoint-level failure.

Parser failure is metric-local failure.

Metric-local parser failure uses `PROMETHEUS_METRIC_INVALID_RESPONSE` and must not skip remaining Prometheus calls.

Summary `window` is only embedded in fixed PromQL range selectors, such as `rate(...[5m])`.

`PrometheusAdapter.instantQuery(...)` has no timestamp/window parameter.

### 6.4 No Fallback Metrics

`POD_CPU` and `POD_MEMORY`:

- Prometheus success with samples -> `OK` / `PROMETHEUS`
- Prometheus success with no finite samples -> `NO_DATA` / `NO_DATA_YET`, `reasonCode=PROMETHEUS_NO_SAMPLES`
- Prometheus unavailable -> `FAILED` / `COLLECTION_FAILED`, `reasonCode=PROMETHEUS_UNAVAILABLE`
- Prometheus endpoint invalid response -> `FAILED` / `COLLECTION_FAILED`, `reasonCode=PROMETHEUS_ENDPOINT_INVALID_RESPONSE`
- Prometheus metric invalid response -> `FAILED` / `COLLECTION_FAILED`, `reasonCode=PROMETHEUS_METRIC_INVALID_RESPONSE`

### 6.5 Fallback Metrics

`QUERY_QPS` / `ACTIVE_PARTS` / `REPLICA_STATUS` / `MUTATION_MERGE`:

- Prometheus success with samples -> `OK` / `PROMETHEUS`
- Prometheus success with no finite samples -> try system table fallback, initial reason `PROMETHEUS_NO_SAMPLES`
- Prometheus unavailable -> try system table fallback, initial reason `PROMETHEUS_UNAVAILABLE`
- Prometheus endpoint invalid response -> try system table fallback, initial reason `PROMETHEUS_ENDPOINT_INVALID_RESPONSE`
- Prometheus metric invalid response -> try system table fallback, initial reason `PROMETHEUS_METRIC_INVALID_RESPONSE`
- fallback success with samples -> `DEGRADED` / `SYSTEM_TABLE_FALLBACK`
- fallback success with no samples -> `NO_DATA` / `NO_DATA_YET`, `reasonCode=SYSTEM_TABLE_NO_SAMPLES`
- fallback failure -> `FAILED` / `COLLECTION_FAILED`, `reasonCode=SYSTEM_TABLE_COLLECTION_FAILED`

Fallback is per metric family.

Fallback success keeps the initial Prometheus reasonCode unless `PARTIAL_REPLICA_COLLECTION` applies.

### 6.6 No Mixed Curves

Prometheus samples and system table fallback samples must never appear in the same metric family response.

For a metric family:

- either all returned samples are `PROMETHEUS`;
- or all returned samples are `SYSTEM_TABLE_FALLBACK`;
- or no samples are returned.

## 7. Prometheus Query Contract

### 7.1 Query Catalog

Implementation must create a fixed `MonitoringPrometheusQueryCatalog`.

Inputs:

- metric family
- cluster namespace
- cluster name
- cluster id
- window
- range
- step

Rules:

- Query catalog must be deterministic.
- Query catalog must scope every query to the cluster namespace and cluster identity.
- Pod metrics may scope by pod name prefix / regex derived from cluster name.
- Query catalog must not accept raw query text from controller or request parameters.
- Query catalog tests must assert query scoping and fixed range / step mapping.

### 7.2 Parser Contract

Prometheus parser must accept:

- vector result for summary;
- matrix result for series.

Parser must reject:

- `status != "success"`;
- missing `data.result`;
- unsupported result type for current API;
- sample value that is neither a finite decimal string nor Prometheus `NaN` / `+Inf` / `-Inf`.

Sample value rules:

- Prometheus sample value is a JSON string.
- Finite decimal strings are converted to JSON numbers.
- `NaN`, `+Inf`, and `-Inf` are dropped as unusable samples.
- A metric whose samples are all dropped becomes no finite samples.
- Dropped `NaN` / `Inf` samples must not produce `FAILED`.
- Other malformed numeric strings are invalid response.

Parser output:

- metric labels as `Map<String, String>`;
- timestamp converted to `yyyy-MM-dd HH:mm:ss`;
- numeric value as JSON number.

Parser must not return raw Prometheus response.

## 8. System Table Fallback Contract

### 8.1 Credential Boundary

Fallback may read credential metadata and credential Secret.

Rules:

- Read credential only after Prometheus path fails or returns empty for a fallback-capable metric.
- Use the low-level K8s Secret read boundary from diagnosis / credential implementation.
- Do not write `CredentialAuditLog` for monitoring fallback Secret reads.
- Credential must be `ACTIVE`.
- Credential missing, `RESETTING`, `OUT_OF_SYNC`, Secret missing, Secret unreadable -> fallback failure.
- Password stays in memory only.
- Do not log password, Secret data, full JDBC URL, raw SQL containing credential, or raw external exception.

### 8.2 Target Derivation

Reuse existing ClickHouse connection target derivation style from create / diagnosis:

- use configured JDBC URL template;
- use cluster namespace;
- use cluster name;
- use expected ClickHouse replica count;
- use credential username and Secret value.

Rules:

- Try expected replicas until budget is exhausted.
- Each replica must use one fallback snapshot round-trip for all fallback-capable metrics.
- One round-trip means one `ClickHouseSqlExecutor.query(...)` call per replica.
- The SQL may use scalar subqueries or `UNION` to read the allowed system tables in one request text.
- The fallback reader derives `QUERY_QPS` / `ACTIVE_PARTS` / `REPLICA_STATUS` / `MUTATION_MERGE` from the snapshot result.
- If at least one replica returns a usable fallback sample, return `DEGRADED`.
- If some replicas fail and some succeed, include successful samples only and set `reasonCode=PARTIAL_REPLICA_COLLECTION`.
- If all replicas fail, return `FAILED` / `COLLECTION_FAILED`.

### 8.3 Allowed System Tables

Fallback may read only:

- `system.query_log`
- `system.parts`
- `system.replicas`
- `system.mutations`
- `system.merges`

Allowed fallback intents:

| Metric | SQL intent |
| --- | --- |
| `QUERY_QPS` | count finished queries in selected window divided by window seconds |
| `ACTIVE_PARTS` | count active parts |
| `REPLICA_STATUS` | count readonly / session-expired / queued replicas as one abnormal replica total |
| `MUTATION_MERGE` | count unfinished mutations and running merges |

Rules:

- Do not return SQL text in API response or logs.
- Do not persist SQL rows.
- Do not expose raw row dumps.
- Series fallback returns one current point at `endAt`.

## 9. Error Semantics

### 9.1 Reused API Codes

| Condition | Code |
| --- | --- |
| cluster missing / deleted | `-404101` |
| invalid `window` / `range` | `-400001` |
| request format error | `-400002` |
| internal unexpected exception | `-620` |

External Prometheus / ClickHouse / K8s Secret failures are represented per metric and must not become HTTP error responses.

### 9.2 Response Safety

API response must not include:

- raw Prometheus response
- raw ClickHouse row dump
- SQL text
- password
- Secret data
- token
- kubeconfig
- full JDBC URL
- exception stack

## 10. Module Boundary

Expected package placement:

- config: `config.monitoring`
- controller: `controller.MonitoringController`
- DTO: `dto.monitoring`
- service: `service.monitoring`
- Prometheus parser / query catalog: `service.monitoring`
- system table fallback reader: `service.monitoring`

Rules:

- controller calls service only.
- service may call repository and adapters.
- service must not use `RestClient`, `DriverManager`, or fabric8 client directly.
- This phase must not change 02.01 `dto.cluster.ClusterMonitoringResponse` semantics.
- Cluster list / detail `monitoring.status` remains the coarse read-model status.
- Detailed monitoring status lives only in `dto.monitoring`.
- no new production dependency.
- no schema migration.

## 11. Test Requirements

### 11.1 API Contract

Tests must cover:

- summary success response shape。
- series success response shape。
- invalid `window` -> `-400001`。
- invalid `range` -> `-400001`。
- missing cluster -> `-404101`。
- deleted cluster -> `-404101`。
- top-level response wrapper keeps `time` / `tid` / `returnMessage` / `returnCode`。

### 11.2 Source Selection

Tests must cover:

- monitoring disabled returns all `DISABLED` and no external calls。
- non-running cluster returns all `NOT_APPLICABLE` and no external calls。
- Prometheus success returns `OK` / `PROMETHEUS`。
- Prometheus no finite samples for no-fallback metric returns `NO_DATA` / `NO_DATA_YET`。
- Prometheus unavailable / endpoint invalid response / metric invalid response for no-fallback metric returns `FAILED` / `COLLECTION_FAILED`。
- Prometheus unavailable / endpoint invalid response / metric invalid response for fallback metric tries system table fallback。
- fallback success returns `DEGRADED` / `SYSTEM_TABLE_FALLBACK`。
- fallback partial replica success returns `DEGRADED` with `PARTIAL_REPLICA_COLLECTION`。
- fallback all replicas fail returns `FAILED` / `COLLECTION_FAILED`。
- Prometheus samples and system table samples never mix in one metric family。
- reasonCode belongs to the closed §5.4 catalog。
- Prometheus no finite samples uses `PROMETHEUS_NO_SAMPLES`, not `PROMETHEUS_UNAVAILABLE`。
- Prometheus endpoint invalid response uses `PROMETHEUS_ENDPOINT_INVALID_RESPONSE`, not `PROMETHEUS_UNAVAILABLE`。
- Prometheus metric invalid response uses `PROMETHEUS_METRIC_INVALID_RESPONSE`, not `PROMETHEUS_ENDPOINT_INVALID_RESPONSE`。
- exhausted collection budget marks remaining metric as `REQUEST_BUDGET_EXCEEDED` and starts no more external calls。
- endpoint-level Prometheus failure skips remaining Prometheus calls。
- skipped remaining metrics inherit the endpoint failure reason before applying their fallback rule。
- metric-local parser failure does not skip remaining Prometheus calls。
- system table fallback is one `ClickHouseSqlExecutor.query(...)` round-trip per replica and is not `4 metric families * N replicas` fan-out。

### 11.3 Parser / Query Catalog

Tests must cover:

- vector parse。
- matrix parse。
- empty result。
- invalid status。
- invalid value。
- Prometheus string values parse to numbers。
- `NaN` / `+Inf` / `-Inf` samples are dropped without failing the metric。
- query catalog uses fixed metrics only。
- query catalog scopes by namespace and cluster identity。
- range maps to expected `stepSeconds`。
- summary `window` is embedded in PromQL only, not passed as an instant-query timestamp parameter。

### 11.4 Security

Tests must cover:

- credential Secret is not read when Prometheus succeeds。
- credential Secret is not read for no-fallback metrics。
- credential Secret is not read when monitoring disabled。
- credential Secret is not read when cluster not running。
- credential Secret reads do not write `CredentialAuditLog`。
- credential unavailable makes fallback metric `FAILED` without leaking secret details。
- API response does not contain password / Secret data / token / kubeconfig / full JDBC URL / raw SQL。
- external exception message is sanitized before entering metric reason。

### 11.5 Verification

Required gate:

```bash
./mvnw verify
```

Do not add property-based or mutation testing dependencies in this phase.

The source-selection matrix is finite and must be covered by parameterized table tests.

## 12. Acceptance Gates

Implementation is complete only if:

- `GET /monitoring/summary` returns all 6 fixed metric families。
- `GET /monitoring/series` returns all 6 fixed metric families。
- fixed `window` / `range` validation works。
- collection budget prevents starting more external calls after budget exhaustion。
- per-metric fallback works independently。
- Pod CPU / Pod Memory never use system table fallback。
- system table fallback never fabricates historical curves。
- system table fallback is batched by replica, not by metric family times replica。
- no metric response mixes Prometheus and system table samples。
- disabled / non-running clusters do not call external systems。
- no password, Secret data, raw SQL, raw Prometheus body, token, kubeconfig, full JDBC URL, or stack trace appears in API response or logs under tested paths。
- `./mvnw verify` passes。

## 13. Next-phase Handoff

Left for later phases:

- frontend monitoring panel。
- alerting / threshold rules。
- manual refresh UX。
- metric cache / background collector。
- real-cluster PromQL compatibility tuning。
- rolling restart use of monitoring signals。
- scale-up use of monitoring signals。

## 14. Current Conclusion

02.09 只交付监控后端读接口。

本阶段建立固定指标族、固定 range、Prometheus-first、per-metric fallback、source/status 可解释语义。

不新增业务写能力，不新增任务，不新增 DB schema。
