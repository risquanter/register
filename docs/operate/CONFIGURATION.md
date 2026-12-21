# Configuration

Risquanter is configured by environment variables. The server reads them through
`modules/server/src/main/resources/application.conf`, which lists every setting
with its default. `docker-compose.yml` passes each variable on to its container,
so a variable can be set in an env file, in the shell, or inline before
`docker compose`.

## Env files

Three files at the repository root feed `docker compose`. Each is read only when
it is named with `--env-file`, except `.env`, which compose always reads.

| File | Made from | What it sets |
|---|---|---|
| `.env` | the version in `build.sbt` | `APP_VERSION`, which tags the locally built images. Without it the images are tagged `dev`. |
| `.env.irmin` | `cp .env.irmin.example .env.irmin` | The persistent backends: `REGISTER_REPOSITORY_TYPE=irmin` and `IRMIN_URL` for risk trees, `REGISTER_WORKSPACE_STORE_BACKEND=postgres` for workspace records, and `REGISTER_WORKSPACE_TTL` and `REGISTER_WORKSPACE_IDLE_TIMEOUT` at `120h`. |
| `.env.inmemory` | `cp .env.inmemory.example .env.inmemory` | `REGISTER_REPOSITORY_TYPE=in-memory`, the default. |

A compose profile decides only which containers start. It cannot change another
container's environment. So `--profile persistence` starts the Irmin and
PostgreSQL containers, and the server uses them only when `--env-file .env.irmin`
is given as well. [Persistent setup](PERSISTENT-SETUP.md) gives the full
command.

## Variables

| Variable | Default | What it sets |
|---|---|---|
| `REGISTER_SERVER_HOST` | `0.0.0.0` | The address the server binds to. |
| `REGISTER_SERVER_PORT` | `8090` | The API port. |
| `REGISTER_HEALTH_PORT` | `8091` | The port of the liveness and readiness probes. |
| `REGISTER_REPOSITORY_TYPE` | `in-memory` | Where risk trees are stored: `in-memory`, or `irmin` for the persistent store with history and scenarios. The frontend container reads it too, as `/config.json` below describes. |
| `IRMIN_URL` | `http://localhost:9080` | The Irmin GraphQL address. Inside compose it is `http://irmin:8080`, which `.env.irmin` sets. |
| `IRMIN_BRANCH` | `main` | Irmin's default branch. |
| `IRMIN_TIMEOUT` | `30s` | The timeout of one Irmin request. |
| `IRMIN_HEALTHCHECK_ATTEMPT_TIMEOUT` | `5s` | At startup, the timeout of one readiness probe of Irmin. |
| `IRMIN_HEALTHCHECK_BUDGET` | `45s` | At startup, how long the server waits for Irmin in total before it stops. |
| `REGISTER_WORKSPACE_STORE_BACKEND` | `in-memory` | Where workspace records are stored: `in-memory`, or `postgres`, which keeps them across a restart. |
| `REGISTER_AUTH_MODE` | `capability-only` | The authorization layer: `capability-only`, `identity` or `fine-grained`. [Deployment and authorization](DEPLOYMENT-AND-AUTH.md) describes each. |
| `REGISTER_WORKSPACE_TTL` | `72h` | How long a workspace lives after it is created. `0` disables the limit. |
| `REGISTER_WORKSPACE_IDLE_TIMEOUT` | `1h` | How long a workspace lives without a request. `0` disables the limit. |
| `REGISTER_WORKSPACE_REAPER_INTERVAL` | `5m` | How often expired workspaces are removed. |
| `REGISTER_WORKSPACE_MAX_TREES` | `10` | The most trees one workspace holds. A create beyond it is refused with `400` before the tree is written. |
| `REGISTER_DEFAULT_NTRIALS` | `10000` | The number of Monte Carlo trials per simulation. |
| `REGISTER_TRIAL_PARALLELISM` | `8` | How many trial batches of one leaf run at once. |
| `REGISTER_MAX_CONCURRENT_SIMULATIONS` | `4` | Read into the configuration and used by no code: setting it changes nothing. |
| `REGISTER_SEED3` | `0` | The third input of the random number generator, fixed for the whole deployment. Two deployments give the same figures only with the same value. |
| `REGISTER_SEED4` | `0` | The fourth input of the random number generator, with the same role. |
| `REGISTER_CURVE_TICK_COUNT` | `100` | How many thresholds a loss exceedance curve is sampled at. Chosen by this project: enough for a smooth line on a chart. |
| `REGISTER_CURVE_TAIL_CUTOFF` | `0.005` | Trailing curve points below this exceedance probability are not drawn. 0.5% is the Solvency II 1-in-200-year return period. |
| `REGISTER_CASCADE_DELETE_PARALLELISM` | `8` | How many deletes one workspace deletion runs at once. Chosen by this project, not measured. |
| `REGISTER_CONFLICT_SCAN_FETCH_PARALLELISM` | `8` | How many paths a merge's conflict scan fetches from Irmin at once. Chosen by this project, not measured. |
| `REGISTER_CORS_ORIGINS` | empty | The browser origins allowed to call the API directly, comma-separated. The app served on port 18080 needs none, because nginx passes its calls on. The Vite development server needs `http://localhost:5173`. |
| `REGISTER_TELEMETRY_EXPORTER` | `otlp` | Where metrics and traces go: `otlp` sends them to a collector, `console` prints them on the server's output. Application logs always go to the server's output. |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | `http://localhost:4317` | The collector's address, used when the exporter is `otlp`. |
| `OTEL_SERVICE_NAME` | `risk-register` | The service name in metrics and traces. |
| `LOG_LEVEL` | `INFO` | The level of application logs, read by `logback.xml`. |
| `BACKEND_URL` | `http://register-server:8090` | Frontend container only: the server address nginx passes API calls to. |
| `APP_VERSION` | `dev` | Frontend container only: the version shown in the app's sidebar. It also tags the images. |
| `REGISTER_DEBUG_UI` | `false` | Frontend container only: `true` shows developer controls in the app, such as the Design view's bar of unsaved changes. |

The seed entity id of a workspace is not a variable. It is set when the
workspace is created, as the [API guide](../user/API-GUIDE.md#1-create-a-workspace-and-its-first-tree)
describes.

## `/config.json`

The frontend container writes `/config.json` when it starts, and nginx serves it
at `GET /config.json` without caching. The app reads it to decide what to show:

```json
{"scenariosEnabled": true, "appVersion": "0.29.2", "debugUi": false}
```

`scenariosEnabled` is `true` when `REGISTER_REPOSITORY_TYPE` is `irmin`, and the
app then shows the scenario controls. The server reads the same variable, so the
two containers agree on whether scenarios exist. A server on the in-memory store
refuses every scenario request whatever the app shows. `appVersion` is
`APP_VERSION`, and `debugUi` is `REGISTER_DEBUG_UI`.

Where the two containers run under another orchestrator, such as Kubernetes,
set `REGISTER_REPOSITORY_TYPE` on both from one source.
