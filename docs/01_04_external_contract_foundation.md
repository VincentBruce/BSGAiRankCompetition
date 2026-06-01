# PHASE 01.04 SPEC - 外部系统契约底座

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_03_persistence_foundation.md`
- Changelog:
  - `v0.1` - 初版草案；定义 Kubernetes、ClickHouse、Prometheus 的薄版 adapter 契约、typed properties、timeout、异常分类与 fake/contract tests。
  - `v0.2` - 补齐 `MISCONFIGURED` 触发点、fallback 边界、外部异常脱敏 cause 规则、Prometheus RestClient 选型与 adapter 测试约束。
  - `v1.0` - 收紧 Prometheus 测试替身为 `MockRestServiceServer`，确认可进入实现。
  - `v1.1` - 验收通过，确认 Phase 01.04 外部系统契约底座已实现。

---

## 0. 目的

Phase 01.04 的目标是建立后端访问外部系统的技术契约底座。

本阶段完成后，后端必须具备：

1. Kubernetes client 技术边界；
2. ClickHouse SQL executor 技术边界；
3. Prometheus HTTP API 技术边界；
4. 三类外部系统的 typed properties；
5. timeout 配置入口；
6. 统一外部异常分类；
7. 不访问真实外部系统的 fake / contract tests。

本阶段不交付任何 MVP 业务行为。

---

## 1. 固定事实

- 后端是唯一外部系统聚合入口。
- 前端不得直接访问 Kubernetes、ClickHouse、Prometheus 或 K8s Secret。
- Kubernetes 访问使用 fabric8 Kubernetes Client。
- ClickHouse 访问使用 ClickHouse JDBC driver。
- Prometheus 访问使用 Spring `RestClient` 调用 Prometheus HTTP API。
- 本版本只管理一个目标 Kubernetes 集群。
- Kubernetes 连接方式由部署配置决定，只支持：
  - in-cluster ServiceAccount；
  - out-of-cluster kubeconfig。
- 本阶段不得在应用启动时连接 Kubernetes、ClickHouse 或 Prometheus。
- 本阶段测试和验收不得访问真实 Kubernetes、ClickHouse 或 Prometheus。
- 生产 adapter 可以封装真实调用能力，但本阶段不得新增任何会调用这些 adapter 的生产路径。
- 本阶段不得新增业务 API。
- 本阶段不得新增 business service、task runner、task orchestrator 或异步线程池。

---

## 2. 范围与非目标

### 2.1 本阶段覆盖

- 新增 fabric8 Kubernetes Client 生产依赖。
- 新增 ClickHouse JDBC driver 生产依赖。
- 不为 Prometheus 新增第三方 HTTP client；使用 Spring `RestClient`。
- `client` package 下新增外部系统契约与实现骨架。
- typed properties：
  - Kubernetes；
  - ClickHouse；
  - Prometheus。
- 外部系统枚举。
- 外部异常类型枚举。
- 外部异常对象。
- 外部异常 sanitizer。
- timeout / unavailable / auth / forbidden / not found / conflict / invalid response / misconfigured / unknown 的分类。
- adapter contract tests。
- fake external clients / test fixtures。

### 2.2 本阶段不覆盖

- UnitSet / Unit / Secret / Pod / PVC / Service / Event 的创建、读取、更新、删除。
- PodMonitor 探测或创建。
- K8s 标签查询。
- K8s 残留资源发现。
- ClickHouse 账号创建、密码变更或认证生效。
- 在测试、启动路径或新增生产调用方中执行真实 ClickHouse SQL。
- 业务 SQL 模板。
- PromQL 模板。
- Prometheus 指标查询业务语义。
- 健康诊断。
- 监控聚合。
- 集群创建、删除、扩容、重启、凭据重置。
- task 编排。
- REST endpoint。
- 数据库 migration。

---

## 3. 依赖策略

实现阶段新增依赖前必须按 `AGENTS.md` 核对官方最新 stable 版本。

允许新增：

- `io.fabric8:kubernetes-client`;
- `com.clickhouse:clickhouse-jdbc`。

不得新增：

- Prometheus 专用第三方 client；
- 新 HTTP client 框架；
- resilience / retry 框架；
- service mesh / tracing SDK；
- Kubernetes mock server 依赖，包括 test scope。

依赖规则：

- Prometheus HTTP 访问固定使用同步 `RestClient`。
- Prometheus 测试使用 `MockRestServiceServer`。
- 新代码不得使用 `RestTemplate`。
- 新代码不得使用响应式 `WebClient`。
- 实现阶段必须核对当前 ClickHouse JDBC 官方 stable 版本的打包形态；如该版本需要 classifier 或官方 runtime companion artifact，按官方说明显式配置，且不得引入非官方驱动或非必要模块。
- 若实现阶段证明 `RestClient` 不能满足 connect/read timeout 或测试替身要求，必须先回到 spec 讨论，不得直接加依赖。

---

## 4. Package 边界

生产代码只能使用既有后端 package：

```text
com.bsgai.clickhouseops.client
com.bsgai.clickhouseops.config
```

规则：

- 外部系统契约与 adapter 实现放 `client`。
- `ExternalSystem`、`ExternalErrorType`、`ExternalSystemException`、exception mapper、sanitizer 放 `client`。
- typed properties 放 `config`。
- 不新增 controller。
- 不新增业务 service。
- 不新增 repository。
- 不新增 task package 实现。
- 不新增 `@ExceptionHandler`。

未来业务代码不得直接注入 fabric8 `KubernetesClient`、ClickHouse JDBC connection / datasource 或 Spring HTTP client；必须经本阶段定义的 adapter 契约访问外部系统。

---

## 5. Typed Properties

所有外部系统配置必须以 typed properties 绑定。

配置 prefix 固定为：

```text
clickhouse-ops.external
```

本阶段新增配置统一使用 `clickhouse-ops.*` 项目根前缀。既有 `api.error` 配置不在本阶段迁移或扩展。

### 5.1 Kubernetes

配置路径：

```text
clickhouse-ops.external.kubernetes
```

字段：

| Field | Rule |
| --- | --- |
| `mode` | enum: `IN_CLUSTER` / `KUBECONFIG` |
| `kubeconfigPath` | nullable；`mode=KUBECONFIG` 时必填 |
| `defaultNamespace` | not blank |
| `connectTimeout` | positive duration |
| `requestTimeout` | positive duration |

规则：

- `mode=IN_CLUSTER` 时不得要求本机存在 kubeconfig。
- `mode=KUBECONFIG` 时不得把 kubeconfig 内容写入日志、异常或测试快照。
- 本阶段不做启动连通性检查。

### 5.2 ClickHouse

配置路径：

```text
clickhouse-ops.external.clickhouse
```

字段：

| Field | Rule |
| --- | --- |
| `connectTimeout` | positive duration |
| `socketTimeout` | positive duration |
| `queryTimeout` | positive duration |

规则：

- 本阶段不配置具体集群 JDBC URL。
- 后续业务 phase 按集群运行态生成 JDBC 连接信息。
- 本阶段不得提交用户名、密码、JDBC URL 示例中的真实连接信息。

### 5.3 Prometheus

配置路径：

```text
clickhouse-ops.external.prometheus
```

字段：

| Field | Rule |
| --- | --- |
| `baseUrl` | nullable URL |
| `connectTimeout` | positive duration |
| `readTimeout` | positive duration |

规则：

- `baseUrl` 为空时表示 Prometheus 未配置。
- Prometheus 未配置不得阻止应用启动。
- 本阶段不得写任何 PromQL。

---

## 6. 外部异常契约

### 6.1 ExternalSystem

必须定义：

- `KUBERNETES`;
- `CLICKHOUSE`;
- `PROMETHEUS`.

### 6.2 ExternalErrorType

必须定义：

- `TIMEOUT`;
- `UNAVAILABLE`;
- `AUTHENTICATION_FAILED`;
- `FORBIDDEN`;
- `NOT_FOUND`;
- `CONFLICT`;
- `INVALID_RESPONSE`;
- `MISCONFIGURED`;
- `UNKNOWN`.

### 6.3 ExternalSystemException

异常必须包含：

| Field | Rule |
| --- | --- |
| `system` | `ExternalSystem` |
| `type` | `ExternalErrorType` |
| `message` | sanitized, human-readable technical message |
| `cause` | nullable |

异常 message 不得包含：

- password；
- token；
- secret；
- apikey；
- kubeconfig 内容；
- JDBC URL 中的 user info；
- request body 原文；
- SQL 原文；
- stack trace。

原始外部异常不得作为 `ExternalSystemException` 的 cause 保留。mapper 只能使用原始异常做分类和生成脱敏 message；`ExternalSystemException.cause` 必须为 `null`，或为另一个已脱敏的 `ExternalSystemException`。本阶段不新增专用 `@ExceptionHandler`，避免既有 `-620` 日志路径输出原始外部 cause 栈。

本阶段不新增业务错误码。未被业务层捕获的外部异常仍按既有全局异常规则返回 `-620`。

### 6.4 MISCONFIGURED

`MISCONFIGURED` 只用于 adapter 被调用但无法构造有效外部请求的场景。

必须映射为 `MISCONFIGURED`：

- Kubernetes `mode=KUBECONFIG` 且 kubeconfig path 不存在、不可读或无法解析；
- Prometheus `baseUrl` 为空时调用 Prometheus adapter；
- ClickHouse SQL executor 被调用但缺少后续业务 phase 传入的连接目标；
- adapter 必需配置缺失或格式无效。

配置缺失不得在本阶段触发启动失败，除非该配置已在 §5 明确标记为当前模式必填。

### 6.5 Fallback 边界

本阶段 adapter 不定义操作级 fallback，因为本阶段没有业务操作。

当前唯一降级行为：

- Prometheus `baseUrl` 为空不阻止应用启动；
- Prometheus adapter 被调用时返回 `MISCONFIGURED`。

ClickHouse 系统表兜底、监控按指标降级、K8s 残留查询降级等业务 fallback 由后续业务 phase 定义。

---

## 7. Kubernetes 契约

### 7.1 生产边界

必须提供：

- Kubernetes typed properties；
- Kubernetes client factory / provider；
- Kubernetes exception mapper；
- Kubernetes adapter interface。

本阶段 adapter interface 只允许定义技术入口，不允许定义业务资源方法。

允许：

- client lazy creation；
- close / lifecycle boundary；
- exception classification helper。

不得定义：

- create UnitSet；
- update UnitSet replicas；
- delete UnitSet；
- delete Pod；
- read Secret；
- write Secret；
- list Pod / PVC / Service / Event；
- PodMonitor CRD 探测；
- label selector 业务查询。

### 7.2 异常映射

至少覆盖：

- fabric8 timeout / request timeout → `TIMEOUT`;
- connection refused / DNS / network unavailable → `UNAVAILABLE`;
- authentication failure → `AUTHENTICATION_FAILED`;
- HTTP 403 → `FORBIDDEN`;
- HTTP 404 → `NOT_FOUND`;
- HTTP 409 → `CONFLICT`;
- kubeconfig path 不存在、不可读或无法解析 → `MISCONFIGURED`;
- unclassified fabric8 exception → `UNKNOWN`.

---

## 8. ClickHouse 契约

### 8.1 生产边界

必须提供：

- ClickHouse typed properties；
- ClickHouse JDBC settings builder；
- ClickHouse SQL executor interface；
- ClickHouse exception mapper。

SQL executor interface 只能定义通用执行入口，不得携带业务 SQL。

允许：

- query / update 方法签名；
- query timeout 参数传递；
- row result 的通用数据结构；
- fake executor。

不得定义：

- 创建账号 SQL；
- 修改密码 SQL；
- system table 诊断 SQL；
- 临时验证表 SQL；
- 业务 PromQL / SQL 常量；
- 真实 ClickHouse 连接测试。

### 8.2 异常映射

至少覆盖：

- JDBC timeout / query timeout → `TIMEOUT`;
- connection refused / host unavailable → `UNAVAILABLE`;
- authentication failure → `AUTHENTICATION_FAILED`;
- permission denied → `FORBIDDEN`;
- invalid result / malformed response → `INVALID_RESPONSE`;
- 缺少连接目标或连接目标格式无效 → `MISCONFIGURED`;
- unclassified SQL exception → `UNKNOWN`.

SQL 原文不得进入异常 message。

---

## 9. Prometheus 契约

### 9.1 生产边界

必须提供：

- Prometheus typed properties；
- Prometheus HTTP client wrapper；
- Prometheus exception mapper；
- Prometheus response parser boundary。

本阶段只允许定义 Prometheus HTTP API 的通用请求 / 响应结构。

允许：

- instant query endpoint 的通用方法签名；
- range query endpoint 的通用方法签名；
- HTTP timeout 设置；
- `RestClient` + `MockRestServiceServer` 测试。

不得定义：

- 具体 PromQL；
- 具体监控指标；
- 降级到 ClickHouse 系统表；
- 指标聚合规则；
- 页面展示状态。

### 9.2 异常映射

至少覆盖：

- HTTP timeout → `TIMEOUT`;
- connection refused / DNS / network unavailable → `UNAVAILABLE`;
- HTTP 401 → `AUTHENTICATION_FAILED`;
- HTTP 403 → `FORBIDDEN`;
- HTTP 404 → `NOT_FOUND`;
- HTTP 409 → `CONFLICT`;
- non-2xx unexpected response → `INVALID_RESPONSE`;
- JSON parse failure → `INVALID_RESPONSE`;
- `baseUrl` 为空时调用 adapter → `MISCONFIGURED`;
- unclassified HTTP client exception → `UNKNOWN`.

Prometheus request URL 中的敏感 query 参数不得进入异常 message。

---

## 10. 测试要求

### 10.1 测试方式

本阶段测试必须：

- 不访问真实 Kubernetes；
- 不访问真实 ClickHouse；
- 不访问真实 Prometheus；
- 不要求 kubeconfig；
- 不要求 ClickHouse 服务；
- 不要求 Prometheus 服务；
- 使用 fake / mock / test fixture 验证契约；
- 纳入 `./mvnw verify`。

### 10.2 必测项

Typed properties：

- Kubernetes `mode=KUBECONFIG` 且 `kubeconfigPath` 为空时校验失败；
- Kubernetes `mode=IN_CLUSTER` 时不要求 kubeconfig；
- timeout 必须为正数；
- Prometheus `baseUrl` 为空时应用可启动。

External exception：

- 每个 `ExternalSystem` 可构造异常；
- 每个 `ExternalErrorType` 可被表达；
- sanitizer 移除 password / token / secret / apikey / kubeconfig / SQL / stack trace。
- `ExternalSystemException` 不保留原始外部异常 cause。

Kubernetes：

- timeout 映射为 `TIMEOUT`;
- 403 映射为 `FORBIDDEN`;
- 404 映射为 `NOT_FOUND`;
- 409 映射为 `CONFLICT`;
- kubeconfig path 不存在、不可读或无法解析映射为 `MISCONFIGURED`;
- unknown 映射为 `UNKNOWN`;
- 测试不创建真实 fabric8 network call。
- Kubernetes exception mapper 测试直接构造 fabric8 异常，不引入 Kubernetes mock server。

ClickHouse：

- query timeout 映射为 `TIMEOUT`;
- auth failure 映射为 `AUTHENTICATION_FAILED`;
- permission denied 映射为 `FORBIDDEN`;
- malformed result 映射为 `INVALID_RESPONSE`;
- 缺少连接目标或连接目标格式无效映射为 `MISCONFIGURED`;
- SQL 原文不出现在异常 message。

Prometheus：

- HTTP timeout 映射为 `TIMEOUT`;
- 401 / 403 / 404 / 409 映射到对应类型；
- non-2xx unexpected response 映射为 `INVALID_RESPONSE`;
- JSON parse failure 映射为 `INVALID_RESPONSE`;
- `baseUrl` 为空时调用 adapter 映射为 `MISCONFIGURED`;
- Prometheus HTTP 测试使用 `MockRestServiceServer`；
- 测试不依赖真实 Prometheus。

Dependency boundary：

- 生产代码不得直接在 controller / service / task / repository 中注入底层外部 client。
- 底层外部 client 只能被 `client` package 内部 adapter 使用。

---

## 11. 验收

实现完成后必须通过：

```bash
./mvnw verify
bun run typecheck
bun run lint
bun run test
bun run build
```

验收时还必须确认：

- 未新增业务 REST endpoint；
- 未新增 business service；
- 未新增 task runner / task orchestrator；
- 未新增 database migration；
- 测试、启动路径和本阶段新增生产路径未访问真实 Kubernetes / ClickHouse / Prometheus；
- 未写 UnitSet / Secret / Pod / PVC / Service / Event 业务方法；
- 未写 ClickHouse 业务 SQL；
- 未写 PromQL；
- 异常 message 不包含敏感信息；
- staged diff 不包含真实 kubeconfig、token、password、secret、apikey、JDBC URL 凭据。

---

## 12. 下一阶段交接

下一阶段可以在本阶段基础上进入：

- task foundation；
- K8s CRD / UnitSet 语义核对；
- 集群创建最小后端闭环。

进入业务 phase 前，必须继续保持所有外部访问经本阶段 adapter 契约进入。

---

## 13. 当前结论

Phase 01.04 只交付外部系统契约底座。

本阶段建立 Kubernetes、ClickHouse、Prometheus 的访问边界、配置、timeout 和异常分类。

本阶段不执行任何真实业务动作；测试、启动路径和本阶段新增生产路径不访问真实外部系统；本阶段不新增业务 API。
