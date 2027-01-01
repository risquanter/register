# Testing

Risquanter is tested in three tiers. The unit tests need no Docker. The
integration tests start Irmin in Docker. The BATS suites start the built images
and drive them from outside, as a user would.

## Unit tests

```bash
sbt 'commonJVM/test; server/test; tmCheck/test'   # the JVM modules and the threat model check
sbt app/test                                      # the Scala.js app
sbt "server/testOnly *SimulatorSpec"              # one suite
```

`tmCheck` is the check of the threat models in `docs/dev/threat-models/`, with
its own tests.

## Integration tests

```bash
sbt serverIt/test
sbt "serverIt/testOnly *RiskTreeRepositoryIrminSpec"   # one suite
```

They need the image `local/irmin-prod:3.11-p2`, which
[Persistent setup](../operate/PERSISTENT-SETUP.md) builds.

`IrminCompose` starts a separate Irmin container for each run, from
`docker-compose.server-it.yml`, under a compose project named
`register_it_<uuid>`. Each container gets a free host port, which `IrminCompose`
reads back with `docker compose port irmin 8080`. So several suites run at once,
and none collides with a development stack on port 9080.

A run that is interrupted leaves its container and network behind. Enough leaked
networks exhaust Docker's address pool, and a new run then fails with
`all predefined address pools have been fully subnetted`. Remove them with:

```bash
docker ps -a --filter name=register_it_ --format '{{.ID}}' | xargs -r docker rm -f
docker network ls --filter name=register_it_ --format '{{.ID}}' | xargs -r docker network rm
```

## BATS suites

Four [BATS](https://github.com/bats-core/bats-core) suites test the built
images, the compose topology, nginx routing and end-to-end persistence. They run
inside a runner image, `local/bats-runner:1.14`, which holds bash, bats-core
1.14, curl, jq, httpie, and the Docker command line with its compose and buildx
plugins. Suites A, B and C each start their own stack. The application services
are `pull_policy: build`, so compose builds their images on every run, and
buildx is what makes those builds use BuildKit, which these Dockerfiles need.
Suite D starts nothing and needs no application image: it reads the compose
definition and the Dockerfiles.

| Suite | File | Services | Tests | What it covers |
|-------|------|----------|-------|---------|
| **A** | `tests/bats/suite-a-full-prod.bats` | server, frontend, irmin | 13 | Data flows from nginx to the server to Irmin. The history-staging and mitigation example scripts run in both client variants. The frontend log holds no workspace key. The running containers' users and published ports. |
| **B** | `tests/bats/suite-b-irmin-prod.bats` | irmin alone | 5 | The Irmin image's security settings, and a GraphQL write and read. |
| **C** | `tests/bats/suite-c-in-memory.bats` | server, frontend | 22 | The in-memory stack: nginx routing, the rules of ADR-027, the admin route, and the demo example scripts in both client variants. |
| **D** | `tests/bats/suite-d-definitions.bats` | none | 7 | The resolved compose definition and the Dockerfiles: published ports, container hardening, and image digests. It runs in seconds, after any edit to `docker-compose.yml` or a Dockerfile. |

Every example script under `examples/` that comes as a curl and an httpie
variant is run in both, so the two cannot drift apart or fall behind the API
without a test failing. httpie is in the runner for that reason, and a missing
client fails those tests rather than skipping them. The history-staging and
mitigation pairs are in suite A, because history and scenarios need Irmin. The
demo pairs are in suite C.

### Building the images

Build the server and frontend images one after the other, never together. Each
build runs a JVM whose default heap is a quarter of the machine, and two at once
have frozen the development host. Run nothing else that compiles while they run.

```bash
# Server (GraalVM native), then frontend (nginx), one at a time
docker compose build --progress=plain register-server 2>&1 | tee /tmp/register-server-build.log | grep -E "Peak RSS|error|Error"
docker compose --profile frontend build frontend

# Irmin builder and server, for suites A and B
docker build -f containers/builders/Dockerfile.irmin-builder \
  -t local/irmin-builder:3.11-p2 containers/builders/
docker build -f containers/prod/Dockerfile.irmin-prod \
  -t local/irmin-prod:3.11-p2 containers/prod/

# The BATS runner
docker build -f containers/dev/Dockerfile.bats-runner \
  -t local/bats-runner:1.14 containers/dev/
```

The runner needs the host's Docker socket, because it starts and stops the
suites' stacks.

### Running the suites

`tests/bats/run-suites.sh` builds the server and frontend images one after the
other, then runs the suites you name, in that order:

```bash
tests/bats/run-suites.sh C A
```

It stops at the first failure. A failed image build stops it too, because a
suite started without its image would build that image inside its own
`docker compose up`, while the rest of the stack starts.

Suite D alone builds no image and leaves a running stack as it is:

```bash
tests/bats/run-suites.sh D
```

The script runs the lines below. Each suite is one `docker run` line, and only
the `.bats` file changes. Suites A and C share the compose project `register`,
so its stack is cleared before each suite that starts containers: A, B and C.
The clear purges the
`register_pg-data` volume and removes any container carrying the project's
compose labels.

```bash
# Suite D: the compose definition and the Dockerfiles, no clear
docker run --rm --userns=host --network host --group-add "$(stat -c '%g' /var/run/docker.sock)" -e HOME=/tmp -v /var/run/docker.sock:/var/run/docker.sock -v "$(dirname "$(pwd)")":"$(dirname "$(pwd)")" -w "$(pwd)" local/bats-runner:1.14 tests/bats/suite-d-definitions.bats

# Suite C: quickest, no Irmin
docker compose -p register down -v --remove-orphans 2>/dev/null || true
docker run --rm --userns=host --network host --group-add "$(stat -c '%g' /var/run/docker.sock)" -e HOME=/tmp -v /var/run/docker.sock:/var/run/docker.sock -v "$(dirname "$(pwd)")":"$(dirname "$(pwd)")" -w "$(pwd)" local/bats-runner:1.14 tests/bats/suite-c-in-memory.bats

# Suite A: end to end with Irmin (REGISTER_REPOSITORY_TYPE=irmin)
docker compose -p register down -v --remove-orphans 2>/dev/null || true
docker run --rm --userns=host --network host --group-add "$(stat -c '%g' /var/run/docker.sock)" -e HOME=/tmp -v /var/run/docker.sock:/var/run/docker.sock -v "$(dirname "$(pwd)")":"$(dirname "$(pwd)")" -w "$(pwd)" local/bats-runner:1.14 tests/bats/suite-a-full-prod.bats

# Suite B: the Irmin image alone
docker compose -p register down -v --remove-orphans 2>/dev/null || true
docker run --rm --userns=host --network host --group-add "$(stat -c '%g' /var/run/docker.sock)" -e HOME=/tmp -v /var/run/docker.sock:/var/run/docker.sock -v "$(dirname "$(pwd)")":"$(dirname "$(pwd)")" -w "$(pwd)" local/bats-runner:1.14 tests/bats/suite-b-irmin-prod.bats
```

The runner drives the host's Docker daemon from inside a container. Four flags
make that work, and all four matter on a daemon that remaps user namespaces:

- `--userns=host`: a remapping daemon refuses `--network host` otherwise. On a
  daemon without remapping it changes nothing.
- `--group-add $(stat -c '%g' /var/run/docker.sock)`: puts the container's user
  in the socket's group. Without it every Docker call is refused. This is the
  form for a daemon that runs as root. On a rootless daemon the socket belongs
  to user 0 inside a container, so the script passes `--user 0:0` in place of
  `--group-add`. It reads which daemon it has from `docker info`, and it mounts
  the socket that `DOCKER_HOST` names.
- `-e HOME=/tmp`: the Docker command line writes `$HOME/.docker`, and the
  image's own home is not writable once user IDs are remapped.
- The repository's **parent** directory is mounted at its **own host path**, not
  at `/workspace`. The host daemon resolves compose build contexts, which
  include `..` for the frontend and builder images, so every path the runner
  passes must mean the same on the host. A `/workspace` mount fails with errors
  such as `lstat /register: no such file or directory`.

### Which suite to run when

| Change | Suites |
|----------|----------|
| `docker-compose.yml` or a Dockerfile | D |
| Any code change, as a quick check | C |
| Frontend or nginx configuration | C |
| Server and Irmin together | A |
| The Irmin image or its Dockerfile | B, then A |
| A release | all four |

### Upgrading the runner

1. Update the pinned versions in `containers/dev/Dockerfile.bats-runner`.
2. If the bats-core version changes, update its SHA-256 checksum in the same
   file.
3. Rebuild the runner image with the command above.
4. Run all four suites.

A new test is named `@test "X##: description"`, where `X` is the suite letter
and `##` the zero-padded number.

### File layout

```
tests/bats/
├── helpers/
│   └── setup.bash              # Shared helpers: ports, wait_for_url, create_workspace
├── check-example-variants.sh   # Compares each curl script with its httpie twin
├── run-suites.sh               # Builds the images a named suite needs and runs the suites
├── suite-a-full-prod.bats      # Suite A: nginx, server and Irmin
├── suite-b-irmin-prod.bats     # Suite B: the Irmin image alone
├── suite-c-in-memory.bats      # Suite C: the in-memory stack
└── suite-d-definitions.bats    # Suite D: the compose definition and the Dockerfiles

containers/dev/
└── Dockerfile.bats-runner      # The runner image
```
