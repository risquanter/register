#!/usr/bin/env bats
# ============================================================================
# Suite A — End-to-End: Frontend → Server → Irmin
# ============================================================================
# Compose: local/frontend:${APP_VERSION} + local/register-server:${APP_VERSION}
#          + local/irmin-prod:3.11-p2
# Profile: --profile persistence --profile frontend
# Purpose: True end-to-end validation. The server is configured with
#          REGISTER_REPOSITORY_TYPE=irmin so workspace data flows through
#          nginx → register-server → Irmin. Tests verify that data created
#          via the public API is actually persisted in Irmin by querying
#          Irmin's GraphQL endpoint directly.
#
# Run:     tests/bats/run-suites.sh A
# Prereq:  local/irmin-builder:3.11-p2 built. The stack builds the Irmin image
#          on it, and run-suites.sh builds the server and frontend images
#          first.
# ============================================================================

# How long nginx keeps a resolved backend address, plus one second. It matches
# `resolver … valid=30s` in containers/prod/Dockerfile.frontend-prod.
NGINX_RESOLVER_CACHE_SECONDS=31

setup_file() {
    # Wire the server to Irmin for real persistence (default is in-memory).
    export REGISTER_REPOSITORY_TYPE=irmin
    # Compose-internal URL: the server container resolves 'irmin' via Docker DNS.
    export IRMIN_URL="http://irmin:8080"

    docker compose --profile persistence --profile frontend up -d --wait 2>&1 || {
        echo "Failed to start compose services" >&2
        docker compose --profile persistence --profile frontend logs 2>&1
        return 1
    }

    load helpers/setup

    wait_for_graphql "http://localhost:${IRMIN_PORT}/graphql" 30
    wait_for_url "${REGISTER_URL}/health" 30
    wait_for_url "${FRONTEND_URL}/" 30
}

teardown_file() {
    docker compose --profile persistence --profile frontend down -v 2>&1
}

setup() {
    load helpers/setup
}

# A08 stops register-server. When it fails before its own restart, the tests
# after it would run against a stack with no server, so the restart is repeated
# here. Starting a running container changes nothing.
teardown() {
    case "$BATS_TEST_DESCRIPTION" in
        A08:*)
            docker compose start register-server 2>&1
            wait_for_url "${REGISTER_URL}/health" 30
            ;;
    esac
}

# ============================================================================
# Service health — all three containers operational
# ============================================================================

@test "A01: all services healthy — Irmin, server, frontend" {
    # Irmin GraphQL
    local irmin_status
    irmin_status=$(curl -s -o /dev/null -w '%{http_code}' \
        -X POST "http://localhost:${IRMIN_PORT}/graphql" \
        -H 'Content-Type: application/json' \
        -d '{"query":"{ __typename }"}')
    [[ "$irmin_status" == "200" ]]

    # Register server
    local server_status server_body
    server_status=$(curl -s -o /dev/null -w '%{http_code}' "${REGISTER_URL}/health")
    server_body=$(curl -s "${REGISTER_URL}/health")
    [[ "$server_status" == "200" ]]
    [[ "$server_body" == *"Healthy"* ]]

    # Frontend nginx
    local frontend_status frontend_body
    frontend_status=$(curl -s -o /dev/null -w '%{http_code}' "${FRONTEND_URL}/")
    frontend_body=$(curl -s "${FRONTEND_URL}/")
    [[ "$frontend_status" == "200" ]]
    [[ "$frontend_body" == *"<html"* ]] || [[ "$frontend_body" == *"<!doctype"* ]] || [[ "$frontend_body" == *"<!DOCTYPE"* ]]
}

# ============================================================================
# E2E persistence: nginx → server → Irmin
# ============================================================================

# --------------------------------------------------------------------------
# irmin_meta_path TREE_ID — resolve the workspace-scoped meta path for a tree.
# The server stores metadata at workspaces/{wsId}/risk-trees/{treeId}/meta;
# the HTTP API never exposes wsId, so locate the path by listing the store.
# --------------------------------------------------------------------------
irmin_meta_path() {
    local tree_id="$1"
    curl -s -X POST "http://localhost:${IRMIN_PORT}/graphql" \
        -H 'Content-Type: application/json' \
        -d '{"query":"{ main { tree { get_tree(path: \"workspaces\") { list_contents_recursively { path } } } } }"}' \
      | jq -r --arg t "$tree_id" \
          '.data.main.tree.get_tree.list_contents_recursively[].path
           | select(endswith("/risk-trees/" + $t + "/meta"))' \
      | head -1 | sed 's|^/||'
}

irmin_get() {
    local path="$1"
    curl -s -X POST "http://localhost:${IRMIN_PORT}/graphql" \
        -H 'Content-Type: application/json' \
        -d "{\"query\":\"{ main { tree { get(path: \\\"${path}\\\") } } }\"}" \
      | jq -r '.data.main.tree.get'
}

@test "A02: workspace created via nginx is persisted to Irmin" {
    # Create workspace through the frontend (nginx) entry point.
    create_workspace "${FRONTEND_URL}"

    # Verify the tree landed in Irmin by querying Irmin directly.
    local meta_path meta_value
    meta_path=$(irmin_meta_path "$TREE_ID")
    [[ -n "$meta_path" ]]

    meta_value=$(irmin_get "$meta_path")
    [[ "$meta_value" != "null" ]]
    [[ -n "$meta_value" ]]
}

@test "A03: tree metadata in Irmin has expected structure" {
    create_workspace "${FRONTEND_URL}"

    # Read the raw metadata JSON from Irmin
    local meta_path meta_json
    meta_path=$(irmin_meta_path "$TREE_ID")
    [[ -n "$meta_path" ]]
    meta_json=$(irmin_get "$meta_path")

    # The stored value is a JSON string — parse it and check fields
    local id name rootId seedVarHighWater
    id=$(echo "$meta_json" | jq -r '.id')
    name=$(echo "$meta_json" | jq -r '.name')
    rootId=$(echo "$meta_json" | jq -r '.rootId')
    seedVarHighWater=$(echo "$meta_json" | jq -r '.seedVarHighWater')

    [[ "$id" == "$TREE_ID" ]]
    [[ -n "$name" ]]
    [[ "$name" != "null" ]]
    [[ -n "$rootId" ]]
    [[ "$rootId" != "null" ]]
    # The highest seed assigned in the tree: present and positive
    [[ "$seedVarHighWater" =~ ^[0-9]+$ ]]
    [[ "$seedVarHighWater" -ge 1 ]]
}

@test "A04: list risk-trees via nginx returns Irmin-persisted data" {
    create_workspace "${FRONTEND_URL}"

    # List trees through the full stack: nginx → server → Irmin → response
    local response count
    response=$(curl -s -H 'Accept: application/json' -H 'X-Branch: main' \
        "${FRONTEND_URL}/w/${WORKSPACE_KEY}/risk-trees")
    count=$(echo "$response" | jq '.trees | length')
    [[ "$count" -ge 1 ]]

    # The tree ID in the API response should match what we created
    local first_id
    first_id=$(echo "$response" | jq -r '.trees[0].id')
    [[ "$first_id" == "$TREE_ID" ]]
}

@test "A05: get tree by ID via nginx returns Irmin-persisted tree" {
    create_workspace "${FRONTEND_URL}"

    # Fetch a specific tree through the full stack
    local status response tree_id tree_name
    status=$(curl -s -o /dev/null -w '%{http_code}' \
        -H 'Accept: application/json' -H 'X-Branch: main' \
        "${FRONTEND_URL}/w/${WORKSPACE_KEY}/risk-trees/${TREE_ID}")
    response=$(curl -s -H 'Accept: application/json' -H 'X-Branch: main' \
        "${FRONTEND_URL}/w/${WORKSPACE_KEY}/risk-trees/${TREE_ID}")

    [[ "$status" == "200" ]]

    tree_id=$(echo "$response" | jq -r '.id')
    tree_name=$(echo "$response" | jq -r '.name')
    [[ "$tree_id" == "$TREE_ID" ]]
    [[ -n "$tree_name" ]]
    [[ "$tree_name" != "null" ]]
}

# ============================================================================
# Example staging scripts — curl and HTTPie variants must stay in step
# ============================================================================
# These scripts build a workspace whose tree carries a known commit history,
# which the Analyze history slider needs. They live here rather than in the
# in-memory suite because commit history requires the Irmin backend — the
# in-memory repository keeps none.
#
# Unlike the demo scripts they issue no queries, so there is no evaluated-query
# count to assert. What they do print is a summary naming exactly what they
# built, and the markers below are that summary. Both client variants are
# checked against the same markers, so the two examples cannot drift apart or
# fall behind an API change without a test going red.

run_staging_script() {
    local script="$1"
    local path="${BATS_TEST_DIRNAME}/../../examples/${script}"
    [[ -f "$path" ]] || { echo "missing script: $path" >&2; return 1; }

    local output
    output=$(bash "$path" "${FRONTEND_URL}" 2>&1) || {
        echo "$output" >&2
        return 1
    }

    local marker
    for marker in \
        "Workspace key" \
        "Tree ID" \
        "Branch main   : 6 commits" \
        "Branch mitig. : + M1, M2 on top of the fork" \
        "pre-insider-audit : forked from commit C2" \
        "Open in app"
    do
        if ! echo "$output" | grep -q "$marker"; then
            echo "expected summary line missing: ${marker}" >&2
            echo "$output" >&2
            return 1
        fi
    done

    # A jq parse error, or a null where an id or key belongs, means a response
    # was not the JSON the script expected.
    if echo "$output" | grep -qE 'parse error|Invalid value for|: null'; then
        echo "$output" >&2
        return 1
    fi
}

@test "A06: examples/stage-history-slider-curl.sh stages the full commit history" {
    run_staging_script stage-history-slider-curl.sh
}

@test "A07: examples/stage-history-slider-httpie.sh stages the full commit history" {
    require_httpie
    run_staging_script stage-history-slider-httpie.sh
}

# ============================================================================
# Secrets in logs — the workspace key never reaches the frontend's log or
# register-server's
# ============================================================================

@test "A08: the frontend's and register-server's logs hold no workspace key" {
    create_workspace "${FRONTEND_URL}"

    # A proxied API request carrying the key in its path and in its Referer.
    curl -s -o /dev/null -H "Referer: ${FRONTEND_URL}/w/${WORKSPACE_KEY}/" \
        "${FRONTEND_URL}/w/${WORKSPACE_KEY}/risk-trees"
    # A browser navigation, which nginx answers with the SPA shell.
    curl -s -o /dev/null -H "Accept: text/html" "${FRONTEND_URL}/w/${WORKSPACE_KEY}"
    # A proxied request while register-server is down, which nginx answers 502.
    # nginx still holds the address it resolved for the request above. Sent
    # inside that window, the request goes to an address nothing holds any
    # more, and nginx answers 504 after its 60-second connect timeout. Sent
    # after it, nginx resolves the name again, finds no such host, and answers
    # 502 at once.
    docker compose stop register-server 2>&1
    sleep "${NGINX_RESOLVER_CACHE_SECONDS}"
    local asked=$SECONDS
    status=$(curl -s -o /dev/null -w '%{http_code}' "${FRONTEND_URL}/w/${WORKSPACE_KEY}/risk-trees")
    local answered_after=$((SECONDS - asked))

    # BATS prints these lines only when the test fails.
    echo "nginx answered ${status} after ${answered_after}s while register-server was stopped"
    docker compose --profile persistence --profile frontend logs --tail 5 frontend 2>&1 \
        | sed "s/${WORKSPACE_KEY}/<the key>/g"
    [ "$status" = "502" ]
    logs=$(docker compose --profile persistence --profile frontend logs frontend 2>&1)
    [[ "$logs" == *'/w/<key>/risk-trees'* ]]
    [[ "$logs" != *"${WORKSPACE_KEY}"* ]]
    # register-server received the same requests. Its log holds lines and
    # the key in none of them.
    local server_logs
    server_logs=$(docker compose --profile persistence --profile frontend logs register-server 2>&1)
    [[ -n "$server_logs" ]]
    [[ "$server_logs" != *"${WORKSPACE_KEY}"* ]]
}

# ============================================================================
# The running containers — their users and their published ports
# ============================================================================
# These checks read the running containers from the Docker daemon, so they
# show what was started and not only what the compose file asks for.

# The user is the one the container is configured to start as: the USER line
# of its image, or the `user:` of its compose service.
@test "A12: no container of the stack starts as root" {
    local ids id name user
    ids="$(docker compose --profile persistence --profile frontend ps -q)"
    [[ -n "$ids" ]] || { echo "the stack runs no container" >&2; return 1; }
    for id in $ids; do
        name="$(docker inspect --format '{{.Name}}' "$id")"
        user="$(docker inspect --format '{{.Config.User}}' "$id")"
        [[ -n "$user" && "$user" != "0" && "$user" != "root" && "$user" != 0:* && "$user" != root:* ]] \
            || { echo "${name} starts as user '${user}'" >&2; return 1; }
    done
}

# register-server and the frontend are the entries a client is designed to
# call. Irmin and PostgreSQL are published on the loopback address only. A
# port published on every interface is listed once, for IPv4 and IPv6 alike.
@test "A13: the running stack publishes exactly the expected host ports" {
    local published expected
    published="$(docker compose --profile persistence --profile frontend ps -q \
        | xargs docker inspect --format '{{json .NetworkSettings.Ports}}' \
        | jq -r 'to_entries[] | (.value // [])[] | "\(.HostIp | if . == "::" then "0.0.0.0" else . end):\(.HostPort)"' \
        | LC_ALL=C sort -u)"
    expected="$(printf '%s\n' \
        "0.0.0.0:${FRONTEND_PORT}" \
        "0.0.0.0:${REGISTER_PORT}" \
        "0.0.0.0:${REGISTER_HEALTH_PORT}" \
        "127.0.0.1:5432" \
        "127.0.0.1:${IRMIN_PORT}" \
        | LC_ALL=C sort -u)"
    [ "$published" = "$expected" ] || { echo "published: ${published}" >&2; echo "expected: ${expected}" >&2; return 1; }
}

# ============================================================================
# Mitigation walkthrough scripts — curl and HTTPie variants must stay in step
# ============================================================================
# These scripts are what docs/user/GUIDED-TOUR.md tells a reader to
# run. They live here rather than in the in-memory suite because they read the
# tree's commit history and fork a scenario, and both need the Irmin backend.
#
# Every figure in the scripts' summary is read back from the server at the end
# of the run. So the markers below check what the server holds: the commits on
# each branch, the mitigations stored on each, and the stale statement appearing
# and clearing.

run_mitigation_walkthrough() {
    local script="$1"
    local path="${BATS_TEST_DIRNAME}/../../examples/${script}"
    [[ -f "$path" ]] || { echo "missing script: $path" >&2; return 1; }

    local output
    output=$(bash "$path" "${FRONTEND_URL}" 2>&1) || {
        echo "$output" >&2
        return 1
    }

    local marker
    for marker in \
        "Workspace key" \
        "Tree ID" \
        "Branch main   : 3 commits, 0 mitigations" \
        "with-controls : 7 commits, 4 mitigations" \
        "Stale         : 1 after the re-estimate, 0 after re-affirming" \
        "Open in app"
    do
        if ! echo "$output" | grep -q "$marker"; then
            echo "expected summary line missing: ${marker}" >&2
            echo "$output" >&2
            return 1
        fi
    done

    # The script issues eight queries about the mitigations. A rejected
    # query prints no verdict line.
    local verdicts
    verdicts=$(echo "$output" | grep -c 'proportion=[0-9]' || true)
    if [[ "$verdicts" -ne 8 ]]; then
        echo "expected 8 evaluated queries, got ${verdicts}" >&2
        echo "$output" >&2
        return 1
    fi

    # The four mitigations each reduce a figure, so the residual probability of
    # the root exceeding the threshold is below the inherent one.
    local inherent residual
    inherent=$(echo "$output" | sed -n 's/.*inherent \([0-9.]*\), residual .*/\1/p')
    residual=$(echo "$output" | sed -n 's/.*residual \([0-9.]*\).*/\1/p')
    if ! awk -v i="$inherent" -v r="$residual" 'BEGIN { exit !(i != "" && r != "" && r + 0 < i + 0) }'; then
        echo "expected residual (${residual}) below inherent (${inherent})" >&2
        echo "$output" >&2
        return 1
    fi

    # A jq parse error, or a null where an id or a figure belongs, means a
    # response was not the JSON the script expected.
    if echo "$output" | grep -qE 'parse error|Invalid value for|: null|proportion=null'; then
        echo "$output" >&2
        return 1
    fi
}

@test "A09: examples/demo-mitigations-curl.sh adds the mitigations and reads both valuations" {
    run_mitigation_walkthrough demo-mitigations-curl.sh
}

@test "A10: examples/demo-mitigations-httpie.sh adds the mitigations and reads both valuations" {
    require_httpie
    run_mitigation_walkthrough demo-mitigations-httpie.sh
}

# The two variants hold their requests in one section each, and every line
# after it is the same text. The check prints the difference when they drift.
@test "A11: the curl and httpie mitigation walkthroughs differ only in their request functions" {
    local dir="${BATS_TEST_DIRNAME}/../../examples"
    local from='/^# ── Shared helpers/,$p'
    grep -q '^# ── Shared helpers' "${dir}/demo-mitigations-curl.sh"
    grep -q '^# ── Shared helpers' "${dir}/demo-mitigations-httpie.sh"
    run diff <(sed -n "$from" "${dir}/demo-mitigations-curl.sh") \
             <(sed -n "$from" "${dir}/demo-mitigations-httpie.sh")
    [[ "$status" -eq 0 ]] || { echo "$output" >&2; return 1; }
}
