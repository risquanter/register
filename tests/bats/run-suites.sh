#!/usr/bin/env bash
# Runs the named BATS suites. Suites A and C run against the built images:
# the two application images are built first, one at a time, and each suite
# starts from a freshly cleared `register` compose stack. Suite B runs the
# Irmin image by itself with `docker run`. Suite D reads the compose definition
# and the Dockerfiles only. Neither B nor D needs an application image, and
# both leave the stack alone.
#
#   tests/bats/run-suites.sh D          suite D only: no image is built
#   tests/bats/run-suites.sh A          suite A only
#   tests/bats/run-suites.sh C A B      suites C, A and B, in that order
#   tests/bats/run-suites.sh all        every suite: D, then C, then B, then A
#
# Before a suite that needs the images, it clears leaked serverIt stacks and
# the application images of earlier versions, since both accumulate on disk
# across runs.
#
# `all` runs the suites in the order of how quickly each can fail: the file
# checks, the in-memory gate, the standalone Irmin image, then the full stack
# that runs on it.
#
# It stops before anything is built or run when a hand-built image that a named
# suite needs is missing: the runner, a builder base, or the Irmin image.
#
# It stops at the first failure, including a failed image build, so a suite
# never starts with an image missing. A missing image would make the suite's
# `docker compose up` build it while the stack starts, overlapping the build's
# memory with the stack's.
set -euo pipefail

cd "$(dirname "$0")/../.."

SUITE_A=tests/bats/suite-a-full-prod.bats
SUITE_B=tests/bats/suite-b-irmin-prod.bats
SUITE_C=tests/bats/suite-c-in-memory.bats
SUITE_D=tests/bats/suite-d-definitions.bats

suites=()
for arg in "$@"; do
  case "$arg" in
    A)   suites+=("$SUITE_A") ;;
    B)   suites+=("$SUITE_B") ;;
    C)   suites+=("$SUITE_C") ;;
    D)   suites+=("$SUITE_D") ;;
    all) suites+=("$SUITE_D" "$SUITE_C" "$SUITE_B" "$SUITE_A") ;;
    *)   echo "unknown argument: $arg (expected A, B, C, D or all)" >&2; exit 2 ;;
  esac
done
if [ "${#suites[@]}" -eq 0 ]; then
  echo "name at least one suite: A, B, C, D or all" >&2
  exit 2
fi

# Whether a suite starts the `register` compose stack from the built
# application images. Suite B starts one Irmin container outside compose, and
# suite D reads files only.
starts_stack() {
  case "$1" in
    "$SUITE_A"|"$SUITE_C") return 0 ;;
    "$SUITE_B"|"$SUITE_D") return 1 ;;
  esac
}

# An unreachable daemon stops the run here with Docker's own error. The image
# check below would report it as a missing image.
docker info >/dev/null

# The runner image, the two builder bases and the Irmin image are built on this
# machine, and their names carry no registry host. Docker sends such a name to
# Docker Hub when the machine does not hold the image, so a missing one stops
# the run here, before any build or `docker run` can pull it.
require_local_image() {
  if ! docker image inspect "$1" >/dev/null 2>&1; then
    echo "missing image $1; build it first: $2" >&2
    exit 1
  fi
}

require_local_image local/bats-runner:1.14 \
  "docker build -f containers/dev/Dockerfile.bats-runner -t local/bats-runner:1.14 containers/dev/"

# Whether any named suite runs against the built application images. Suite A's
# stack builds the Irmin image on the Irmin builder, and suite B runs the Irmin
# image as it stands.
needs_images=no
for suite in "${suites[@]}"; do
  if starts_stack "$suite"; then needs_images=yes; fi
  case "$suite" in
    "$SUITE_A")
      require_local_image local/irmin-builder:3.11-p2 \
        "docker build -f containers/builders/Dockerfile.irmin-builder -t local/irmin-builder:3.11-p2 containers/builders/" ;;
    "$SUITE_B")
      require_local_image local/irmin-prod:3.11-p2 \
        "docker build -f containers/prod/Dockerfile.irmin-prod -t local/irmin-prod:3.11-p2 containers/prod/" ;;
    "$SUITE_C"|"$SUITE_D") ;;
  esac
done

case "$needs_images" in
  yes)
    # `register-server` is built on the GraalVM builder.
    require_local_image local/graalvm-builder:25 \
      "docker build -f containers/builders/Dockerfile.graalvm-builder -t local/graalvm-builder:25 containers/builders/"

    # Each serverIt spec starts its own `register_it_<id>` stack for Irmin or
    # `register_it_authz_<id>` stack for SpiceDB. An interrupted run leaves the
    # containers, networks and volumes behind. The name filter matches both,
    # and images are kept, so nothing is rebuilt or pulled.
    echo "==> clearing leaked register_it_ containers, networks and volumes"
    docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f
    docker network ls --filter name=register_it_ -q | xargs -r docker network rm
    docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm

    # Every version bump tags a new pair of application images. Tags of other
    # versions are removed. An image still used by a container is left in
    # place and does not stop the run.
    app_version=$(sed -n 's/^APP_VERSION=//p' .env)
    : "${app_version:?APP_VERSION is missing from .env}"
    echo "==> removing local/register-server and local/frontend tags other than $app_version"
    docker images --format '{{.Repository}}:{{.Tag}}' \
      | { grep -E '^local/(register-server|frontend):' || true; } \
      | { grep -vxF -e "local/register-server:$app_version" -e "local/frontend:$app_version" || true; } \
      | xargs -r docker rmi \
      || echo "some earlier images are still used by a container and were left in place" >&2

    # The full log goes to the file. The screen shows each build step as it
    # starts and finishes, native-image's `Peak RSS` line, and any error. The
    # build's status is read from the first element of the pipeline, since
    # grep finding no line is not a failure.
    echo "==> building register-server (full log: /tmp/register-server-build.log)"
    set +e
    docker compose build --progress=plain register-server 2>&1 \
      | tee /tmp/register-server-build.log \
      | grep --line-buffered -E '^#[0-9]+ (\[|DONE)|Peak RSS|ERROR|^#[0-9]+ [0-9.]+ Error:'
    build_status=${PIPESTATUS[0]}
    set -e
    if [ "$build_status" -ne 0 ]; then
      echo "register-server build failed; log in /tmp/register-server-build.log" >&2
      exit 1
    fi
    echo "==> building frontend"
    docker compose --profile frontend build frontend
    ;;
  no)
    echo "==> no named suite needs an application image: nothing is built"
    ;;
esac

# The socket of the daemon the Docker CLI talks to. On a rootless daemon the
# socket belongs to user 0 inside a container, which is the invoking user on
# the host, so the runner runs as user 0 there. On a root daemon the runner
# keeps its own user and joins the socket's group.
docker_socket=${DOCKER_HOST:-unix:///var/run/docker.sock}
docker_socket=${docker_socket#unix://}
if docker info --format '{{.SecurityOptions}}' | grep -q rootless; then
  runner_user=(--user 0:0)
else
  runner_user=(--group-add "$(stat -c '%g' "$docker_socket")")
fi

for suite in "${suites[@]}"; do
  echo "==> running $suite"
  # A suite that does not start the `register` stack leaves a running one as
  # it is.
  if starts_stack "$suite"; then
    docker compose -p register down -v --remove-orphans 2>/dev/null || true
  fi
  docker run --rm --userns=host --network host \
    "${runner_user[@]}" -e HOME=/tmp \
    -v "$docker_socket":/var/run/docker.sock \
    -v "$(dirname "$(pwd)")":"$(dirname "$(pwd)")" -w "$(pwd)" \
    local/bats-runner:1.14 "$suite"
done
