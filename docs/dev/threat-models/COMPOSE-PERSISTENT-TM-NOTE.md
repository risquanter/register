# Threat Model Notes — Docker Compose with persistence

This document holds the observations that concern one component of
[COMPOSE-PERSISTENT-TM.md](COMPOSE-PERSISTENT-TM.md). An **observation** is a
fact read from the code or configuration, with its source. The model's
assumptions, each a premise the repository does not settle, are in the JSON
document under `blueprints[0].assumptions`, where each names the check that
would settle it.

---

## Docker host and daemon

**Observation — an account the daemon's socket admits holds every container.**
Through the daemon it reads each container's definition, which includes its
environment and with it `REGISTER_DB_PASSWORD`. It reads the container's logs
and volumes, and runs commands inside it (row B9 of the admits table). This is
the daemon's interface and not a setting in the repository.

**Observation — on the assessed host the socket admits root and one operator
account.** `getent group docker` lists one member. The configuration files are
writable by the operator and that group, and readable by every account. None
of them holds a secret that is not already in the repository.

**Observation — the env files exist only on the host.** `.gitignore` excludes
`.env` and `.env.*` and keeps `.env.*.example`. The content and the file mode of
`.env` and `.env.irmin` are therefore set on each host and are not in the
repository.

**Observation — compose takes values from its caller's shell.**
`docker-compose.yml` writes many values as `${NAME:-default}`, for example
`REGISTER_DB_PASSWORD: "${REGISTER_DB_PASSWORD:-dev-only-password}"`. A variable
of that name in the shell that runs `docker compose` replaces the default
(flows DF11a to DF11e).

## All containers

**Observation — every service is hardened alike, and none bounds its log.**
`docker-compose.yml` sets `read_only`, `cap_drop: ALL` and `no-new-privileges`
on all five services, and test D03 of BATS suite D asserts it. It sets no
`logging:` on any service, and only register-server has a resource limit (T19,
T23 and T24).

**Observation — no service widens what its container reaches.**
`docker-compose.yml` holds no `privileged`, `pid:`, `ipc:`, `network_mode`,
`cap_add` or `devices:`, mounts no `/var/run/docker.sock`, and sets no
`seccomp` or `apparmor` entry under `security_opt`. The one host path it mounts
is `otel-collector-config.yaml`, read-only. Tests D04 and D05 of BATS suite D
assert both (T24 and T21).

**Observation — compose names the user of the postgres service.**
`docker image inspect --format '{{.Config.User}}'` on the postgres image, named
by its digest, prints an empty user: the image's entrypoint starts as root and
switches to the postgres account. `docker-compose.yml` sets `user: "70:70"`,
so the container starts as that account and needs no capability (T24).

## All flows

**Observation — compose encrypts no flow.** Every flow is plain HTTP, GraphQL
over HTTP, gRPC over plain HTTP/2, or JDBC with no TLS configured. ADR-021 §4
lists "**HTTPS-only:** Prevents URL sniffing on the wire" as a control for the
workspace key. ADR-023 §1 requires TLS for "All local cluster entry points",
which does not cover compose.

## register-server

**Observation — workspace creation has no rate limit.** ADR-021 §4: "an
application-level per-address limit was implemented and removed", and "**This
is a known, unclosed gap:** no rate limit exists at the gateway today, so
workspace creation is currently unbounded." Compose has no gateway at all. The
local `.env.irmin` sets `REGISTER_WORKSPACE_MAX_CREATES_PER_IP`, and no server
code reads it.

**Observation — the admin route checks no credential.**
`WorkspaceLifecycleController.evictExpired` takes the system maintenance token
and checks nothing about the caller. Compose has nothing in front of port 8090,
so every element of B1 and every host process can call the route (row B2 of the
admits table).

**Observation — nothing bounds how many simulations run at once.**
`maxConcurrentSimulations` is a field of `SimulationConfig`, set to 4 in
`application.conf`, and no server code reads it. `docker-compose.yml` says of
`REGISTER_MAX_CONCURRENT_SIMULATIONS`: "Not read by the server yet — the
resolver's fan-out across sibling nodes is unbounded." The container's limits of
2 CPUs and 256 MiB are the only bound.

**Observation — the schema migrations run as the application's database user.**
`application.conf` gives `register.flyway.user` and `register.db.dataSource.user`
the same variable, `REGISTER_DB_USER`. The user register-server reads and writes
workspace records with therefore also holds the right to change the schema
(flow DF8).

**Observation — a scaladoc describes a rate limit that does not exist.** The
scaladoc of `DistributionPreviewEndpoints` says "Rate limiting is handled at the
nginx/ingress level", and the nginx template holds no `limit_req` and no
`limit_conn`.

**Observation — a provided seed entity id moves the shared counter.**
`WorkspaceStorePostgres` runs `setval` on `workspace_seed_entity_id_seq`.
`V2__workspace_seed_entity_id.sql` gives that sequence `MAXVALUE 99999999` (T9).

**Observation — an event stream checks its key once.** `SSEController` calls
`workspaceStore.resolveTree` when the stream opens and not again (T16).

**Observation — spans carry query text and identifiers.** `QueryServiceLive`
sets the attribute `query.text`, and `RiskTreeServiceLive` sets `tree_id`,
`node_id` and `node_ids` (T14).

**Observation — the probe server's scaladoc names other ports.** The scaladoc
of `HealthProbeServer` names ports 8080 and 8081. `application.conf` sets 8090
and 8091.

## frontend (nginx)

**Observation — it passes API requests on to register-server.** The nginx
template in
[Dockerfile.frontend-prod](../../../containers/prod/Dockerfile.frontend-prod)
passes `/w/*`, `/workspaces`, `/distribution`, `/health` and `/docs` on, and
does not pass `/admin`.

**Observation — its logs hold no workspace key.** Under path routing (ADR-025)
the key is in the request line, and in the `Referer` of every request a page
under `/w/` makes. The nginx template writes the access log in its `masked`
format, which replaces the segment after `/w/` and records no `Referer`. Its
error log runs at `crit`, because nginx's lines at `error` and `warn` quote the
request line. register-server itself logs only a request's first path segment
(`RequestSpanInterceptor.spanName`). This is threat T5.

**Observation — the SPA's HTML carries no Content-Security-Policy.** Neither
`modules/app/index.html` nor the nginx template sets one. register-server's
`SecurityHeadersInterceptor` sets one only on responses register-server writes
(row B5 of the admits table).

## Irmin

**Observation — its process settings come from the image, and compose adds
none.** [Dockerfile.irmin-prod](../../../containers/prod/Dockerfile.irmin-prod)
sets the entrypoint `irmin graphql` and the command `--port 8080 --address
0.0.0.0 --root /data`. The compose service sets no `command:` and no
`environment:` (flows DF11d and DF19d).

**Observation — the Irmin binary accepts a configuration file, and none is
given.** `docker run --rm --network none local/irmin-prod:3.11-p2 --help=plain`
lists `--config=PATH (absent=null)`: "Allows configuration file to be specified
on the command-line." The image's command does not pass it. A `command:` added
to the compose service would replace the image's command and could.

**Observation — register-server calls Irmin without a credential.**
`modules/server/src/main/scala/com/risquanter/register/infra/irmin/` sends no
authorization header or token. Irmin's port 8080 is published on the host's
loopback address as 9080.

## PostgreSQL

**Observation — its image is pinned by digest.** Compose runs
`postgres:18.6-alpine3.24` with its digest (`docker-compose.yml`), as ADR-020 §1
requires: "A specific semver tag plus a digest." (T18).

**Observation — no BATS suite runs the PostgreSQL workspace store.** Suite A
starts the `persistence` profile and sets only `REGISTER_REPOSITORY_TYPE=irmin`,
so the workspace store stays in memory while the PostgreSQL container runs
(`tests/bats/suite-a-full-prod.bats`).

**Observation — the password is a fixed public value.** `docker-compose.yml`
sets `POSTGRES_PASSWORD: dev-only-password`, and register-server's
`REGISTER_DB_PASSWORD` defaults to the same value. The default in
`application.conf` is `register`.

## OpenTelemetry collector

**Observation — its receivers take no credential.** The collector runs with
[otel-collector-config.yaml](../../../otel-collector-config.yaml), which binds
both OTLP receivers to 0.0.0.0. Compose does not publish ports 4317 and 4318,
so only an element of B1 reaches them. It publishes 8888 and 8889 on 127.0.0.1
when the `observability` profile runs.

**Observation — its configuration file is mounted read-only.** Compose mounts
`./otel-collector-config.yaml` into the collector with the `:ro` flag, so a
process inside the collector container cannot rewrite the file in the
repository checkout on the host (flow DF15, T21).

**Observation — its image is pinned by digest.** Compose runs
`otel/opentelemetry-collector-contrib:0.166.0` with its digest
(`docker-compose.yml`), as ADR-020 §1 requires (T18).
