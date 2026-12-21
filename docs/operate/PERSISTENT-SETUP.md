# Persistent setup

This guide starts Risquanter with its persistent stores. **Irmin** holds the risk
trees. It is a Git-like store that keeps every save of a tree as an immutable
commit, so earlier versions can be read, compared and reverted to, and
scenarios can branch from them. **PostgreSQL** holds the workspace records, so
workspaces survive a server restart. Both are switched on together by the
`.env.irmin` file below. Irmin alone would keep the trees, but the workspace that
points at them would be lost on a restart.

## What you need

| Requirement | Detail |
|---|---|
| The in-memory stack | Start it once as the [README](../../README.md#try-it) shows. That builds the GraalVM builder image and the server image, and the persistent stack reuses both. |
| Docker with Compose 2.20.0 or later | The compose files use `depends_on`'s `required` attribute, which needs that version. |
| Time | The Irmin builder image compiles the OCaml toolchain from source. Allow 15 to 40 minutes on the first build. The image is cached locally and survives `docker builder prune`. |

## 1. Build the Irmin images

```bash
# Irmin builder base: OCaml toolchain and opam packages (15-40 min, once)
docker build -f containers/builders/Dockerfile.irmin-builder \
  -t local/irmin-builder:3.11-p2 \
  containers/builders/

# Irmin server (about 10 s, needs the builder base above)
docker build -f containers/prod/Dockerfile.irmin-prod \
  -t local/irmin-prod:3.11-p2 \
  containers/prod/
```

## 2. Configure the persistent stores

```bash
cp .env.irmin.example .env.irmin
```

`.env.irmin` sets `REGISTER_REPOSITORY_TYPE=irmin` and `IRMIN_URL` for the risk
trees, `REGISTER_WORKSPACE_STORE_BACKEND=postgres` for the workspace records,
and `REGISTER_WORKSPACE_TTL` and `REGISTER_WORKSPACE_IDLE_TIMEOUT` at `120h`.
These replace the in-memory defaults that `docker-compose.yml` sets. Every
variable is listed in [Configuration](CONFIGURATION.md).

## 3. Start the stack

```bash
docker compose \
  --profile persistence \
  --profile frontend \
  --env-file .env.irmin \
  up -d --wait
```

This starts four containers:

- **Irmin**, on port 9080, the risk-tree store;
- **PostgreSQL**, on port 5432, the workspace records. The server creates its
  tables when it starts;
- **register-server**, on port 8090 for the API and 8091 for the health probes;
- **nginx**, on port 18080, which serves the app and passes API calls on to the
  server.

`--profile persistence` starts the Irmin and PostgreSQL containers. A profile
cannot change the server's environment, so without `--env-file .env.irmin` the
server would keep its in-memory defaults and use neither.

The app is at http://localhost:18080, and the [UI guide](../user/UI-GUIDE.md)
describes it. The [Guided tour](../user/GUIDED-TOUR.md) runs the history,
scenario and mitigation features on this stack.

Stop the stack with:

```bash
docker compose --profile persistence --profile frontend down
```

The stored trees survive in the `register_irmin-data` volume. `down -v` deletes
them as well.

## How long the data lasts

A workspace expires after its absolute lifetime, or after its idle timeout with
no request. `.env.irmin` sets both to 120 hours, and the defaults are 72 hours
and 1 hour. Once a workspace expires, its key no longer reaches it or its trees.
`0` disables a limit.
