#!/usr/bin/env bash
set -Eeuo pipefail

KIND_CLUSTER_NAME="${KIND_CLUSTER_NAME:-upmio-credential-lab}"
SMOKE_NAMESPACE="${SMOKE_NAMESPACE:-upmio-cred-smoke}"
DELETE_KIND_CLUSTER="${DELETE_KIND_CLUSTER:-false}"

log() {
  printf '[cleanup] %s\n' "$*"
}

if command -v kubectl >/dev/null 2>&1; then
  if kubectl config get-contexts "kind-$KIND_CLUSTER_NAME" >/dev/null 2>&1; then
    kubectl config use-context "kind-$KIND_CLUSTER_NAME" >/dev/null || true
    kubectl delete namespace "$SMOKE_NAMESPACE" --ignore-not-found --wait=false || true
  fi
fi

if [[ "$DELETE_KIND_CLUSTER" == "true" ]] && command -v kind >/dev/null 2>&1; then
  if kind get clusters 2>/dev/null | grep -Fxq "$KIND_CLUSTER_NAME"; then
    log "deleting Kind cluster $KIND_CLUSTER_NAME"
    kind delete cluster --name "$KIND_CLUSTER_NAME"
  fi
fi

log "done"
