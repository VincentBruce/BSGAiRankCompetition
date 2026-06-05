# PHASE 02.04 VALIDATION SPEC - 凭据引导验证

- Version: `v0.6`
- Status: `implemented`
- Decision: `CONFIG_INJECTION`
- Depends on:
  - `docs/00_Master_Spec.md`
  - `docs/02_04_a_cluster_create_planning_contract.md`
  - `docs/02_04_b_cluster_create_execution_contract.md`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/charts/files/clickhouseTemplate.tpl`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/charts/files/clickhouseValue.yaml`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/charts/templates/configTemplate.yaml`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/charts/templates/configValue.yaml`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/charts/templates/podtemplate.yaml`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/image/service-ctl.sh`
  - `docs/reference/upm-packages/clickhouse/26.3.9.8/image/supervisord.conf`
  - `docs/reference/upm-packages/redis/7.0.15/charts/files/redisTemplate.tpl`
  - `docs/reference/upm-packages/redis/7.0.15/charts/templates/podtemplate.yaml`
  - `docs/reference/unit-operator/api/v1alpha2/const.go`
  - `docs/reference/unit-operator/api/v1alpha2/unitset_funs.go`
  - `docs/reference/unit-operator/api/v1alpha2/unitset_types.go`
  - `docs/reference/unit-operator/pkg/controller/unitset/unitset_configmap.go`
  - `docs/reference/unit-operator/pkg/controller/unitset/unitset_serviceaccount.go`
  - `docs/reference/unit-operator/pkg/controller/unitset/unitset_unit.go`
  - `docs/reference/unit-operator/pkg/controller/unit/unit_config.go`
  - `docs/reference/unit-operator/pkg/agent/app/config/impl.go`
  - `docs/reference/unit-operator/pkg/agent/app/config/confd/template/resource.go`
  - `docs/reference/unit-operator/pkg/agent/app/config/confd/template/template_funcs.go`
  - ClickHouse official documentation: `https://clickhouse.com/docs/operations/configuration-files`
- Changelog:
  - `v0.1` (2026-06-05, draft): 初版草案；定义 02.04_A/B confirmed 前的初始凭据引导验证门、证据要求与决策输出。
  - `v0.2` (2026-06-05, draft): 收紧非阻断决策必须具备运行时证据；补逐副本正反向登录证据、带外 smoke test 边界、受控配置定义与状态语义。
  - `v0.3` (2026-06-05, confirmed): 用户确认验证门可执行；允许进入凭据引导验证，A/B 仍保持 draft 等待验证结果回填。
  - `v0.4` (2026-06-05, implemented): 完成首次凭据引导验证；因无可用 disposable K8s runtime 证据，决策为 `BLOCKED`。
  - `v0.5` (2026-06-05, implemented): 按 reference 源码复盘修正静态结论；确认存在不修改 UPMIO base source 的候选 `CONFIG_INJECTION` 路径，但仍缺少逐副本 runtime evidence，最终决策保持 `BLOCKED`。
  - `v0.6` (2026-06-05, implemented): 在本地 disposable Kind / UPMIO 环境完成逐副本 runtime smoke test；确认预创建 config-template 的 `CONFIG_INJECTION` 可用，最终决策改为 `CONFIG_INJECTION`。

---

## 0. 目的

本 spec 用于验证 ClickHouse 创建闭环中的初始管理员密码如何生效。

执行完成后，必须得出一个明确决策：

1. `CONFIG_INJECTION`：配置注入策略可用；
2. `SQL_BOOTSTRAP`：SQL 引导策略可用；
3. `BLOCKED`：当前证据不足以证明安全闭环，02.04_A/B 不能 confirmed。

本 spec 在 `02_04_A/B draft` 之后执行，在 `02_04_A/B confirmed` 之前完成。

本文件是验证 / 决策 spec，不交付业务能力。它仍使用 Master Spec 既有状态流转：

```text
draft -> confirmed -> implemented
```

`confirmed` 表示可以执行验证；`implemented` 只表示验证已完成，不表示创建能力已实现。最终验证结论以 `Decision` 为准。

---

## 1. Scope

### 1.1 In

- 静态核验 ClickHouse package 与 unit-operator 是否存在初始密码注入契约。
- 执行一次 disposable 环境 smoke test；若无环境，则选择 `BLOCKED`。
- 验证配置注入或 SQL 引导是否能满足全部副本密码一致。
- 验证无密码 `default` 是否会对远程客户端暴露。
- 记录脱敏证据。
- 将本文件 `Decision` 更新为最终结论。
- 按最终结论回填 02.04_A §5 与 02.04_B §8。

### 1.2 Out

- 不新增后端业务代码。
- 不新增 REST API。
- 不新增 DB migration。
- 不新增生产依赖。
- 不修改 `docs/reference/`。
- 不修改 UPMIO base source。
- 不实现 02.04_A/B。
- 不依赖未实现的 02.04 后端；smoke test 为带外手工验证。
- 不处理 `docs/ai-usage.md`。
- 不读取 `docs/design/`。

---

## 2. Sealed Constraints

- K8s Secret 是密码唯一存储位置。
- DB、日志、异常、API response、task params、step result 不得保存密码明文、密文、hash 或历史。
- 创建时系统自动生成初始管理员密码。
- 若外部基座能力与 sealed decision 冲突，停止并请用户确认。

---

## 3. Current Static Facts

当前 reference 静态审查显示：

- ClickHouse `default` 用户定义在 `clickhouseTemplate.tpl`。
- `default` 用户无密码，允许 `::/0`，包含 `access_management=1`。
- `clickhouseValue.yaml` 未提供用户或密码参数。
- `configTemplate.yaml` / `configValue.yaml` 只发布 package 模板和值。
- UnitSet 支持 `env` / `extraVolume`，并将其合并到 init containers、ClickHouse 主容器和 unit-agent 容器。
- UnitSet `spec.env` 先于 PodTemplate env 合并；重复 env name 保留 UnitSet 侧值。
- UnitSet `extraVolume` 支持挂载 Secret / ConfigMap 整目录，但不支持 `subPath` 单文件挂载。
- unit-agent 模板函数支持 `secretRead` 与 `sha256sum`；UnitSet 生成的 ServiceAccount Role 允许同 namespace 内 `secrets get/list`。
- unit-agent 按 Unit 的 config-template/value ConfigMap 渲染 `CONFIG_PATH`；ClickHouse package 当前 `CONFIG_PATH` 为 `$(DATA_MOUNT)/conf/config.xml`。
- UnitSet config-template ConfigMap 若已存在且 annotation `kubectl.kubernetes.io/default-container-version` 等于 UnitSet `spec.version`，operator 不会用 package template 覆盖它；若 annotation 缺失或版本不等，会被 package template 覆盖。
- Redis package 已存在通过 `extraVolume` annotation 获取 Secret 名并在模板中 `secretRead` + hash 写认证配置的同类模式。
- ClickHouse 官方配置文档说明用户配置默认可拆分到 `users.d`，且用户配置支持 `password_sha256_hex`。

这些事实修正了 v0.4 的静态结论：当前 reference 存在不修改 UPMIO base source 的 `CONFIG_INJECTION` 路径，且 v0.6 已通过 UPMIO runtime 下逐副本正反向登录证据验证。

`受控配置` 只允许指控制面通过 UnitSet spec 创建的 env、extraVolume、Secret 挂载或本项目自有资源组合；不包括编辑 package 模板或修改 UPMIO base source。若必须修改 base source 才能注入密码，决策必须为 `BLOCKED`。

Candidate `CONFIG_INJECTION` paths:

1. Preferred candidate: pre-create the ClickHouse UnitSet config-template ConfigMap before applying the ClickHouse UnitSet.
   - Target name: `{clickHouseUnitSetName}-config-template`.
   - Required annotation: `kubectl.kubernetes.io/default-container-version=26.3.9.8`.
   - Template source: read the installed package config-template from the manager namespace at runtime and apply a controlled XML transform; do not copy reference implementation code into this repository.
   - User model: keep `default` loopback-only with `no_password` for base readiness; add an admin user whose `password_sha256_hex` is rendered by unit-agent from the pre-created credential Secret via `secretRead` + `sha256sum`.
   - Sensitive boundary: password itself remains only in K8s Secret; rendered ClickHouse config may contain only the derived password hash and must be treated as sensitive runtime config.
   - Runtime compatibility transform: provide a writable `LOG_MOUNT` for ClickHouse / Keeper package templates and remove the package value line for unsupported ClickHouse setting `max_concurrent_queries`.
2. Secondary candidate: mount a controlled `users.d` directory through UnitSet `extraVolume`.
   - This avoids replacing the full ClickHouse package template.
   - It still needs runtime proof that the packaged ClickHouse process loads the mounted `users.d` directory with the current custom `--config-file` path.
   - It also needs an explicit sensitive-data decision for how the user password hash is generated and stored.

The ClickHouse readiness probe calls local `clickhouse-client` without an explicit password. Therefore, a candidate that simply adds a password to the existing remote-capable `default` user can break readiness unless it also handles the health client credentials. The safer candidate keeps `default` local-only and uses a separate generated-password admin user for remote control-plane access.

---

## 4. Validation Matrix

### 4.1 `CONFIG_INJECTION`

只有全部条件满足时才可选择：

| Check | Pass condition |
| --- | --- |
| Secret source | 初始密码来自预先存在的 K8s Secret |
| Package support | ClickHouse 启动配置能从该 Secret 或受控配置读取初始密码 |
| Startup order | Secret 在 ClickHouse UnitSet 创建前已存在 |
| Replica consistency | 全部 ClickHouse 副本启动后使用同一管理员密码 |
| Positive login | 逐副本使用生成密码登录成功 |
| Default exposure | 不存在远程无密码 `default` 管理员访问 |
| Negative login | disposable client pod 对每个副本空密码登录均被拒绝 |
| Sensitive boundary | 密码不进入 DB、日志、API response、task params、step result |

若选择该策略，02.04_A/B 必须重排步骤：`WRITE_CREDENTIAL_SECRET` 前置到 ClickHouse UnitSet apply 之前。

Rules:

- 静态 reference 只能证明 package 是否存在注入入口。
- `CONFIG_INJECTION` 决策必须具备运行时 smoke test 证据。
- 没有运行时证据时，不得选择 `CONFIG_INJECTION`。

### 4.2 `SQL_BOOTSTRAP`

只有全部条件满足时才可选择：

| Check | Pass condition |
| --- | --- |
| SQL target | 明确使用 `default` 或独立 admin 用户 |
| SQL mutability | 目标用户可被 SQL 创建或修改 |
| Replica consistency | 全部 ClickHouse 副本最终使用同一管理员密码 |
| Verification | Secret 写入前已逐副本验证同一凭据可登录 |
| Default exposure | 全部副本不存在远程无密码 `default` 管理员访问 |
| Negative login | disposable client pod 对每个副本空密码登录均被拒绝 |
| Failure behavior | 任一副本失败时不写 Secret，task 失败 |
| Sensitive boundary | SQL、JDBC credential、password 不进入 DB、日志、API response、task params、step result |

禁止选择“只连接 `clickhouse-0` 执行 `ALTER USER default ...`”作为最终策略。

Rules:

- `SQL_BOOTSTRAP` 决策必须具备运行时 smoke test 证据。
- 没有逐副本正向登录与空密码负向登录证据时，不得选择 `SQL_BOOTSTRAP`。

### 4.3 `BLOCKED`

任一情况成立即选择：

- 配置注入策略无法被 reference 或 smoke test 证明。
- SQL 引导策略无法被 reference 或 smoke test 证明。
- 两种策略都保留远程无密码 `default` 管理员访问。
- 验证需要修改 UPMIO base source 才能成立。
- 没有可用 disposable 环境。

若选择 `BLOCKED`，02.04_A/B 保持 `draft`，不得进入实现。

静态 reference 只能直接支撑 `BLOCKED`；不得仅凭静态判断选择非阻断策略。

---

## 5. Evidence Rules

- 所有证据必须脱敏。
- 不记录真实密码、Secret data、JDBC credential、kubeconfig、token。
- 允许记录命令结构，但敏感参数必须替换为 `<redacted>`。
- 禁止记录完整 JDBC URL 或完整连接串；命令中的凭据参数恒为 `<redacted>`。
- 允许记录认证结论，例如 `replica-0/1/2 login succeeded`。
- 允许记录失败类型，例如 `ALTER USER default rejected`。
- 非阻断决策必须逐副本记录：
  - generated password login: `success`
  - empty password login: `rejected`
- smoke test 使用 disposable namespace 与 disposable cluster name。
- smoke test 结束后尽力清理测试资源；清理失败必须记录残留资源名称。

---

## 6. Execution Steps

1. 复核 §3 静态事实。
2. 判断 reference 是否已足以选择 `BLOCKED`。
3. 若要选择 `CONFIG_INJECTION` 或 `SQL_BOOTSTRAP`，必须执行 disposable smoke test。
4. 若无 disposable K8s 环境，选择 `BLOCKED`，原因写明为 `runtime evidence unavailable`。
5. 更新本文件：
   - `Status` 改为 `implemented`
   - `Decision`
   - `Validation Evidence`
   - `Final Decision`
6. 回填 02.04_A §5 与 02.04_B §8：
   - 若 `CONFIG_INJECTION`：重排 Secret / UnitSet / credential steps。
   - 若 `SQL_BOOTSTRAP`：写明 SQL 目标、逐副本验证、Secret 写入时机和失败语义。
   - 若 `BLOCKED`：明确 A/B 不能 confirmed，并记录未闭合的 runtime evidence 或 sealed decision 条件。
7. 为被修改文档追加 changelog。

---

## 7. Validation Evidence

Status: `completed`

Evidence:

- Static reference review:
  - `clickhouseTemplate.tpl` defines the `default` user directly in the ClickHouse XML template.
  - The `default` user has no password entry, allows `::/0`, and has `access_management=1`.
  - `clickhouseValue.yaml` contains only settings values and does not define an initial user or password parameter.
  - `configTemplate.yaml` and `configValue.yaml` publish the package template/value ConfigMaps as-is.
  - `podtemplate.yaml` defines ClickHouse and unit-agent containers; the current ClickHouse template does not consume an initial credential input by default.
  - `service-ctl.sh` readiness uses local `clickhouse-client` without explicit password, which constrains any strategy that passwords the `default` user.
  - `UnitSetSpec` supports `env` and `extraVolume`; `unitset_unit.go` propagates these into generated Units/Pods and merges UnitSet env before PodTemplate env.
  - `unitset_configmap.go` preserves a pre-created UnitSet config-template ConfigMap when its default-container-version annotation already matches the UnitSet version.
  - `unitset_serviceaccount.go` grants the generated namespace ServiceAccount `secrets get/list`, allowing unit-agent template `secretRead` in the same namespace.
  - `template_funcs.go` exposes `secretRead` and `sha256sum`; `config/impl.go` renders the template to `CONFIG_PATH`.
  - Redis package demonstrates the same base pattern of Secret-backed template rendering through `secretRead` and hashing.
  - ClickHouse official documentation confirms `users.d` is a supported user-configuration split directory and `password_sha256_hex` is a supported user credential form.
- Disposable runtime setup:
  - Local Kind cluster: `upmio-credential-lab`.
  - UPMIO manager namespace: `upm-system`.
  - Smoke namespace: `upmio-cred-smoke`.
  - Smoke service group name: `ch-cred-smoke`.
  - Installed `unit-operator` and ClickHouse / Keeper package charts from `docs/reference/` without modifying reference files or UPMIO base source.
  - Added local helper scripts under `scripts/upmio-disposable/` for future bootstrap, image prepull/load, credential verification, and cleanup.
- Runtime compatibility notes:
  - `unit-operator` requires webhook serving cert files even when admission webhook resources are disabled; disposable bootstrap creates a local self-signed TLS Secret.
  - Unit Pods require `{namespace}-serviceaccount`; disposable verification pre-creates the namespace ServiceAccount / Role / RoleBinding.
  - Kind requires a usable StorageClass; disposable verification resolves the default StorageClass and writes it into UnitSet storage.
  - `unit-agent` requires `AES_SECRET_KEY`; disposable verification creates a smoke-only AES Secret and injects it through UnitSet env.
  - ClickHouse / Keeper package templates require `LOG_MOUNT`; disposable verification adds `log` emptyDir mounts.
  - ClickHouse `26.3.9.8` rejects package value `max_concurrent_queries`; disposable verification removes that setting from the controlled config-template transform.
- Runtime smoke test:
  - Strategy under test: pre-created `{clickHouseUnitSetName}-config-template` ConfigMap with annotation `kubectl.kubernetes.io/default-container-version=26.3.9.8`.
  - Credential Secret was created before the ClickHouse UnitSet.
  - ClickHouse config kept `default` loopback-only with `no_password` for local readiness.
  - ClickHouse config added remote admin user whose `password_sha256_hex` was rendered from the credential Secret through `secretRead` + `sha256sum`.
  - Keeper UnitSet ready: `3/3`.
  - ClickHouse UnitSet ready: `2/2`.
  - Disposable client pod verified both ClickHouse replica services.
- Per-replica credential evidence:
  - `replica-0 generated password login: success`
  - `replica-0 admin empty password login: rejected`
  - `replica-0 default empty password login: rejected`
  - `replica-1 generated password login: success`
  - `replica-1 admin empty password login: rejected`
  - `replica-1 default empty password login: rejected`
  - Smoke namespace cleanup: `upmio-cred-smoke` deleted.
  - Disposable UPMIO environment retained for reuse: `unit-operator` running in `upm-system`.
- Strategy evidence result:
  - `CONFIG_INJECTION`: proven for the pre-created config-template path.
  - `SQL_BOOTSTRAP`: not proven. No SQL-bootstrap-specific per-replica generated-password login success evidence or empty-password rejection evidence exists.
  - Sensitive boundary: committed docs/scripts do not contain password, Secret data, JDBC credential, kubeconfig, token, complete JDBC URL, or complete connection string.

---

## 8. Final Decision

Decision: `CONFIG_INJECTION`

Impact:

- 02.04_A and 02.04_B may move from `draft` to `confirmed` if no other unresolved gate remains.
- 02.04_A must plan the credential Secret and ClickHouse config-template ConfigMap before the ClickHouse UnitSet.
- 02.04_B must execute `WRITE_CREDENTIAL_SECRET` and `APPLY_CLICKHOUSE_CONFIG_TEMPLATE` before `CREATE_CLICKHOUSE_UNITSET`.
- `APPLY_INITIAL_CREDENTIAL_SQL` is rejected as the current strategy and must not be implemented for initial credential bootstrap.
- Password remains only in K8s Secret. Runtime rendered password hash exists only inside ClickHouse config runtime resources and must not enter DB, API response, task params, step result, failureReason, or logs.
- `default` must remain loopback-only with `no_password`; remote control-plane login must use the generated-password admin user.

---

## 9. Acceptance Gates

- `Decision` 不再是 `pending`。
- header `Status` 为 `implemented`。
- `Validation Evidence` 包含足以支撑该决策的脱敏证据。
- 02.04_A §5 与 02.04_B §8 已按决策回填。
- A/B changelog 已记录凭据引导决策。
- 若决策不是 `BLOCKED`，A/B 中不再存在 provisional credential steps。
- 若决策是 `BLOCKED`，A/B 保持 `draft`，且不得进入实现。

---

## 10. Current Conclusion

当前结论：预创建 config-template 的 `CONFIG_INJECTION` 已在 disposable UPMIO runtime 中通过逐副本验证。

02.04_A/B 可按该策略回填并进入 confirmed；后续实现不得改用 SQL bootstrap，除非重新执行本验证 spec 并更新 Decision。
