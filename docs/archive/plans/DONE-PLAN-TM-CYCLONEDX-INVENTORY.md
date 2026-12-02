# File inventory — PLAN-TM-CYCLONEDX.md

The approval hook reads this file to decide whether a gated edit is
permitted. A gated edit is allowed only when the edited file appears on a
bullet line below, written as a full repo-relative path. Text that is not a
bullet line authorizes nothing.

Only the user writes this file, through `.claude/bin/approve-inventory`.

- docs/dev/threat-models/COMPOSE-INMEM-TM.cdx.json
- docs/dev/threat-models/COMPOSE-INMEM-TM.md
- docs/dev/threat-models/COMPOSE-INMEM-TM-NOTE.md
- docs/dev/threat-models/COMPOSE-PERSISTENT-TM.cdx.json
- docs/dev/threat-models/COMPOSE-PERSISTENT-TM.md
- docs/dev/threat-models/COMPOSE-PERSISTENT-TM-NOTE.md
- docs/dev/threat-models/K3D-L1-TM.cdx.json
- docs/dev/threat-models/K3D-L1-TM.md
- docs/dev/threat-models/K3D-L1-TM-NOTE.md
- docs/dev/threat-models/K3D-L2-TM.cdx.json
- docs/dev/threat-models/K3D-L2-TM.md
- docs/dev/threat-models/K3D-L2-TM-NOTE.md
- docs/dev/threat-models/schema/cyclonedx-2.0-bundled.schema.json
- docs/dev/threat-models/tools/tm.py
- docs/dev/threat-models/APPLICATION-TM.md
- docs/dev/threat-models/APPLICATION-TM-NOTE.md
- docs/dev/threat-models/TM-METHODOLOGY-CONCEPTS.md
- docs/dev/threat-models/tools/TmCheck.scala
