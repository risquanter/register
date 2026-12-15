#!/usr/bin/env bash
# PreToolUse gate enforcing the register working protocol (G1/G3/G6/G7).
#
# Dispatched on tool_name from the hook's stdin JSON.
#
# Bash — a command that only reads passes, whatever it names. Three kinds of
# command are denied:
#   (a) A command that writes or runs the protocol machinery: the approval
#       token (.claude/protocol/), this hook (.claude/hooks/), the approval
#       script (.claude/bin/), or the hook wiring (.claude/settings.json). All
#       of it is user-owned. Reading it with cat, grep or the Read tool passes.
#   (b) A command that downloads or installs something from outside. Nothing
#       enters this machine or this repository without the user running it.
#       Covers pip/pipx/uv/uvx, npm/npx/yarn/pnpm/bun, cargo, gem, go, the
#       system package managers, coursier, git clone, a curl or wget download
#       to a file, and piping a fetched script into a shell.
#       Not covered, deliberately: sbt, which resolves pinned dependencies as
#       ordinary build behaviour, and npm ci, which installs only what the
#       committed lockfile already pins.
#   (c) A command that writes a file, in any directory. A file is changed with
#       Edit or Write, where the checks further down run. Covers a redirection
#       into a file, a command whose job is to create, change, move or delete
#       files, the git commands that change the repository or the working tree,
#       and an interpreter running inline code that writes.
#
#   Detection is heuristic: it catches carelessness, not a determined bypass.
#   It reads the command's text with every quoted part replaced by one letter,
#   so a word inside a quoted pattern is not taken for a command. A command
#   that hands a quoted text to a shell (sh -c, eval, ssh, docker run or exec)
#   is read whole instead. A read-only command can still be denied by mistake;
#   the answer is to ask, not to reshape the command.
#
#   (b) and (c) each embed the command verbatim in the denial, because the
#   agent is required to hand it back to the user as a copy-pasteable block and
#   stop. Each has its own one-shot exemption file, created by the user from
#   their own terminal; they are separate so approving a batched edit can never
#   also approve a download. Using one removes it and appends the command to
#   the override log. No exemption reaches (a) or a file inventory.
#
# Edit/Write/NotebookEdit — three categories.
#
#   Writable by the agent: .claude/protocol/pending, the agent's proposal of an
#   inventory amendment. It authorizes nothing. .claude/bin/approve-inventory
#   reads it, shows it to the user and applies it only on the user's "y".
#
#   Never writable by the agent, whatever the token says: the rest of the
#   protocol machinery under .claude/ (the skills directory excepted, which is
#   documentation) and every file inventory. These files decide what the agent
#   may write, and an agent that can edit its own authorization can authorize
#   anything.
#
#   This denial is NOT absolute, and must not be relied on as though it were.
#   It inspects the text of a command before a shell parses it, so a command
#   that builds a protected path at runtime is not matched. What it provides is
#   prevention against careless self-authorization, plus the guarantee that any
#   circumvention had to be deliberate — there is no way to construct one by
#   accident. Inventories are tracked by git, which supplies the evidence.
#
#   Gated by the inventory: modules/** and build.sbt. The token must name an
#   approved plan document, and the edited file must be listed in that plan's
#   file inventory. Approval is PLAN-SCOPED (user ruling 2026-07-24): not
#   time-based, not blanket — the token binds to one plan's declared file set,
#   so unplanned files are denied even while a plan is approved (that denial IS
#   the escalation trigger: stop, present, wait).
#
#   Where the inventory lives: a document beside the plan, named after it —
#   docs/dev/plans/PLAN-<name>.md is paired with
#   docs/dev/plans/PLAN-<name>-INVENTORY.md. The pairing is a string
#   transform, so there is one naming rule and no ambiguity. An approved plan
#   with no inventory document authorizes nothing, and says so.
#
#   Matching rule: only bullet lines ("- ...") in the inventory document
#   authorize a file. Anything else in it — its heading, its explanatory
#   paragraphs, a table, a "Not touched" note — grants nothing, even when it
#   names the path. A path written as a markdown table row is a path the hook
#   does not see.
#
#   Test escape hatch: an edit to modules/<X>/src/test/** is also authorized
#   when the inventory lists any modules/<X>/src/main/** file, so a signature
#   change in a module's production source covers the forced edits to that same
#   module's tests without re-listing each. Production source and other modules
#   (server-it integration tests included) still require an exact bullet entry.
#
#   Amending an inventory: the agent proposes, the user applies. The agent
#   writes a block naming the plan and the paths to .claude/protocol/pending
#   and shows the same block in the chat; the user runs
#   .claude/bin/approve-inventory, which shows it again and applies it only on
#   "y". Inventories are tracked by git, so an unauthorized change to one shows
#   up in git status and in the commit diff.
#
# The user approves a plan from their own terminal through
# .claude/bin/approve-inventory, which appends one repo-relative plan path per
# line. Closing a plan deletes its line; the register-dev skill's "Closing a
# plan" block does that and archives the plan (the agent presents the block
# in its landing report so the user knows when).

set -euo pipefail

# Fail closed. This hook can only BLOCK a call in two ways: print the deny JSON
# and exit 0, or exit 2. Any other exit, with or without output, is treated as a
# non-blocking error and the tool call proceeds. So every way this script can
# stop early has to end at exit 2, or a malfunction silently allows the edit.
gate_error() {
  echo "protocol-gate: $1 — blocking the call rather than allowing it." >&2
  exit 2
}
trap 'gate_error "internal error at line $LINENO"' ERR

command -v jq >/dev/null 2>&1 || gate_error "jq is not available"

# Both sides of every path comparison are normalized the same way, so that a
# trailing slash, a "." or a ".." segment cannot make a gated path look
# ungated. readlink -m resolves a path that does not exist yet, which is the
# normal case for a file a plan is about to create.
ROOT="${CLAUDE_PROJECT_DIR:-$(pwd)}"
ROOT="$(readlink -m -- "$ROOT")" || gate_error "the project root does not resolve"
TOKEN="$ROOT/.claude/protocol/approved"
BASH_OVERRIDE="$ROOT/.claude/protocol/bash-edit-approved"
INSTALL_OVERRIDE="$ROOT/.claude/protocol/install-approved"
OVERRIDE_LOG="$ROOT/.claude/protocol/override-log"

deny() {
  jq -n --arg reason "$1" \
    '{hookSpecificOutput:{hookEventName:"PreToolUse",permissionDecision:"deny",permissionDecisionReason:$reason}}'
  exit 0
}

# bullet_grants <inventory> <path> [prefix]
#
# True when a bullet line in the inventory carries the path as a WHOLE
# whitespace-delimited token, once markdown punctuation is stripped from each
# end. Substring containment is not enough: a bullet naming Registry.scala.bak
# must not authorize Registry.scala.
#
# A bullet may carry several paths and trailing prose, which is how they are
# actually written — "`build.sbt`, `.env`, `.env.irmin` (version bump)" grants
# all three. Every token on the line is considered, not just the first.
#
# With a third argument, the token only has to START with the path, which is
# what the same-module test escape hatch needs.
bullet_grants() {
  awk -v want="$2" -v prefix="${3:-}" '
    /^[[:space:]]*- / {
      line = $0
      sub(/^[[:space:]]*-[[:space:]]+/, "", line)
      n = split(line, parts, /[[:space:]]+/)
      for (i = 1; i <= n; i++) {
        p = parts[i]
        gsub(/^[`("*]+/, "", p)
        gsub(/[`)"*,;:.]+$/, "", p)
        if (p == "") continue
        if (prefix == "") {
          if (p == want) { found = 1; exit }
        } else {
          if (index(p, want) == 1) { found = 1; exit }
        }
      }
    }
    END { exit(found ? 0 : 1) }
  ' "$1"
}

# consume <override-file> <kind> <detail> <command>
consume() {
  local file="$1" kind="$2" detail="$3" cmd="$4" note
  note="$(head -c 400 "$file" 2>/dev/null | tr '\n' ' ' || true)"
  rm -f "$file"
  {
    printf '%s consumed the one-shot %s approval\n' "$(date -Is)" "$kind"
    printf '  approved for : %s\n' "${note:-(no note given)}"
    printf '  detected     : %s\n' "$detail"
    printf '  command      : %s\n\n' "$cmd"
  } >> "$OVERRIDE_LOG" 2>/dev/null || true
}

INPUT="$(cat)"
TOOL="$(jq -r '.tool_name // empty' <<<"$INPUT")"

if [ "$TOOL" = "Bash" ]; then
  CMD="$(jq -r '.tool_input.command // empty' <<<"$INPUT")"

  # --- where a command name may stand ----------------------------------------
  # SEP is any word boundary. START is the start of a command: the start of a
  # line, or after ; & | ( or a backquote, then any wrapper words (sudo, xargs,
  # then, do, a VAR=value prefix) with their options.
  SEP='(^|[;&|(`[:space:]])'
  WRAP='((sudo|env|command|time|nohup|xargs|then|do|else|!|\{)([[:space:]]+-[^[:space:]]+)*[[:space:]]+|[A-Za-z_][A-Za-z0-9_]*=[^[:space:]]*[[:space:]]+)*'
  START='(^|[;&|(`])[[:space:]]*'"$WRAP"

  # TEXT is what the tests read, and POS is where they accept a command name.
  # A command that hands a quoted text to a shell is read whole, at any word
  # boundary. Every other command is read with each quoted part replaced by Q,
  # at the start of a command only, so a quoted pattern is never taken for one.
  if grep -qE "${SEP}((ba|z|da)?sh[[:space:]]+(-[A-Za-z]+[[:space:]]+)*-[A-Za-z]*c|eval|ssh|docker[[:space:]]+(run|exec)|docker[[:space:]]+compose[[:space:]]+[^;|&]*(run|exec))([[:space:]]|$)" <<<"$CMD"; then
    TEXT="$CMD"
    POS="$SEP"
  else
    TEXT="$(sed -z -E "s/'[^']*'/Q/g; s/\"[^\"]*\"/Q/g" <<<"$CMD" | tr -d '\0')"
    POS="$START"
  fi

  # --- (b) downloads and installs --------------------------------------------
  INSTALL=""
  # A curl call that discards the body is a probe, not a download.
  FETCHTEXT="$(sed -E 's#-[A-Za-z]*o[[:space:]]*/dev/null##g; s#--output[[:space:]=]*/dev/null##g' <<<"$TEXT")"

  if grep -qE "${POS}(pip3?[[:space:]]+[^;|&]*install|python3?[[:space:]]+-m[[:space:]]+pip[[:space:]]+[^;|&]*install|pipx[[:space:]]+(install|run)|uvx|uv[[:space:]]+(pip[[:space:]]+[^;|&]*install|add|tool))([[:space:]]|$)" <<<"$TEXT"; then
    INSTALL="a Python package install or run"
  elif grep -qE "${POS}(npm[[:space:]]+(install|i|add|update|exec|x)|npx|bunx|yarn[[:space:]]+(add|dlx)|pnpm[[:space:]]+(add|dlx)|bun[[:space:]]+add)([[:space:]]|$)" <<<"$TEXT"; then
    INSTALL="a JavaScript package install or npx download"
  elif grep -qE "${POS}(cargo[[:space:]]+(install|add)|gem[[:space:]]+install|go[[:space:]]+(get|install)|go[[:space:]]+run[[:space:]]+[^;|&[:space:]]*@[^;|&[:space:]]*)([[:space:]]|$)" <<<"$TEXT"; then
    INSTALL="a Rust, Ruby, or Go package install or run"
  elif grep -qE "${POS}(apt(-get)?[[:space:]]+[^;|&]*install|apk[[:space:]]+add|dnf[[:space:]]+[^;|&]*install|yum[[:space:]]+[^;|&]*install|brew[[:space:]]+install)([[:space:]]|$)" <<<"$TEXT"; then
    INSTALL="a system package install"
  elif grep -qE "${POS}(cs|coursier)[[:space:]]+install([[:space:]]|$)" <<<"$TEXT"; then
    INSTALL="a coursier install"
  elif grep -qE "${POS}git[[:space:]]+(-[^[:space:]]+[[:space:]]+)*clone([[:space:]]|$)" <<<"$TEXT"; then
    INSTALL="a git clone"
  elif grep -qE "${POS}(curl|wget)[^|]*\|[[:space:]]*(sudo[[:space:]]+)?(ba|z|k|da|a)?sh([[:space:]]|$)" <<<"$TEXT"; then
    INSTALL="a fetched script piped into a shell"
  elif grep -qE "${POS}curl[[:space:]]+([^;|&]*[[:space:]])?(-[A-Za-z]*[oO][A-Za-z]*|--output|--remote-name(-all)?)([[:space:]=]|$)" <<<"$FETCHTEXT"; then
    INSTALL="a curl download to a file"
  elif grep -qE "${POS}wget([[:space:]]|$)" <<<"$TEXT" && ! grep -qE "O[[:space:]]*-([[:space:]]|$)" <<<"$TEXT"; then
    INSTALL="a wget download to a file"
  fi

  # --- (c) writes ---------------------------------------------------------------
  WRITE=""

  # A redirection into a file. The standard streams and /dev/null are not files.
  while IFS= read -r TGT; do
    case "$TGT" in
      ''|/dev/null|/dev/stdout|/dev/stderr|/dev/tty) ;;
      *) WRITE="a redirection into '$TGT'"; break ;;
    esac
  done <<<"$(grep -oE '[0-9]*&?>>?[[:space:]]*[^[:space:];|&<>()]+' <<<"$TEXT" \
             | sed -E 's/^[0-9]*&?>>?[[:space:]]*//' || true)"

  # A command whose job is to create, change, move or delete files, and the git
  # commands that change the repository or the working tree.
  if [ -z "$WRITE" ] && grep -qE "${POS}((sed|perl)([[:space:]]+[^;|&]*)?[[:space:]](-[A-Za-z]*i[^[:space:]]*|--in-place[^[:space:]]*)|tee|cp|mv|rm|rmdir|install|rsync|dd|truncate|shred|patch|ln|mkdir|touch|chmod|chown|chgrp|git[[:space:]]+(-[^[:space:]]+[[:space:]]+)*(add|commit|push|pull|merge|rebase|reset|revert|cherry-pick|checkout|switch|restore|apply|am|mv|rm|clean|stash))([[:space:]]|$)" <<<"$TEXT"; then
    WRITE="a command that creates, changes, moves or deletes files"
  fi

  if [ -z "$WRITE" ] && grep -qE "${POS}find[[:space:]][^;|&]*[[:space:]]-(delete|(exec|execdir|ok)[[:space:]]+(rm|mv|cp|sed|chmod|chown|tee|truncate|shred))([[:space:]]|$)" <<<"$TEXT"; then
    WRITE="a find that deletes or changes files"
  fi

  # An interpreter running inline code that carries a write call. Code that
  # opens a file to read it, or prints to a standard stream, carries none.
  if [ -z "$WRITE" ] \
     && grep -qE "${SEP}(python3?|perl|ruby|node|php)([[:space:]]|$)" <<<"$CMD" \
     && sed -E 's/sys\.std(out|err)\.write\(//g' <<<"$CMD" \
        | grep -qE "\.write\(|\.writelines\(|\.write_text\(|\.write_bytes\(|writeFile|appendFile|open\([^)]*,[[:space:]]*['\"]([rbt+]*[wax]|>)|os\.(remove|unlink|rename|replace|rmdir|makedirs|mkdir)\(|shutil\.|\.unlink\(|\.touch\(|\.mkdir\(|File\.write|file_put_contents"; then
    WRITE="an interpreter running inline code that writes files"
  fi

  # --- (a) the protocol machinery is user-owned ---------------------------------
  # The global ~/.claude/settings.json is the user's own file, not the protocol's.
  CMD_LOCAL="${CMD//"$HOME/.claude/settings.json"/}"
  CMD_LOCAL="${CMD_LOCAL//"~/.claude/settings.json"/}"
  case "$CMD_LOCAL" in
    *".claude/protocol"*|*".claude/bin"*|*".claude/hooks"*|*".claude/settings.json"*)
      RUNS=""
      if grep -qE "${START}(((ba|z|da)?sh|source|\.|exec)[[:space:]]+(-[^[:space:]]+[[:space:]]+)*)?[^[:space:]]*\.claude/(bin|hooks)/" <<<"$CMD"; then
        RUNS="it runs a script of the protocol machinery"
      fi
      if [ -n "$WRITE" ] || [ -n "$RUNS" ]; then
        deny "Blocked: this command names the working-protocol machinery and does more than read it. Detected ${RUNS:-$WRITE}.

The approval token (.claude/protocol/), this hook (.claude/hooks/), the approval script (.claude/bin/), and the hook wiring (.claude/settings.json) are user-owned. Only the user creates, refreshes, runs, or removes any of it (working-protocol G7). Reading these files passes, with cat, grep or the Read tool.

This refusal is final for its effect. Hand the user the exact command and stop, and do not reach the same effect with another tool. An inventory amendment is written to .claude/protocol/pending with the Write tool."
      fi
      ;;
  esac

  if [ -n "$INSTALL" ]; then
    if [ -f "$INSTALL_OVERRIDE" ]; then
      consume "$INSTALL_OVERRIDE" "install" "$INSTALL" "$CMD"
    else
      deny "Blocked: this command downloads or installs something from outside. Detected $INSTALL.

Nothing is downloaded to or installed on this machine or into this repository except by the user running it themselves.

Hand the command below back to the user verbatim, as a copy-pasteable block. Say what it is for, what it would pull in, and why it is needed. Then STOP and wait.

  $CMD

The user either runs it in their own terminal, or grants a ONE-SHOT exemption:

  mkdir -p .claude/protocol && printf '%s\n' '<what was approved>' > .claude/protocol/install-approved

Do not retry, do not reshape the command, and do not look for another route to the same download."
    fi
  fi

  [ -n "$WRITE" ] || exit 0

  # The one-shot Bash-write exemption never reaches a file inventory, which
  # decides what the agent may write.
  case "$CMD" in
    *docs/dev/plans/*-INVENTORY.md) ;;
    *)
      if [ -f "$BASH_OVERRIDE" ]; then
        consume "$BASH_OVERRIDE" "Bash write" "$WRITE" "$CMD"
        exit 0
      fi
      ;;
  esac

  deny "Blocked: this Bash command would write a file. Detected $WRITE.

Bash reads and searches. A file is changed with Edit or Write, in every directory, where the file-inventory check runs. This refusal is final for its effect: do not now make the same change with Edit or Write. A file is changed with Edit or Write only when that tool is chosen before the call.

A file inventory is never written by the agent at all, by any route. To have paths added to one, write the amendment block with the Write tool to .claude/protocol/pending, show the same block in the chat, and let the user run .claude/bin/approve-inventory. The one-shot exemption below does not cover inventories.

If the command is one the user runs, such as a git commit, or a batched script is genuinely the better tool, hand the command below back to the user verbatim, as a copy-pasteable block, together with what it does, the exact list of files it touches, and why. Then STOP and wait.

  $CMD

The user either runs it themselves, or grants a ONE-SHOT exemption:

  mkdir -p .claude/protocol && printf '%s\n' '<what was approved>' > .claude/protocol/bash-edit-approved

The exemption lifts the tool restriction only, never the plan: every gated file must still be a bullet in the approved plan's file inventory.

Do not retry and do not reshape the command. If this is a false positive on a read-only command, say so and ask."
fi

FILE="$(jq -r '.tool_input.file_path // .tool_input.notebook_path // empty' <<<"$INPUT")"
[ -n "$FILE" ] || exit 0
case "$FILE" in
  /*) ABS="$FILE" ;;
  *)  ABS="$ROOT/$FILE" ;;
esac
ABS="$(readlink -m -- "$ABS")" || gate_error "the edited path does not resolve"

REL="${ABS#"$ROOT"/}"

# Never writable, whatever the token says, except the agent's proposal
# .claude/protocol/pending. These files decide what the agent may write; an
# agent that can edit its own authorization can authorize anything.
# .claude/skills/ and .claude/rules/ are excepted: both are documentation, and
# the hook reads nothing from either.
case "$REL" in
  .claude/protocol/pending)
    exit 0
    ;;
  .claude/skills/*|.claude/rules/*)
    ;;
  .claude/*)
    deny "Blocked: '$REL' is part of the working-protocol machinery, which the agent never writes. That covers the approval token (.claude/protocol/), the gate itself (.claude/hooks/), the approval script (.claude/bin/), and the hook wiring (.claude/settings.json). The one exception is .claude/protocol/pending, the agent's proposal of an inventory amendment.

Reading these files is fine — the Read tool is not gated. To change one, present the exact edit to the user and stop."
    ;;
  docs/dev/plans/*-INVENTORY.md)
    PLANMATE="${REL%-INVENTORY.md}.md"
    deny "Blocked: '$REL' is a file inventory. It is the list this gate reads to decide which files the agent may edit, so the agent never writes it — not to add a path, not to correct one, not to reformat it.

To have paths added, write this block with the Write tool to .claude/protocol/pending and show the same block in the chat:

  $PLANMATE
  <one repo-relative path per line; 'new: <path>' for a file the plan creates>

Then stop. The user runs .claude/bin/approve-inventory, which shows the block again and applies it only when the user answers y."
    ;;
esac

case "$ABS" in
  "$ROOT"/modules/*|"$ROOT"/build.sbt) ;;
  *) exit 0 ;;
esac

if [ ! -f "$TOKEN" ]; then
  deny "Blocked (working-protocol G3): no approved plan (token absent). Present the quality-gated plan document and wait. On approval, write the plan path and its file list with the Write tool to .claude/protocol/pending, show the same block in the chat, and stop; the user runs .claude/bin/approve-inventory, which shows it again and applies it only on y."
fi

MISSING=""
# Every token line the loop below actually looked at, recorded with what was
# found there. The denial prints it, so "the token names a different plan" and
# "the right plan does not list this file" are distinguishable from the message
# alone instead of both reading as a bare refusal.
CONSULTED=""
# "|| [ -n "$LINE" ]": still process a final token line that lacks a
# trailing newline (read returns nonzero there but does fill LINE).
while IFS= read -r LINE || [ -n "$LINE" ]; do
  LINE="${LINE%%#*}"
  LINE="$(echo "$LINE" | xargs 2>/dev/null || true)"
  [ -n "$LINE" ] || continue
  # A token line may be written repo-relative or absolute; both resolve here.
  case "$LINE" in /*) PLAN="$LINE" ;; *) PLAN="$ROOT/$LINE" ;; esac
  case "$LINE" in
    *-INVENTORY.md)
      MISSING="$LINE"
      CONSULTED="$CONSULTED
  - $LINE — this is an inventory document. The token names the PLAN; the
    inventory beside it is found from that name."
      continue
      ;;
  esac
  if [ ! -f "$PLAN" ]; then
    MISSING="$LINE"
    CONSULTED="$CONSULTED
  - $LINE — named by the token, but there is no such file
    (resolved to $PLAN)"
    continue
  fi
  SIDECAR="${PLAN%.md}-INVENTORY.md"
  if [ ! -f "$SIDECAR" ]; then
    MISSING="$LINE"
    CONSULTED="$CONSULTED
  - $LINE — the plan exists, but it has no inventory document
    (expected ${SIDECAR#"$ROOT"/})"
    continue
  fi
  # Authorization comes ONLY from bullet lines in the inventory document. Its
  # heading, its paragraphs, and any table rows grant nothing, even when they
  # name the path.
  if bullet_grants "$SIDECAR" "$REL"; then
    exit 0
  fi
  CONSULTED="$CONSULTED
  - $LINE — inventory read (${SIDECAR#"$ROOT"/}); no bullet line contains this path"
done < "$TOKEN"

# Test escape hatch (Option B): authorize a same-module unit-test edit when a
# plan touches that module's production source. Runs only after exact-match
# above fails. server-it and production source are unaffected — they match
# neither this test pattern nor gain a src/main entry from it.
case "$REL" in
  modules/*/src/test/*)
    MODULE="${REL#modules/}"; MODULE="${MODULE%%/*}"
    while IFS= read -r LINE || [ -n "$LINE" ]; do
      LINE="${LINE%%#*}"
      LINE="$(echo "$LINE" | xargs 2>/dev/null || true)"
      [ -n "$LINE" ] || continue
      case "$LINE" in /*) PLAN="$LINE" ;; *) PLAN="$ROOT/$LINE" ;; esac
      SIDECAR="${PLAN%.md}-INVENTORY.md"
      [ -f "$SIDECAR" ] || continue
      if bullet_grants "$SIDECAR" "modules/$MODULE/src/main/" prefix; then
        exit 0
      fi
    done < "$TOKEN"
    CONSULTED="$CONSULTED
  (same-module test escape hatch also declined: no approved plan's inventory
   lists any modules/$MODULE/src/main/ file)"
    ;;
esac

if [ -n "$MISSING" ]; then
  deny "Blocked (working-protocol G3): the approval token names plan '$MISSING' which does not exist. Ask the user to point the token at the approved plan document.

Plans the token named, and what each gave:$CONSULTED"
fi

deny "Blocked (working-protocol G3): '$REL' is not a bullet entry in the '## File inventory' section of the approved plan(s) named by the token.

Plans the token named, and what each gave:$CONSULTED

If the plan listed above is not the one that covers this file, the token points at the wrong plan and the user has to repoint it. If it is the right plan, this is a plan deviation — stop, present why the file is needed, and wait; after approval the plan's file inventory must be amended."
