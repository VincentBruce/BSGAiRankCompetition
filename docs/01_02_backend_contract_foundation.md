# PHASE 01.02 SPEC - 后端契约底座

- Version: `v1.0`
- Status: `implemented`
- Depends on:
  - `docs/01_01_architecture_foundation.md`
- Changelog:
  - `v0.1` - 初版草案；定义 REST 响应包装、通用错误、参数校验、tid、请求日志、OpenAPI 与后端契约测试。
  - `v0.2` - 收紧 `-620` 编码规则措辞、`time` 钉死 `Asia/Shanghai`、OpenAPI 锁定 springdoc 3.0.x（Boot 4 GA 线）。
  - `v0.3` - 按奥卡姆剃刀收敛：移除本阶段无用途的主动应用异常实体、明确响应 4 字段恒在场、test-only fixture 适用范围扩到全部契约测试。
  - `v0.4` - 收紧 §9-13 契约测试：显式断言 `returnMessage` 为 `null` 时键仍在场，避免序列化省略空过测试。
  - `v0.5` - 明确 test-only fixture 不替代生产探针测试，收紧 400 错误归类与 OpenAPI 固定入口，确认可进入实现。
  - `v1.0` - 验收通过，确认 Phase 01.02 后端契约底座已实现。

---

## 0. 目的

Phase 01.02 的目标是建立后端 REST 契约底座。

本阶段完成后，后端必须具备：

1. 统一响应包装；
2. 统一通用错误码与异常映射；
3. Bean Validation 参数校验入口；
4. 贯穿请求、响应与日志的 `tid`；
5. 极小 API 探针；
6. OpenAPI 基础入口；
7. 后端契约测试。

本阶段不交付任何 MVP 业务行为。

---

## 1. 固定事实

- API 不引入 URL 版本号。
- 生产 API 路径统一以 `/api` 开头。
- 本阶段唯一生产 API 是 `GET /api/system/health`。
- 所有 controller 成功响应必须显式返回统一响应包装。
- 所有通用异常响应必须通过全局异常处理返回统一响应包装。
- HTTP status 按语义返回；前端业务判断以响应体内 `returnCode` / `returnMessage` 为准。
- `returnCode` 类型是 string。
- `returnCode = "0"` 表示成功。
- 任何错误 `returnCode` 都必须以 `-` 开头。
- 通用错误码不使用服务号前缀。
- 本阶段不定义业务错误码。
- `tid` 服务号固定为 `999`。
- `tid` 格式固定为 `tid-999-` + 32 位小写 hex。
- `tid` 请求头名固定为 `X-Tid`。
- 日志 MDC key 固定为 `tid`。
- 不新增日志专用外部依赖。
- `returnMessage` 是 JSON 原生泛型值，不得被序列化为 JSON string。

---

## 2. 范围与非目标

### 2.1 本阶段覆盖

- `ApiResponse<T>` 响应包装。
- 响应时间格式化。
- 通用错误码枚举。
- 通用错误消息解析。
- 全局异常处理。
- Bean Validation 基础能力。
- `tid` 过滤器。
- 请求日志。
- `GET /api/system/health`。
- OpenAPI 基础配置。
- controller 契约测试。
- 异常映射契约测试。
- `returnMessage` JSON 类型保真测试。

### 2.2 本阶段不覆盖

- API URL 版本号。
- MVP 业务接口。
- 业务错误码。
- 业务 payload 语义解析。
- Cluster、Task、Credential、Audit、Diagnosis、Monitoring 相关 DTO。
- MySQL。
- Flyway。
- Kubernetes client。
- ClickHouse JDBC。
- Prometheus client。
- 认证、授权、登录态。
- 前端页面改造。
- CORS 策略。
- 分布式 trace 系统。

---

## 3. 响应契约

### 3.1 顶层结构

所有 API 响应体顶层必须且只能包含以下 4 个字段（4 个字段恒在场，`returnMessage` 即使为 `null` 也保留键）：

```json
{
  "time": "2026-06-01 10:30:00",
  "tid": "tid-999-4f2d8c8e9a1341d58b7b4a65dfd5d120",
  "returnMessage": {},
  "returnCode": "0"
}
```

字段定义：

| Field | Type | Rule |
| --- | --- | --- |
| `time` | string | 服务端生成时间，时区固定为 `Asia/Shanghai`（UTC+8），格式固定为 `yyyy-MM-dd HH:mm:ss`（不带时区后缀） |
| `tid` | string | 本次请求最终采用的 tid |
| `returnMessage` | generic JSON value | 成功数据或错误详情 |
| `returnCode` | string | 成功为 `"0"`，错误为通用错误码或后续业务错误码 |

### 3.2 returnMessage

`returnMessage` 必须保持 JSON 原生类型，不得整体转为字符串。

允许类型：

- object；
- array；
- string；
- number；
- boolean；
- null。

本阶段只验证 JSON 类型保真，不定义业务 payload。

后续业务 phase 必须为各自 API 定义 `returnMessage` 的具体 DTO、list DTO 或 error DTO。

### 3.3 成功响应

成功响应：

- HTTP status：`2xx`；
- `returnCode`：`"0"`；
- `returnMessage`：当前接口定义的具体 payload。

`GET /api/system/health` 成功响应：

```json
{
  "time": "2026-06-01 10:30:00",
  "tid": "tid-999-4f2d8c8e9a1341d58b7b4a65dfd5d120",
  "returnMessage": {
    "status": "UP",
    "service": "clickhouse-ops-backend"
  },
  "returnCode": "0"
}
```

该接口只证明 API 层可用，不检查 MySQL、Kubernetes、ClickHouse 或 Prometheus。

---

## 4. 通用错误契约

### 4.1 错误码

本阶段只定义通用错误码：

| HTTP status | returnCode | Message |
| --- | --- | --- |
| `400` | `-400001` | 参数校验错误 |
| `400` | `-400002` | 请求格式错误 |
| `404` | `-404001` | 接口不存在 |
| `405` | `-405001` | 请求方法不支持 |
| `415` | `-415001` | 媒体类型不支持 |
| `500` | `-620` | Java 内部系统异常 |

规则：

- 通用 HTTP / 框架类错误码按 HTTP status 大类编码，并以 `-` 开头。
- Java 内部系统异常固定为 `-620`，作为后端异常的排查标识；该码不参与上述 HTTP status 大类编码规则，是一条独立约定。
- 通用错误码不得使用服务号。
- 后续任何业务错误码也必须以 `-` 开头。
- 业务错误码不在本阶段定义。
- 代码中不得散落硬编码错误码字符串。
- 错误码必须由 enum 或同等强类型结构统一维护。
- 错误消息可由配置覆盖；配置缺失时必须使用代码内 fallback message。

### 4.2 错误响应

错误响应 body 仍使用统一包装。

参数校验错误示例：

```json
{
  "time": "2026-06-01 10:30:00",
  "tid": "tid-999-4f2d8c8e9a1341d58b7b4a65dfd5d120",
  "returnMessage": {
    "message": "参数校验错误",
    "fields": [
      {
        "field": "clusterName",
        "message": "不能为空"
      }
    ]
  },
  "returnCode": "-400001"
}
```

通用错误示例：

```json
{
  "time": "2026-06-01 10:30:00",
  "tid": "tid-999-4f2d8c8e9a1341d58b7b4a65dfd5d120",
  "returnMessage": {
    "message": "Java 内部系统异常"
  },
  "returnCode": "-620"
}
```

错误响应不得包含：

- Java exception class name；
- stack trace；
- package name；
- SQL；
- kubeconfig；
- password、token、secret、apikey；
- request body 原文。

### 4.3 异常映射

全局异常处理必须覆盖：

- Bean Validation 失败；
- 缺失必填 query / header 参数；
- JSON body 解析失败；
- query / path 参数类型不匹配；
- header 参数类型不匹配；
- endpoint 不存在；
- HTTP method 不支持；
- media type 不支持；
- 未预期异常。

缺失必填 query / header 参数、Bean Validation 失败统一映射为 `-400001`。

JSON body 解析失败、query / path / header 参数类型不匹配统一映射为 `-400002`。

未预期异常：

- HTTP status：`500`；
- `returnCode`：`-620`；
- `returnMessage.message`：`Java 内部系统异常`；
- 日志记录异常详情；
- 响应体不暴露异常详情。
- `Exception`、`RuntimeException` 与未分类 Java 异常必须统一映射为 `-620`。
- 未预期异常不得把原始 exception message 返回给前端。

---

## 5. 参数校验契约

本阶段引入 Bean Validation。

允许使用：

- `@Valid`；
- `@Validated`；
- `@NotNull`；
- `@NotBlank`；
- `@Size`；
- `@Min`；
- `@Max`；
- `@Pattern`。

本阶段不使用：

- validation groups；
- 自定义 validation annotation；
- 业务唯一性校验；
- 数据库依赖校验；
- 外部系统依赖校验。

生产代码不得为了测试而新增无业务价值 endpoint。

除 `GET /api/system/health` 本身的契约测试外，任何为触发特定边界行为而需要额外 endpoint 的契约测试（参数校验、异常映射、未预期异常等）必须使用 test-only controller fixture，不得改动生产 endpoint。

---

## 6. tid 与请求日志

### 6.1 tid 来源

每次请求按以下规则确定 `tid`：

1. 读取请求头 `X-Tid`；
2. 如果值匹配 `^tid-999-[0-9a-f]{32}$`，沿用；
3. 否则生成新 `tid`；
4. 最终 `tid` 写入响应头 `X-Tid`；
5. 最终 `tid` 写入响应体 `tid`；
6. 最终 `tid` 写入 MDC key `tid`；
7. 请求结束后必须清理 MDC。

### 6.2 请求日志

必须记录一条请求完成日志。

日志至少包含：

- `tid`；
- HTTP method；
- request path；
- HTTP status；
- duration milliseconds。

请求日志不得记录：

- password；
- token；
- secret；
- apikey；
- authorization header；
- cookie；
- request body；
- response body。

---

## 7. OpenAPI

本阶段引入 OpenAPI。

规则：

- 使用 springdoc-openapi `3.0.x`（Spring Boot 4 GA 线，对应 Spring Framework 7）的官方 stable starter `springdoc-openapi-starter-webmvc-ui`；该线为正式 GA，非 milestone / rc / beta。
- 实现阶段引入依赖前，必须按 `AGENTS.md` 上 Maven Central 核对匹配当前 Spring Boot 补丁版的最新 stable `3.0.x` 补丁号（springdoc 补丁号与 Boot 补丁号不强绑定）。
- OpenAPI JSON 入口固定为 `/v3/api-docs`，且必须可访问。
- Swagger UI 入口固定为 `/swagger-ui/index.html`，且必须可访问。
- OpenAPI title：`ClickHouse Operations Control Plane API`。
- OpenAPI version：`0.1.0`。
- OpenAPI 只要求覆盖 `GET /api/system/health`。
- 不提前定义 MVP 业务 API。

---

## 8. 模块落点

允许新增的后端落点：

```text
backend/src/main/java/com/bsgai/clickhouseops/
  controller/
  dto/
  exception/
  common/
  config/
```

建议职责：

| Package | Responsibility |
| --- | --- |
| `controller` | `SystemController` |
| `dto` | health payload、error payload、validation field payload |
| `exception` | error code、global exception handler |
| `common` | response wrapper、tid helper、request filter |
| `config` | OpenAPI config、error message config |

本阶段不得在 `client`、`repository`、`service`、`task` 中添加业务实现。

---

## 9. 测试要求

后端必须保留或新增：

- `@SpringBootTest` context smoke test；
- `@WebMvcTest` controller contract tests；
- exception handler contract tests；
- validation error contract tests；
- `tid` generation / propagation tests；
- `returnMessage` JSON 类型保真测试；
- OpenAPI endpoint availability test。

必须覆盖：

1. `GET /api/system/health` 返回统一包装；
2. 无 `X-Tid` 时生成合法 `tid`；
3. 合法 `X-Tid` 被沿用；
4. 非法 `X-Tid` 被替换；
5. response header `X-Tid` 与 body `tid` 一致；
6. Bean Validation 失败返回 HTTP `400` + `-400001`；
7. 缺失必填 query / header 参数返回 HTTP `400` + `-400001`；
8. JSON 解析失败返回 HTTP `400` + `-400002`；
9. query / path / header 参数类型不匹配返回 HTTP `400` + `-400002`；
10. endpoint 不存在返回 HTTP `404` + `-404001`；
11. method 不支持返回 HTTP `405` + `-405001`；
12. media type 不支持返回 HTTP `415` + `-415001`；
13. 未预期异常返回 HTTP `500` + `-620`；
14. 错误响应不包含 stack trace；
15. object、array、string、number、boolean、null 类型的 `returnMessage` 不被字符串化；且 `returnMessage` 为 `null` 时该键仍在场（序列化为 JSON `null`，不得被省略），成功与错误响应的 4 个顶层字段均恒在场；
16. OpenAPI JSON 包含 `/api/system/health`。

测试不得依赖：

- MySQL；
- Kubernetes；
- ClickHouse；
- Prometheus；
- Docker；
- kubeconfig；
- live backend services。

---

## 10. 验收标准

Phase 01.02 只有在以下条件全部满足时才算完成：

1. `GET /api/system/health` 可用；
2. 所有 API 成功响应使用统一包装；
3. 通用异常响应使用统一包装；
4. `tid` 规则可测试；
5. 请求日志不记录敏感内容；
6. Bean Validation 已接入；
7. OpenAPI 已接入；
8. 契约测试覆盖 §9；
9. 未新增业务行为；
10. 未新增数据库、Kubernetes、ClickHouse、Prometheus 运行时依赖。

---

## 11. 验证方式

必须从仓库根目录执行：

```bash
./mvnw verify
bun run typecheck
bun run lint
bun run test
bun run build
git diff --check
```

提交和 push 前，至少按 `AGENTS.md` 搜索：

```text
password
secret
token
apikey
api_key
kubeconfig
BEGIN PRIVATE KEY
```

---

## 12. 当前结论

Phase 01.02 只建立后端 REST 契约底座。

下一阶段可以在该契约之上继续建设持久化底座、任务底座或具体业务能力。
