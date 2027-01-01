# Threat Model — Docker Compose with persistence

This model covers one deployment of Risquanter: Docker Compose with the
`frontend` and `persistence` profiles and the env file `.env.irmin`, in auth
mode `capability-only`. The `observability` profile adds the OpenTelemetry
collector, and the model says where an element or a threat exists only while
that profile runs.

The model is in two parts:

- [COMPOSE-PERSISTENT-TM.cdx.json](COMPOSE-PERSISTENT-TM.cdx.json) holds the
  inventory, the trust boundaries, the data flows, the threats, the controls
  and the risks. It is a CycloneDX 2.0 document. CycloneDX is a standard format
  for describing software and its security, and its version 2.0 adds objects
  for threat models.
- This file holds what that format has no place for: the table of what each
  boundary admits, the diagram, the record of the STRIDE pass, and for each
  threat how far its evidence reaches and what work is outstanding.

Observations about single components are in
[COMPOSE-PERSISTENT-TM-NOTE.md](COMPOSE-PERSISTENT-TM-NOTE.md). How the model
is built, and what its terms mean, is in
[TM-METHODOLOGY-CONCEPTS.md](TM-METHODOLOGY-CONCEPTS.md).

**The schema.** CycloneDX 2.0 has no release. The document follows commit
`2da6fa4a32a2b10130ec0be576c8893cd44dab7d` of 2026-11-16 on branch `2.0-dev` of
the repository `CycloneDX/specification`. A copy of that commit's schema is in
[schema/cyclonedx-2.0-bundled.schema.json](schema/cyclonedx-2.0-bundled.schema.json),
under the Apache License 2.0, which the file states.

**Every figure is illustrative.** Each risk in the document carries a
likelihood and a range of loss amounts. No expert has assessed these threats.
Each figure is an estimate made while writing the document, and the rationale
beside it says what it is grounded in and what is invented. Every rating begins
with the sentence "Illustrative estimate, not an expert assessment."

**The check.** This command decodes the document, checks that every reference
names an object that exists, and prints the boundaries each flow crosses:

```
scala run --server=false docs/dev/threat-models/tools/TmCheck.scala -- docs/dev/threat-models/COMPOSE-PERSISTENT-TM.cdx.json
```

It ends with the line `decoded, references resolve`. `--server=false` makes
scala-cli compile in its own process. The Bloop compile server it otherwise
starts, version 2.0.19 on the development host, fails with a
`NoClassDefFoundError` on the script's Scala 3.10.1.

**What the model leaves out.** Building the images is outside it: ADR-020
governs the sources a build fetches from. The test stacks and the development
workflow are outside it too. The SPA in this model is the production build,
which nginx serves.

---

## 1. Where each part of the model is

| Content | Place in the JSON document |
|---|---|
| Processes and services | `blueprints[0].assets` |
| Stores | `blueprints[0].dataStores` |
| External actors and threat sources | `blueprints[0].actors` |
| What an attacker would want | `blueprints[0].dataSets`, and the asset `CAPACITY` |
| Entry points | the `interfaces` of the asset `SRV` |
| Trust boundaries B1 to B9 | `blueprints[0].zones`. B4 encloses SpiceDB, which this deployment does not run |
| What each boundary admits | the property `register:admits` of each object in `blueprints[0].boundaries`, repeated in §2 |
| Data flows | `blueprints[0].flows` |
| Assumptions | `blueprints[0].assumptions` |
| Threats | `threats.threats`, each with one scenario in `threats.threatScenarios` |
| Controls | `controls` |
| Risks, with their figures and the decision on each | `risks.risks` |
| Losses | `risks.damageScenarios` |

A flow with several sources or destinations is one flow per pair. Each part
keeps the number and gains a letter: DF11 is DF11a to DF11e.

Five properties carry content the format has no field for. A property is a
name with a value that CycloneDX allows on most objects.

| Property | On | Holds |
|---|---|---|
| `register:admits` | a boundary | every principal that can get past the boundary's control |
| `register:ingress-point` | a flow | the place ADR-039 §1 names where a value from the flow enters the server process |
| `register:security-property` | a threat | the condition that must hold, stated positively |
| `register:prerequisite` | a threat scenario | one thing the threat source needs first |
| `register:control-acts` | a control | `per-attempt` when the control stops attempts one by one, `as-a-whole` when it works or fails for all of them |

A control's `status` says whether it exists: `verified` when a test in this
deployment proves it, `implemented` when it exists and no such test does, and
`recommended` when it does not exist. A unit test or an sbt integration test
runs in no deployment, so a control proved only by one is `implemented`.

A loss range is read by one convention. `minimum` and `maximum` alone are the
5th and the 95th percentile of a lognormal loss. With `mostLikely` the three
numbers are the 10th, 50th and 90th percentile of a metalog loss.

---

## 2. What each boundary admits

The diagram shows the flows that were designed to cross a boundary. It cannot
show what else the boundary's control lets through. "Admits" is every principal
that can get past the control. Where that is wider than the designed crossings,
the difference is reachable without a designed flow, and each such row is a
source of threats.

| Boundary | Admits | Designed crossings | Wider than designed |
|---|---|---|---|
| B1 | Anything that reaches the host on a port published on every host interface: 8090 and 8091 (register-server) and 18080 (frontend). Their port mappings in [docker-compose.yml](../../../docker-compose.yml) name no host address. A host process also reaches 9080 (Irmin) and 5432 (PostgreSQL), which compose publishes on 127.0.0.1 only. With the `observability` profile, a host process reaches 8888 and 8889 (collector), which compose publishes on 127.0.0.1 only. Compose does not publish the collector's ports 4317 and 4318 | DF1, DF2a, DF2b, DF3a, DF3b, DF4, DF11, DF12, DF13, DF15, DF16, DF17, DF18, DF19 | yes. Ports 9080 and 5432 have no designed flow from outside B1, and a host process reaches both |
| B2 | On 8090, every route from every element of B1 and from anything that reaches the host port, including `DELETE /admin/workspaces/expired`, which checks no credential. On 8091, the probe routes | DF2c, DF3a, DF3b, DF4, DF7, DF8, DF10, DF11a, DF12b, DF17a, DF19a | yes. The `/admin` route has no designed caller outside the operator, and nothing in compose restricts who calls it |
| B3 | Every element of B1, and every host process on 127.0.0.1 port 5432, that presents user `register_app` with its password. The password is the fixed value `dev-only-password`, written in `docker-compose.yml` | DF8, DF11c, DF12d, DF16b, DF18c, DF19c | yes. Only register-server is designed to connect, and the password is public in the repository |
| B5 | Scripts and connections from any origin. Neither `modules/app/index.html` nor the frontend's nginx sends a `Content-Security-Policy`. register-server's policy applies only to responses register-server writes, and the SPA's HTML is not one of them | DF1, DF2a | yes. The SPA is designed to load scripts and call APIs only on its own origin |
| B6 | On 8080, every element of B1, with no credential. On 127.0.0.1 port 9080, every host process | DF7, DF11d, DF12c, DF16a, DF18b, DF19d | yes. Only register-server is designed to call Irmin, and any caller can read and rewrite every risk tree |
| B7 | On 8080, every element of B1. On host port 18080, anything that reaches the host port | DF1, DF2a, DF2b, DF2c, DF11b, DF12a, DF17b, DF18a, DF19b | no. The frontend is the public entry, and every caller it admits is one it is designed to serve |
| B8 | On 4317 and 4318, every element of B1, with no credential. On 8888 and 8889, every element of B1 and any host process | DF10, DF11e, DF12e, DF13, DF15, DF19e | yes. Only register-server is designed to send telemetry, and any element of B1 can send spans and metrics |
| B9 | From the network: anything that reaches a published port. The repository configures no host firewall. On the host: root, and every account the daemon's socket admits. Through the daemon such an account reads each container's definition, including its environment, reads its logs and volumes, runs commands inside it, and starts a container with any host path mounted. Every account that can write the checkout can change the compose file, the env files and the collector's configuration | DF1, DF2a, DF2b, DF3a | yes. From the network, as row B1. On the host, only the operator is designed to change the configuration and to call the daemon |

---

## 3. Data-flow diagram

Each dashed box is a trust boundary, drawn in its own colour, and each arrow is
a data flow. A box's id is the `refId` of a zone in the JSON document. A node's
id is the `refId` of an asset, a data store or an actor. An arrow's label
begins with the `refId` of a flow. Who can reach a process without a drawn flow
is read from §2.

**System version:** 0.31.0
**Assessed:** version 0.25.0 · commit c8bbcf70 · stage 6

```mermaid
flowchart LR
  CLIENT["API client"]

  subgraph B5["B5 SPA process"]
    SPA["Single-page application"]
  end

  subgraph B9["B9 host"]
    LOGS[("Docker log store")]
    VOL[("Docker volumes")]
    ENV[("compose file, env files, collector config")]
    IMG[("local image store")]
    HOSTP["host process"]

    subgraph B1["B1 deployment"]
      subgraph B7["B7 frontend process"]
        NGINX["frontend (nginx)"]
      end

      subgraph B2["B2 register-server process"]
        SRV["register-server<br/>API :8090, health :8091"]
      end

      subgraph B6["B6 Irmin process"]
        IRMIN["Irmin"]
      end

      subgraph B3["B3 PostgreSQL process"]
        PG["PostgreSQL"]
      end

      subgraph B8["B8 collector process"]
        OTEL["OpenTelemetry collector"]
      end
    end
  end

  SPA -- "DF1 SPA files" --> NGINX
  SPA -- "DF2a API request" --> NGINX
  CLIENT -- "DF2b API request" --> NGINX
  NGINX -- "DF2c API request" --> SRV
  CLIENT -- "DF3a any route, host port" --> SRV
  HOSTP -- "DF3b any route, host port" --> SRV
  HOSTP -- "DF4 probe, host port" --> SRV
  HOSTP -- "DF13 metrics, host port" --> OTEL
  SRV -- "DF7 GraphQL" --> IRMIN
  SRV -- "DF8 JDBC" --> PG
  SRV -- "DF10 OTLP" --> OTEL
  ENV -- "DF11a definition" --> SRV
  ENV -- "DF11b definition" --> NGINX
  ENV -- "DF11c definition" --> PG
  ENV -- "DF11d definition" --> IRMIN
  ENV -- "DF11e definition" --> OTEL
  ENV -- "DF15 config file" --> OTEL
  NGINX -- "DF12a logs" --> LOGS
  SRV -- "DF12b logs" --> LOGS
  IRMIN -- "DF12c logs" --> LOGS
  PG -- "DF12d logs" --> LOGS
  OTEL -- "DF12e logs" --> LOGS
  IRMIN -- "DF16a data at rest" --> VOL
  PG -- "DF16b data at rest" --> VOL

  style B1 fill:none,stroke:#e8590c,stroke-width:2px,stroke-dasharray:6 4
  style B2 fill:none,stroke:#1c7ed6,stroke-width:2px,stroke-dasharray:6 4
  style B3 fill:none,stroke:#2f9e44,stroke-width:2px,stroke-dasharray:6 4
  style B5 fill:none,stroke:#f59f00,stroke-width:2px,stroke-dasharray:6 4
  style B6 fill:none,stroke:#0c8599,stroke-width:2px,stroke-dasharray:6 4
  style B7 fill:none,stroke:#d6336c,stroke-width:2px,stroke-dasharray:6 4
  style B8 fill:none,stroke:#868e96,stroke-width:2px,stroke-dasharray:6 4
  style B9 fill:none,stroke:#9c6644,stroke-width:2px,stroke-dasharray:6 4
```

Three groups of flows are left out to keep the diagram readable: DF17a and
DF17b, the name lookups; DF18a to DF18c, the daemon's healthchecks; and DF19a
to DF19e, the image's defaults. The Docker daemon and its embedded DNS, which
those flows touch, are not drawn either. The collector and its flows exist only
while the `observability` profile runs.

---

## 4. The STRIDE pass

The pass asked the STRIDE classes of every element, of every flow that crosses
a boundary, and of every row of §2 marked "wider than designed". Each cell is a
threat id, or "none" with the reason and its source. The classes asked of each
kind of element are those of
[TM-METHODOLOGY-CONCEPTS.md](TM-METHODOLOGY-CONCEPTS.md) §9. Irmin and
PostgreSQL are asked as processes, which is the wider set, because each has a
process boundary and a listening port. A flow that was split is asked once,
under its number.

**Elements**

| Element (kind) | S | T | R | I | D | E |
|---|---|---|---|---|---|---|
| Single-page application (process) | T6 | T6, T15 | T17 | T15. Key in the address bar: none, path routing is the design (`WorkspaceState.scala`) | none: static files, no shared state | T15 |
| frontend (process) | T6 | none: `read_only`, uid 101, configuration written once at start | T17 | T5. Version: none, `server_tokens off` | T8 | none for its own privileges: uid 101, `no-new-privileges`, and it does not pass `/admin` on. T7, T11 and T12 start from any element of B1. Leaving the container: T24 |
| register-server (process) | T6 for the client's view of the server. Key guessing: none, 16 bytes of `SecureRandom` (`WorkspaceKeyCrypto.scala`) | T11, T12 for its stored state. Request content: none, codecs refine at ingress (ADR-039) | T17 | T14, T16. Key in its log: none (`RequestSpanInterceptor.spanName`) | T8, T9, T10 | T7, T16. Privileges inside the container: none, uid 65532, distroless, `read_only`, `no-new-privileges`. Leaving the container: T24 |
| Irmin (process and store) | T11 | T11 | T17 | T11 | T11 | T11, T24 |
| PostgreSQL (process and store) | T12 | T12 | T17 | T12 | T12, T9 | T20, T24 |
| OpenTelemetry collector (process) | T13 | T13 | T13 | T14 | T13 | T21, T24 |
| API client (external) | none: holding the key is the identity (ADR-021) | n/a | T17 | n/a | n/a | n/a |
| Host process (external) | T7 for `/admin`. Probes: none, constant answers (`HealthProbeServer.scala`) | n/a | T17 | n/a | n/a | n/a |
| Docker host and daemon (process) | none: taken as correct | T24 | none: taken as correct | T22, T24 | none: taken as correct | T22, T24 |
| Docker log store (store, logs) | n/a | none: only the daemon writes it | none: same | T5, T22. Span attributes: none, the `debug` exporter at `verbosity: normal` prints a summary line per batch (`otel-collector-config.yaml`) | T23 | n/a |
| Docker volumes (store) | n/a | T22. Through the processes: T11, T12 | n/a | T22 | T8 | n/a |
| Compose file and env files (store) | n/a | T22, T21 | n/a | T22. Database password: none, it is public (`docker-compose.yml`) | none: read once at `up` | n/a |
| Local image store (store) | n/a | T18 | n/a | none: no Dockerfile bakes a secret in | none: needs the daemon, T22 | n/a |
| Docker embedded DNS (process) | none: part of the daemon, taken as correct | none: same | none: same | none: service names are not secret | none: same | none: same |

**Flows that cross a boundary**

| Flow | T | I | D |
|---|---|---|---|
| DF1 | T6 | T6 for a navigation to `/w/{key}`. The SPA files and `/config.json`: none, no secret in them | T8 |
| DF2 | T6, T19 | T6, T19, T5 | T8, T10 |
| DF3 | T6 | T6 | T8, T7 |
| DF4 | none: constant answers | none: liveness only | T8 |
| DF7 | T11, T19 | T11, T19 | T11. A slow store: none, 30 s timeout (`application.conf`) |
| DF8 | T12, T19 | T12, T19 | T12, T9 |
| DF10 | T13 | T14, T19 | none: batched asynchronous export (`TelemetryLive.scala`). No test proves it |
| DF11 | T22 | T22 | none: read once at start |
| DF12 | none: daemon taken as correct | T5, T22. Span attributes: none, the `debug` exporter at `verbosity: normal` prints a summary line per batch. Workspace identifier in the server log: none, permitted ([CONCEPTS.md](../CONCEPTS.md) §6.3) | T23 |
| DF13 | T13 | T13 | T13 |
| DF15 | T21 | none: the file is in the public repository | none: read at start |
| DF16 | T22 | T22 | T8 |
| DF17 | none: the daemon's resolver, taken as correct | none: names are not secret | none: same |
| DF18 | none: fixed commands to 127.0.0.1 | none: the commands carry no secret | none: fixed interval |
| DF19 | T18 | none: images hold no secret | none: needs the daemon |

**Rows of §2 marked wider than designed**

| Row | S | T | R | I | D | E |
|---|---|---|---|---|---|---|
| B1 | T11, T12 | T11, T12 | T17 | T11, T12 | T11, T12 | T7, T20 |
| B2 (`/admin`) | T7 | T7 | T17 | none: the answer is one count | T7 | T7 |
| B3 | T12 | T12 | T17 | T12 | T12 | T20 |
| B5 | T15 | T15 | none: the SPA records nothing | T15 | none: per browser | T15 |
| B6 | T11 | T11 | T17 | T11 | T11 | T11 |
| B8 | T13 | T13 | T13 | T14 | T13 | T21 |
| B9 | from the network, as B1 | T22 | T22 | T22 | T22 | T22 |

---

## 5. The threats: evidence and outstanding work

The JSON document holds each threat. This section adds, per threat, how far
the evidence behind it reaches and what work is outstanding. Seventeen of the
twenty threats have no control that stops them as built. The risk of each is
accepted, with the reason "The system is in development and has no live
deployment." T5, T18 and T21 each have a control that a test proves. The
response to each of these three is `reduce`.

| Threat | Evidence and outstanding work |
|---|---|
| T5: Workspace key written to the frontend's logs | Test A08 in BATS suite A runs the frontend image in compose. It sends a proxied request with the key in its path and its Referer, a browser navigation, and a request while register-server is stopped, and then finds the key nowhere in the frontend's log. The nginx configuration does not depend on the `persistence` profile, so the test covers this deployment. The same test finds the key nowhere in register-server's log. At the deployment's log level a served request writes no line there, so this shows the log of the built image. Control C29 is proved by `DefectCatchAllInterceptorSpec`, which sends a request through the options register-server is started with and finds the route family in the server log and the key nowhere. Nothing is outstanding |
| T6: No transport encryption on the host's published ports | Read from `docker-compose.yml`. Whether a host's interfaces face a hostile network is that host's fact (assumption AS6) |
| T7: Admin eviction route answers any caller | Read from the code. Test C28 of BATS suite C asserts that the frontend does not pass `/admin` on (control C13). Port 8090 reaches the route directly, and nothing stands in its way |
| T8: No entry limits the request rate of one caller | Read from the code and from ADR-021 §4. Whether Irmin frees space after a delete is not checked (assumption AS4) |
| T9: One request exhausts the seed-entity counter | Run against `local/register-server:0.25.0` on PostgreSQL. After one such create, `workspace_seed_entity_id_seq` stood at 99999999 |
| T10: Nothing bounds the simulations in flight | Read from the code. `docs/dev/plans/PLAN-SIMULATION-CONCURRENCY-BOUNDS.md` connects the configured value |
| T11: Irmin serves any caller with no credential | Suite A reads Irmin on `http://localhost:9080/graphql` with no credential, which shows the read path as built. A write from outside register-server has not been exercised. Compose publishes port 9080 on 127.0.0.1 only (control C22). Test D02 of suite D asserts it in the resolved compose definition, and test A13 of suite A reads it from the running containers. An element of B1 and a host process still reach Irmin with no credential |
| T12: PostgreSQL accepts a password that is public | The takeover is read from the code, which resolves a key by `key_hash` alone, and has not been run. Checked at version 0.28.16 against `postgres:18.6-alpine3.24`, which compose runs: `pg_hba.conf` ends in `host all all all scram-sha-256` (assumption AS7). Compose publishes port 5432 on 127.0.0.1 only (control C25). Test D02 of suite D asserts it in the resolved compose definition, and test A13 of suite A reads it from the running containers. An element of B1 and a host process still reach PostgreSQL with the public password |
| T13: The collector accepts telemetry from any caller | Read from `otel-collector-config.yaml` and `docker-compose.yml`, which does not publish the receivers and publishes 8888 and 8889 on 127.0.0.1 (control C27). Test D01 of BATS suite D asserts both. The threat exists only while the `observability` profile runs. Checked at version 0.28.6 with collector 0.95.0: after `examples/demo-simple-curl.sh`, port 8889 served the simulation duration and trial count by node identifier and the operation count, and no query text, workspace key or workspace identifier. The check has not been repeated on collector 0.166.0, which compose runs (assumption AS5) |
| T14: Query text leaves register-server in span attributes | Checked at version 0.28.4 with the `observability` profile up: after the queries of `examples/demo-simple-curl.sh`, `docker logs otel-collector` held one summary line for a batch of 27 spans and none of `query.text`, `tree_id`, `node_id` or a node name. ADR-028 appendix §9 rules that the span carries no query text |
| T15: The SPA document carries no Content-Security-Policy | The STRIDE pass found no path that injects script. The entry records the missing second line of defence |
| T16: An open event stream outlives its workspace key | Read from `SSEController`. The SPA opens no event stream, so only an API client reaches this today. What an event carries is not verified beyond the stream's existence |
| T17: No record ties an action to a caller | Read from the code. That register-server's own log lines carry no client address is not verified line by line |
| T18: A runtime image is replaced behind its registry tag | Mitigated: `docker-compose.yml` names the postgres and collector images with a digest, and the runtime stage of each local image starts from a base fixed by digest. Test D06 of BATS suite D asserts the digest on every compose image line outside `local/`, and test D07 asserts it on the last FROM line of every Dockerfile under `containers/prod/`. The collector's image applies only with the `observability` profile |
| T19: A compromised container can intercept traffic inside the deployment | The users of nginx, Irmin and register-server are set by the USER lines of their Dockerfiles. Checked at version 0.28.16 against the images compose runs: every postgres process runs as uid 70 and the postgres image holds no setuid file (assumption AS9), the collector 0.166.0 image runs as uid 10001 (AS10), and all five containers, nginx included, have an empty effective capability set (AS11). Every service sets `cap_drop: ALL`, which removes `NET_RAW` from each container's bounding set, and test D03 of BATS suite D asserts it (control C40). The flows stay unencrypted (C41). The interception itself has not been run |
| T20: PostgreSQL's one role administers the database | Checked at version 0.28.16 against `postgres:18.6-alpine3.24` with compose's settings: `select rolsuper from pg_roles` answered true for `register_app` (assumption AS8). Compose sets `read_only`, `cap_drop: ALL` and `no-new-privileges` on the postgres service, which test D03 of BATS suite D asserts, and no resource limit |
| T21: The collector can rewrite its own configuration on the host | Mitigated: compose mounts the file read-only (control C45), and test D05 of BATS suite D asserts that every host path a service mounts is read-only. Collector 0.166.0's image runs as uid 10001 (assumption AS10) |
| T22: Every account the daemon's socket admits holds all data and all definitions | The control is the host's and is not in the repository. The three checks of assumption AS2 settle it on a given host |
| T23: Container logs grow without a configured bound | Checked on the assessed host: the daemon's logging driver is `json-file`, and `/etc/docker/daemon.json` sets no `log-opts`. Another host's daemon may set a bound |
| T24: A process that leaves its container holds the host | Test D04 of BATS suite D asserts the settings compose does not use (control C47). Test D03 asserts `read_only`, `cap_drop: ALL` and `no-new-privileges` on every service (C48, C49 and C50). Both read the resolved compose definition. Test A12 of suite A reads the user each running container is configured to start as, and fails on root or on none (C42). It does not run the collector. On the assessed host `docker info` names `seccomp` with the built-in profile, `apparmor` and `userns` (assumptions AS12 and AS13). No breakout has been attempted |

---

## 6. What a risk tree can be built from

A later tool reads the JSON document and creates a risk tree in Risquanter. A
risk tree's leaves are risks, each with a likelihood and a loss distribution,
and its mitigations change a leaf's likelihood or its loss. This section states
which fields that tool reads, and which values a person must still supply.

**One leaf per risk.** Each object in `risks.risks` becomes one leaf.

| What the leaf needs | Field it is read from |
|---|---|
| its name | `name` |
| its description | `statement` |
| its likelihood | `inherentRisk.likelihood.probability`, a probability over the period in `timeframe` |
| its loss distribution | `inherentRisk.impacts[0].quantification.financialLossRange`, read by the convention of §1, in the currency of `currency` |
| the threat it comes from | `relatedThreats[0]` names the scenario, whose `threats[0]` names the threat |

**One portfolio per group.** A risk tree groups leaves under portfolios. Two
groupings can be read from the document. A leaf can be grouped by the loss it
causes, through `relatedDamageScenarios`. It can also be grouped by the element
it acts on, through the scenario's `affects`. The document prescribes neither.

**One mitigation per control.** Each object in `controls` that a threat names
in its `mitigations` becomes one mitigation.

| What the mitigation needs | Field it is read from |
|---|---|
| its name | the control's `name` |
| the leaves it acts on | every risk whose threat names the control in `mitigations` |
| whether it exists | the control's `status`: `verified` and `implemented` exist, `recommended` does not |

**What a person must still supply.**

- **The effect of each control.** A mitigation in the register changes a leaf's
  likelihood or its loss by a stated operation. The document states an effect
  for three controls only. The responses of T5 and T21 carry
  `effectiveness.percentage` 0.95, and the response of T18 carries 0.9. The
  `residualRisk` of each carries
  the likelihood that remains. For every other control a person states whether it acts on the likelihood or on the
  loss, and by how much. `register:control-acts` says how the control works and
  not how much it removes.
- **Every figure, before it is relied on.** The likelihoods and loss amounts
  are illustrative. An expert replaces them.
- **The grouping into portfolios.**
- **The conversion of the period.** Every likelihood here is over one year,
  which is the period a leaf's likelihood has in the register. A document with
  another `timeframe` needs a conversion.

**What the format could not hold in a field of its own.**

- A data set has no reference to the document that defines it. The reference
  is a sentence in the data set's `description`.
- An element that is both a process and a store, as Irmin and PostgreSQL are,
  is either an asset or a data store. They are assets here. A data set can be
  placed only in a data store, so the risk trees and the workspace records are
  placed in the Docker volumes and not in Irmin or PostgreSQL.
- A loss range states three amounts and no percentile. The percentiles are the
  convention of §1.
- A control's `status` has no value for a control the host sets and the
  repository cannot show. C10 and C51 carry no status.
- The five properties of §1.
- The table of §2, the record of §4 and the evidence of §5 are in this file.
