#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

KIND_CLUSTER_NAME="${KIND_CLUSTER_NAME:-upmio-credential-lab}"
UPM_NAMESPACE="${UPM_NAMESPACE:-upm-system}"
SMOKE_NAMESPACE="${SMOKE_NAMESPACE:-upmio-cred-smoke}"
SMOKE_CLUSTER_NAME="${SMOKE_CLUSTER_NAME:-ch-cred-smoke}"
CLICKHOUSE_VERSION="${CLICKHOUSE_VERSION:-26.3.9.8}"
KEEPER_VERSION="${KEEPER_VERSION:-26.3.9.8}"
CLICKHOUSE_REPLICAS="${CLICKHOUSE_REPLICAS:-2}"
STORAGE_CLASS_NAME="${STORAGE_CLASS_NAME:-}"

CLICKHOUSE_UNITSET="${SMOKE_CLUSTER_NAME}-clickhouse"
KEEPER_UNITSET="${SMOKE_CLUSTER_NAME}-keeper"
CREDENTIAL_SECRET="${SMOKE_CLUSTER_NAME}-credentials"
AGENT_AES_SECRET="${SMOKE_CLUSTER_NAME}-agent-aes"
CLIENT_POD="${SMOKE_CLUSTER_NAME}-client"
SMOKE_SERVICE_ACCOUNT="${SMOKE_NAMESPACE}-serviceaccount"

log() {
  printf '[verify] %s\n' "$*"
}

die() {
  printf '[verify] ERROR: %s\n' "$*" >&2
  exit 1
}

need_cmd() {
  command -v "$1" >/dev/null 2>&1 || die "missing required command: $1"
}

wait_unitset_ready() {
  local ns="$1"
  local name="$2"
  local expected="$3"
  local deadline="${4:-900}"
  local start
  start="$(date +%s)"

  log "waiting UnitSet $ns/$name readyUnits=$expected"
  while true; do
    local ready phase now
    ready="$(kubectl -n "$ns" get unitset "$name" -o jsonpath='{.status.readyUnits}' 2>/dev/null || true)"
    phase="$(kubectl -n "$ns" get unitset "$name" -o jsonpath='{.status.phase}' 2>/dev/null || true)"
    if [[ "$ready" == "$expected" ]]; then
      log "UnitSet $name ready"
      return 0
    fi
    now="$(date +%s)"
    if (( now - start > deadline )); then
      kubectl -n "$ns" get unitset,pod,unit,pvc,svc || true
      kubectl -n "$ns" describe unitset "$name" || true
      die "timeout waiting for UnitSet $name ready; readyUnits=${ready:-<empty>} phase=${phase:-<empty>}"
    fi
    sleep 10
  done
}

wait_pod_ready() {
  local ns="$1"
  local pod="$2"
  local deadline="${3:-900}"
  log "waiting Pod $ns/$pod Ready"
  if ! kubectl -n "$ns" wait --for=condition=Ready "pod/$pod" --timeout="${deadline}s"; then
    kubectl -n "$ns" describe pod "$pod" || true
    die "timeout waiting for Pod $pod Ready"
  fi
}

client_exec() {
  kubectl -n "$SMOKE_NAMESPACE" exec "$CLIENT_POD" -- "$@"
}

resolve_storage_class() {
  if [[ -n "$STORAGE_CLASS_NAME" ]]; then
    log "using StorageClass $STORAGE_CLASS_NAME"
    return 0
  fi

  STORAGE_CLASS_NAME="$(kubectl get storageclass \
    -o jsonpath='{range .items[?(@.metadata.annotations.storageclass\.kubernetes\.io/is-default-class=="true")]}{.metadata.name}{end}' 2>/dev/null || true)"
  if [[ -z "$STORAGE_CLASS_NAME" ]]; then
    STORAGE_CLASS_NAME="$(kubectl get storageclass -o jsonpath='{.items[0].metadata.name}' 2>/dev/null || true)"
  fi

  [[ -n "$STORAGE_CLASS_NAME" ]] || die "no StorageClass found in the disposable cluster"
  log "using StorageClass $STORAGE_CLASS_NAME"
}

ensure_smoke_namespace_rbac() {
  kubectl create namespace "$SMOKE_NAMESPACE" --dry-run=client -o yaml | kubectl apply -f - >/dev/null

  log "ensuring smoke namespace ServiceAccount/RBAC"
  cat <<YAML | kubectl -n "$SMOKE_NAMESPACE" apply -f - >/dev/null
apiVersion: v1
kind: ServiceAccount
metadata:
  name: ${SMOKE_SERVICE_ACCOUNT}
---
apiVersion: rbac.authorization.k8s.io/v1
kind: Role
metadata:
  name: ${SMOKE_NAMESPACE}-role
rules:
  - apiGroups: [""]
    resources: ["pods", "secrets"]
    verbs: ["get", "list"]
  - apiGroups: [""]
    resources: ["configmaps"]
    verbs: ["get", "list", "patch", "update"]
  - apiGroups: [""]
    resources: ["events"]
    verbs: ["create", "patch"]
  - apiGroups: ["upm.syntropycloud.io"]
    resources: ["units"]
    verbs: ["get", "list"]
---
apiVersion: rbac.authorization.k8s.io/v1
kind: RoleBinding
metadata:
  name: ${SMOKE_NAMESPACE}-rolebinding
roleRef:
  apiGroup: rbac.authorization.k8s.io
  kind: Role
  name: ${SMOKE_NAMESPACE}-role
subjects:
  - kind: ServiceAccount
    name: ${SMOKE_SERVICE_ACCOUNT}
    namespace: ${SMOKE_NAMESPACE}
YAML
}

run_success() {
  local host="$1"
  client_exec sh -c \
    'CLICKHOUSE_PASSWORD="$(cat /credential/password)" clickhouse-client --host "$1" --port 9000 --user admin --query "SELECT 1" >/dev/null' \
    sh "$host"
}

run_empty_admin() {
  local host="$1"
  client_exec clickhouse-client --host "$host" --port 9000 --user admin --query "SELECT 1" >/dev/null
}

run_empty_default() {
  local host="$1"
  client_exec clickhouse-client --host "$host" --port 9000 --user default --query "SELECT 1" >/dev/null
}

need_cmd kubectl
need_cmd python3
need_cmd openssl

kubectl config use-context "kind-$KIND_CLUSTER_NAME" >/dev/null
kubectl cluster-info >/dev/null

[[ "$CLICKHOUSE_REPLICAS" == "2" || "$CLICKHOUSE_REPLICAS" == "3" ]] || die "CLICKHOUSE_REPLICAS must be 2 or 3"

kubectl -n "$UPM_NAMESPACE" get configmap "clickhouse-${CLICKHOUSE_VERSION}-config-template" >/dev/null
kubectl -n "$UPM_NAMESPACE" get podtemplate "clickhouse-${CLICKHOUSE_VERSION}" >/dev/null
kubectl -n "$UPM_NAMESPACE" get podtemplate "clickhouse-keeper-${KEEPER_VERSION}" >/dev/null
resolve_storage_class

tmpdir="$(mktemp -d /tmp/upmio-credential-verify.XXXXXX)"
trap 'rm -rf "$tmpdir"' EXIT

password_file="$tmpdir/password"
aes_key_file="$tmpdir/aes-key"
base_template="$tmpdir/clickhouse-template.base.xml"
custom_template="$tmpdir/clickhouse-template.custom.xml"
configmap_yaml="$tmpdir/clickhouse-config-template.yaml"
users_block="$tmpdir/users-block.xml"

umask 077
printf '%s' "$(openssl rand -hex 16)" > "$password_file"
printf '%s' "$(openssl rand -hex 16)" > "$aes_key_file"
umask 022

ensure_smoke_namespace_rbac

log "writing credential Secret $SMOKE_NAMESPACE/$CREDENTIAL_SECRET"
kubectl -n "$SMOKE_NAMESPACE" create secret generic "$CREDENTIAL_SECRET" \
  --from-file=password="$password_file" \
  --dry-run=client -o yaml | kubectl apply -f - >/dev/null

log "writing disposable unit-agent AES Secret $SMOKE_NAMESPACE/$AGENT_AES_SECRET"
kubectl -n "$SMOKE_NAMESPACE" create secret generic "$AGENT_AES_SECRET" \
  --from-file=AES_SECRET_KEY="$aes_key_file" \
  --dry-run=client -o yaml | kubectl apply -f - >/dev/null

log "building controlled ClickHouse config-template from installed package template"
kubectl -n "$UPM_NAMESPACE" get configmap "clickhouse-${CLICKHOUSE_VERSION}-config-template" \
  -o jsonpath='{.data.clickhouse}' > "$base_template"

cat > "$users_block" <<'XML'
  <users>
    <default>
      <profile>default</profile>
      <networks>
        <ip>127.0.0.1</ip>
        <ip>::1</ip>
      </networks>
      <no_password/>
      <access_management>1</access_management>
    </default>
    <admin>
      <profile>default</profile>
      <networks>
        <ip>::/0</ip>
      </networks>
      <password_sha256_hex>{{ sha256sum (secretRead (printf "%s-credentials" (getenv "SERVICE_GROUP_NAME")) (getenv "NAMESPACE") "password") }}</password_sha256_hex>
      <access_management>1</access_management>
    </admin>
  </users>
XML

python3 - "$base_template" "$users_block" "$custom_template" <<'PY'
import re
import sys
from pathlib import Path

base = Path(sys.argv[1]).read_text()
users = Path(sys.argv[2]).read_text().rstrip()
out = re.sub(r"\n\s*<users>.*?</users>", "\n" + users, base, count=1, flags=re.S)
if out == base:
    raise SystemExit("failed to replace <users> block")
out = re.sub(r"\n\s*<max_concurrent_queries>.*?</max_concurrent_queries>", "", out, count=1, flags=re.S)
Path(sys.argv[3]).write_text(out)
PY

kubectl -n "$SMOKE_NAMESPACE" create configmap "${CLICKHOUSE_UNITSET}-config-template" \
  --from-file=clickhouse="$custom_template" \
  --dry-run=client -o yaml > "$configmap_yaml"

kubectl annotate --local -f "$configmap_yaml" \
  kubectl.kubernetes.io/default-container-version="$CLICKHOUSE_VERSION" \
  -o yaml | kubectl apply -f - >/dev/null

log "applying Keeper UnitSet $KEEPER_UNITSET"
cat <<YAML | kubectl -n "$SMOKE_NAMESPACE" apply -f -
apiVersion: upm.syntropycloud.io/v1alpha2
kind: UnitSet
metadata:
  name: ${KEEPER_UNITSET}
  labels:
    upm.api/service-group.name: ${SMOKE_CLUSTER_NAME}
    upm.api/service-group.type: clickhouse-sg
    upm.api/service.type: clickhouse-keeper
spec:
  type: clickhouse-keeper
  version: ${KEEPER_VERSION}
  units: 3
  env:
    - name: AES_SECRET_KEY
      valueFrom:
        secretKeyRef:
          name: ${AGENT_AES_SECRET}
          key: AES_SECRET_KEY
  resources:
    requests:
      cpu: "100m"
      memory: "256Mi"
    limits:
      cpu: "1"
      memory: "1Gi"
  storage:
    - name: data
      size: 2Gi
      storageClassName: ${STORAGE_CLASS_NAME}
      mountPath: /var/lib/clickhouse-keeper
  emptyDir:
    - name: log
      size: 1Gi
      mountPath: /var/log/clickhouse-keeper
  unitService:
    type: ClusterIP
YAML

wait_unitset_ready "$SMOKE_NAMESPACE" "$KEEPER_UNITSET" "3" 1200

log "applying ClickHouse UnitSet $CLICKHOUSE_UNITSET"
cat <<YAML | kubectl -n "$SMOKE_NAMESPACE" apply -f -
apiVersion: upm.syntropycloud.io/v1alpha2
kind: UnitSet
metadata:
  name: ${CLICKHOUSE_UNITSET}
  labels:
    upm.api/service-group.name: ${SMOKE_CLUSTER_NAME}
    upm.api/service-group.type: clickhouse-sg
    upm.api/service.type: clickhouse
  annotations:
    upm.api/clickhouse-keeper.service-name: ${KEEPER_UNITSET}
spec:
  type: clickhouse
  version: ${CLICKHOUSE_VERSION}
  units: ${CLICKHOUSE_REPLICAS}
  env:
    - name: AES_SECRET_KEY
      valueFrom:
        secretKeyRef:
          name: ${AGENT_AES_SECRET}
          key: AES_SECRET_KEY
  resources:
    requests:
      cpu: "500m"
      memory: "1Gi"
    limits:
      cpu: "1"
      memory: "2Gi"
  storage:
    - name: data
      size: 5Gi
      storageClassName: ${STORAGE_CLASS_NAME}
      mountPath: /var/lib/clickhouse
  emptyDir:
    - name: log
      size: 1Gi
      mountPath: /var/log/clickhouse
  unitService:
    type: ClusterIP
YAML

wait_unitset_ready "$SMOKE_NAMESPACE" "$CLICKHOUSE_UNITSET" "$CLICKHOUSE_REPLICAS" 1500

log "starting disposable client pod"
cat <<YAML | kubectl -n "$SMOKE_NAMESPACE" apply -f -
apiVersion: v1
kind: Pod
metadata:
  name: ${CLIENT_POD}
spec:
  restartPolicy: Never
  containers:
    - name: client
      image: quay.io/upmio/clickhouse:${CLICKHOUSE_VERSION}
      imagePullPolicy: IfNotPresent
      command: ["sleep", "3600"]
      volumeMounts:
        - name: credential
          mountPath: /credential
          readOnly: true
  volumes:
    - name: credential
      secret:
        secretName: ${CREDENTIAL_SECRET}
YAML

wait_pod_ready "$SMOKE_NAMESPACE" "$CLIENT_POD" 600

log "credential evidence"
for i in $(seq 0 $((CLICKHOUSE_REPLICAS - 1))); do
  host="${CLICKHOUSE_UNITSET}-${i}-svc"
  if run_success "$host"; then
    printf 'replica-%s generated password login: success\n' "$i"
  else
    printf 'replica-%s generated password login: failed\n' "$i"
    exit 1
  fi

  if run_empty_admin "$host"; then
    printf 'replica-%s admin empty password login: accepted\n' "$i"
    exit 1
  else
    printf 'replica-%s admin empty password login: rejected\n' "$i"
  fi

  if run_empty_default "$host"; then
    printf 'replica-%s default empty password login: accepted\n' "$i"
    exit 1
  else
    printf 'replica-%s default empty password login: rejected\n' "$i"
  fi
done

log "CONFIG_INJECTION smoke test passed"
