# ClickHouse Operations Control Plane — Master Spec

- Version: v1.0
- Status: Sealed
- Date: 2026-05-28
- Repository: BSGAiRankCompetition (private)
- Owner: FangWenQing
- Document language: English

---

## 1. Product definition

This project is a ClickHouse operations control plane built on the open-source UPMIO base (a Kubernetes-native unified management base for databases and middleware, whose operator orchestrates database instances into UnitSets / Units and delivers prepackaged database engines).

### 1.1 Target users

Target users are database operations engineers. They manage ClickHouse clusters through the UI or API.

### 1.2 MVP IN

The MVP must include:

- Create both UnitSet kinds: ClickHouse and Keeper.
- On creation, create ClickHouse only after Keeper is ready.
- Query cluster list, detail, UnitSet, Unit, Pod, PVC, Service, Kubernetes Event, and task / operation records.
- Delete a cluster, cleaning up ClickHouse before Keeper; allow re-issuing after a failed delete.
- Run health diagnosis on demand, showing per-item detail of the four-layer checks and each verdict (PASS / WARN / FAIL).
- Monitoring panel showing Pod CPU, Pod Memory, query QPS, Active Parts, replica status, Mutation / Merge.
- Rolling restart of ClickHouse Units, one Unit at a time.
- ClickHouse 2 → 3 replica scale-up, with diagnosis before and after.
- Temporary view, copy, reset, and audit of the initial credential.
- Task center showing cross-cluster task records.

### 1.3 MVP OUT

The MVP does not do:

- Business-layer database management.
- Backup and restore.
- Alerting rule management.
- Multi-tenancy, billing, approval workflows.
- Access control; this version is a single-administrator view.

---

## 2. Input assets and authority order

When documents conflict, resolve by layer:

- Product scope, MVP, non-goals, acceptance criteria: `PRD.md` prevails.
- Data source of record, logical entities, persistence boundaries, task semantics: `DataModeling.md` prevails.
- Page scope, interaction semantics, state display, customer-readable copy: `FrontendDesign.md` prevails.
- Technology choices, module boundaries, external-system contracts, configuration decisions: `TechDesign.md` prevails.

---

## 3. Sealed decisions

The following must not be altered in a phase spec or implementation unless the user explicitly asks to reopen them.

### 3.1 External base boundary

- The three UPMIO base projects are all treated as external contracts.
- This project manages resources only through the Kubernetes API and UPMIO CRDs; it does not modify the base source.
- `unit-operator` is a core dependency, used for `UnitSet` / `Unit` lifecycle management and PodMonitor derivation.
- `upm-packages` provides the ClickHouse and ClickHouse Keeper packages.
- `compose-operator` is not in this project's dependency chain.
- Base repo source (`docs/reference/`, read-only) is only for understanding CRDs and behavioral semantics; it must not be used to reverse-derive requirements or to copy implementation code.
- The current topology capability is fixed: single shard, ClickHouse 2 or 3 replicas, Keeper fixed at 3 replicas.

### 3.2 Technology route

- Backend uses Java 21 LTS + Spring Boot.
- The control-plane metadata database is MySQL, with schema migrations via Flyway.
- Frontend uses React + TypeScript + Vite + Tailwind.
- Kubernetes access uses the fabric8 Kubernetes Client.
- ClickHouse access uses the ClickHouse JDBC driver, through a single backend SQL-execution entry.
- Prometheus access is via a backend HTTP client calling the Prometheus HTTP API.

### 3.3 Deployment and execution model

- This version manages a single target Kubernetes cluster only.
- The target-cluster connection is determined by deployment config, supporting in-cluster ServiceAccount and out-of-cluster kubeconfig.
- Async tasks use an in-process managed thread pool + MySQL-persisted task state; no external message queue or scheduling middleware.
- This version's control plane is designed for single-instance deployment; multi-replica task execution, leader election, and distributed locks are out of MVP scope.
- After a control-plane process restart, orphaned `PENDING` / `RUNNING` tasks are marked failed, and the actual resource state is preserved.

### 3.4 Data source of record

- MySQL is the source of record for control-plane metadata.
- Kubernetes is the source of record for runtime resources.
- Prometheus and ClickHouse system tables are the real-time source for monitoring metrics and diagnosis evidence.
- The K8s Secret is the sole store for the password itself.

Data layering view:

```text
Browser / React SPA
  |
  | REST JSON only
  v
Control Plane Backend
  |
  +-- MySQL: cluster metadata, tasks, diagnosis history, credential refs, audit
  +-- Kubernetes API: UnitSet, Unit, Pod, PVC, Service, Event, Secret, PodMonitor state
  +-- Prometheus API: metrics, availability
  +-- ClickHouse JDBC: SQL checks, system tables, temporary verification tables
```

### 3.5 Frontend/backend boundary

- The frontend must not connect directly to Kubernetes, Prometheus, ClickHouse, or the K8s Secret; all low-level access must go through the backend aggregation entry.
- The backend is the sole aggregation entry for runtime state, metrics, diagnosis evidence, and credential access.
- Pages display the backend's normalized state, metrics, evidence summaries, and failure reasons.

### 3.6 Credentials and sensitive data

- On cluster creation, the system auto-generates the initial admin password.
- The password is written only to the K8s Secret.
- The DB stores only credential references and non-sensitive metadata.
- The DB never stores the password as plaintext, ciphertext, hash, or password history.
- Viewing, copying, and resetting credentials must write an AuditLog; audit records must not contain the password.
- The frontend masks the password by default, allowing only temporary view or copy.

### 3.7 Monitoring and degradation

- Monitoring metrics come from Prometheus first.
- Pod CPU and Pod Memory have no ClickHouse system-table fallback.
- ClickHouse business metrics may degrade to system tables when Prometheus is unavailable or a single metric is missing.
- Degradation happens per metric, not as a whole-page global fallback.
- Each metric must be labeled with its source: Prometheus, system-table fallback, collection failure, or no data yet.
- Prometheus metrics and system-table fallback metrics may use different statistical definitions; they must not be merged into one continuous curve.

---

## 4. Non-obvious constraints

- The Namespace must already exist; this project does not auto-create Namespaces.
- An active cluster of the same name, or same-named residual K8s resources, blocks creation.
- A failed creation does not auto-roll-back; the user clears residual resources via the delete flow.
- A failed deletion offers no force-delete; it must show the residual resources and the failure reason.
- Deleting a cluster also removes its PVC and data, as part of the base's Unit teardown.
- Deletion and residual detection must be based on real-time K8s discovery, not only the resource-reference list in the DB.
- Rolling restart runs Unit by Unit; the next Unit is processed only after the current Unit passes health verification.
- A single health-check timeout does not block the other checks; it is classified WARN or FAIL by check category.
- Failure to clean up a temporary verification table is recorded in the diagnosis result but does not change the success verdict of a completed diagnosis task.
- Scale-up must not rely on Pod Ready alone; it must include ClickHouse-layer topology and replica-status verification.
- After submitting the UnitSet replica change, the control-plane expected value also becomes 3; a failed scale-up does not roll back to 2.
- After scale-up, existing Units may not yet recognize the new topology; config sync and retry semantics are required.
- A missing PodMonitor CRD does not block creation, but the monitoring state must remain explainable.
- ClickHouse `/metrics` is not guaranteed to cover all business metrics; business metrics must support system-table fallback.
- MySQL does not support partial unique indexes; uniqueness of the active cluster name cannot simply be a plain unique key.
- MySQL JSON fields cannot carry uniqueness or foreign-key constraints.
- Page copy and failure reasons must be customer-readable.

---

## 5. AI agent operating rules

### 5.1 Spec naming

- All phase specs live under `docs/`.
- Including this document, spec filename prefixes must increment from `00_`.
- This document's filename is fixed as `00_Master_Spec.md`.
- Phase specs continue incrementing as `01_...md`, `02_...md`; filenames must clearly express the phase content.

### 5.2 Phase spec boundary

Header fields:

- `Version`: increments each revision round.
- `Status`: `draft` → `confirmed` (ready to start) → `implemented`.
- `Depends on`: the prior phase specs, upstream design docs, or read-only reference assets this phase depends on.
- `Changelog`: revision log, format below.

Iron rule: write implementation code only after `Status: confirmed`; do not write it during `draft`.

Revision rules:

- `draft` / `confirmed`: edit in place, increment `Version`, append a `Changelog` entry.
- `implemented`: if the change completes the same capability, edit in place and increment `Version`; if it introduces a new capability or rewrites existing behavior, start a new phase spec that references it via `Depends on` and declares the supersession, without rewriting delivered history.
- The `Changelog` records a decision trail, not a diff: one line each, `Version (date, status): what changed + why`. Line-level history is git's; do not create separate history files; cross-phase-spec supersession references by filename.

Structure (include as needed):

- Purpose: the observable capability this phase adds.
- References: the design docs, prior phase specs, external official docs, or read-only reference assets relied on.
- Scope and non-goals.
- Settled design decisions: decisions that must not drift in implementation, trust boundaries, idempotency rules, failure semantics, security boundaries.
- Contract design: API, config, environment variables, data model, external calls, error codes, state derivation, degradation rules.
- Modules and flow: responsibility boundaries of backend services, adapters, frontend pages / interactions.
- Database and migration: new / reused tables, fields, migrations, and data that must not be persisted.
- Test requirements: per-module behavior, boundary, error, and security cases; external calls default to fake / mock.
- Manual acceptance: executable acceptance steps.
- Next-phase handoff: capabilities deliberately left, limits, takeover points.
- Current conclusion: restate this phase's delivery boundary.

A phase spec must not:

- Expand MVP scope.
- Change the sealed technology route.
- Bypass the backend aggregation entry.
- Persist the password in the DB or the frontend.
- Reverse-derive new requirements from the prototype HTML.
- Rewrite the Master Spec on its own when a base capability conflicts with a sealed decision; it must stop and confirm with the user first.

---

## 6. Default decision leanings under ambiguity

- Security vs convenience → security.
- Fewer moving parts vs more features → fewer moving parts.
- Explicit contracts vs implicit behavior → explicit contracts.
