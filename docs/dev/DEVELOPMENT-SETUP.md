# Development setup

This guide covers the local development workflow for contributors changing Risquanter's source code. The primary loop pairs the backend running in Docker with Scala.js watch compilation and Vite HMR for the frontend.

## Prerequisites

| Requirement | Detail |
|---|---|
| Repository cloned | `register/` only — first-party libraries (`metalog-distribution`, `vql-engine`, `hdr-rng`) resolve from Maven Central. See [Try it](../../README.md#try-it). |
| JDK 21.0.5 | Required by `sbt`. |
| sbt | Scala Build Tool — handles backend compilation, Scala.js, and native-image builds. The sbt launcher starts the version `project/build.properties` pins. |
| Node.js 26.13.1 and npm 11.20.0 | Required for the Scala.js / Vite frontend. `modules/app/package.json` pins both exactly in its `engines` field, and `engine-strict=true` in `modules/app/.npmrc` makes `npm install` and `npm ci` refuse to run on any other version (ADR-020 §9). See [Installing Node.js on the host](#installing-nodejs-on-the-host). |
| Docker 29.2.1 and Docker Compose 5.0.2 | Backend and persistence services run in containers during development. The compose files use `depends_on`'s `required` attribute, which Compose supports from 2.20.0. |

For the compose stacks (nginx, persistence, observability) see [DOCKER-DEVELOPMENT.md](DOCKER-DEVELOPMENT.md).

### Installing Node.js on the host

Debian 13 packages only Node.js 20, so the host runs Node.js 26.13.1 from the
official nodejs.org tarball. It lives in `/opt`, and links in `/usr/local/bin`
put it ahead of Debian's `/usr/bin/node` on the path. The Debian `nodejs`
package stays installed and unused. The frontend image builds with its own
`node:26.13.1-alpine3.24` base image, which runs the same Node and npm. The two
must match, because the exact `engines` pin admits one version.

The install checks the download in two steps. Node's releasers publish the
checksum list as `SHASUMS256.txt.asc`, a GPG clearsigned file that holds the
list and its signature together. A good signature proves the list came from
them. The tarball's checksum is then checked against the signed list. The seven
key fingerprints are the ones listed under "Primary GPG keys for Node.js
Releasers" in the `nodejs/node` README.

```bash
V=26.13.1
mkdir -p ~/node-dl && cd ~/node-dl
curl -fsSLO https://nodejs.org/dist/v$V/node-v$V-linux-x64.tar.xz
curl -fsSLO https://nodejs.org/dist/v$V/SHASUMS256.txt.asc
gpg --keyserver hkps://keyserver.ubuntu.com --recv-keys 5BE8A3F6C8A5C01D106C0AD820B1A390B168D356 DD792F5973C6DE52C432CBDAC77ABFA00DDBF2B7 890C08DB8579162FEE0DF9DB8BEAB4DFCF555EF4 C82FA3AE1CBEDC6BE46B9360C43CEC45C17AB93C 108F52B48DB57BB0CC439B2997B01419BD92F80A 655F3B5C1FB3FA8D1A0CA6BDE4A7D232B936D2FD A363A499291CBBC940DD62E41F10027AF002F8B0
gpg --verify SHASUMS256.txt.asc
gpg --decrypt SHASUMS256.txt.asc 2>/dev/null | grep " node-v$V-linux-x64.tar.xz\$" | sha256sum -c -
sudo tar -xJf node-v$V-linux-x64.tar.xz -C /opt
sudo ln -sfn /opt/node-v$V-linux-x64/bin/node /opt/node-v$V-linux-x64/bin/npm /opt/node-v$V-linux-x64/bin/npx /opt/node-v$V-linux-x64/bin/corepack /usr/local/bin/
hash -r; which node npm; node --version; npm --version
```

`gpg --verify` prints `Good signature from` one of the seven releasers, and
`sha256sum` prints `OK`. gpg also warns `This key is not certified with a
trusted signature`. That warning means no key in your keyring has certified the
releaser's key, and it is expected. The fingerprint match is the check. If the
signature is not good, or the checksum is not `OK`, stop before the `sudo`
lines. The last line prints `/usr/local/bin/node`, `/usr/local/bin/npm`, the
Node version and its bundled npm version (11.20.0 for 26.13.1).

**Upgrading.** Pick a release at least 14 days old (ADR-020 §10) from
`https://nodejs.org/dist/index.json`, set `V` to it, and run the same block. The
links then point at the new directory. The `index.json` entry's `npm` field
names the npm version it bundles. Move both versions in the `engines` field of
`modules/app/package.json` and of the root entry of
`modules/app/package-lock.json` to the new pair, or npm refuses to run. Move
the `node` base image in `containers/prod/Dockerfile.frontend-prod` to the same
version, or the frontend image build stops with `EBADENGINE`. Remove the old
version and the downloads afterwards, with `<old>` the version being replaced:

```bash
sudo rm -rf /opt/node-v<old>-linux-x64
rm -rf ~/node-dl
```

The old directory holds everything that version installed, including any
global npm package, so removing it leaves nothing behind. If the release
signing keys changed, `gpg --verify` reports an unknown key. Take the current
fingerprints from the README and import them before verifying.

**Leftover from an earlier global npm.** A global `npm install -g npm@…` run
against Debian's Node puts npm in `/usr/local/lib/node_modules/npm`. After the
links above, nothing uses it, and `sudo rm -rf /usr/local/lib/node_modules/npm`
removes it.

**Going back to Debian's Node.** Remove the four links with
`sudo rm /usr/local/bin/node /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack`,
then `hash -r`. `/usr/bin/node` is then found again. npm then refuses to run in
`modules/app`, because Debian's Node is not the version `engines` pins.

---

## npm dependency changes — hard rules (ADR-020)

**Never run `npm install`/`npm update` to fix a broken environment or add a
dependency without explicit authorization first.** npm auto-installs
required peerDependencies by default (v7+) — this silently pulled ~46 unused
packages with real CVEs into this project once (ADR-020 §7). Ask before
installing; don't install to unblock yourself.

When install/update work is authorized, run this sequence, not a plain
`npm install` (ADR-020 §8):

```bash
cd modules/app
npm install --package-lock-only   # resolve only — no node_modules writes, no scripts
npm audit                         # check the resolved lockfile before installing anything
# only if clean (or after fixing via a version bump / package.json "overrides"):
npm install                       # or `npm ci` in CI/Docker — syncs node_modules
npm audit                         # confirm again post-install
npm audit signatures              # registry signature + Sigstore provenance check (needs npm ≥9.5.0)
```

---

## Local environment templates

Use one of the checked-in env templates, copy it to a local file, and adjust values for your machine before starting services:

```bash
# In-memory backend (default local workflow)
cp .env.inmemory.example .env.inmemory

# Irmin-backed backend (persistent local workflow)
cp .env.irmin.example .env.irmin
```

Template files:
- `.env.inmemory.example` → sets `REGISTER_REPOSITORY_TYPE=in-memory`
- `.env.irmin.example` → full persistence tier: `REGISTER_REPOSITORY_TYPE=irmin` + `IRMIN_URL` (risk trees), `REGISTER_WORKSPACE_STORE_BACKEND=postgres` (workspace metadata), and extended `REGISTER_WORKSPACE_TTL` / `REGISTER_WORKSPACE_IDLE_TIMEOUT`

Run Compose with the selected env file:

```bash
# In-memory
docker compose --env-file .env.inmemory up -d register-server

# Irmin + PostgreSQL persistence services
docker compose --env-file .env.irmin --profile persistence up -d register-server irmin postgres
```

To use either backend with the Vite dev server, add `REGISTER_CORS_ORIGINS=http://localhost:5173` to the env file. The compose file allows no origin by default.

---

## Backend in Docker, frontend in watch mode

The fastest local development loop runs the backend container from the production image, which the first `docker compose up` builds, while recompiling the frontend with Vite HMR:

```bash
# Terminal 1 — start the backend (in-memory storage, no Irmin needed)
REGISTER_CORS_ORIGINS=http://localhost:5173 docker compose up -d register-server

# Terminal 2 — Scala.js watch compiler
sbt '~app/fastLinkJS'

# Terminal 3 — Vite dev server with HMR
cd modules/app && npm run dev
```

Access at **`http://localhost:5173`**.

Note that in Vite mode the browser makes API calls directly to `http://localhost:8090` (two origins), so CORS is enforced. The compose file allows no origin by default, so Terminal 1 passes the Vite origin. If your backend runs on a remote machine, pass the Vite origin on that machine instead:

```bash
REGISTER_CORS_ORIGINS=http://<your-machine>:5173 docker compose up -d register-server
```

---

## With Irmin persistence

To use the persistent backends during development, first build the Irmin images (see [Persistent setup](../operate/PERSISTENT-SETUP.md)), then start with the `.env.irmin` file — it enables both the Irmin risk-tree store and the PostgreSQL workspace store together:

```bash
docker compose --env-file .env.irmin --profile persistence up -d register-server irmin postgres
```

`--profile persistence` alone starts the `irmin` and `postgres` containers but does **not** switch the server onto them (a profile cannot change another service's environment). The `--env-file` supplies the overrides that do. To enable only the Irmin tree store without Postgres, remove `REGISTER_WORKSPACE_STORE_BACKEND=postgres` from your `.env.irmin`.

---

## Running tests

```bash
# All tests — unit + integration (requires Docker, local/irmin-prod:3.11-p2 image)
sbt 'commonJVM/test; server/test; tmCheck/test; app/test; serverIt/test'

# Unit tests only (no Docker required)
sbt 'commonJVM/test; server/test; tmCheck/test; app/test'

# Integration tests only
sbt serverIt/test
```

Integration tests (`serverIt`) spin up isolated Irmin containers using
`docker-compose.server-it.yml` with dynamic host ports — multiple specs run
concurrently without port conflicts with the dev stack. [Testing](TESTING.md)
covers every tier, including the BATS suites.

---

## Full prod-equivalent stack locally (nginx)

```bash
docker compose \
  --profile persistence \
  --profile frontend \
  --env-file .env.irmin \
  up -d

# Nginx serves the SPA and proxies API — no CORS, no Vite
open http://localhost:18080
```
