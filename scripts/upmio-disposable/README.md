# UPMIO disposable credential validation

These scripts create a local disposable Kind cluster, install UPMIO/unit-operator from
the read-only reference charts, and run the 02.04 ClickHouse credential bootstrap
runtime smoke test.

They are intentionally separate from the production backend. They do not call any
unimplemented backend create API.

## Requirements

- Docker Desktop is running.
- `kind`, `kubectl`, `helm`, and `openssl` are installed.
- Network access to pull these images and Helm dependencies:
  - `kindest/node`
  - `quay.io/upmio/unit-operator:v1.1.0`
  - `quay.io/upmio/unit-agent:v1.1.0`
  - `quay.io/upmio/clickhouse:26.3.9.8`
  - `quay.io/upmio/clickhouse-agent:26.3`
  - `quay.io/upmio/clickhouse-keeper:26.3.9.8`
  - Bitnami `common` Helm dependency

## Usage

From the repository root:

```bash
scripts/upmio-disposable/prepull-images.sh
scripts/upmio-disposable/bootstrap.sh
scripts/upmio-disposable/verify-clickhouse-credential.sh
```

Cleanup:

```bash
scripts/upmio-disposable/cleanup.sh
```

Delete the whole Kind cluster:

```bash
DELETE_KIND_CLUSTER=true scripts/upmio-disposable/cleanup.sh
```

## Environment variables

Common:

- `KIND_CLUSTER_NAME` default: `upmio-credential-lab`
- `UPM_NAMESPACE` default: `upm-system`
- `SMOKE_NAMESPACE` default: `upmio-cred-smoke`
- `SMOKE_CLUSTER_NAME` default: `ch-cred-smoke`

Bootstrap:

- `KIND_NODE_IMAGE` default: `kindest/node:v1.33.1`
- `SKIP_KIND_CREATE=true` to reuse an existing cluster/context
- `PREPULL_KIND_NODE=false` to skip the explicit node image pull

Image prepull:

- `DOCKER_PLATFORM` optional, for example `linux/arm64`
- `LOAD_INTO_KIND` default: `true`; when the Kind cluster exists, load UPMIO
  workload images into the Kind node cache after pulling them
  - If `kind load` fails on local Docker image content, the script falls back to
    direct `docker save | ctr images import` for the single-node disposable Kind
    cluster.

Verification:

- `CLICKHOUSE_VERSION` default: `26.3.9.8`
- `KEEPER_VERSION` default: `26.3.9.8`
- `CLICKHOUSE_REPLICAS` default: `2`
- `STORAGE_CLASS_NAME` optional; defaults to the cluster default StorageClass

Cleanup:

- `DELETE_KIND_CLUSTER=true` deletes the whole Kind cluster. By default cleanup
  only deletes the smoke-test namespace.

## Sensitive data policy

The verification script generates a ClickHouse password and a unit-agent AES key.
Both are written only to temporary local files and Kubernetes Secrets. It does
not print the password, Secret data, kubeconfig, token, JDBC credential, or full
connection string.

The bootstrap script also generates a disposable self-signed TLS key/certificate
for the local `unit-operator` webhook server. The key is written only to a
temporary local directory and the disposable Kind cluster Secret.

The verification script also prepares disposable runtime prerequisites that the
reference packages expect: namespace ServiceAccount/RBAC, a StorageClass-backed
data PVC, unit-agent `AES_SECRET_KEY`, and `log` emptyDir mounts for
`LOG_MOUNT`.

The evidence printed by the script is limited to per-replica status lines:

```text
replica-0 generated password login: success
replica-0 admin empty password login: rejected
replica-0 default empty password login: rejected
```

## Current common blocker

If `kindest/node` image pull is slow or blocked, the local Kind cluster cannot be
created. Run `scripts/upmio-disposable/prepull-images.sh` first so the failure is
visible as an image/network problem instead of a silent Kind wait.
