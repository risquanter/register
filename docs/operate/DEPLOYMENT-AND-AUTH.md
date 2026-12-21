# Deployment and authorization

Risquanter runs in three deployment contexts from one codebase. One setting,
`REGISTER_AUTH_MODE` (`register.auth.mode` in `application.conf`), selects the
context. Each layer adds a check on top of the one before it and replaces none.

## The three layers

**Layer 0, workspace capability** (`capability-only`). A workspace's address
holds its key, a 128-bit token from a cryptographic random source. Whoever holds
the address can use the workspace, and no login is needed. Workspaces expire by
an absolute lifetime and an idle timeout, which
[Configuration](CONFIGURATION.md) lists. A key can be rotated, which stops the
old key at once. A limit on how fast workspaces can be created belongs at the
gateway in front of the server, and this repository does not include one.

**Layer 1, identity** (`identity`). A request needs the key and a valid sign-in
from a Keycloak realm. A leaked address is then useless without a session. The
Istio service mesh checks the sign-in token before the request reaches the
server. The server reads only the identity the mesh passes on in a header, and
holds no token-checking code.

**Layer 2, fine-grained authorization** (`fine-grained`). A request needs the
key, a sign-in, and a relationship recorded in SpiceDB that grants the user a
role on the resource. Roles are editor, analyst and viewer, inherited from
organisation to team to workspace to tree. Relationships are written outside the
application, by a provisioning job or the `zed` command line. The application
only checks them and has no endpoint that grants or revokes a role.

The checks fail closed. A user without the needed grant is answered `403`. When
SpiceDB cannot be reached, the request is answered `503` and is not let through.
Once `identity` or `fine-grained` is configured, the server never falls back to
`capability-only` because a service it depends on is unavailable.

## What each profile needs

| Profile | `REGISTER_AUTH_MODE` | Infrastructure |
|---|---|---|
| Single user or demo | `capability-only` | Docker |
| Team | `identity` | Keycloak and an Istio service mesh on K3S |
| Enterprise | `fine-grained` | Keycloak, Istio and SpiceDB on K3S |

This repository supports Layer 0 in full, with workspace expiry, key rotation and
every simulation and query feature. The application code for Layers 1 and 2 is
in this repository, and
[the authorization plan](../dev/plans/AUTHORIZATION-PLAN.md) describes it. The
infrastructure they need, which is the Keycloak realm, the Istio configuration,
the SpiceDB schema and the provisioning job, lives in a separate repository.

## Running it

The Docker Compose stacks of this repository are the Layer 0 profile:

- in memory, as the [README](../../README.md#try-it) starts it;
- with Irmin and PostgreSQL, as [Persistent setup](PERSISTENT-SETUP.md) starts
  it.

The images and how they are built are in the
[Image build reference](IMAGE-BUILD-REFERENCE.md).
