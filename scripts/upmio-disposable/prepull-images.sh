#!/usr/bin/env bash
set -Eeuo pipefail

KIND_NODE_IMAGE="${KIND_NODE_IMAGE:-kindest/node:v1.33.1}"
KIND_CLUSTER_NAME="${KIND_CLUSTER_NAME:-upmio-credential-lab}"
CLICKHOUSE_VERSION="${CLICKHOUSE_VERSION:-26.3.9.8}"
KEEPER_VERSION="${KEEPER_VERSION:-26.3.9.8}"
DOCKER_PLATFORM="${DOCKER_PLATFORM:-}"
LOAD_INTO_KIND="${LOAD_INTO_KIND:-true}"

workload_images=(
  "quay.io/upmio/unit-operator:v1.1.0"
  "quay.io/upmio/unit-agent:v1.1.0"
  "quay.io/upmio/clickhouse:${CLICKHOUSE_VERSION}"
  "quay.io/upmio/clickhouse-agent:26.3"
  "quay.io/upmio/clickhouse-keeper:${KEEPER_VERSION}"
)

images=(
  "$KIND_NODE_IMAGE"
  "${workload_images[@]}"
)

pull_one() {
  local image="$1"
  printf '[prepull] pulling %s\n' "$image"
  if [[ -n "$DOCKER_PLATFORM" ]]; then
    docker pull --platform "$DOCKER_PLATFORM" "$image"
  else
    docker pull "$image"
  fi
}

command -v docker >/dev/null 2>&1 || {
  printf '[prepull] ERROR: missing required command: docker\n' >&2
  exit 1
}
command -v kind >/dev/null 2>&1 || {
  printf '[prepull] ERROR: missing required command: kind\n' >&2
  exit 1
}

docker info >/dev/null 2>&1 || {
  printf '[prepull] ERROR: Docker is not reachable. Start Docker Desktop first.\n' >&2
  exit 1
}

for image in "${images[@]}"; do
  pull_one "$image"
done

if [[ "$LOAD_INTO_KIND" == "true" ]]; then
  if kind get clusters 2>/dev/null | grep -Fxq "$KIND_CLUSTER_NAME"; then
    for image in "${workload_images[@]}"; do
      printf '[prepull] loading %s into Kind cluster %s\n' "$image" "$KIND_CLUSTER_NAME"
      if ! kind load docker-image "$image" --name "$KIND_CLUSTER_NAME"; then
        node_container="${KIND_CLUSTER_NAME}-control-plane"
        printf '[prepull] WARN: kind load failed for %s; trying direct containerd import\n' "$image" >&2
        if ! docker save "$image" | docker exec -i "$node_container" ctr --namespace=k8s.io images import --digests --snapshotter=overlayfs -; then
          printf '[prepull] WARN: failed to load %s into Kind; Kubernetes may still pull it from the registry\n' "$image" >&2
        fi
      fi
    done
  else
    printf '[prepull] Kind cluster %s not found; skipping kind load\n' "$KIND_CLUSTER_NAME"
  fi
fi

printf '[prepull] done\n'
