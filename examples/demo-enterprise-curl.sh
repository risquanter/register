#!/usr/bin/env bash
# =============================================================================
# demo-enterprise-curl.sh — Financial Services Enterprise Risk demo (curl)
#
# Bootstraps a realistic 4-domain enterprise risk tree (21 leaves across
# 11 portfolios) and runs 24 vague-quantifier queries against it.
# Queries Q1–Q8 cover the full surface; Q-A–Q-D demonstrate sub-portfolio
# scoping; Q-Ab/Q-Bb/Q-C1b/Q-C2b/Q-Db are satisfied contrasts that show
# how adjusting a threshold, scope, or quantifier direction flips the result.
# Q-E–Q-H ask about one risk, or about a set of risks picked by hand.
#
# Requires: curl, jq
#
# Usage:  ./examples/demo-enterprise-curl.sh [base_url]
#         default base_url: http://localhost:18080 (docker-compose --profile frontend; nginx proxies API calls through to register-server)
#
# Tree structure:
#   Enterprise Risk  (root)
#   ├── Operational Risk
#   │   ├── Technology and Cyber
#   │   │   ├── Ransomware Attack             metalog 15%  P25=$500K P50=$2M P75=$8M P95=$25M
#   │   │   ├── Cloud Provider Outage         lognorm 30%  $200K–$4M
#   │   │   ├── Data Breach - PII             lognorm 10%  $1M–$15M
#   │   │   └── Insider Threat                lognorm  5%  $2M–$20M
#   │   ├── Process and People
#   │   │   ├── Key Person Departure          lognorm 20%  $100K–$800K
#   │   │   ├── Internal Fraud                metalog  8%  P25=$200K P50=$1M P75=$4M P95=$18M
#   │   │   └── Process Failure               lognorm 25%  $50K–$500K
#   │   └── Third-Party and Supply Chain
#   │       ├── Critical Vendor Failure       lognorm 12%  $500K–$5M
#   │       ├── Outsourcing SLA Breach        lognorm 20%  $100K–$1.5M
#   │       └── Concentration Risk            metalog  8%  P25=$1M P50=$4M P95=$18M
#   ├── Financial Risk
#   │   ├── Market Risk
#   │   │   ├── Equity Portfolio Drawdown     metalog 35%  P25=$1M P50=$4M P75=$12M P95=$28M
#   │   │   └── FX Adverse Move               lognorm 40%  $500K–$8M
#   │   ├── Credit Risk
#   │   │   ├── Counterparty Default          lognorm  5%  $3M–$30M
#   │   │   └── Credit Downgrade Wave         metalog 15%  P25=$800K P50=$3M P95=$20M
#   │   └── Liquidity Risk
#   │       └── Funding Squeeze               lognorm  8%  $2M–$25M
#   ├── Compliance and Legal Risk
#   │   ├── Regulatory Action                 lognorm 12%  $2M–$50M
#   │   ├── Litigation                        metalog  8%  P25=$300K P50=$2M P75=$8M P95=$40M
#   │   └── GDPR / Data Protection Fine       lognorm 15%  $500K–$10M
#   └── Strategic and Reputational Risk
#       ├── ESG Controversy                   lognorm 10%  $1M–$12M
#       ├── M and A Integration Failure       lognorm  5%  $5M–$40M
#       └── Product Recall / Liability        metalog  6%  P25=$1M P50=$5M P95=$35M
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

header "Demo: Financial Services Enterprise Risk (curl)"
info "Server: $BASE"

# ── Step 1: Bootstrap workspace + tree ────────────────────────────────────────
header "Step 1 — Bootstrap workspace (21 leaves, 11 portfolios)"

BOOTSTRAP=$(curl -s -X POST "$BASE/workspaces" \
  -H 'Content-Type: application/json' \
  -d '{
    "name": "Financial Services Enterprise Risk",
    "portfolios": [
      {
        "name": "Enterprise Risk",
        "parentName": null
      },
      {
        "name": "Operational Risk",
        "parentName": "Enterprise Risk"
      },
      {
        "name": "Technology and Cyber",
        "parentName": "Operational Risk"
      },
      {
        "name": "Process and People",
        "parentName": "Operational Risk"
      },
      {
        "name": "Third-Party and Supply Chain",
        "parentName": "Operational Risk"
      },
      {
        "name": "Financial Risk",
        "parentName": "Enterprise Risk"
      },
      {
        "name": "Market Risk",
        "parentName": "Financial Risk"
      },
      {
        "name": "Credit Risk",
        "parentName": "Financial Risk"
      },
      {
        "name": "Liquidity Risk",
        "parentName": "Financial Risk"
      },
      {
        "name": "Compliance and Legal Risk",
        "parentName": "Enterprise Risk"
      },
      {
        "name": "Strategic and Reputational Risk",
        "parentName": "Enterprise Risk"
      }
    ],
    "leaves": [
      {
        "name": "Ransomware Attack",
        "parentName": "Technology and Cyber",
        "probability": 0.15,
        "distributionShape": {
          "distributionType": "Metalog",
          "percentiles": [
            0.25,
            0.5,
            0.75,
            0.95
          ],
          "quantiles": [
            500000,
            2000000,
            8000000,
            25000000
          ],
          "terms": null
        }
      },
      {
        "name": "Cloud Provider Outage",
        "parentName": "Technology and Cyber",
        "probability": 0.3,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 200000,
          "maxLoss": 4000000
        }
      },
      {
        "name": "Data Breach - PII",
        "parentName": "Technology and Cyber",
        "probability": 0.1,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 1000000,
          "maxLoss": 15000000
        }
      },
      {
        "name": "Insider Threat",
        "parentName": "Technology and Cyber",
        "probability": 0.05,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 2000000,
          "maxLoss": 20000000
        }
      },
      {
        "name": "Key Person Departure",
        "parentName": "Process and People",
        "probability": 0.2,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 100000,
          "maxLoss": 800000
        }
      },
      {
        "name": "Internal Fraud",
        "parentName": "Process and People",
        "probability": 0.08,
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
            18000000
          ],
          "terms": null
        }
      },
      {
        "name": "Process Failure",
        "parentName": "Process and People",
        "probability": 0.25,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 50000,
          "maxLoss": 500000
        }
      },
      {
        "name": "Critical Vendor Failure",
        "parentName": "Third-Party and Supply Chain",
        "probability": 0.12,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 500000,
          "maxLoss": 5000000
        }
      },
      {
        "name": "Outsourcing SLA Breach",
        "parentName": "Third-Party and Supply Chain",
        "probability": 0.2,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 100000,
          "maxLoss": 1500000
        }
      },
      {
        "name": "Concentration Risk",
        "parentName": "Third-Party and Supply Chain",
        "probability": 0.08,
        "distributionShape": {
          "distributionType": "Metalog",
          "percentiles": [
            0.25,
            0.5,
            0.95
          ],
          "quantiles": [
            1000000,
            4000000,
            18000000
          ],
          "terms": null
        }
      },
      {
        "name": "Equity Portfolio Drawdown",
        "parentName": "Market Risk",
        "probability": 0.35,
        "distributionShape": {
          "distributionType": "Metalog",
          "percentiles": [
            0.25,
            0.5,
            0.75,
            0.95
          ],
          "quantiles": [
            1000000,
            4000000,
            12000000,
            28000000
          ],
          "terms": null
        }
      },
      {
        "name": "FX Adverse Move",
        "parentName": "Market Risk",
        "probability": 0.4,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 500000,
          "maxLoss": 8000000
        }
      },
      {
        "name": "Counterparty Default",
        "parentName": "Credit Risk",
        "probability": 0.05,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 3000000,
          "maxLoss": 30000000
        }
      },
      {
        "name": "Credit Downgrade Wave",
        "parentName": "Credit Risk",
        "probability": 0.15,
        "distributionShape": {
          "distributionType": "Metalog",
          "percentiles": [
            0.25,
            0.5,
            0.95
          ],
          "quantiles": [
            800000,
            3000000,
            20000000
          ],
          "terms": null
        }
      },
      {
        "name": "Funding Squeeze",
        "parentName": "Liquidity Risk",
        "probability": 0.08,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 2000000,
          "maxLoss": 25000000
        }
      },
      {
        "name": "Regulatory Action",
        "parentName": "Compliance and Legal Risk",
        "probability": 0.12,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 2000000,
          "maxLoss": 50000000
        }
      },
      {
        "name": "Litigation",
        "parentName": "Compliance and Legal Risk",
        "probability": 0.08,
        "distributionShape": {
          "distributionType": "Metalog",
          "percentiles": [
            0.25,
            0.5,
            0.75,
            0.95
          ],
          "quantiles": [
            300000,
            2000000,
            8000000,
            40000000
          ],
          "terms": null
        }
      },
      {
        "name": "GDPR / Data Protection Fine",
        "parentName": "Compliance and Legal Risk",
        "probability": 0.15,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 500000,
          "maxLoss": 10000000
        }
      },
      {
        "name": "ESG Controversy",
        "parentName": "Strategic and Reputational Risk",
        "probability": 0.1,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 1000000,
          "maxLoss": 12000000
        }
      },
      {
        "name": "M and A Integration Failure",
        "parentName": "Strategic and Reputational Risk",
        "probability": 0.05,
        "distributionShape": {
          "distributionType": "Lognormal",
          "minLoss": 5000000,
          "maxLoss": 40000000
        }
      },
      {
        "name": "Product Recall / Liability",
        "parentName": "Strategic and Reputational Risk",
        "probability": 0.06,
        "distributionShape": {
          "distributionType": "Metalog",
          "percentiles": [
            0.25,
            0.5,
            0.95
          ],
          "quantiles": [
            1000000,
            5000000,
            35000000
          ],
          "terms": null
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
# Q1–Q8 cover the full query surface without sub-portfolio scoping (gt_loss,
# gt_prob, p95, p99, lec, leaf, portfolio, all four quantifier shapes).
# Q-A–Q-D below demonstrate sub-portfolio scoping with nodes named by
# node_named("…") (leaf_descendant_of, child_of, descendant_of, with negation).
# Q-E–Q-H name one risk, by its name (node_named) or its identifier (node_id).
header "Step 3 — Vague quantifier queries"

# Read a node's identifier by its name from the tree structure.
# $1 node name
node_id() {
  curl -s "$BASE/w/$WS_KEY/risk-trees/$TREE_ID/structure" -H "X-Branch: main" \
    | jq -r --arg n "$1" '.tree.nodes[] | (.RiskLeaf // .RiskPortfolio // .) | select(.name==$n) | .id' | head -1
}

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

# Q1 — Enterprise tail severity: how many risks carry catastrophic potential?
run_query \
  "Q1: Do at least 1/4 of all leaves have P99 above \$10M?" \
  'Q[>=]^{1/4} x (leaf(x), gt_loss(p99(x, "inherent"), 10000000))'

# Q2 — High-frequency materiality: risks combining likelihood AND size
run_query \
  "Q2: Do fewer than half of all leaves have a >10% chance of exceeding \$1M?" \
  'Q[<=]^{1/2} x (leaf(x), gt_prob(lec(x, 1000000, "inherent"), 0.10))'

# Q3 — Tail breadth at the P95 level
run_query \
  "Q3: Do at least half of all leaves have P95 above \$1M?" \
  'Q[>=]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 1000000))'

# Q4 — Mid-band materiality (~ vague quantifier)
# NOT SATISFIED by design: p95(x, "inherent") is the *unconditional* P95 — computed over
# every Monte Carlo trial, including those where the risk event did not fire
# (loss = $0). For a leaf with 15% annual probability, the unconditional P95
# corresponds only to the conditional ~67th percentile ((0.95−0.85)/0.15).
# Any leaf with probability ≤ 5% has unconditional P95 = $0 by definition.
# At an $8M bar, only 2/21 leaves qualify (10%) — far from "about half".
# Q4b keeps the same threshold and restates the proportion to match reality.
run_query \
  "Q4: Do about half of all leaves have unconditional P95 above \$8M?" \
  'Q[~]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 8000000))'

# Q4b — same $8M threshold: ~1/10 of leaves qualify; Q[~]^{1/10} showcases vague "about" tolerance
run_query \
  "Q4b: Do about 1/10 of all leaves have unconditional P95 above \$8M? (around-quantifier contrast)" \
  'Q[~]^{1/10} x (leaf(x), gt_loss(p95(x, "inherent"), 8000000))'

# Q5 — Portfolio aggregation view (board-level filter)
run_query \
  "Q5: Do at most 1/3 of portfolio nodes have P95 above \$50M?" \
  'Q[<=]^{1/3} x (portfolio(x), gt_loss(p95(x, "inherent"), 50000000))'

# Q6 — Catastrophic exceedance breadth
run_query \
  "Q6: Do at most 1/4 of all leaves have a >5% chance of exceeding \$10M?" \
  'Q[<=]^{1/4} x (leaf(x), gt_prob(lec(x, 10000000, "inherent"), 0.05))'

# Q7 — existential quantifier in scope: which portfolios harbour at least one severe child?
# NOT SATISFIED by design: same unconditional-P95 effect applies to direct
# children. 5/11 portfolios (45%) have at least one child clearing the $8M
# bar — short of the 9/10 threshold. Q7b uses the ~ quantifier to state
# the same question at the proportion the data actually supports.
run_query \
  "Q7 (exists): Do at least 9/10 of portfolio nodes have at least one direct child with unconditional P95 above \$8M?" \
  'Q[>=]^{9/10} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 8000000)))'

# Q7b — same $8M threshold, proportion expressed as "about half" (satisfied)
run_query \
  "Q7b (exists): Do about half of portfolio nodes have at least one direct child with unconditional P95 above \$8M?" \
  'Q[~]^{1/2} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 8000000)))'

# Q8 — universal quantifier in scope: are all direct children of most portfolios above a material floor?
run_query \
  "Q8 (forall): Do at least half of portfolio nodes have ALL their direct children with P99 above \$1M?" \
  'Q[>=]^{1/2} x (portfolio(x), forall y . (child_of(y, x) ==> gt_loss(p99(y, "inherent"), 1000000)))'

# ── Sub-portfolio scoped queries (Q-A – Q-D) ─────────────────────────────────
# Scope the quantifier range to a sub-portfolio named by node_named("…").

# Q-A — descendant scoping + P95: tail severity within the Cyber sub-portfolio
# NOT SATISFIED: no Cyber leaf has unconditional P95 > $8M (a likelihood of 30% or less keeps the P95 low)
run_query \
  "Q-A: Do at least 2/3 of Technology and Cyber leaf risks have P95 above \$8M?" \
  'Q[>=]^{2/3} x (leaf_descendant_of(x, node_named("Technology and Cyber")), gt_loss(p95(x, "inherent"), 8000000))'

# Q-Ab — same scope, P99 > $1M: all 4 Cyber leaves clear it (Insider Threat P99 well above $1M even at 5% prob)
run_query \
  "Q-Ab: Do at least 2/3 of Technology and Cyber leaf risks have P99 above \$1M? (p99 contrast)" \
  'Q[>=]^{2/3} x (leaf_descendant_of(x, node_named("Technology and Cyber")), gt_loss(p99(x, "inherent"), 1000000))'

# Q-B — direct-child scoping + LEC + Probability: Operational Risk immediate sub-units
# NOT SATISFIED: only 1 of 3 direct children (Technology and Cyber) has high enough aggregate tail
run_query \
  "Q-B: Do at least half of direct children of Operational Risk have >5% chance of exceeding \$10M?" \
  'Q[>=]^{1/2} x (child_of(x, node_named("Operational Risk")), gt_prob(lec(x, 10000000, "inherent"), 0.05))'

# Q-Bb — scope swap to Enterprise Risk: all 4 top-level domains have high aggregate tails
run_query \
  "Q-Bb: Do at least half of direct children of Enterprise Risk have >5% chance of exceeding \$10M? (scope swap contrast)" \
  'Q[>=]^{1/2} x (child_of(x, node_named("Enterprise Risk")), gt_prob(lec(x, 10000000, "inherent"), 0.05))'

# Q-C1 / Q-C2 — cross-branch comparison: same P99 bar across two domains
# Q-C1 NOT SATISFIED: only 1/5 Financial Risk leaves (Equity Portfolio Drawdown) clears $20M P99
run_query \
  "Q-C1: Do at least 2/3 of Financial Risk leaf descendants have P99 above \$20M?" \
  'Q[>=]^{2/3} x (leaf_descendant_of(x, node_named("Financial Risk")), gt_loss(p99(x, "inherent"), 20000000))'

# Q-C1b — quantifier flip: same data satisfies a <=1/3 cap
run_query \
  "Q-C1b: Do at most 1/3 of Financial Risk leaf descendants have P99 above \$20M? (quantifier flip contrast)" \
  'Q[<=]^{1/3} x (leaf_descendant_of(x, node_named("Financial Risk")), gt_loss(p99(x, "inherent"), 20000000))'

# Q-C2 NOT SATISFIED: at most 1/10 Operational Risk leaves clear $20M P99 (even fewer than Financial Risk)
run_query \
  "Q-C2: Do at least 2/3 of Operational Risk leaf descendants have P99 above \$20M?" \
  'Q[>=]^{2/3} x (leaf_descendant_of(x, node_named("Operational Risk")), gt_loss(p99(x, "inherent"), 20000000))'

# Q-C2b — scope swap to Compliance and Legal Risk + lower threshold: all 3 leaves clear $5M P99
run_query \
  "Q-C2b: Do at least 2/3 of Compliance and Legal Risk leaf descendants have P99 above \$5M? (scope+threshold swap contrast)" \
  'Q[>=]^{2/3} x (leaf_descendant_of(x, node_named("Compliance and Legal Risk")), gt_loss(p99(x, "inherent"), 5000000))'

# Q-D — exclusion via negation: leaves outside the Cyber cluster
# NOT SATISFIED: between 9 and 12 of the 21 leaves are non-Cyber with P95 > $1M (43% to 57%) — clearly not "about 1/4"
run_query \
  "Q-D: Do about 1/4 of non-Cyber leaves have P95 above \$1M?" \
  'Q[~]^{1/4} x (leaf(x), ~descendant_of(x, node_named("Technology and Cyber")) /\ gt_loss(p95(x, "inherent"), 1000000))'

# Q-Db — same proportion IS "about 1/2"; Q[~]^{1/2} showcases around tolerance vs strict Q[<=]
run_query \
  "Q-Db: Do about half of non-Cyber leaves have P95 above \$1M? (around-quantifier contrast)" \
  'Q[~]^{1/2} x (leaf(x), ~descendant_of(x, node_named("Technology and Cyber")) /\ gt_loss(p95(x, "inherent"), 1000000))'

# ── One risk, or a set picked by hand (Q-E – Q-H) ────────────────────────────
# The scoping predicates above each select a group: the children of a node, or
# everything under it. eq(x, node_named("Name")) holds for the one node that has
# that name, and eq(x, node_id("<id>")) for the one node that has that identifier.
# Used as the range, either one leaves a single node in it, so the proportion
# is 0 or 1 and the query is a yes/no question about that risk.

# Q-E — one risk by name
run_query \
  "Q-E: Does Ransomware Attack have P99 above \$10M?" \
  'Q[>=]^{1/1} x (eq(x, node_named("Ransomware Attack")), gt_loss(p99(x, "inherent"), 10000000))'

# Q-F — two risks picked by hand, joined with "or" (\/). They are siblings of
# two other leaves, so no structural predicate selects exactly this pair. With
# two nodes in the range, "at least half" means "at least one of them".
run_query \
  "Q-F: Does at least one of Ransomware Attack and Data Breach - PII have P99 above \$5M?" \
  'Q[>=]^{1/2} x (eq(x, node_named("Ransomware Attack")) \/ eq(x, node_named("Data Breach - PII")), gt_loss(p99(x, "inherent"), 5000000))'

# Q-G — every leaf except one: the negation takes Internal Fraud out of the
# range, which leaves 20 of the 21 leaves.
run_query \
  "Q-G: Do at least half of all leaves other than Internal Fraud have P99 above \$1M?" \
  'Q[>=]^{1/2} x (leaf(x) /\ ~eq(x, node_named("Internal Fraud")), gt_loss(p99(x, "inherent"), 1000000))'

# Q-H — one risk by identifier. A name can be edited and an identifier cannot,
# so this query keeps selecting the same risk after the risk is renamed.
COUNTERPARTY_ID=$(node_id "Counterparty Default")
if [[ -z "$COUNTERPARTY_ID" ]]; then
  fail "Could not read the identifier of Counterparty Default from the tree structure."; exit 1
fi
run_query \
  "Q-H: Does Counterparty Default, selected by its identifier, have a >1% chance of exceeding \$10M?" \
  "Q[>=]^{1/1} x (eq(x, node_id(\"$COUNTERPARTY_ID\")), gt_prob(lec(x, 10000000, \"inherent\"), 0.01))"

header "Done — workspace info"
ok "Workspace key : $WS_KEY"
ok "Tree ID       : $TREE_ID"
ok "Expires at    : $EXPIRES"
ok "Open in app   : $BASE/w/$WS_KEY"
info "Re-run anytime — the workspace key remains valid until expiry."
