#!/usr/bin/env bash
# =============================================================================
# demo-simple-curl.sh — Operational Risk Model demo (curl)
#
# Bootstraps a small two-tier operational risk tree, then runs a set of
# vague-quantifier queries to demonstrate the query language.
#
# Requires: curl, jq
#
# Usage:  ./examples/demo-simple-curl.sh [base_url]
#         default base_url: http://localhost:18080 (docker-compose --profile frontend; nginx proxies API calls through to register-server)
#
# Tree structure:
#   Operations (portfolio)
#   ├── IT Risk (portfolio)
#   │   ├── Cyber Breach             lognormal  20%  $500K–$8M CI
#   │   └── Ransomware               metalog    10%  P25=$200K P50=$1M P75=$4M P95=$15M
#   └── Third Party Risk (portfolio)
#       ├── Supply Chain Disruption  lognormal  15%  $300K–$3M CI
#       └── Regulatory Fine          lognormal   8%  $100K–$2M CI
# =============================================================================
set -euo pipefail

BASE=${1:-http://localhost:18080}

RED='\033[0;31m'; GRN='\033[0;32m'; CYN='\033[0;36m'; YEL='\033[1;33m'; RST='\033[0m'
header() { echo -e "\n${CYN}══════════════════════════════════════════════════${RST}"; echo -e "${CYN}  $*${RST}"; echo -e "${CYN}══════════════════════════════════════════════════${RST}"; }
ok()     { echo -e "  ${GRN}✔${RST}  $*"; }
info()   { echo -e "  ${YEL}→${RST}  $*"; }
fail()   { echo -e "  ${RED}✘${RST}  $*"; }

# ── Preflight ──────────────────────────────────────────────────────────────────
for cmd in curl jq; do
  if ! command -v "$cmd" &>/dev/null; then
    fail "Required tool not found: $cmd"; exit 1
  fi
done

header "Demo: Operational Risk Model (curl)"
info "Server: $BASE"

# ── Step 1: Bootstrap workspace + tree ────────────────────────────────────────
header "Step 1 — Bootstrap workspace"

BOOTSTRAP=$(curl -s -X POST "$BASE/workspaces" \
  -H 'Content-Type: application/json' \
  -d '{
    "name": "Operational Risk Model",
    "portfolios": [
      {
        "name": "Operations",
        "parentName": null
      },
      {
        "name": "IT Risk",
        "parentName": "Operations"
      },
      {
        "name": "Third Party Risk",
        "parentName": "Operations"
      }
    ],
    "leaves": [
      {
        "name": "Cyber Breach",
        "parentName": "IT Risk",
        "probability": 0.2,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 500000,
          "maxLoss": 8000000
        }
      },
      {
        "name": "Ransomware",
        "parentName": "IT Risk",
        "probability": 0.1,
        "distributionShape": {
          "distributionType": "Metalog",
          "percentiles": [
            0.25,
            0.5,
            0.75,
            0.95
          ],
          "quantiles": [
            200000,
            1000000,
            4000000,
            15000000
          ],
          "terms": null
        }
      },
      {
        "name": "Supply Chain Disruption",
        "parentName": "Third Party Risk",
        "probability": 0.15,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 300000,
          "maxLoss": 3000000
        }
      },
      {
        "name": "Regulatory Fine",
        "parentName": "Third Party Risk",
        "probability": 0.08,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 100000,
          "maxLoss": 2000000
        }
      }
    ],
    "newMitigations": []
  }')

WS_KEY=$(echo "$BOOTSTRAP" | jq -r '.workspaceKey')
TREE_ID=$(echo "$BOOTSTRAP" | jq -r '.tree.id')
EXPIRES=$(echo "$BOOTSTRAP" | jq -r '.expiresAt')

ok "Workspace key : $WS_KEY"
ok "Tree ID       : $TREE_ID"
ok "Expires at    : $EXPIRES"

# ── Step 2: Fetch tree summary ─────────────────────────────────────────────────
header "Step 2 — Fetch tree summary"

curl -s -H "X-Branch: main" "$BASE/w/$WS_KEY/risk-trees/$TREE_ID" | jq .

# ── Step 3: Vague quantifier queries ──────────────────────────────────────────
# Q1–Q5 cover the full query surface over all leaves / all portfolios.
# Q-S1–Q-S3 demonstrate sub-portfolio scoping, naming each portfolio with
# node_named("…").
header "Step 3 — Vague quantifier queries"

run_query() {
  local label="$1"
  local q="$2"
  echo -e "\n  ${YEL}Query:${RST} $label"
  echo -e "  ${YEL}Expression:${RST} $q"
  local result
  result=$(curl -s -X POST "$BASE/w/$WS_KEY/risk-trees/$TREE_ID/query" \
    -H 'Content-Type: application/json' \
    -H 'X-Branch: main' \
    -d "{\"query\": $(echo "$q" | jq -Rs .)}")
  local satisfied proportion range_size satisfying_count
  satisfied=$(echo "$result" | jq -r '.satisfied')
  proportion=$(echo "$result" | jq -r '.proportion')
  range_size=$(echo "$result" | jq -r '.rangeSize')
  satisfying_count=$(echo "$result" | jq -r '.satisfyingCount')
  # A rejected query carries no verdict. Report it as an error rather than
  # printing it as an unsatisfied result, which would read as a real answer.
  if [[ "$satisfied" != "true" && "$satisfied" != "false" ]]; then
    fail "Query rejected by the server:"
    echo "$result" | jq . 2>/dev/null || echo "  $result"
    exit 1
  fi
  if [[ "$satisfied" == "true" ]]; then
    echo -e "  ${GRN}✔ SATISFIED${RST}  proportion=$proportion  ($satisfying_count / $range_size nodes)"
  else
    echo -e "  ${RED}✘ NOT SATISFIED${RST}  proportion=$proportion  ($satisfying_count / $range_size nodes)"
  fi
}

run_query \
  "Do at least half of all leaves have P95 loss above \$2M?" \
  'Q[>=]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 2000000))'

run_query \
  "Do at least 1/3 of all leaves have P99 loss above \$5M?" \
  'Q[>=]^{1/3} x (leaf(x), gt_loss(p99(x, "inherent"), 5000000))'

run_query \
  "Do at most half of all leaves have a >5% chance of exceeding \$2M?" \
  'Q[<=]^{1/2} x (leaf(x), gt_prob(lec(x, 2000000, "inherent"), 0.05))'

# Existential quantifier in scope: does each portfolio harbour at least one high-severity child?
run_query \
  "Existential (exists): Do at least 2/3 of portfolio nodes have at least one direct child with P95 above \$500K?" \
  'Q[>=]^{2/3} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 500000)))'

# Universal quantifier in scope: are all direct children of most portfolios above a severity floor?
# Third Party Risk fails it, because Regulatory Fine's P95 is below $500K.
run_query \
  "Universal (forall): Do at least half of portfolio nodes have ALL direct children with P95 above \$500K?" \
  'Q[>=]^{1/2} x (portfolio(x), forall y . (child_of(y, x) ==> gt_loss(p95(y, "inherent"), 500000)))'

# ── The tolerance (Q-T1, Q-T2) ────────────────────────────────────────────────
# Every quantifier carries a tolerance, 0.1 unless the query states another in
# brackets after the fraction. Q[>=] is satisfied from the fraction minus the
# tolerance. Two of the three portfolios have a P95 above $2M, a proportion of
# 0.667. That is below 3/4 and above 3/4 - 0.1.

# Q-T1 — the default tolerance: satisfied at 2 of 3
run_query \
  "Q-T1: Do at least 3/4 of portfolio nodes have P95 above \$2M? (default tolerance 0.1)" \
  'Q[>=]^{3/4} x (portfolio(x), gt_loss(p95(x, "inherent"), 2000000))'

# Q-T2 — tolerance 0: the same 2 of 3 is not enough
run_query \
  "Q-T2: The same question with tolerance 0" \
  'Q[>=]^{3/4}[0] x (portfolio(x), gt_loss(p95(x, "inherent"), 2000000))'

# ── Sub-portfolio scoped queries (Q-S1 – Q-S3) ────────────────────────────────
# Same thresholds as Q1/Q2 above, but the quantifier is scoped to a named
# sub-portfolio. Q-S1 vs Q-S2 directly contrast IT Risk (heavy-tailed) with
# Third Party Risk (lighter-tailed) at the same $2M P95 bar.

# Q-S1 — IT Risk sub-scope: Cyber Breach's P95 is above $3M, so one of the two leaves passes
run_query \
  "Q-S1: Do at least half of IT Risk leaves have P95 above \$2M?" \
  'Q[>=]^{1/2} x (leaf_descendant_of(x, node_named("IT Risk")), gt_loss(p95(x, "inherent"), 2000000))'

# Q-S2 — Third Party Risk sub-scope: same bar, lighter-tailed leaves
run_query \
  "Q-S2: Do at least half of Third Party Risk leaves have P95 above \$2M?" \
  'Q[>=]^{1/2} x (leaf_descendant_of(x, node_named("Third Party Risk")), gt_loss(p95(x, "inherent"), 2000000))'

# Q-S3 — child_of scoping: direct children of IT Risk at the $5M P99 bar (cf. Q2)
run_query \
  "Q-S3: Do at least half of direct children of IT Risk have P99 above \$5M?" \
  'Q[>=]^{1/2} x (child_of(x, node_named("IT Risk")), gt_loss(p99(x, "inherent"), 5000000))'

header "Done — workspace info"
ok "Workspace key : $WS_KEY"
ok "Tree ID       : $TREE_ID"
ok "Expires at    : $EXPIRES"
ok "Open in app   : $BASE/w/$WS_KEY"
info "Re-run anytime — the workspace key remains valid until expiry."
