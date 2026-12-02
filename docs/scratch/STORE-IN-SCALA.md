# A versioned store in Scala, in place of Irmin

**Status: exploratory scratch. Not a plan, not a decision record, not a
decision.** It lists what a plan for replacing Irmin with a store written in
Scala would have to take into account. Nothing in it is ruled. Statements about
Irmin's own library are marked where they were not checked against Irmin's
source.

`docs/user/TERMINOLOGY.md`, the project's glossary, defines the fingerprint and
the cache key (Part 2) and the store as a peer (8.1). It has no entry for a
commit, a branch, a merge base or a projection. Each is defined where it first
appears.

---

## 1. The question

Risquanter Register keeps its trees in Irmin, a store written in OCaml. Irmin
records every save as a **commit**, a snapshot of the whole store with a link
to the commit before it. A **branch** is a name that points at one commit. The
register runs Irmin as a separate server and reaches it over GraphQL.

Five limits of that arrangement were named in review:

1. Irmin's hash of a node covers the stored bytes. The register needs a hash of
   the simulation-relevant content only, and computes it itself.
2. A merge compares stored bytes. Two edits to different fields of one node
   conflict.
3. Merging a scenario with N conflicting paths takes 2N + 1 commits.
4. The Irmin image carries a local patch to `irmin-graphql`.
5. The in-memory backend the register offers has no history and no scenarios,
   so the two backends differ in features.

The question is whether a store written in Scala, linked into the server
process, removes all five, and whether its hashing and merge parts can be
general enough for other projects to use.

## 2. A plan in the opposite direction already exists

`docs/dev/plans/PLAN-OEM-OCAML-EIO-MIGRATION.md` records the reverse move. Its
goal: "The register server becomes one OCaml 5 program that uses several CPU
cores and holds its Irmin store inside its own process." Both directions put
the store in the server's process. That plan moves the server to the store's
language. This note moves the store to the server's language. A plan for
either must say why the other is not taken, because both cannot be.

Two entries of `docs/dev/TODO.md` bear on the same ground. Item 63 asks whether
each workspace should have its own store. Items 23 and 75 concern tree data
left behind when a write to the store and a write to the workspace records do
not both happen.

## 3. What the register asks of a store

Six operations, read from `IrminClient` and its callers:

- read a path as it stood at a given commit;
- write a set of paths as one commit;
- move a branch to a commit only if it still points where the caller last saw
  it (compare-and-set);
- find the **merge base** of two commits, the commit where their histories
  last agreed;
- merge one commit into a branch;
- list the commits that changed a path.

A plan starts by confirming this list against the code. The size of the list
is the main argument that a replacement is feasible.

## 4. First investigation: translate Irmin as it is, or redesign

This is settled before anything else, because it decides the size of the work.

### 4.1 The premise to check

The review stated that Irmin's OCaml library lets an application supply a merge
function for each content type, and that the register only gets byte-level
merge because GraphQL passes content as an opaque string. **That statement is
unverified.** It came from recollection, and no file in this repository is a
source for it. The check that settles it: read the content-type signature in
the Irmin 3.11 source that `containers/builders/Dockerfile.irmin-builder`
compiles, and confirm whether it requires a three-way merge function.

If the premise holds, limits 2, 3 and 4 are caused by running Irmin out of
process, not by Irmin's design.

The local patch gives one piece of evidence, for limit 4 only.
`containers/builders/patches/irmin-graphql-3.11.0-merge-conflict.patch`
changes two GraphQL fields of `src/irmin-graphql/server.ml`,
`merge_with_branch` and `merge_with_commit`. Its added lines:

```ocaml
| Error e ->
    Lwt.return
      (Error
         ("merge conflict: "
         ^ Irmin.Type.to_string Irmin.Merge.conflict_t e)));
```

So the library reports a conflict as a value of a type of its own,
`Irmin.Merge.conflict_t`, and the GraphQL server turns it into a string. The
patch adds the prefix `merge conflict: ` so the register can tell a conflict
from another failure by its text. For `merge_with_branch` it also returns the
error, where the unpatched line discarded the merge's result. In process the
typed value is available, and no string has to be recognised. The same lines
show that this Irmin version runs its operations in Lwt, an OCaml concurrency
library.

The patch says nothing about a merge function per content type. That part of
the premise is still unchecked.

### 4.2 What a faithful translation would then give, limit by limit

| Limit | Under a faithful translation |
|---|---|
| 1. The hash covers stored bytes | **Not removed.** Irmin hashes what it stores. A hash of a part of a node is a second relation over the same content (ADR-032), and a translation carries one. |
| 2. Byte-level merge | Removed if the premise holds. The node type supplies its own merge. |
| 3. 2N + 1 commits | Probably removed if the premise holds. To be shown by writing the merge of tree metadata as a merge function. |
| 4. The local patch | Removed. There is no GraphQL layer to patch, and the library's conflict is already a typed value (4.1). |
| 5. The in-memory split | Removed if the translation carries Irmin's memory backend with history. `PLAN-OEM-OCAML-EIO-MIGRATION.md` says of that backend that it "keeps nothing", meaning nothing survives a restart. Whether it holds history while running is to be checked. |

So the expected result is that a faithful translation removes four limits, and
the hash needs a redesign either way. That is this note's derivation, and it
rests on 4.1.

### 4.3 Why a faithful translation is still a redesign

Three things do not carry over from OCaml unchanged.

- **Module structure.** Irmin is assembled from parameterised modules. This is
  from recollection and is checked with 4.1. Scala expresses the same idea
  with traits, type classes and `given` instances. Choosing among them is
  design work.
- **Effects.** Irmin's operations run inside an OCaml concurrency library.
  Scala has several, and §5.1 lists the choice.
- **Scope.** Irmin holds much the register never calls: several storage
  backends, synchronisation with remote stores, its own GraphQL server.
  Translating all of it is work with no user here. Translating part of it is
  already a redesign of the surface.

The investigation therefore ends in one of two findings. Either the six
operations of §3 with Irmin's data model are the specification and Irmin's
code is a reference to read. Or Irmin's code is the source to port file by
file. The first is the likelier finding.

## 5. The design axes a redesign opens

### 5.1 Effects: ZIO, another effect type, or none in the core

The register's server is written with ZIO, and its services return ZIO effects
with typed failures (ADR-010). A store used only here could do the same. A
store meant for others carries a cost if every signature names ZIO.

- **ZIO throughout.** The store's interface returns ZIO effects. It fits the
  register with no adapter. Other projects must use ZIO to use the store.
- **An abstract effect.** The interface takes the effect type as a parameter.
  Any effect library can be used. Every signature gains a type parameter, and
  the register's rules about typed failures have to be restated for it.
- **A pure core with a thin effect layer.** Hashing, merging, finding a merge
  base and validating are pure functions over values. Only reading and writing
  objects touches storage. The core has no effect type at all. A small ZIO
  module wraps the storage calls for the register.

The third fits the code that exists. `ContentHashIndex` is already pure, and
`MergeConflictRule` is already pure. It also cross-compiles to Scala.js with no
further work, as `modules/common` does.

### 5.2 Fibers and concurrency

A fiber is a lightweight thread the effect library schedules. What the store
would use fibers for needs listing, because a pure core uses none.

- **Reads in parallel.** The merge scan reads each path at three commits at
  once. That stays in the effect layer.
- **The compare-and-set.** Two writers may try to move one branch. In process
  this is an atomic reference or a database row update with a condition. ADR-004a
  states a single-writer rule, and a plan says whether the store relies on it
  or enforces it.
- **Cleanup on interruption.** Today a merge creates a staging branch and
  removes it on every exit, interruption included. If a merge becomes one
  commit, the staging branch has no reason to exist.
- **Background work.** Removing objects no branch can reach is a background
  task with a lifetime tied to the server.

### 5.3 Where the objects are kept

- **Postgres.** The workspace records are already there. Objects and branch
  pointers in the same database can share a transaction with the workspace
  record, which removes the leftover-data case of TODO items 23 and 75.
- **Files.** Closest to what Irmin does today.
- **Memory.** For tests and for the in-memory mode, with full history.

One library with three backends removes limit 5 by construction. The storage
interface has to be small enough that each backend is cheap to write and to
test against the same suite.

### 5.4 Hashing: several named relations over one value

A **projection** is a function from a stored value to the part of it that one
question is about, with a stable encoding of that part. Today the register has
two: the whole node for storage, and `LeafSimContent` for simulation. The
second is computed outside the store:

```scala
// modules/server/src/main/scala/com/risquanter/register/services/cache/ContentHashIndex.scala
def hashOf(leaf: RiskLeaf): ContentHash =
  contentHash(LeafSimContent.from(leaf).toJson)
```

The general form: a stored type declares its projections, and the store keeps
one hash per projection per node, combined up the tree. Three uses then become
one mechanism: the cache key, the list of nodes a commit changed, and the
fingerprint an absolute statement records (glossary 3.6).

To settle: how a projection's encoding is kept stable across releases, which
`LeafSimContent` does today with a private encoder and a snapshot test.
Whether a portfolio's hash is defined per projection. What a change to a
projection means for hashes already stored.

### 5.5 Merge: a function per type, and a check of the whole

The general form: each stored type supplies a function from three values, the
merge base and the two sides, to a merged value or a typed conflict. For a
record the function can be derived field by field. `MergeConflictRule.mergeMetadata`
is that function written by hand for tree metadata.

A per-node merge cannot see rules that span nodes, such as a child naming a
parent that exists. `guardStagedState` checks those today by rebuilding every
tree through `RiskTree.fromNodes`. The general form is a validation step over
the merged whole, run before the branch moves.

To settle: derivation with Scala 3's compile-time mirrors, and what a field
whose merge is not "take the changed side" declares. How a conflict names the
field. Whether a mitigation and a node need different rules.

### 5.6 Deletion

A store that keeps every past version resists deletion by design. A workspace
expires after 72 hours or an hour of no use, both this project's defaults
(glossary 8.2), and its data is meant to go. A plan states how a workspace's
history is removed for good, and when the objects only it referenced are
reclaimed. With a store per workspace (TODO item 63) deletion is dropping one
store.

### 5.7 What else moves

- **Decision records.** ADR-004a and ADR-007 describe Irmin by name. ADR-032
  describes two hash relations, one of them Irmin's. ADR-039 places the store
  outside the process as a peer, and that boundary moves. ADR-029 has a row
  for GraphQL documents sent to Irmin, which would have no subject. ADR-031
  covers waiting for Irmin at startup.
- **The threat models and the containers.** One service and one connection
  disappear.
- **Existing data.** A migration, or a statement that none is needed because
  workspaces expire.

### 5.8 What the register would own

A storage engine's correctness: that a commit survives a crash, that the
compare-and-set holds under concurrent writers, that reclaiming objects never
removes a reachable one. Irmin has years of use behind those. A plan needs a
test strategy equal to that. One option: run the same operation sequences
against Irmin and against the new store in the integration tier, and compare
the results, for as long as both exist.

## 6. Generalising for others

What would make the hashing and merge parts useful outside the register, and
what a plan has to decide:

- the public surface: the projection declaration, the merge type class, the
  storage interface, the validation hook;
- no dependency on ZIO in the core (§5.1);
- cross-compilation to Scala.js;
- a survey of existing stores with history and typed merge, to state what this
  one adds. None has been surveyed for this note. The candidate claim is the
  combination of several named hash relations over one value with a derived
  typed merge.

## 7. Open questions

1. Does the 4.1 check confirm the premise?
2. Is the specification the six operations of §3, or Irmin's code?
3. Which effect arrangement of §5.1?
4. Which backend first, and is a shared transaction with the workspace records
   a requirement?
5. One store, or one per workspace?
6. How is a workspace's history deleted for good?
7. This direction, or `PLAN-OEM-OCAML-EIO-MIGRATION.md`?
8. A library with its own repository and release, like `vql-engine`, or a
   module of the register?
