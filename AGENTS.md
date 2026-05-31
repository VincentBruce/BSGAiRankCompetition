AGENTS.md

Repository-level instructions for Codex and other coding agents.

1. Project identity

Project name: BSGAiRankCompetition
Repository root: the directory containing this file
Strategy: greenfield development from the design docs, not a code migration from a legacy application.

2. Required references

Entry point: read docs/00_Master_Spec.md first. It is the sealed project constitution — it defines the product boundaries, sealed decisions, data facts of record, and AI operating limits. Treat its sealed decisions as non-negotiable: do not change or work around them unless the user explicitly asks to reopen them. If an external base capability conflicts with a sealed decision, stop and confirm with the user before proceeding.

Do not pre-read the design docs: read a specific one only when directed for the current phase (by the user or a phase spec's Depends on).

Read-only constraints:

- docs/design/opendesign/: interaction prototype, read-only unless the user explicitly asks to edit it. It is only a reference for information hierarchy and interaction semantics, not a source of new requirements.
- docs/reference/: GitHub repos or documentation repos for project dependencies only; read-only.

3. Technical and tool baseline

- Use bun for JavaScript/TypeScript package management, installs, tests, and scripts.
- Use bun add / bun remove for frontend dependency changes.
- Do not create or maintain package-lock.json, yarn.lock, or pnpm-lock.yaml.
- Use Maven for Java backend build, test, and verification; do not introduce Gradle.
- Commit Maven Wrapper for the backend. Prefer ./mvnw; use mvn only when the wrapper is unavailable.
- Use Maven Enforcer to pin the Java version and check dependency convergence and duplicate dependencies.
- Do not rely on machine-specific build commands. Common verification commands must be reproducible through Maven or package.json scripts.

4. Dependency and version policy

Before adding or upgrading any framework, component library, runtime package, SDK, Maven dependency, or frontend dependency:

- Verify the version from official sources first.
- Use the latest official stable version available at that time by default.
- Do not use alpha, beta, rc, canary, preview, nightly, or unofficial builds.
- If a newer official stable version exists, do not use an older stable version unless the user explicitly approves it.

Preferred sources: official docs, release notes / changelogs, package registry entries, GitHub releases.

If the latest stable version is unclear, verify it before adding the dependency.

5. Development constraints

- Before adding a production dependency, confirm the existing stack cannot cover the need and explain why.
- Database schema changes must have replayable migrations.
- Backend access to external systems must go through adapters, each defining explicit timeout, failure-mapping, and fallback behavior.
- APIs and pages must not expose exception stacks.

6. Testing and verification

Testing is contract-centered: lock observable behavior for modules, APIs, state machines, adapters, and data transformations before implementing or changing code.

Requirements:

- Unit tests should verify contracts, boundary cases, error semantics, and security boundaries, not mirror implementation details.
- Adapters must use contract tests for inputs, outputs, error mapping, timeouts, and fallback semantics.
- Use property-based tests for invariants in complex validation, state transitions, serialization / deserialization, idempotency, and pure function rules.
- Use mutation testing to validate tests for critical core logic. Because it is expensive, run it before phase completion, after major refactors, or after core-module changes.
- Integration tests should use mocks, fakes, or containerized dependencies by default, not real developer-machine external environments.
- Frontend tests must cover key page states, form validation, API error display, loading / empty / failure states, and sensitive-data display policy.
- Run JS/TS tests and scripts through bun run <script>.
- Use bun run test, not bare bun test, so package.json selects the intended test runner.

Bug fixes must first add a test that reproduces the issue. If automation is not practical, describe the manual verification steps and limits in the commit message.
If tests cannot run, state the reason, the substitute checks run, and the remaining risk.

7. Default gates

Backend before commit: ./mvnw verify must pass; use mvn verify only if the wrapper is unavailable.

Frontend before commit:

- bun run typecheck
- bun run lint
- bun run test
- bun run build

If frontend scripts are missing, add equivalent scripts before applying the gate.

If any gate fails, do not commit, push, or mark the task complete.

8. Commit granularity

Each commit must contain one logical change, be reviewable, relate to the current task, and exclude unrelated edits.

Before each commit:

- Inspect uncommitted changes.
- Separate related and unrelated changes.
- Stage only the correct scope.
- Review the staged diff again.

Do not mix scaffolding, refactoring, behavior changes, and opportunistic cleanup in one commit unless they are inseparable.

9. Commit message policy

Commit messages must be written in Simplified Chinese, follow Conventional Commits, precisely describe the actual change, and include motivation, main scope, and verification result.

Do not add any Co-Authored-By except for actual developers.

Examples:

- feat: 初始化前端工程骨架
- feat: 增加后端任务状态模型
- fix: 修正表单校验错误提示
- docs: 更新阶段开发规范
- test: 增加任务幂等性测试

Do not use vague messages such as wip, misc, update, or fix stuff.

10. Branch and push policy

Branch discipline:

- Substantial phase work (§13) must be done on its own phase branch; do not do substantial implementation directly on main.
- Create the branch only after the phase spec reaches Status: confirmed (gate defined in Master Spec §5.2).
- Branch names include the phase number and a short scope, e.g. phase-03-cluster-create.
- Before merging back to main, diff-review against the confirmed phase spec and confirm all §7 gates pass.
- Non-substantial changes (§13) need no dedicated branch.

Push:

- Before pushing, re-confirm that required gates and the secrets check passed for the pushed state.
- Push the branch after each intentional commit to avoid hidden unpushed local work, unless the user explicitly asks not to push.
- Keep repository state easy to audit.
- If push is blocked, report the reason immediately.

11. Git and GitHub initialization

If this repository is not initialized as a git / GitHub repository and the current task requires commit or push:

- Confirm the repository root and intended scope first.
- Initialize it deliberately.
- Use gh for GitHub operations.
- Create a private GitHub remote repository named BSGAiRankCompetition.

Preferred direction:

- Local and GitHub repository name: BSGAiRankCompetition.
- Visibility: private.

Do not initialize or push before the repository scope is clear.

12. Secrets and sensitive data

Before every commit and push, inspect staged content for passwords, API keys, access tokens, private keys, HMAC secrets, .env secrets, kubeconfig, production URLs with embedded credentials, database dumps, or private user data.

At minimum, search for: password, secret, token, apikey, api_key, kubeconfig, BEGIN PRIVATE KEY.

If sensitive material is found: do not commit, do not push, and notify the user immediately.

13. Phase workflow

A change is substantial if it introduces a new capability or changes existing behavior, an API contract, the data model, or the schema. Otherwise — wording, comments, formatting, docs, or mechanical cleanup with no logic change — it is non-substantial.

Substantial development follows this sequence: discuss one phase, write or update its spec under docs/ according to the directory rules above, implement it, test it, then move to the next phase. Do not skip the spec step for substantial work; non-substantial changes may proceed directly within the task scope.

14. Default working stance

- Correctness over speed.
- Explicit contracts over hidden behavior.
- Prefer small, testable steps.
- Keep changes scoped to the current task; avoid unrelated refactors.
- If platform, runtime, or dependency limits change implementation semantics, call that out before implementation.
- Treat external references as read-only unless the user explicitly asks to modify corresponding files in this repository.
