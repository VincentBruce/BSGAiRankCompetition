# BSGAiRankCompetition

BSGAiRankCompetition is a ClickHouse operations control plane built on the UPMIO base. It provides a Spring Boot backend and React frontend for managing ClickHouse clusters in a single Kubernetes environment.

## Core Scope

- Create ClickHouse + Keeper clusters through UPMIO UnitSet resources.
- View cluster list, detail, Kubernetes resources, PVC / Service / Pod / Event snapshots.
- Track long-running operations with task and step state.
- Delete clusters with residual-resource visibility and failure context.
- Run health diagnosis across Kubernetes, ClickHouse, Keeper, and Prometheus.
- Display monitoring metrics from Prometheus with ClickHouse system-table fallback.
- Manage generated admin credentials through Kubernetes Secret-backed workflows.
- Support rolling restart and 2 -> 3 ClickHouse replica scale-up.

## Architecture

- `backend/`: Java 21, Spring Boot, Maven, Flyway, MySQL, Fabric8 Kubernetes client, ClickHouse JDBC, Prometheus adapter.
- `frontend/`: React, Vite, TypeScript, Tailwind CSS, Vitest.
- `docs/`: master spec, phase specs, design references, and AI usage notes.
- `scripts/upmio-disposable/`: disposable UPMIO validation helpers.

All external-system access is routed through backend adapters. API responses use the project envelope: `time`, `tid`, `returnCode`, and `returnMessage`.

## Run Locally

Dependency folders and build outputs are intentionally not committed. Restore them with:

```bash
bun install
./mvnw -pl backend test
```

Maven resolves backend dependencies through the wrapper. Bun installs frontend workspace dependencies from `bun.lock`.

Frontend:

```bash
bun run --cwd frontend dev -- --host 127.0.0.1 --port 5173
```

Backend:

```bash
./mvnw -pl backend spring-boot:run
```

Backend runtime requires MySQL and a configured Kubernetes environment. Full lifecycle flows require the UPMIO base and ClickHouse package installation.

## Verification

```bash
./mvnw verify
bun run typecheck
bun run lint
bun run test
bun run build
```

## Known Limits / Future Work

- Health diagnosis covers the MVP checks; future work can extend deeper network, `system.clusters` topology, temporary table read/write, PVC / Service, restart count, and warning event checks.
- Rolling restart and scale-up are task-driven; post-operation diagnosis can be further automated.
- Scale-up currently focuses on the validated `2 -> 3` replica path; runtime configuration reload can be strengthened for broader environments.
- Environment preflight can be expanded, such as StorageClass availability and optional PodMonitor readiness.

## Project References

- Agent rules: `AGENTS.md`
- Sealed project contract: `docs/00_Master_Spec.md`
- Product and design specs: `docs/design/`
- Phase specs: `docs/01_*.md`, `docs/02_*.md`, `docs/03_*.md`
- AI usage summary: `docs/ai-usage.md`
