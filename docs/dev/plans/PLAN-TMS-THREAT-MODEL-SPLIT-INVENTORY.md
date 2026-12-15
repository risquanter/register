# File inventory — PLAN-TMS-THREAT-MODEL-SPLIT.md

The approval hook reads this file to decide whether a gated edit is
permitted. A gated edit is allowed only when the edited file appears on a
bullet line below, written as a full repo-relative path. Text that is not a
bullet line authorizes nothing.

Only the user writes this file, through `.claude/bin/approve-inventory`.

- build.sbt
- docs/dev/threat-models/tools/TmCheck.scala
- docs/dev/threat-models/tools/src/test/scala/TmCheckSpec.scala
- docs/dev/threat-models/tools/src/test/scala/ModelDocumentsSpec.scala
- docs/dev/threat-models/SCALA-APPLICATION-TM.cdx.json
- docs/dev/threat-models/SCALA-APPLICATION-TM.md
- docs/dev/threat-models/SCALA-APPLICATION-TM-NOTE.md
- docs/dev/threat-models/COMPOSE-PERSISTENT-TM.cdx.json
- docs/dev/threat-models/COMPOSE-PERSISTENT-TM.md
- docs/dev/threat-models/COMPOSE-PERSISTENT-TM-NOTE.md
- docs/dev/threat-models/TM-METHODOLOGY-CONCEPTS.md
- docs/dev/TODO.md
- docs/dev/plans/PLAN-QTS-QUERY-TEXT-SPAN.md
- docs/dev/plans/PLAN-SUPPLY-CHAIN-STRATEGY.md
