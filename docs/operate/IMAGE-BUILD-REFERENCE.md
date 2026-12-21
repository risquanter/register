# Image Build Reference

Complete reference for every `docker build` command. See the [Docker development guide](../dev/DOCKER-DEVELOPMENT.md) for compose use cases and integration test setup, and [Configuration](CONFIGURATION.md) for every variable. For day-to-day development, builder
bases are built once; application images are built automatically by `docker compose up`.

## Builder bases (manual, one-time)

These images install heavyweight toolchains and are used as `FROM` targets inside the
application Dockerfiles. Build once after cloning; rebuild only when the toolchain version
changes.

```bash
# GraalVM builder base — GraalVM native-image + sbt (~1-2 min, once)
# Rebuild when: GraalVM version changes or sbt version changes.
# First-party libraries resolve from Maven Central — no sibling checkouts.
docker build -f containers/builders/Dockerfile.graalvm-builder \
  -t local/graalvm-builder:25 containers/builders/

# Irmin builder base — OCaml toolchain + opam packages (~15-40 min, once)
# Rebuild when: Irmin version changes or OCaml version changes.
docker build -f containers/builders/Dockerfile.irmin-builder \
  -t local/irmin-builder:3.11-p2 \
  containers/builders/
```

## Application images (versioned)

The commands below are needed when building outside compose — for example, to build immutable images for CI push workflows or to pre-build outside a compose context.
These are built automatically by `docker compose up` in local development. 

`APP_VERSION` is read from the `.env` file in the project root. Set it first if `.env`
is absent or out of date:

```bash
sed -n 's/ThisBuild \/ version[[:space:]]*:= "\(.*\)"/APP_VERSION=\1/p' build.sbt > .env
source .env    # makes APP_VERSION available to the commands below
```

```bash
# Irmin production image — slim Alpine runtime (~10s)
# Requires: local/irmin-builder:3.11-p2
docker build -f containers/prod/Dockerfile.irmin-prod \
  -t local/irmin-prod:3.11-p2 \
  containers/prod/

# register-server — GraalVM native binary on distroless (~5-10 min)
# Requires: local/graalvm-builder:25
docker build -f containers/prod/Dockerfile.register-prod \
  -t local/register-server:${APP_VERSION} .

# Frontend SPA — Scala.js + nginx (~10-15 min first run)
docker build -f containers/prod/Dockerfile.frontend-prod \
  -t local/frontend:${APP_VERSION} .

# Verify all images
docker images | grep -E 'irmin|register|graalvm|frontend'
```

## Rebuild triggers

| Image | Rebuild when |
|-------|-------------|
| `local/graalvm-builder:25` | GraalVM or sbt version bump |
| `local/irmin-builder:3.11-p2` | OCaml or Irmin version change |
| `local/register-server:*` | Server or common source changes — `docker compose up` handles this automatically |
| `local/frontend:*` | Frontend or common source changes — `docker compose up` handles this automatically |
| `local/irmin-prod:3.11-p2` | Irmin version change (requires irmin-builder rebuild first) |

## After a first-party library release (metalog-distribution, vql-engine, hdr-rng)

No image rebuild is needed. Bump the pinned version in `build.sbt`
(supply-chain rules apply), then let compose rebuild the application images —
their `sbt update` layers resolve the new version from Maven Central:

```bash
docker compose up -d register-server
```

## CI usage

In CI, build application images explicitly first, then start compose with `--no-build` to
use those images without triggering another build:

```bash
# 1. Sync version from build.sbt
APP_VERSION=$(sed -n 's/ThisBuild \/ version[[:space:]]*:= "\(.*\)"/\1/p' build.sbt)
echo "APP_VERSION=${APP_VERSION}" > .env

# 2. Build builder base (use CI cache)
docker build -f containers/builders/Dockerfile.graalvm-builder -t local/graalvm-builder:25 containers/builders/

# 3. Build application images (compose builds them with the version from .env)
docker compose build

# 4. Push to registry (re-tag to registry prefix)
docker tag local/register-server:${APP_VERSION} ghcr.io/risquanter/register-server:${APP_VERSION}
docker push ghcr.io/risquanter/register-server:${APP_VERSION}

# 5. Run integration tests using the images just built (--no-build prevents a second build)
docker compose --profile persistence up -d --no-build
sbt "serverIt/test"
docker compose --profile persistence down
```
