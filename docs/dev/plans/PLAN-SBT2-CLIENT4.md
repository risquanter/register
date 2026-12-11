# Plan: sbt 2 and sttp client4

**Status:** Written 2026-12-09 at version 0.28.15, approved 2026-12-09. Work
starts once VEA §11's version updates have landed and passed the tests. It does
not wait on any sbt hash check: VEA-D-7 suspends that, and
`docs/dev/plans/PLAN-SUPPLY-CHAIN-STRATEGY.md` (plan code SCS) decides its
future.
**Plan code:** SC4, from "sbt 2" and "client4". Decisions are `SC4-D-<n>`.
**Inventory:** `docs/dev/plans/PLAN-SBT2-CLIENT4-INVENTORY.md`, which does not
exist yet. The user creates it with `.claude/bin/approve-inventory` from the
block in §8.
**Origin:** the user's ruling of 2026-12-09. sttp client4 gets a dedicated plan,
and sbt 2 is a separate phase of that plan, ordered by dependency.
**Depends on:** §11 of `docs/archive/plans/DONE-PLAN-VQL-ENGINE-0-24-ADOPTION.md` (plan
code VEA) having landed. That section moves every dependency to its newest
version published on or before 2026-11-25, on sbt 1.13.1.

---

## 0. Summary

Two phases.

Phase 1 moves the build tool from sbt 1.13.1 to sbt 2.1.1. sbt 2 writes build
definitions in Scala 3 and caches compile and test results. Under SC4-D-1, test
results are cached for day-to-day runs, a full uncached run happens at each
phase end and before a release, and the integration tier is never cached.

Phase 2 moves the HTTP client from sttp client3 3.11.0 to sttp client4 4.1.3,
and Tapir's client and stub interpreters to their client4 modules.

Phase 1 comes first. Phase 2's `build.sbt` edits are then written once, in sbt
2's dialect. Phase 1 needs nothing from phase 2.

---

## 1. What each move changes

### 1.1 sbt 2

sbt is the build tool. It calls the Scala compiler, which stays Scala 3.10.1,
so one compile takes the same time. The sbt 2.0 change summary
(`https://www.scala-sbt.org/2.x/docs/en/changes/sbt-2.0-change-summary.html`)
names the changes that reach this repository:

- **Build definitions are Scala 3.** The summary says "Scala 3.9 LTS in
  metabuild". `build.sbt` and `project/*.sbt` are compiled as Scala 3.
- **Plugins are published per sbt line.** An sbt 2 plugin is the artifact with
  the suffix `_sbt2_3`.
- **Outputs move.** The summary says "In sbt 2.x target defaults to
  target/out/jvm/scala-3.8.4/<subproject>/, as opposed to <subproject>/target/".
  `Dockerfile.register-prod` line 40 copies
  `/app/modules/server/target/register-server`. That path moves.
- **`test` is incremental and cached** (§1.2).
- **`exportJars` defaults to true**, and **an eviction is an error in the Test
  configuration.** `build.sbt` already declares
  `libraryDependencySchemes` for zio-json. A new eviction error is resolved by
  the same means.

### 1.2 Test-result caching

The sbt 2 `test` reference
(`https://www.scala-sbt.org/2.x/docs/en/reference/sbt-test.html`) states the
rule. The `test` task runs only "the tests that failed in the previous run",
"the tests that were not run before", and "the tests that have one or more
transitive dependencies, maybe in a different project, recompiled". It says
"The test result is cached machine-wide, and optionally remote cached", and "To
run, uncached full tests, like sbt 1.x, use the testFull task."

So a cached pass stands for any input that is not compiled code. In this
repository those inputs are the Docker images the integration specs start
(`IrminClientIntegrationSpec`, `SpiceDbCompose`), resource files, environment
variables, the random samples of property tests, and the Node version
`app/test` runs on. SC4-D-1 (§5) rules how the caching is used.

### 1.3 sttp client4

The client4 migration guide
(`https://sttp.softwaremill.com/en/latest/migrate_v3_v4.html`) names the
changes that reach this repository:

- "A parallel change is from a fully-parametrized SttpBackend to a family of
  traits: SyncBackend, Backend, StreamBackend, WebSocketBackend,
  WebSocketSyncBackend, WebSocketStreamBackend."
- "All request bodies have now to be explicitly converted to a BasicBody …
  JSON bodies … now have to be set using the asJson method." A JSON body is
  written `request.body(asJson(value))`.
- "Instead of .thenRespond methods, there are now .thenRespondAdjust and
  .thenRespondExact methods." The stub class is `BackendStub`, and a ZIO stub
  is built as `BackendStub[Task](new RIOMonadAsyncError[Any])`.

Tapir's documentation names its client4 modules:
`"com.softwaremill.sttp.tapir" %% "tapir-sttp-client4"` with
`import sttp.tapir.client.sttp4.SttpClientInterpreter`, and
`"com.softwaremill.sttp.tapir" %% "tapir-sttp-stub4-server"` with
`import sttp.tapir.server.stub4.TapirStubInterpreter`.

client3's newest release is 3.11.0, from 2025-04-09. client4's newest release
on or before 2026-11-25 is 4.1.3, from 2026-11-16.

---

## 2. Target versions

Each was published on or before 2026-11-25. The dates were read from the
`Last-Modified` header of each artifact's `.pom` on Maven Central.

Phase 1:

| Pin | Now | Target (published) |
|---|---|---|
| `sbt.version`, `ARG SBT_VERSION` in `Dockerfile.graalvm-builder` and `Dockerfile.frontend-prod` | 1.13.1 | 2.1.1 (2026-11-23) |
| `ARG SBT_SHA256`, both Dockerfiles | the 1.13.1 hash | the value in the release's `sbt-2.1.1.tgz.sha256`, read when the pin is written |
| sbt-bloop | 2.1.3 | `sbt-bloop_sbt2_3` 2.1.3 (2026-10-28) |
| sbt-scalajs | 1.23.0 | `sbt-scalajs_sbt2_3` 1.23.0 (2026-11-15) |
| sbt-scalajs-crossproject | 1.4.0 | `sbt-scalajs-crossproject_sbt2_3` 1.4.0 (2026-08-12) |
| sbt-buildinfo | 0.14.0 | `sbt-buildinfo_sbt2_3` 0.14.0 (2026-11-18) |
| sbt-native-image | 0.7.0 | `sbt-native-image_sbt2_3` 0.7.0 (2026-11-21) |
| sbt-assembly | 2.5.0 | `sbt-assembly_sbt2_3` 2.5.0 (2026-08-27) |

`addSbtPlugin` chooses the artifact suffix from the running sbt, so the
`project/plugins.sbt` lines keep their coordinates and versions.

Phase 2:

| Dependency | Now | Target (published) |
|---|---|---|
| `com.softwaremill.sttp.client3` `zio`, both platforms | 3.11.0 | `com.softwaremill.sttp.client4` `zio` 4.1.3 (2026-11-16) |
| `com.softwaremill.sttp.client3` `zio-json` | 3.11.0 | `com.softwaremill.sttp.client4` `zio-json` 4.1.3 (2026-11-16) |
| `tapir-sttp-client`, both platforms | 1.14.1 | `tapir-sttp-client4` 1.14.1 (2026-10-26) |
| `tapir-sttp-stub-server` (Test) | 1.14.1 | `tapir-sttp-stub4-server` 1.14.1 (2026-10-26) |

`sttpVersion` becomes `"4.1.3"`. Every coordinate is a SoftwareMill artifact,
a publisher ADR-020 §11 names as already in the stack.

---

## 3. Exact signatures

### 3.1 Phase 1: `build.sbt` and `project/`

No Scala signature in `modules/` changes.

`build.sbt` keeps every setting and every dependency. Only its syntax changes,
where sbt 2's Scala 3 build dialect refuses sbt 1's. The compiler names each
such line. Two settings are new, for SC4-D-1:

```scala
// On the serverIt project: its specs start Docker images, which no compile tracks,
// so its results are never cached.
Test / test / cacheStores := Nil
```

```scala
// On the server project: the native image is written where the image build copies it from.
nativeImageOutput := (ThisBuild / baseDirectory).value / "modules" / "server" / "target" / "register-server"
```

`nativeImageOutput` is sbt-native-image's setting for the output file. Whether
0.7.0 keeps that key is unverified until phase 1 compiles. If it has gone,
`Dockerfile.register-prod` line 40 copies from the path sbt 2 writes to instead.
That is a change to one `COPY` line, inside the inventory.

This phase writes no build code of its own beyond the two settings above.

### 3.2 Phase 2: `server`

Each `SttpBackend[Task, Any]` becomes `sttp.client4.Backend[Task]`.
`HttpClientZioBackend.scoped()` moves to `sttp.client4.httpclient.zio`, and its
result is used as a `Backend[Task]`.

`modules/server/src/main/scala/com/risquanter/register/infra/irmin/IrminClientLive.scala`:

```scala
final class IrminClientLive private (
    config: IrminConfig,
    backend: Backend[Task]
)
```

`modules/server/src/main/scala/com/risquanter/register/auth/AuthorizationServiceSpiceDB.scala`:

```scala
final class AuthorizationServiceSpiceDB private (
  config:       SpiceDbConfig,
  backend:      Backend[Task],
  tracing:      Tracing,
  checkCounter: Counter[Long],
  checkLatency: Histogram[Double]
)

val layer: ZLayer[SpiceDbConfig & Backend[Task] & Tracing & Meter, Throwable, AuthorizationService]
```

`modules/server/src/main/scala/com/risquanter/register/auth/BootstrapProvisionerSpiceDB.scala`:

```scala
final class BootstrapProvisionerSpiceDB private (
  config:  SpiceDbConfig,
  backend: Backend[Task]
)

val layer: ZLayer[SpiceDbConfig & Backend[Task], Nothing, BootstrapProvisioner]
```

Only `backend` changes type. The other parameters are the classes' current
ones. `liveLayer` keeps its type in both SpiceDB classes. Each JSON request body becomes `.body(asJson(value))`, and
each response description keeps its meaning.

### 3.3 Phase 2: `app`

`modules/app/src/main/scala/app/core/BackendClient.scala`:

```scala
import sttp.client4.*
import sttp.client4.impl.zio.FetchZioBackend
import sttp.tapir.client.sttp4.SttpClientInterpreter

private class BackendClientLive(
    backend: WebSocketStreamBackend[Task, ZioStreams],
    interpreter: SttpClientInterpreter,
    baseUrl: Option[Uri]
)

private def endpointRequest[I, E, O](
    endpoint: Endpoint[Unit, I, E, O, Any]
): I => Request[DecodeResult[Either[E, O]]]
```

`Request` in client4 carries no capability parameter, which is why the second
type argument of today's `Request[…, Any]` goes. Whether `FetchZioBackend()`
lives at `sttp.client4.impl.zio` is unverified until phase 2 compiles. A
different package is an import change inside the inventory.

### 3.4 Phase 2: tests

`modules/server-it/src/test/scala/com/risquanter/register/http/support/SttpClientFixture.scala`:

```scala
final case class Client(backend: Backend[Task], baseUrl: String)
```

`modules/server-it/src/test/scala/com/risquanter/register/http/support/StubHttpTestHarness.scala`:

```scala
def inMemoryBackend(simConfig: SimulationConfig): ZIO[Any, Throwable, Backend[Task]]
def irminBackendFromEnv(simConfig: SimulationConfig): ZIO[Any, Throwable, Option[Backend[Task]]]
```

Both methods lose their `= defaultSimulationConfig` default. The global code
style forbids a defaulted parameter, and a changed signature is the point where
it is removed. The callers pass `defaultSimulationConfig`, which already exists
in the same object. The stub is built as
`TapirStubInterpreter(BackendStub[Task](new RIOMonadAsyncError[Any]))`.

The other eighteen test files change imports, `SttpBackendStub` to
`BackendStub`, `.thenRespond` to `.thenRespondAdjust`, and JSON bodies to
`.body(asJson(…))`. Each assertion keeps what it asserts.

**Raw primitives.** `Client.baseUrl: String` is unchanged by this plan and
stays as it is. The plan writes no new `String` parameter.

**Family search.** No new type, case or method. **Structure outcome.** No
operation changes structure: each request is still one effect per call. **none**.

---

## 4. ADR alignment

- **ADR-020 (supply chain): compliant.** Every version is exact and cooled
  down. The publishers are SoftwareMill and the existing plugin publishers. Its
  §1 sbt example `sbt.version=` moves to 2.1.1. That passage is presented for the user's go (§7).
- **ADR-026 (container images): compliant.** No tier changes. The native image
  output path is kept or the `COPY` line follows it (§3.1).
- **ADR-027 (frontend image): compliant.** The frontend builder runs sbt 2,
  which the Vite plugin queries for the link output. No nginx rule changes.
- **ADR-002 (logging and telemetry): compliant.** Phase 2 adds no span and no
  metric. The client4 OpenTelemetry backend is not adopted by this plan (§5).
- **ADR-011 (imports), ADR-037 (constants): compliant.** Imports stay top-level.
  The test-cache setting carries its reason in a comment.
- **ADR-012 (service mesh), ADR-031 (resilience): compliant.** No retry or
  timeout is added to a client.

---

## 5. Decisions

- **SC4-D-1, ruled by the user 2026-12-09.** sbt 2 caches test results, and
  where a full run is due follows from what a commit is in this repository.
  Every patch or minor commit is a release. So:
  - while work is in progress inside a session, plain `test` is used, and a
    cached pass is acceptable;
  - before every commit proposal, and before any report that a task, step or
    plan is done, `testFull` runs every tier that needs no image rebuild;
  - closing a plan is a commit, so its `testFull` is mandatory under the same
    rule;
  - `serverIt` runs uncached every time, through
    `Test / test / cacheStores := Nil` on that project (§3.1), because its
    specs start Docker images that no compile tracks;
  - BATS keeps its own timing: at each phase end, and after a completed set of
    review fixes.

  This matches the global rule "before proposing a commit — RUN the project's
  COMPLETE test suite … All of it must actually run", because each commit
  proposal runs `testFull`.
- **Open: none.**

The client4 OpenTelemetry backend, which would give each Irmin and SpiceDB call
its own span, is not in scope. The user's ruling names the client4 move and the
Tapir modules, and adding a span is a behaviour change under ADR-002.

---

## 6. Terminology impact

No entry in `docs/user/TERMINOLOGY.md` is affected. The plan changes the build
tool and the HTTP client, and no domain concept.

---

## 7. Documents the plan makes stale

Corrected in the same pass:

- `.claude/skills/register-dev/SKILL.md`: the section on when each tier runs
  states SC4-D-1. Plain `test` while work is in progress. `testFull` before
  every commit proposal and every report of done, since every commit is a
  release. `serverIt` is never cached. Every test command is named with the
  task that applies at that point. The sbt version, and the target paths under
  `target/` that sbt 2 moves.
- `CLAUDE.md`: the "Common commands" block gains `testFull` beside `test`, and
  G5 says that a commit proposal runs `testFull`.
- `docs/dev/VERSION-UPGRADE-PROTOCOL.md`: the Scala caution names sbt 2's
  output layout.
- `docs/dev/ARCHITECTURE.md`: any sentence that names sttp client3 or
  `SttpBackend`. It is checked when phase 2 starts.

Decision records, presented for the user's go:

- **ADR-020 §1, sbt:** the example `sbt.version=` and the plugin coordinates.
- **ADR-020 Implementation Reference:** `project/build.properties` stays.
  The sbt row gains "sbt 2".

---

## 8. Verification

Phase 1, after each change while work is in progress (cached):

```bash
sbt compile                              # expected: success
sbt 'commonJVM/test; server/test'        # expected: pass
sbt app/test                             # expected: pass
```

Phase 1, before each commit proposal, which includes its end:

```bash
sbt 'commonJVM/testFull; server/testFull'   # expected: pass, every suite run
sbt app/testFull                            # expected: pass, every suite run
docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f; docker network ls --filter name=register_it_ -q | xargs -r docker network rm; docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm; echo "--- remaining register_it_ containers/networks/volumes ---"; for k in "ps -a" "network ls" "volume ls"; do docker $k --filter name=register_it_ -q | wc -l; done
sbt "serverIt/test"                         # expected: pass, every suite run (never cached)
sbt "serverIt/test"                         # expected: every suite runs again
```

The second `serverIt/test` shows that the integration tier is not cached. Then
the user rebuilds the images the sbt launcher reaches, and runs BATS:

```bash
docker build -f containers/builders/Dockerfile.graalvm-builder -t local/graalvm-builder:25 containers/builders/
tests/bats/run-suites.sh C A
```

Phase 2 runs the same commands. These tests are added or changed:

- `AuthorizationServiceSpiceDBSpec`, `BootstrapProvisionerSpiceDBSpec`: the
  stub is a `BackendStub`, and each existing assertion holds.
- `StubHttpTestHarness` callers pass `defaultSimulationConfig`.
- Every integration spec under `modules/server-it/src/test/scala/com/risquanter/register/http/`
  sends its requests through a client4 `Backend[Task]`, and each assertion
  holds.

**Inventory block** for `.claude/protocol/pending`, applied by the user once
VEA §11 has landed:

```text
docs/dev/plans/PLAN-SBT2-CLIENT4.md
build.sbt
project/plugins.sbt
project/build.properties
containers/builders/Dockerfile.graalvm-builder
containers/prod/Dockerfile.frontend-prod
containers/prod/Dockerfile.register-prod
modules/server/src/main/scala/com/risquanter/register/infra/irmin/IrminClientLive.scala
modules/server/src/main/scala/com/risquanter/register/auth/AuthorizationServiceSpiceDB.scala
modules/server/src/main/scala/com/risquanter/register/auth/BootstrapProvisionerSpiceDB.scala
modules/app/src/main/scala/app/core/BackendClient.scala
modules/server/src/test/scala/com/risquanter/register/auth/AuthorizationServiceSpiceDBSpec.scala
modules/server/src/test/scala/com/risquanter/register/auth/BootstrapProvisionerSpiceDBSpec.scala
modules/server/src/test/scala/com/risquanter/register/http/DefectCatchAllInterceptorSpec.scala
modules/server/src/test/scala/com/risquanter/register/http/WireDecodeFailureHandlerSpec.scala
modules/server/src/test/scala/com/risquanter/register/http/controllers/DistributionPreviewControllerSpec.scala
modules/server/src/test/scala/com/risquanter/register/http/controllers/ScenarioControllerSpec.scala
modules/server/src/test/scala/com/risquanter/register/http/controllers/WireEitherSpec.scala
modules/server/src/test/scala/com/risquanter/register/http/controllers/WorkspaceAnalysisControllerSpec.scala
modules/server/src/test/scala/com/risquanter/register/http/controllers/WorkspaceLifecycleControllerCascadeSpec.scala
modules/server/src/test/scala/com/risquanter/register/http/controllers/WorkspaceLifecycleControllerSpec.scala
modules/server-it/src/test/scala/com/risquanter/register/http/DemoEnterpriseScriptSpec.scala
modules/server-it/src/test/scala/com/risquanter/register/http/DemoSimpleScriptSpec.scala
modules/server-it/src/test/scala/com/risquanter/register/http/HttpApiIntegrationSpec.scala
modules/server-it/src/test/scala/com/risquanter/register/http/LognormalBoundPositivityItSpec.scala
modules/server-it/src/test/scala/com/risquanter/register/http/QueryEndpointSpec.scala
modules/server-it/src/test/scala/com/risquanter/register/http/RequestBodyLimitItSpec.scala
modules/server-it/src/test/scala/com/risquanter/register/http/SeedReproducibilityItSpec.scala
modules/server-it/src/test/scala/com/risquanter/register/http/support/DemoSpecSupport.scala
modules/server-it/src/test/scala/com/risquanter/register/http/support/SttpClientFixture.scala
modules/server-it/src/test/scala/com/risquanter/register/http/support/StubHttpTestHarness.scala
CLAUDE.md
docs/dev/VERSION-UPGRADE-PROTOCOL.md
docs/dev/ARCHITECTURE.md
```

Every path in the block exists, so none is marked `new:`. `.claude/skills/register-dev/SKILL.md`
is not in the block, because `approve-inventory` refuses every path under
`.claude/`. The hook does not gate it, so §7 still corrects it.

---

## 9. Order and close

Phase 1, then phase 2. Every commit proposal runs `testFull` and the uncached
`serverIt`. Each phase end adds BATS C and A. The plan closes after phase 2 as
one MINOR bump.
