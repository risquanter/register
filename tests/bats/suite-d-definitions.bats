#!/usr/bin/env bats
# ============================================================================
# Suite D — The compose definition and the Dockerfiles
# ============================================================================
# Reads:   docker-compose.yml as compose resolves it, the Dockerfiles under
#          containers/, and tests/bats/run-suites.sh.
# Purpose: The settings that decide who can reach a service and what a
#          container may do. Every test reads files. None starts a container
#          or builds an image, so the suite runs in seconds.
#
# Run:     tests/bats/run-suites.sh D
# Prereq:  The runner image local/bats-runner:1.14. No application image.
# ============================================================================

# The resolved compose definition of every service, under every profile, so a
# service in a profile added later is read too.
all_services() {
    docker compose --profile '*' config --format json
}

# ============================================================================
# Compose port exposure
# ============================================================================
# The collector's OTLP receivers take no credential, so compose must not
# publish them, and its metrics ports are published on the loopback address
# only.
@test "D01: the collector publishes no OTLP receiver and binds its metrics ports to 127.0.0.1" {
    local ports
    ports="$(all_services | jq -c '.services["otel-collector"].ports')"
    echo "$ports" | jq -e '(map(select(.target == 4317 or .target == 4318)) | length == 0) and all(.host_ip == "127.0.0.1")' \
        || { echo "collector ports: $ports" >&2; return 1; }
}

# register-server and the frontend are the entries a client is designed to
# call, so they alone may be published on every host interface. Each other
# service, including one added later, publishes on the loopback address only.
# The test first checks that the definition holds the services behind a
# profile, so a compose release that resolved no profile fails here.
@test "D02: only register-server and the frontend publish a port beyond 127.0.0.1" {
    local names ports
    names="$(all_services | jq -c '.services | keys')"
    echo "$names" | jq -e 'contains(["frontend", "irmin", "otel-collector", "postgres", "register-server"])' \
        || { echo "resolved services: $names" >&2; return 1; }
    ports="$(all_services \
        | jq -c '[.services | to_entries[] | select(.key != "register-server" and .key != "frontend") | {service: .key, port: .value.ports[]?} | {service, host_ip: .port.host_ip, published: .port.published}]')"
    echo "$ports" | jq -e 'all(.host_ip == "127.0.0.1")' \
        || { echo "published ports: $ports" >&2; return 1; }
}

# ============================================================================
# Compose container hardening
# ============================================================================
# These checks read the resolved compose definition of every service. Each one
# fails on the first service that lacks the setting, including a service added
# later.

@test "D03: every service drops all capabilities, has a read-only root filesystem and sets no-new-privileges" {
    local cfg
    cfg="$(all_services)"
    echo "$cfg" | jq -e '[.services[] | (.cap_drop == ["ALL"]) and (.read_only == true) and ((.security_opt // []) | index("no-new-privileges:true") != null)] | all' \
        || { echo "$cfg" | jq -c '.services | to_entries[] | {service: .key, cap_drop: .value.cap_drop, read_only: .value.read_only, security_opt: .value.security_opt}' >&2; return 1; }
}

# A read-only mount of a directory that holds the Docker socket still lets a
# process connect to the socket, so every host path a service mounts must lie
# inside the checkout.
@test "D04: no service is privileged, shares a host namespace, adds a capability or a device, mounts the Docker socket or a host path outside the checkout, or replaces a security profile" {
    local cfg root
    cfg="$(all_services)"
    root="$(cd "${BATS_TEST_DIRNAME}/../.." && pwd)"
    echo "$cfg" | jq -e --arg root "$root/" '[.services[] | ((.privileged // false) == false) and ((.pid // "") == "") and ((.ipc // "") == "") and ((.network_mode // "") == "") and ((.cap_add // []) | length == 0) and ((.devices // []) | length == 0) and ([.volumes[]? | select((.source // "") | test("docker\\.sock"))] | length == 0) and ([.volumes[]? | select(.type == "bind") | select(.source | startswith($root) | not)] | length == 0) and ([(.security_opt // [])[] | select(test("seccomp|apparmor"))] | length == 0)] | all' \
        || { echo "$cfg" | jq -c '.services | to_entries[] | {service: .key, privileged: .value.privileged, pid: .value.pid, ipc: .value.ipc, network_mode: .value.network_mode, cap_add: .value.cap_add, devices: .value.devices, security_opt: .value.security_opt, volumes: .value.volumes}' >&2; return 1; }
}

@test "D05: every host path a service mounts is mounted read-only" {
    local cfg
    cfg="$(all_services)"
    echo "$cfg" | jq -e '[.services[].volumes[]? | select(.type == "bind") | .read_only == true] | all' \
        || { echo "$cfg" | jq -c '[.services[].volumes[]? | select(.type == "bind")]' >&2; return 1; }
}

# ============================================================================
# Image bases
# ============================================================================
@test "D06: every image that is not built locally is named with a digest" {
    local cfg
    cfg="$(all_services)"
    echo "$cfg" | jq -e '[.services[].image | select(startswith("local/") | not) | test("@sha256:[0-9a-f]{64}$")] | all' \
        || { echo "$cfg" | jq -c '[.services[].image]' >&2; return 1; }
}

# The last FROM line of a Dockerfile names the base of the image that runs.
# Docker reads the instruction in any letter case and after leading spaces.
@test "D07: the runtime stage of every production image starts from a base named with a digest" {
    local file last
    for file in "${BATS_TEST_DIRNAME}"/../../containers/prod/Dockerfile.*; do
        last="$(grep -iE '^[[:space:]]*FROM[[:space:]]' "$file" | tail -n 1)"
        [[ "$last" =~ @sha256:[0-9a-f]{64} ]] || { echo "$file: $last" >&2; return 1; }
    done
}

# A base named `local/<name>` carries no registry host, so Docker asks Docker
# Hub for it when the machine does not hold the image. run-suites.sh stops the
# run when an image it names in a `require_local_image` call is missing, so
# every such base must be named there. The image is the first word after FROM
# that is not an option such as `--platform`.
@test "D08: run-suites.sh requires every local/ base a Dockerfile starts from" {
    local root bases base
    root="${BATS_TEST_DIRNAME}/../.."
    bases="$(find "$root/containers" -name 'Dockerfile*' -exec awk \
        'tolower($1) == "from" { image = ($2 ~ /^--/) ? $3 : $2; if (image ~ /^local\//) print image }' {} + \
        | sort -u)"
    [ -n "$bases" ] || { echo "no local/ base found under containers/" >&2; return 1; }
    for base in $bases; do
        grep -qF "require_local_image $base " "$root/tests/bats/run-suites.sh" \
            || { echo "no require_local_image call names $base" >&2; return 1; }
    done
}
