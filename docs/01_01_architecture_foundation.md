# PHASE 01.01 SPEC - 架构底座

- Version: `v1.1`
- Status: `implemented`
- Depends on:
  - None
- Changelog:
  - `v0.1` - 初版宽口径草案。
  - `v0.2` - 按参考 phase spec 风格重写；仅保留可执行约束。
  - `v0.3` - 收紧 README、根目录、Maven Wrapper 与后端 package 语义。
  - `v0.4` - 后端 package 布局改为常见 Spring Boot 分层。
  - `v0.5` - 明确 Maven 不管前端任务，并收紧前端目录语义。
  - `v1.0` - 定稿为中文 canonical 版本，确认可进入实现。
  - `v1.1` - 验收通过，确认 Phase 01.01 架构底座已实现。

---

## 0. 目的

Phase 01.01 的目标是为 ClickHouse 运维控制面建立可运行工程基线。

本阶段完成后，仓库必须具备：

1. Maven / Spring Boot / Java 21 后端骨架；
2. Bun / Vite / React / TypeScript / Tailwind 前端骨架；
3. `AGENTS.md` 要求的根目录验证命令；
4. 最小后端与前端测试，证明两条测试链路可执行；
5. 固定章节 README、`.gitignore` 与必需架构目录。

本阶段不交付任何 MVP 业务行为。

---

## 1. 固定事实

- 后端：Java 21 LTS、Spring Boot、Maven。
- 前端：React、TypeScript、Vite、Tailwind、Bun。
- 后端验证入口：`./mvnw verify`。
- 前端验证入口：`bun run typecheck`、`bun run lint`、`bun run test`、`bun run build`。
- `mvnw` 与 `mvnw.cmd` 是 Maven Wrapper 脚本；必须提交官方 wrapper 文件，使本地无需预装 Maven。
- 未来外部系统访问必须经过 `client` 或 `repository` package 边界。
- 前端不得绕过后端 REST。

---

## 2. 范围与非目标

### 2.1 本阶段覆盖

- 根 Maven aggregator。
- 后端 Maven module。
- Maven Wrapper。
- Maven Enforcer 检查：
  - Java 版本；
  - 依赖收敛；
  - 重复依赖。
- 前端 Vite app。
- 根 `package.json` 中的全部前端门禁脚本。
- Bun 生成的 lockfile。
- 初始后端与前端目录结构。
- 最小后端测试。
- 最小前端测试。
- 按 §3.4 固定章节编写的 `README.md`。
- `.gitignore`，排除本地文件、依赖目录、构建输出、IDE 文件与缓存。

### 2.2 本阶段不覆盖

- 集群生命周期业务行为。
- 健康诊断、监控、滚动重启、扩容、凭据流程、任务中心行为。
- 领域与持久化模型：
  - `Cluster`;
  - `OperationTask`;
  - `OperationTaskStep`;
  - `HealthDiagnosis`;
  - `HealthCheckItem`;
  - `Credential`;
  - `AuditLog`;
  - `ClusterResource`.
- Flyway migrations。
- MySQL 连接或 schema。
- fabric8 Kubernetes Client。
- ClickHouse JDBC。
- Prometheus HTTP client。
- 具体 `TaskOrchestrator`、`K8sAdapter`、`ClickHouseSqlExecutor`、`PrometheusClient` 或 `Persistence` 契约。
- MVP REST APIs。
- 产品页面。
- GitHub Actions CI。
- GitHub 仓库设置或初始设计文档提交。

---

## 3. 已落定设计

### 3.1 仓库形态

预期顶层文件与目录：

```text
.
├── AGENTS.md
├── CLAUDE.md
├── README.md
├── docs/
├── backend/
├── frontend/
├── pom.xml
├── .mvn/
├── mvnw
├── mvnw.cmd
├── package.json
├── bun.lock
└── .gitignore
```

根目录是唯一验证入口：

- `./mvnw verify` 验证后端。
- `bun run typecheck` 验证 TypeScript。
- `bun run lint` 验证前端 lint。
- `bun run test` 运行前端测试。
- `bun run build` 构建前端生产产物。

根目录规则：

- 根 `pom.xml` 仅作为 Maven aggregator，必须使用 `packaging=pom`；
- 根 `pom.xml` 只管 Maven / Java modules，不得运行前端任务；
- `backend/` 是本 phase 唯一 Java Maven module；
- `backend/` 是一个 Spring Boot 可部署单体，不是微服务集合；
- `frontend/` 是一个 React SPA；
- 本 phase 不得新增其它顶层 app、service 或 package 目录。

### 3.2 后端骨架

Base package：

```text
com.bsgai.clickhouseops
```

Maven 坐标：

```text
root groupId: com.bsgai
root artifactId: bsgai-rank-competition
backend artifactId: clickhouse-ops-backend
```

必需目录使用标准 Maven source sets：

```text
backend/
  pom.xml
  src/main/java/com/bsgai/clickhouseops/
    ClickHouseOpsApplication.java
    config/
    controller/
    dto/
    service/
    task/
    client/
    repository/
    model/
    exception/
    common/
  src/main/resources/
    application.yml
  src/test/java/com/bsgai/clickhouseops/
```

`com/bsgai/clickhouseops` 下的目录是单一后端 module 内的 Java package。它们不是 Maven modules、微服务或部署单元。

Package 意图：

| Java package | Future responsibility |
| --- | --- |
| `config` | Spring 配置与 typed application properties |
| `controller` | REST controllers |
| `dto` | request / response DTOs |
| `service` | 业务服务与 use-case 编排 |
| `task` | 后续异步任务 runner、任务状态推进、任务 executors |
| `client` | 外部系统 clients，例如 Kubernetes、ClickHouse、Prometheus |
| `repository` | 数据库访问边界 |
| `model` | enums、value objects、后续 persistence/domain models |
| `exception` | 应用异常与 API 错误映射 |
| `common` | 共享技术工具 |

本阶段只能添加编译/测试骨架文件。如需保留空 package，占位文件使用 `package-info.java`。不得添加业务 DTO、实体、client 契约、repository 契约或任务状态机。

### 3.3 前端骨架

Package name：

```text
clickhouse-ops-frontend
```

必需目录使用标准 Vite React 入口形态，并增加应用组织目录：

```text
frontend/
  package.json
  index.html
  src/
    main.tsx
    App.tsx
    index.css
    app/
    api/
    components/
    pages/
    styles/
    test/
```

目录意图：

| Directory | Future responsibility |
| --- | --- |
| `main.tsx` | Vite React entrypoint |
| `App.tsx` | root React component |
| `index.css` | Tailwind import 与全局样式入口 |
| `app` | app bootstrap 与路由注册 |
| `api` | 后端 API client 边界 |
| `components` | 共享 UI 组件 |
| `pages` | 路由级页面 |
| `styles` | Tailwind 与全局样式 |
| `test` | 前端测试配置 |

应用只能渲染中性占位界面。不得还原产品原型。

`frontend/src` 子目录只是一个 Vite React app 内部的组织目录，不是独立 package 或应用。

### 3.4 README

`README.md` 必须且只能包含：

- H1：`# BSGAiRankCompetition`；
- H1 下方紧跟一句：`ClickHouse operations control plane built on the UPMIO base.`；
- `## Entry Points`，且只有两个条目：
  - `AGENTS.md`；
  - `docs/00_Master_Spec.md`；
- `## Verification`，且只有以下命令：
  - `./mvnw verify`；
  - `bun run typecheck`；
  - `bun run lint`；
  - `bun run test`；
  - `bun run build`。

本 phase 不允许 README 出现其它章节。

### 3.5 依赖边界

本阶段允许：

- 最小 Spring Boot app skeleton 所需 baseline dependencies；
- Maven Wrapper 与 Maven Enforcer plugin；
- Vite / React / TypeScript / Tailwind baseline；
- 前端 lint、test、build 工具。

新增任何依赖前，必须核对官方最新稳定版本。

本阶段禁止：

- database drivers；
- Flyway；
- fabric8；
- ClickHouse JDBC；
- Prometheus client libraries；
- 对外部系统的运行时集成。

---

## 4. 验收标准

Phase 01.01 只有在以下条件全部满足时才算完成：

1. 后端与前端骨架可编译；
2. 所有必需根目录命令存在并通过；
3. Maven Enforcer 在 `./mvnw verify` 中执行；
4. 至少一个后端测试执行；
5. 至少一个前端测试执行；
6. README 只包含 §3.4 定义的章节；
7. 未实现业务行为；
8. 已提交文件不包含 `.DS_Store`、`node_modules`、Maven `target`、前端构建输出、IDE 元数据或本地缓存。

---

## 5. 验证方式

Phase 01.01 必须从仓库根目录完成以下验证：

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

测试不得依赖 MySQL、Kubernetes、ClickHouse、Prometheus、Docker、kubeconfig 或 live backend services。
