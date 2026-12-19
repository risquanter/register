# PLAN-QTS-QUERY-TEXT-SPAN

Plan code `QTS`. Decisions in this document are labelled `QTS-D-<n>`.

**Status.** Written 2026-12-04 at version 0.28.6. Brought to the code of
version 0.29.2 on 2026-12-19: §3.1 and §4 quote `evaluate` as it now is, §2
names the OpenTelemetry version the build now pins, and §7 runs `tmCheck/test`.
No decision is open. The plan is approved: the token names it, and its
inventory is `docs/dev/plans/PLAN-QTS-QUERY-TEXT-SPAN-INVENTORY.md`. Nothing of
it is implemented.

**Origin.** Threat T14 of `docs/dev/threat-models/APPLICATION-TM.md`, "Query
text leaves register-server in span attributes", was ruled `reduce` on
2026-12-04: the query span no longer carries the query's text. The same ruling
removed the text from ADR-028's appendix §9 and from the third fact of ADR-035
§5, and from `PLAN-OBS-TELEMETRY-NAMING.md`.

## 1. What this plan is for

A **span** is OpenTelemetry's record of one operation of one request: a name, a
duration, and attributes, which are key–value pairs. register-server sends its
spans over the OpenTelemetry Protocol (OTLP) to a collector, without Transport
Layer Security (TLS), which would encrypt the connection, and the
collector may forward them anywhere it is configured to.

`QueryServiceLive.evaluate` sets the attribute `query.text` to the query the
caller submitted. A query can name a node by the name a customer wrote, as
`node_named("Acquisition of Firm X")` does, so that name leaves the process with
every query. T14's invariant is "A span carries no content a customer wrote".

The plan does three things:

- removes the `query.text` attribute;
- adds a test telemetry layer that keeps finished spans in memory, so a test can
  read a span back;
- adds a test proving that an answered query's span has no `query.text`.

Tree and node identifiers stay in spans. They are resource names
(`docs/user/TERMINOLOGY.md` §8.4), which a server log may hold (§8.7).

## 2. Decisions

**QTS-D-1 — the attribute is removed, not replaced.** Ruled by T14's decision.
Nothing stands in for the text: the span keeps `query.tree_id`,
`query.selections`, `query.range_size`, `query.satisfying_count`,
`query.satisfied` and `query.proportion`, which are counts, flags and a resource
name.

**QTS-D-2 — spans are read back through an exporter written in test code.**
`io.opentelemetry:opentelemetry-sdk-trace` is already a compile dependency in
`build.sbt`, at 1.68.0, the value of `openTelemetryVersion` there, and it
declares the `SpanExporter` interface. A test
class implementing it needs no new dependency. `PLAN-OBS-TELEMETRY-NAMING.md`
OBS-D-4 asks whether to add `opentelemetry-sdk-testing`, whose
`InMemorySpanExporter` does the same job. If OBS-D-4 is ruled A, that plan
replaces the class written here.

## 3. Exact signatures

### 3.1 `QueryServiceLive.scala`

No signature changes. In `evaluate`, step 7 loses one line:

```scala
// before
        // 7. Evaluate via vql.typed pipeline, over every element of the range
        _ <- tracing.setAttribute("query.text", text.value)
        output <- ZIO.fromEither(

// after
        // 7. Evaluate via vql.typed pipeline, over every element of the range
        output <- ZIO.fromEither(
```

`text` is the `QueryText.QueryText` parameter of `evaluate`, the query as the
caller submitted it. The parameter stays, because step 9 passes it to
`QueryResponseBuilder.from`, which echoes the query back to the caller who sent
it.

The edit brings the file's span keys and span-name prefix under ADR-037 §2, as
the `boyscout` skill obliges. They are matched exactly by trace backends, so
their spellings are declared rather than derived. Family search: the pattern is
`RiskTreeServiceLive`'s private `MetricNames` object in its companion, which
declares each telemetry spelling as a named value. No object in
`QueryServiceLive.scala` holds these keys. Outcome: keep, joining that pattern.

```scala
object QueryServiceLive:

  /** The span-name prefix and attribute keys this service records. Trace
    * backends match these spellings exactly (ADR-037). */
  private object SpanNames:
    val Prefix = "QueryService"

  private object SpanAttributes:
    val TreeId         = "query.tree_id"
    val Selections     = "query.selections"
    val RangeSize      = "query.range_size"
    val SatisfyingCount = "query.satisfying_count"
    val Satisfied      = "query.satisfied"
    val Proportion     = "query.proportion"
```

`traced` reads `s"${SpanNames.Prefix}.$name"`, and each `setAttribute` call reads
its key from `SpanAttributes`. The keys keep their present spellings, so no trace
search changes. Renaming them is `PLAN-OBS-TELEMETRY-NAMING.md`'s work.

The keys are `String` because `Tracing.setAttribute` takes its key as `String`.
More to the point, a key is a contract with trace backends and is not a domain
value, so no refined type denotes it.

### 3.2 `InMemoryTelemetry.scala` (new, test code)

`modules/server/src/test/scala/com/risquanter/register/telemetry/InMemoryTelemetry.scala`.
This is the path `PLAN-OBS-TELEMETRY-NAMING.md` §6 names for its test telemetry
layer, so that plan extends this file instead of adding a second one.

```scala
package com.risquanter.register.telemetry

import java.util.concurrent.ConcurrentLinkedQueue
import scala.jdk.CollectionConverters.*

import zio.*
import zio.telemetry.opentelemetry.OpenTelemetry
import zio.telemetry.opentelemetry.tracing.Tracing
import io.opentelemetry.api
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.common.CompletableResultCode
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.`export`.{SimpleSpanProcessor, SpanExporter}

import com.risquanter.register.configs.TestConfigs

/** A span exporter that keeps every finished span for a test to read. */
final class RecordedSpans extends SpanExporter:
  private val spans = ConcurrentLinkedQueue[SpanData]()

  /** The spans finished so far, in the order they ended. */
  def finished: UIO[List[SpanData]]

  override def `export`(batch: java.util.Collection[SpanData]): CompletableResultCode
  override def flush(): CompletableResultCode
  override def shutdown(): CompletableResultCode

object InMemoryTelemetry:

  /** Tracing over an SDK that hands each span to `recorded` as the span ends. */
  def tracing(recorded: RecordedSpans): TaskLayer[Tracing]
```

`tracing` builds the SDK the way `TelemetryLive.otelSdk` does, with an
`SdkTracerProvider` and a `SimpleSpanProcessor` over `recorded`. It then provides
`OpenTelemetry.custom(...) ++ OpenTelemetry.contextZIO >>>
OpenTelemetry.tracing(TestConfigs.telemetry.instrumentationScope)`. A simple
processor exports a span when it ends, so a span is readable as soon as the
effect that opened it returns.

Family search, by declaration and by job. The job is "record the spans a test
causes, so the test can read them". Every test that builds a service today
provides `TestConfigs.telemetryLayer >>> TelemetryLive.configured`, which prints
spans to the process's output, and none reads them back.
`CachedResultResolverSpec.scala` says so ("nothing asserts on the spans or
metrics"). `AuthorizationServiceSpiceDBSpec.scala` notes that exact metric
values would need an `InMemoryMetricReader`. No member in
`modules/server/src/test` implements `SpanExporter`. Outcome for both members:
keep, because no existing member does this job.

`finished` returns `UIO`, because the queue is written by the SDK's thread.

## 4. Test

`QueryServiceLiveSpec.scala`, in `serviceSuite`:

```scala
test("an answered query's span carries no query text") {
  given Checked[Authority] = TestChecked.value
  val recorded = RecordedSpans()
  val (text, parsed) = query("""Q[>=]^{1/1} x (eq(x, node_named("Alpha")), leaf(x))""")
  (for
    svc      <- ZIO.service[QueryService]
    _        <- svc.evaluate(WorkspaceId(safeId("qsl-span-ws")), tree.id, text, parsed, entity, BranchRef.Main, None)
    spans    <- recorded.finished
    evaluate  = spans.filter(_.getName == "QueryService.evaluate")
    keys      = evaluate.flatMap(_.getAttributes.asMap.keySet.asScala.map(_.getKey))
  yield assertTrue(
    evaluate.size == 1,
    keys.contains("query.tree_id"),
    !keys.contains("query.text")
  ))
    .provide(
      ZLayer.succeed(oneTreeRepo),
      CachedResultResolverLive.layer,
      ContentCacheRegistry.layer,
      ZLayer.succeed(TestConfigs.simulation),
      MitigationScopeResolverRegistry.layer,
      InMemoryTelemetry.tracing(recorded),
      QueryServiceLive.layer
    )
}
```

`query` is the spec's existing private helper,
`query(source: String): (QueryText.QueryText, ParsedQuery)`, which the other
cases of `serviceSuite` call. The query names the node "Alpha" by its display
name, which is the case T14 describes. The test asserts on the span's literal name and keys, not on the
companion's constants, so a rename fails it. The `query.tree_id` assertion shows
that the test reads the span's attributes at all, so the absence assertion
cannot pass vacuously.

## 5. ADR alignment

- **ADR-002 (logging and telemetry).** Compliant. Spans stay with OTel.
- **ADR-028 appendix §9.** Compliant. It lists no `query.text` and states that
  the span carries no query text.
- **ADR-035 §5.** Compliant. Its third fact no longer relies on the span. A
  refusal's typed fields and bounded log line are unchanged.
- **ADR-036 (confidential internal identifiers).** Compliant. No span attribute
  carries a workspace identifier, before or after.
- **ADR-037 (in-code constants).** Compliant once §3.1's objects are in place.
- **ADR-020 (supply chain).** Compliant. No dependency is added (QTS-D-2).

## 6. File inventory

The inventory document is `docs/dev/plans/PLAN-QTS-QUERY-TEXT-SPAN-INVENTORY.md`.
It names `QueryServiceLive.scala`, `QueryServiceLiveSpec.scala` and the new
`InMemoryTelemetry.scala`.

Documents edited without the gate, in the threat-modelling skill's third commit:
the application model, and `docs/dev/threat-models/COMPOSE-PERSISTENT-TM.md`
with its `.cdx.json`. T14 gets the second mitigation's `implemented_in` and
`test`, and the status `mitigated-tested` in `compose-inmem` and
`compose-persistent`.

Which files hold the application model depends on
`PLAN-TMS-THREAT-MODEL-SPLIT.md`. Until its Phase C lands, they are
`docs/dev/threat-models/APPLICATION-TM.md` and `APPLICATION-TM-NOTE.md`. After
Phase C they are `docs/dev/threat-models/SCALA-APPLICATION-TM.cdx.json` with
`SCALA-APPLICATION-TM.md` and `SCALA-APPLICATION-TM-NOTE.md`, which that plan
creates, and its Phase E archives the two earlier files. T14's evidence is
written into the files that exist when this plan lands.

Not touched: `RiskTreeServiceLive.scala` and the other services, whose span
attributes carry identifiers only.

## 7. Verification

Commands, each expected to pass:

```bash
sbt 'commonJVM/test; server/test; tmCheck/test'
sbt app/test
docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f; docker network ls --filter name=register_it_ -q | xargs -r docker network rm; docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm
sbt serverIt/test
```

The new test fails on the code before §3.1, because the span then holds
`query.text`. That is checked by running it before the attribute line is
removed.

BATS suites C and A run at the end, by the user, per the `register-dev` skill.
No BATS test reads a span.

## 8. Terminology impact

None. `docs/user/TERMINOLOGY.md` defines no telemetry term.
