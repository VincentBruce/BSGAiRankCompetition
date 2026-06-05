#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

KIND_CLUSTER_NAME="${KIND_CLUSTER_NAME:-upmio-credential-lab}"
KIND_NODE_IMAGE="${KIND_NODE_IMAGE:-kindest/node:v1.33.1}"
UPM_NAMESPACE="${UPM_NAMESPACE:-upm-system}"
SKIP_KIND_CREATE="${SKIP_KIND_CREATE:-false}"
PREPULL_KIND_NODE="${PREPULL_KIND_NODE:-true}"

UNIT_OPERATOR_CHART="$ROOT_DIR/docs/reference/unit-operator/charts/unit-operator"
CLICKHOUSE_CHART="$ROOT_DIR/docs/reference/upm-packages/clickhouse/26.3.9.8/charts"
KEEPER_CHART="$ROOT_DIR/docs/reference/upm-packages/clickhouse-keeper/26.3.9.8/charts"

log() {
  printf '[bootstrap] %s\n' "$*"
}

die() {
  printf '[bootstrap] ERROR: %s\n' "$*" >&2
  exit 1
}

need_cmd() {
  command -v "$1" >/dev/null 2>&1 || die "missing required command: $1"
}

copy_chart() {
  local src="$1"
  local dst="$2"
  rm -rf "$dst"
  mkdir -p "$(dirname "$dst")"
  cp -R "$src" "$dst"
}

build_deps() {
  local chart="$1"
  log "building Helm dependencies for $(basename "$chart")"
  helm dependency build "$chart" \
    --repository-config "$HELM_REPOSITORY_CONFIG" \
    --repository-cache "$HELM_REPOSITORY_CACHE" >/dev/null
}

need_cmd docker
need_cmd kind
need_cmd kubectl
need_cmd helm
need_cmd openssl

[[ -d "$UNIT_OPERATOR_CHART" ]] || die "missing unit-operator chart: $UNIT_OPERATOR_CHART"
[[ -d "$CLICKHOUSE_CHART" ]] || die "missing clickhouse chart: $CLICKHOUSE_CHART"
[[ -d "$KEEPER_CHART" ]] || die "missing clickhouse-keeper chart: $KEEPER_CHART"

docker info >/dev/null 2>&1 || die "Docker is not reachable. Start Docker Desktop first."

if [[ "$SKIP_KIND_CREATE" != "true" ]]; then
  if ! kind get clusters | grep -Fxq "$KIND_CLUSTER_NAME"; then
    if [[ "$PREPULL_KIND_NODE" == "true" ]]; then
      log "pre-pulling Kind node image $KIND_NODE_IMAGE"
      docker pull "$KIND_NODE_IMAGE"
    fi
    log "creating Kind cluster $KIND_CLUSTER_NAME"
    kind create cluster --name "$KIND_CLUSTER_NAME" --image "$KIND_NODE_IMAGE"
  else
    log "Kind cluster $KIND_CLUSTER_NAME already exists"
  fi
fi

kubectl config use-context "kind-$KIND_CLUSTER_NAME" >/dev/null
kubectl cluster-info >/dev/null

tmpdir="$(mktemp -d /tmp/upmio-bootstrap.XXXXXX)"
trap 'rm -rf "$tmpdir"' EXIT
HELM_REPOSITORY_CONFIG="$tmpdir/repositories.yaml"
HELM_REPOSITORY_CACHE="$tmpdir/helm-cache"
mkdir -p "$HELM_REPOSITORY_CACHE"

log "using temporary Helm repository config"
helm repo add bitnami https://charts.bitnami.com/bitnami \
  --repository-config "$HELM_REPOSITORY_CONFIG" \
  --repository-cache "$HELM_REPOSITORY_CACHE" >/dev/null
helm repo update \
  --repository-config "$HELM_REPOSITORY_CONFIG" \
  --repository-cache "$HELM_REPOSITORY_CACHE" >/dev/null

copy_chart "$UNIT_OPERATOR_CHART" "$tmpdir/unit-operator"
copy_chart "$CLICKHOUSE_CHART" "$tmpdir/clickhouse"
copy_chart "$KEEPER_CHART" "$tmpdir/clickhouse-keeper"

build_deps "$tmpdir/unit-operator"
build_deps "$tmpdir/clickhouse"
build_deps "$tmpdir/clickhouse-keeper"

log "creating disposable webhook TLS secret for unit-operator"
kubectl get namespace "$UPM_NAMESPACE" >/dev/null 2>&1 || kubectl create namespace "$UPM_NAMESPACE" >/dev/null
certdir="$tmpdir/unit-operator-webhook-cert"
mkdir -p "$certdir"
openssl req -x509 -newkey rsa:2048 -nodes \
  -keyout "$certdir/tls.key" \
  -out "$certdir/tls.crt" \
  -days 365 \
  -subj "/CN=unit-operator-webhook-service.$UPM_NAMESPACE.svc" \
  -addext "subjectAltName=DNS:unit-operator-webhook-service,DNS:unit-operator-webhook-service.$UPM_NAMESPACE,DNS:unit-operator-webhook-service.$UPM_NAMESPACE.svc,DNS:unit-operator-webhook-service.$UPM_NAMESPACE.svc.cluster.local" \
  >/dev/null 2>&1
kubectl -n "$UPM_NAMESPACE" create secret tls unit-operator-webhook-server-certs \
  --cert="$certdir/tls.crt" \
  --key="$certdir/tls.key" \
  --dry-run=client \
  -o yaml | kubectl apply -f - >/dev/null
kubectl -n "$UPM_NAMESPACE" delete pod \
  -l app.kubernetes.io/instance=unit-operator,app.kubernetes.io/name=unit-operator \
  --ignore-not-found \
  --wait=false >/dev/null

log "installing unit-operator into namespace $UPM_NAMESPACE"
helm upgrade --install unit-operator "$tmpdir/unit-operator" \
  --namespace "$UPM_NAMESPACE" \
  --create-namespace \
  --set webhook.enabled=false \
  --set webhook.certManager.enabled=false \
  --wait \
  --timeout 5m

kubectl -n "$UPM_NAMESPACE" rollout status deployment/unit-operator --timeout=5m

log "installing ClickHouse package charts into namespace $UPM_NAMESPACE"
helm upgrade --install clickhouse-keeper-26-3-9-8 "$tmpdir/clickhouse-keeper" \
  --namespace "$UPM_NAMESPACE" \
  --wait \
  --timeout 3m

helm upgrade --install clickhouse-26-3-9-8 "$tmpdir/clickhouse" \
  --namespace "$UPM_NAMESPACE" \
  --wait \
  --timeout 3m

kubectl -n "$UPM_NAMESPACE" get podtemplate clickhouse-keeper-26.3.9.8 >/dev/null
kubectl -n "$UPM_NAMESPACE" get podtemplate clickhouse-26.3.9.8 >/dev/null
kubectl -n "$UPM_NAMESPACE" get configmap clickhouse-keeper-26.3.9.8-config-template >/dev/null
kubectl -n "$UPM_NAMESPACE" get configmap clickhouse-26.3.9.8-config-template >/dev/null

log "ready"
log "context: kind-$KIND_CLUSTER_NAME"
log "manager namespace: $UPM_NAMESPACE"
