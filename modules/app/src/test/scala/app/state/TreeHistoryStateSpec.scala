package app.state

import zio.test.*

import app.core.LocalProblem
import com.risquanter.register.domain.data.iron.CommitHash
import com.risquanter.register.http.responses.{TreeHistoryResponse, TreeHistoryEntry, HistoryOperation, TreeWriteKind}

/** Pure tests for the history derivation — no Laminar Var/Signal harness,
  * since it is a plain function of `LoadState`.
  */
object TreeHistoryStateSpec extends ZIOSpecDefault:

  private val c1 = CommitHash.fromString("a" * 40).toOption.get
  private val c2 = CommitHash.fromString("b" * 40).toOption.get

  def spec = suite("History pure derivations")(

    test("deriveCommits: Loaded → its entries, unmodified (oldest-first as fetched)") {
      val entries = List(
        TreeHistoryEntry(c1, HistoryOperation.TreeWrite(TreeWriteKind.Create), "2026-01-01T00:00:00Z"),
        TreeHistoryEntry(c2, HistoryOperation.TreeWrite(TreeWriteKind.Update), "2026-01-02T00:00:00Z")
      )
      assertTrue(TreeHistoryState.deriveCommits(LoadState.Loaded(TreeHistoryResponse(entries))) == entries)
    },

    test("deriveCommits: Idle/Loading/Failed → Nil") {
      assertTrue(
        TreeHistoryState.deriveCommits(LoadState.Idle) == Nil,
        TreeHistoryState.deriveCommits(LoadState.Loading) == Nil,
        TreeHistoryState.deriveCommits(LoadState.Failed(LocalProblem.NoActiveWorkspace)) == Nil
      )
    }
  )
