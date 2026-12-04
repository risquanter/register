# File inventory — PLAN-QTS-QUERY-TEXT-SPAN.md

The approval hook reads this file to decide whether a gated edit is
permitted. A gated edit is allowed only when the edited file appears on a
bullet line below, written as a full repo-relative path. Text that is not a
bullet line authorizes nothing.

Only the user writes this file, through `.claude/bin/approve-inventory`.

- modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala
- modules/server/src/test/scala/com/risquanter/register/services/QueryServiceLiveSpec.scala
- modules/server/src/test/scala/com/risquanter/register/telemetry/InMemoryTelemetry.scala
