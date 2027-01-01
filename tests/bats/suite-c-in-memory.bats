#!/usr/bin/env bats
# ============================================================================
# Suite C — In-Memory Mode (No Irmin Dependency)
# ============================================================================
# Compose: local/register-server:${APP_VERSION} (in-memory) +
#          local/frontend:${APP_VERSION} (nginx)
# Purpose: Primary ADR-INFRA-007 / ADR-027 validation suite.
#          Tests the full nginx routing behaviour and register-server in-memory
#          mode without Irmin complexity.
#
# Run:     tests/bats/run-suites.sh C
# Prereq:  Images built at the current APP_VERSION: local/register-server,
#          local/frontend. run-suites.sh builds both before the suite.
# ============================================================================

setup_file() {
    # Start register-server + frontend (no persistence profile → in-memory mode)
    docker compose --profile frontend up -d --wait 2>&1 || {
        echo "Failed to start compose services" >&2
        docker compose --profile frontend logs 2>&1
        return 1
    }

    # Load helpers
    load helpers/setup

    # Wait for services to be ready
    wait_for_url "${REGISTER_URL}/health" 30
    wait_for_url "${FRONTEND_URL}/" 30
}

teardown_file() {
    docker compose --profile frontend down 2>&1
}

setup() {
    load helpers/setup
}

# ============================================================================
# Register-server health & basic API
# ============================================================================

@test "C01: register-server /health returns 200" {
    local status
    status=$(curl -s -o /dev/null -w '%{http_code}' "${REGISTER_URL}/health")
    [[ "$status" == "200" ]]
}

@test "C02: POST /workspaces creates workspace with key" {
    create_workspace
    [[ -n "$WORKSPACE_KEY" ]]
    [[ "$WORKSPACE_KEY" != "null" ]]
    [[ -n "$TREE_ID" ]]
    [[ "$TREE_ID" != "null" ]]
}

@test "C03: GET /w/{key}/risk-trees returns the tree list" {
    create_workspace
    local response
    response=$(curl -s -H 'Accept: application/json' -H 'X-Branch: main' \
        "${REGISTER_URL}/w/${WORKSPACE_KEY}/risk-trees")
    # The response lists the workspace's trees, at least the bootstrap tree
    local count
    count=$(echo "$response" | jq '.trees | length')
    [[ "$count" -ge 1 ]]
}

# The unauthenticated list-all route is not mounted at all (ADR-021 §3: every
# tree operation is workspace-scoped under /w/{key}/...), so the closed gate
# manifests as 404 — the security property is "no public tree listing exists".
@test "C04: GET /risk-trees (list-all) is not exposed (workspace-scoped API only)" {
    local status
    status=$(curl -s -o /dev/null -w '%{http_code}' "${REGISTER_URL}/risk-trees")
    [[ "$status" == "404" ]]
}

# ============================================================================
# nginx — SPA serving
# ============================================================================

@test "C05: nginx serves index.html at /" {
    local response
    response=$(curl -s "${FRONTEND_URL}/")
    [[ "$response" == *"<html"* ]] || [[ "$response" == *"<!doctype"* ]] || [[ "$response" == *"<!DOCTYPE"* ]]
}

@test "C06: nginx SPA fallback — GET /nonexistent returns HTML (not 404)" {
    local status body
    status=$(curl -s -o /dev/null -w '%{http_code}' "${FRONTEND_URL}/nonexistent/path")
    body=$(curl -s "${FRONTEND_URL}/nonexistent/path")
    [[ "$status" == "200" ]]
    [[ "$body" == *"<html"* ]] || [[ "$body" == *"<!doctype"* ]] || [[ "$body" == *"<!DOCTYPE"* ]]
}

@test "C07: server_tokens off — no nginx version in Server header" {
    local server_header
    server_header=$(curl -sI "${FRONTEND_URL}/" | grep -i '^server:' | tr -d '\r')
    # Should be "Server: nginx" without version, not "Server: nginx/1.27.5"
    [[ "$server_header" == *"nginx"* ]]
    [[ "$server_header" != *"nginx/"* ]]
}

@test "C08: X-Content-Type-Options: nosniff on SPA fallback" {
    local header
    header=$(curl -sI "${FRONTEND_URL}/" | grep -i '^x-content-type-options:' | tr -d '\r')
    [[ "$header" == *"nosniff"* ]]
}

# ============================================================================
# nginx — Accept-header discrimination (ADR-INFRA-007 §1 core feature)
# ============================================================================

@test "C09: /w/{key} + Accept: text/html returns HTML (SPA shell)" {
    create_workspace
    local status body
    status=$(curl -s -o /dev/null -w '%{http_code}' \
        -H 'Accept: text/html' \
        "${FRONTEND_URL}/w/${WORKSPACE_KEY}")
    body=$(curl -s -H 'Accept: text/html' "${FRONTEND_URL}/w/${WORKSPACE_KEY}")
    [[ "$status" == "200" ]]
    [[ "$body" == *"<html"* ]] || [[ "$body" == *"<!doctype"* ]] || [[ "$body" == *"<!DOCTYPE"* ]]
}

@test "C10: /w/{key}/risk-trees + Accept: application/json proxies to backend" {
    create_workspace
    local response status
    status=$(curl -s -o /dev/null -w '%{http_code}' \
        -H 'Accept: application/json' -H 'X-Branch: main' \
        "${FRONTEND_URL}/w/${WORKSPACE_KEY}/risk-trees")
    response=$(curl -s -H 'Accept: application/json' -H 'X-Branch: main' \
        "${FRONTEND_URL}/w/${WORKSPACE_KEY}/risk-trees")
    [[ "$status" == "200" ]]
    # The tree list from the real backend, not HTML from the SPA fallback
    local count
    count=$(echo "$response" | jq '.trees | length')
    [[ "$count" -ge 1 ]]
}

# ============================================================================
# nginx — API proxying
# ============================================================================

@test "C11: /health via nginx proxies to backend" {
    local status body
    status=$(curl -s -o /dev/null -w '%{http_code}' "${FRONTEND_URL}/health")
    body=$(curl -s "${FRONTEND_URL}/health")
    [[ "$status" == "200" ]]
    [[ "$body" == *"Healthy"* ]]
}

@test "C12: /docs via nginx proxies to backend" {
    local status
    status=$(curl -s -o /dev/null -w '%{http_code}' "${FRONTEND_URL}/docs")
    # The server answers 308 with the Swagger UI page's address, /docs/index.html
    [[ "$status" == "200" ]] || [[ "$status" == "301" ]] || [[ "$status" == "303" ]] || [[ "$status" == "308" ]]
}

@test "C13: POST /workspaces via nginx proxies to backend" {
    create_workspace "${FRONTEND_URL}"
    [[ -n "$WORKSPACE_KEY" ]]
    [[ "$WORKSPACE_KEY" != "null" ]]
}

# ============================================================================
# nginx — Static asset caching
# ============================================================================

@test "C14: static .js asset has Cache-Control immutable header" {
    # Find a hashed JS file from the SPA build output.
    # Vite outputs: <script type="module" crossorigin src="/assets/index-XXX.js">
    #
    # The sed extracts the JS path from the first <script src="..."> tag:
    #   -n            suppress default output (only print explicit /p matches)
    #   s/            begin substitution
    #     .*src="     match everything up to and including src="
    #     \([^"]*\.js\)  capture group: any non-quote chars ending in .js
    #     ".*         match the closing quote and rest of line
    #   /\1/p        replace entire line with the capture group, print it
    #
    # Equivalent with GNU grep (not available in BusyBox/Alpine):
    #   grep -oP '(?<=src=")[^"]*\.js'
    local js_path
    js_path=$(curl -s "${FRONTEND_URL}/" | sed -n 's/.*src="\([^"]*\.js\)".*/\1/p' | head -1)

    [[ -n "$js_path" ]] || { echo "no .js asset in index.html" >&2; return 1; }

    local cache_header
    cache_header=$(curl -sI "${FRONTEND_URL}${js_path}" | grep -i '^cache-control:' | tr -d '\r')
    [[ "$cache_header" == *"immutable"* ]]
    [[ "$cache_header" == *"max-age=31536000"* ]]
}

@test "C15: static .js asset has X-Content-Type-Options: nosniff" {
    # Extract hashed JS path from index.html — see C14 for sed pattern explanation.
    local js_path
    js_path=$(curl -s "${FRONTEND_URL}/" | sed -n 's/.*src="\([^"]*\.js\)".*/\1/p' | head -1)

    [[ -n "$js_path" ]] || { echo "no .js asset in index.html" >&2; return 1; }

    local header
    header=$(curl -sI "${FRONTEND_URL}${js_path}" | grep -i '^x-content-type-options:' | tr -d '\r')
    [[ "$header" == *"nosniff"* ]]
}

# ============================================================================
# Full CRUD round-trip (in-memory)
# ============================================================================

@test "C16: full round-trip — create workspace, list trees, get tree by id" {
    create_workspace
    
    # List trees via workspace key
    local list_response
    list_response=$(curl -s -H 'Accept: application/json' -H 'X-Branch: main' \
        "${REGISTER_URL}/w/${WORKSPACE_KEY}/risk-trees")
    local count
    count=$(echo "$list_response" | jq '.trees | length')
    [[ "$count" -ge 1 ]]

    # Get specific tree by ID
    local tree_response status
    status=$(curl -s -o /dev/null -w '%{http_code}' \
        -H 'X-Branch: main' \
        "${REGISTER_URL}/w/${WORKSPACE_KEY}/risk-trees/${TREE_ID}")
    [[ "$status" == "200" ]]
}

# ============================================================================
# Published example scripts
# ============================================================================
# The scripts in examples/ are what the user documentation tells a reader to
# run first, so a change that breaks them breaks the documented entry point.
# Each test runs one script end to end and asserts that it exits cleanly and
# that every query it issues came back evaluated — a query rejected by the
# server prints no verdict line.

run_example_script() {
    local script="$1" expected_queries="$2"
    local path="${BATS_TEST_DIRNAME}/../../examples/${script}"
    [[ -f "$path" ]] || { echo "missing script: $path" >&2; return 1; }

    local output
    output=$(bash "$path" "${REGISTER_URL}" 2>&1) || {
        echo "$output" >&2
        return 1
    }

    # Every query must come back with a real proportion. A rejected query
    # yields a null one, which is the signature of a query the server would
    # not evaluate.
    local verdicts
    verdicts=$(echo "$output" | grep -c 'proportion=[0-9]' || true)
    if [[ "$verdicts" -ne "$expected_queries" ]]; then
        echo "expected ${expected_queries} evaluated queries, got ${verdicts}" >&2
        echo "$output" >&2
        return 1
    fi

    # A jq parse error means a response was not the JSON the script expected.
    if echo "$output" | grep -q 'parse error\|Invalid value for\|proportion=null'; then
        echo "$output" >&2
        return 1
    fi
}

@test "C17: examples/demo-simple-curl.sh runs and every query is evaluated" {
    run_example_script demo-simple-curl.sh 10
}

@test "C18: examples/demo-enterprise-curl.sh runs and every query is evaluated" {
    run_example_script demo-enterprise-curl.sh 24
}

@test "C19: examples/demo-simple-httpie.sh runs and every query is evaluated" {
    require_httpie
    run_example_script demo-simple-httpie.sh 10
}

@test "C20: examples/demo-enterprise-httpie.sh runs and every query is evaluated" {
    require_httpie
    run_example_script demo-enterprise-httpie.sh 24
}

# Each demo exists once per HTTP client, and only the transport may differ
# between the two. The check compares the tree each variant sends and every
# query it issues, and prints the difference when a pair has drifted.
@test "C21: the curl and httpie variants of each demo send the same tree and issue the same queries" {
    run "${BATS_TEST_DIRNAME}/check-example-variants.sh"
    [[ "$status" -eq 0 ]] || { echo "$output" >&2; return 1; }
}

# ============================================================================
# The admin route
# ============================================================================
# register-server's route DELETE /admin/workspaces/expired checks no
# credential, so the frontend, which is the public entry, must not pass it
# on. The first request shows that the route exists on register-server. The
# second shows that nginx answers the same request itself. curl reports the
# status 000 when it cannot connect, and that fails the test.
@test "C28: the frontend does not pass /admin on to register-server" {
    local direct via
    direct="$(curl -s -o /dev/null -w '%{http_code} %{content_type}' -X DELETE "${REGISTER_URL}/admin/workspaces/expired")"
    [[ "$direct" == "200 application/json"* ]] || { echo "register-server answered: $direct" >&2; return 1; }
    via="$(curl -s -o /dev/null -w '%{http_code} %{content_type}' -X DELETE "${FRONTEND_URL}/admin/workspaces/expired")"
    [[ "$via" != 000* && "$via" != 2* && "$via" != *application/json* ]] || { echo "the frontend answered: $via" >&2; return 1; }
}

# nginx resolves dot segments and percent-escapes before it picks a location,
# and it passes a request on only under a prefix it proxies. Each path below
# starts with such a prefix and names the admin route after it, escaped or as
# dot segments. --path-as-is sends the path unresolved. No answer may be a
# success, and curl's 000 for a failed connection fails the test too.
@test "C29: no path under a proxied prefix reaches the admin route through the frontend" {
    local path answer
    for path in \
        "/w/%252e%252e/admin/workspaces/expired" \
        "/docs/../admin/workspaces/expired" \
        "/health/%2e%2e/admin/workspaces/expired" \
        "/workspaces/..%2fadmin/workspaces/expired"; do
        answer="$(curl -s --path-as-is -o /dev/null -w '%{http_code}' -X DELETE -H 'Accept: application/json' "${FRONTEND_URL}${path}")"
        [[ "$answer" != 000 && "$answer" != 2* ]] || { echo "${path} answered ${answer}" >&2; return 1; }
    done
}
