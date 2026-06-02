# PHASE 01.06 SPEC - 后端 Java Package 目录整理

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - `docs/01_05_phase01_code_review.md`
- Changelog:
  - `v0.1` (2026-06-02, draft): 初版草案；定义后端 Java package 目录整理范围、目标布局、移动规则、测试同步与验收门禁。
  - `v0.2` (2026-06-02, draft): 修复跨子包包内可见性导致的编译阻断——显式声明放宽 `ExternalExceptionClassifier` / `JdbcJson` / `JdbcValues` / `RepositorySensitiveDataGuard` 为 `public`；明确扁平包 package-info 处置与新子包不强制新增 package-info；§5 测试归位按文件名列举；补充 `@EnableConfigurationProperties` 与边界测试的 import/路径同步说明。
  - `v0.3` (2026-06-02, draft): 补修测试侧编译阻断——`MySqlContainerSupport` 移出后被跨包子类继承，§4.7 增列其放宽为 `public abstract class`；§4.7 可见性放宽点名到方法级，避免实现 agent 漏改；§7 人工核查口径同步。
  - `v1.0` (2026-06-02, confirmed): 修正结论旧措辞，确认 package 整理边界、可见性放宽清单、测试归位规则与验收门禁可执行，进入实现。
  - `v1.1` (2026-06-02, implemented): 完成后端生产与测试 Java package 目录整理；同步 package/import、§4.7 可见性放宽、扁平包 package-info 删除与边界测试归位，确认 targeted check 与完整门禁通过。

---

## 1. Purpose

Phase 01.06 只整理后端 Java package 结构。

目标：

- 拆开已平铺的 `client` / `model` / `repository` / `common` / `config`；
- 让生产代码与测试代码按职责归位；
- 不改变任何可观察行为。

---

## 2. Scope / Non-goals

### 2.1 Scope

- 移动 Java 源文件到目标 package。
- 更新 `package` 声明和 import。
- 为支持拆包，放宽 §4.7 列出的少数包内可见类型的可见性（仅放宽，不收窄、不改类名）。
- 同步整理测试 package。
- 更新或新增必要的 package boundary test，并同步其中按包名/路径做的静态扫描断言。
- 移动、删除或新增必要的 `package-info.java`（处置规则见 §4.6）。

### 2.2 Non-goals

- 不新增 REST API。
- 不修改 API response contract。
- 不修改 DB migration。
- 不修改 repository SQL 语义。
- 不修改外部系统访问语义。
- 不新增业务 service、task runner、K8s 业务方法、ClickHouse SQL、PromQL。
- 不新增生产依赖。
- 不新增测试依赖，除非先说明理由和替代方案。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/`。
- 不重命名类。
- 不做功能性重构。

---

## 3. Target Package Layout

### 3.1 Production

```text
com.bsgai.clickhouseops
├── ClickHouseOpsApplication
├── client
│   ├── common
│   ├── kubernetes
│   ├── clickhouse
│   └── prometheus
├── common
│   ├── response
│   └── tid
├── config
│   ├── api
│   ├── external
│   └── openapi
├── controller
├── dto
├── exception
├── model
│   ├── cluster
│   ├── resource
│   └── task
├── repository
│   ├── cluster
│   ├── resource
│   ├── task
│   └── support
├── service
└── task
```

### 3.2 Test

```text
com.bsgai.clickhouseops
├── ClickHouseOpsApplicationTests
├── api
├── client
│   ├── common
│   ├── kubernetes
│   ├── clickhouse
│   └── prometheus
├── config
│   └── external
├── repository
└── support
```

---

## 4. File Move Rules

### 4.1 `client`

Move:

- `ExternalErrorType` -> `client.common`
- `ExternalExceptionClassifier` -> `client.common`
- `ExternalExceptionSanitizer` -> `client.common`
- `ExternalSystem` -> `client.common`
- `ExternalSystemException` -> `client.common`
- `KubernetesAdapter` -> `client.kubernetes`
- `Fabric8KubernetesAdapter` -> `client.kubernetes`
- `KubernetesExceptionMapper` -> `client.kubernetes`
- `ClickHouseConnectionTarget` -> `client.clickhouse`
- `ClickHouseExceptionMapper` -> `client.clickhouse`
- `ClickHouseInvalidResponseException` -> `client.clickhouse`
- `ClickHouseJdbcSettingsBuilder` -> `client.clickhouse`
- `ClickHouseJdbcSqlExecutor` -> `client.clickhouse`
- `ClickHouseRow` -> `client.clickhouse`
- `ClickHouseSqlExecutor` -> `client.clickhouse`
- `PrometheusAdapter` -> `client.prometheus`
- `PrometheusExceptionMapper` -> `client.prometheus`
- `PrometheusQueryResponse` -> `client.prometheus`
- `PrometheusRestClientAdapter` -> `client.prometheus`

`ExternalExceptionClassifier` 当前是包内可见 `final class`、其 `static` 方法也全为包内可见，但三个 mapper 拆分后分处 `client.kubernetes` / `client.clickhouse` / `client.prometheus`，仍需调用它。按 §4.7 将该类及其被跨包调用的 `static` 方法放宽为 `public`。

### 4.2 `model`

Move:

- `Cluster` -> `model.cluster`
- `ClusterLifecyclePhase` -> `model.cluster`
- `ClusterResource` -> `model.resource`
- `ClusterResourceComponent` -> `model.resource`
- `OperationTask` -> `model.task`
- `OperationTaskStatus` -> `model.task`
- `OperationTaskStep` -> `model.task`
- `OperationTaskStepStatus` -> `model.task`
- `OperationTaskType` -> `model.task`

### 4.3 `repository`

Move:

- `ClusterRepository` -> `repository.cluster`
- `ClusterResourceRepository` -> `repository.resource`
- `OperationTaskRepository` -> `repository.task`
- `OperationTaskStepRepository` -> `repository.task`
- `JdbcJson` -> `repository.support`
- `JdbcValues` -> `repository.support`
- `RepositoryIntegrityException` -> `repository.support`
- `RepositorySensitiveDataGuard` -> `repository.support`

`JdbcJson` / `JdbcValues` / `RepositorySensitiveDataGuard` 当前为包内可见，被 `ClusterRepository` / `ClusterResourceRepository` / `OperationTaskRepository` / `OperationTaskStepRepository` 使用；这些 repository 拆分后分处 `repository.cluster` / `repository.resource` / `repository.task`，与 `repository.support` 不再同包。按 §4.7 将这三个类及其被跨包调用的成员放宽为 `public`。`RepositoryIntegrityException` 已是 `public`，无需改动。

### 4.4 `common`

Move:

- `ApiResponse` -> `common.response`
- `ResponseTime` -> `common.response`
- `Tid` -> `common.tid`
- `TidFilter` -> `common.tid`

### 4.5 `config`

Move:

- `ApiContractConfiguration` -> `config.api`
- `ApiErrorMessageProperties` -> `config.api`
- `OpenApiConfig` -> `config.openapi`
- `ExternalClientConfiguration` -> `config.external`
- `KubernetesExternalProperties` -> `config.external`
- `ClickHouseExternalProperties` -> `config.external`
- `PrometheusExternalProperties` -> `config.external`

`ApiContractConfiguration` 的 `@EnableConfigurationProperties` 以 `*.class` 引用了上述三个外部 properties 类。移动后 `ApiContractConfiguration` 留在 `config.api`，仅需更新这些 import（`config.api` 依赖 `config.external`，§6 未禁止）；`@ConfigurationProperties` 的 prefix 与注册行为不变。

### 4.6 Keep Unchanged 与 package-info 处置

Keep these packages unchanged in this phase:

- `controller`
- `dto`
- `exception`
- `service`
- `task`

`service` and `task` may remain package-info-only placeholders。

package-info 处置规则：

- `client` / `common` / `config` / `model` / `repository` 五个扁平包在拆空后，其 `package-info.java` 当前仅为裸 package 声明、无任何包级注解（已确认不含 `@NonNullApi` 之类），不再有价值，删除即可。
- 新子包默认不新增 `package-info.java`；仅当确有包级注解或文档需要承载时才新增。
- `controller` / `dto` / `exception` / `service` / `task` 的现有 `package-info.java` 原样保留。

### 4.7 Visibility Widening（为支持拆包）

下列类型因拆分后被跨子包复用，将可见性由包内可见放宽为 `public`。类与被跨包调用的成员都需放宽，点名到方法级如下：

生产代码（按 §4.1 / §4.3）：

- `ExternalExceptionClassifier` -> `public final class`；方法 `isTimeout` / `isUnavailable` / `isInvalidConfiguration` / `messageContains` / `hasCause` 放宽为 `public static`。
- `JdbcJson` -> `public final class`；方法 `write` / `read` 放宽为 `public static`。
- `JdbcValues` -> `public final class`；方法 `localDateTime` / `nullableLocalDateTime` 放宽为 `public static`。
- `RepositorySensitiveDataGuard` -> `public final class`；方法 `rejectJson` / `rejectFailureReason` 放宽为 `public static`。

测试代码（按 §5）：

- `MySqlContainerSupport` -> `public abstract class`。其子类 `OpenApiEndpointContractTest`（移至 `api`）、`PersistenceRepositoryContractTest`（移至 `repository`）、`ClickHouseOpsApplicationTests`（留根包）拆分后不再与它同包，跨包继承包内可见父类会编译失败，故必须放宽。

约束：

- 仅放宽本节列出的类型与方法，不得顺手放宽其他类型；`ResponseTime` 等仅在同子包内引用的包内可见类型保持原可见性。
- 只放宽、不收窄；不改类名；不改方法签名与行为。
- 各类的私有构造器（如 `JdbcJson()` / `JdbcValues()` / `RepositorySensitiveDataGuard()`）保持 `private`，不放宽。
- `RepositorySensitiveDataGuard` 为安全敏感件，本次放宽为有意识决定，仅为跨包复用其既有校验逻辑，不改变其校验语义。

---

## 5. Test Move Rules

Move tests to match their contract target（按文件名列举，避免归属发散）：

- `com.bsgai.clickhouseops.api`（API 契约测试与 API 测试夹具）：
  - `ApiResponseJsonContractTest`
  - `ExceptionHandlerContractTest`
  - `OpenApiEndpointContractTest`
  - `SystemControllerContractTest`
  - `ApiContractAssertions`
  - `ContractFixtureController`
- `com.bsgai.clickhouseops.repository`：`PersistenceRepositoryContractTest`
- `com.bsgai.clickhouseops.support`：`MySqlContainerSupport`（被跨包子类继承，按 §4.7 放宽为 `public abstract class`）
- `com.bsgai.clickhouseops.client.kubernetes`：`KubernetesExternalContractTest`
- `com.bsgai.clickhouseops.client.clickhouse`：`ClickHouseExternalContractTest`
- `com.bsgai.clickhouseops.client.prometheus`：`PrometheusExternalContractTest`
- `com.bsgai.clickhouseops.client.common`：`ExternalSystemExceptionContractTest`、`ExternalClientDependencyBoundaryTest`
- `com.bsgai.clickhouseops.config.external`：`ExternalPropertiesContractTest`
- `com.bsgai.clickhouseops` 根测试包保留：`ClickHouseOpsApplicationTests`

Rules:

- Keep test assertions unchanged unless import/package changes require adjustment.
- Do not move tests into production packages to access package-private members.
- Do not add test-only production methods.

---

## 6. Boundary Rules

- Class names stay unchanged.
- Public API response JSON stays unchanged.
- `@ConfigurationProperties` prefixes stay unchanged.
- Spring bean behavior stays unchanged.
- External SDK types stay inside adapter packages or their direct mapper tests.
- `controller` / `service` / `task` / `repository` must not directly depend on fabric8, ClickHouse JDBC driver, or Spring `RestClient`.
- `model.*` must not depend on Spring, JDBC, repository, controller, or client packages.
- `repository.*` may depend on `model.*` and `repository.support`; it must not depend on `client.*`, `controller`, or `dto`.
- `common.response` and `common.tid` must not depend on repository or external client packages.
- No Java file should remain directly under flat `client`, `model`, `repository`, `common`, or `config` packages（拆空后的 package-info 按 §4.6 删除）。
- 允许按 §4.7 放宽指定类型可见性以支持拆包；除此之外不得改变任何类型的可见性，不得收窄任何现有 `public` 类型。
- `ExternalClientDependencyBoundaryTest` 等以包名/源码路径做静态扫描的边界测试，需同步更新其扫描目标，使其在新子包布局下继续生效。

---

## 7. Acceptance Gates

Targeted checks:

```bash
./mvnw -pl backend test
```

Full gates:

```bash
./mvnw verify
bun run typecheck
bun run lint
bun run test
bun run build
```

Manual checks:

- `git diff` contains only package move / import / test-boundary changes 与 §4.7 的可见性放宽，无其他逻辑改动。
- No DB migration changed.
- No production dependency changed.
- No REST endpoint changed or added.
- No `docs/ai-usage.md` change.
- No `docs/design/` read or dependency added.
- Flat production packages listed in §6 no longer contain concrete classes。
- 可见性变更仅限 §4.7 列出的类型（含测试 `MySqlContainerSupport`），且均为放宽（无任何 `public` 被收窄）。
- 拆空的扁平包 package-info 已按 §4.6 删除。

---

## 8. Current Conclusion

Phase 01.06 是纯后端 Java package organization phase。

本阶段只改变代码位置、`package` 声明、import，以及 §4.7 列出的类型与方法可见性放宽；不改变功能、契约、数据模型或外部系统语义，不改类名、方法签名或行为。
