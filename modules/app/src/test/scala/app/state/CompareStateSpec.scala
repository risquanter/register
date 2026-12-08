package app.state

import zio.test.*
import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner

import app.chart.{CardPalette, GridColumn}
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, NodeId, TreeId, ScenarioName}

/** Tests for the Compare slot model: the target projections, the branch
  * signal derived from the target, slot-identity stability, copy-for-compare,
  * what a card is owed, row and slot defaults, the card layout, and what an observer sampling a
  * slot's state sees when the state is written around its trigger. */
object CompareStateSpec extends ZIOSpecDefault:

  private val scenarioA = ScenarioName.fromString("scenario-a").toOption.get
  private val tid = TreeId.fromString("01HX9ABCDE0000000000000001").toOption.get
  private val tid2 = TreeId.fromString("01HX9ABCDE0000000000000002").toOption.get
  private val node = NodeId.fromString("01HX9ABCDE0000000000000003").toOption.get

  /** A grid with one user column and `node` checked under Inherent. */
  private val grid: CurveGrid =
    CurveGrid.empty.addColumn.flatMap(_.check(GridColumn.Inherent, node, LECChartState.MaxCheckedNodes)).get

  /** A coordinate at the head. */
  private def coord(branch: BranchChoice, treeOverride: Option[TreeId]): SlotCoordinate =
    SlotCoordinate(branch, treeOverride, None)

  def spec = suite("CompareState")(

    test("toCoordinate projects a chosen target and is empty when NotChosen") {
      val c = coord(BranchChoice.Scenario(scenarioA), Some(tid))
      assertTrue(
        CompareTarget.Target(c).toCoordinate.contains(c),
        CompareTarget.NotChosen.toCoordinate.isEmpty
      )
    },

    test("treeChoices emits the slot's tree when the tab's tree or the target changes, and none once nothing is chosen") {
      val owner  = new ManualOwner
      val slot   = new CompareSlotState(CardPalette.PurplePink)
      val active = Var(Option(tid))
      var chosen = List.empty[Option[TreeId]]
      slot.treeChoices(active.signal).foreach(t => chosen = chosen :+ t)(using owner)
      slot.target.set(CompareTarget.Target(coord(BranchChoice.Main, None)))
      active.set(Some(tid2))
      slot.target.set(CompareTarget.Target(coord(BranchChoice.Main, Some(tid))))
      slot.target.set(CompareTarget.NotChosen)
      owner.killSubscriptions()
      assertTrue(chosen == List(Some(tid), Some(tid2), Some(tid), None))
    },

    test("effectiveTree yields the active tree when unpinned, the override when pinned") {
      assertTrue(
        coord(BranchChoice.Main, None).effectiveTree(Some(tid)).contains(tid),
        coord(BranchChoice.Main, Some(tid2)).effectiveTree(Some(tid)).contains(tid2),
        coord(BranchChoice.Main, None).effectiveTree(None).isEmpty
      )
    },

    test("activeTab carries the branch, the active tree and the given pin") {
      val commit = CommitHash.fromString("a" * 40).toOption.get
      val tabHead = SlotCoordinate.activeTab(BranchChoice.Main, None)
      val tabPinned = SlotCoordinate.activeTab(BranchChoice.Main, Some(commit))
      assertTrue(
        tabHead.treeOverride.isEmpty,
        tabHead.branch == BranchChoice.Main,
        tabHead.effectiveTree(Some(tid)).contains(tid),
        tabHead.at.isEmpty,
        tabPinned.at.contains(commit)
      )
    },

    test("treeOverride None means follow the active tree; Some pins a specific tree") {
      assertTrue(
        coord(BranchChoice.Main, None).treeOverride.isEmpty,
        coord(BranchChoice.Main, Some(tid)).treeOverride.contains(tid)
      )
    },

    test("branchSignal derives the chosen branch, falling back to Main while NotChosen") {
      val owner = new ManualOwner
      val slot = new CompareSlotState(CardPalette.PurplePink)
      val observed = slot.branchSignal.observe(using owner)
      val initial = observed.now()
      slot.target.set(CompareTarget.Target(coord(BranchChoice.Scenario(scenarioA), None)))
      val chosen = observed.now()
      slot.target.set(CompareTarget.NotChosen)
      val cleared = observed.now()
      owner.killSubscriptions()
      assertTrue(
        initial == BranchChoice.Main,
        chosen == BranchChoice.Scenario(scenarioA),
        cleared == BranchChoice.Main
      )
    },

    test("choosing or clearing one slot never moves another slot's target (stable slot identity)") {
      val state = new CompareState
      val s0 = state.slots(0)
      val s1 = state.slots(1)
      s0.target.set(CompareTarget.Target(coord(BranchChoice.Scenario(scenarioA), None)))
      val s1AfterChoose = s1.target.now()
      s0.target.set(CompareTarget.NotChosen)
      val s1AfterClear = s1.target.now()
      assertTrue(
        s1AfterChoose == CompareTarget.NotChosen,
        s1AfterClear == CompareTarget.NotChosen
      )
    },

    test("nextFreeSlot picks the lowest free pool index and is empty when the pool is full") {
      assertTrue(
        CompareState.nextFreeSlot(Vector.empty, 3).contains(0),
        CompareState.nextFreeSlot(Vector(0, 2), 3).contains(1),
        CompareState.nextFreeSlot(Vector(0, 1, 2), 3).isEmpty
      )
    },

    test("copyToNextFree claims the lowest free slot with the source's coordinate, and leaves its card owed the source's grid") {
      val state = new CompareState
      state.addRow()
      val source = SideSnapshot(coord(BranchChoice.Main, None), grid)
      val claimed = state.copyToNextFree(source)
      assertTrue(
        claimed.contains(1),
        state.rows.now() == Vector(0, 1),
        state.slots(1).target.now() == CompareTarget.Target(source.coordinate),
        state.slots(1).pendingSeed.now() == CardSeed.Copied(grid)
      )
    },

    test("afterSwitch owes the baseline's counterparts, and a copy still waiting for its tree keeps its grid") {
      assertTrue(
        CardSeed.NotOwed.afterSwitch == CardSeed.FromBaseline,
        CardSeed.FromBaseline.afterSwitch == CardSeed.FromBaseline,
        CardSeed.Copied(grid).afterSwitch == CardSeed.Copied(grid)
      )
    },

    test("a slot's card starts owed nothing") {
      assertTrue(new CompareSlotState(CardPalette.PurplePink).pendingSeed.now() == CardSeed.NotOwed)
    },

    test("copyToNextFree refuses when every slot is in use") {
      val state = new CompareState
      (0 until CompareState.ComparedSlotCount).foreach(_ => state.addRow())
      val source = SideSnapshot(coord(BranchChoice.Main, None), grid)
      assertTrue(state.copyToNextFree(source).isEmpty, state.rows.now().size == CompareState.ComparedSlotCount)
    },

    test("a slot's mirror flag defaults to off and its palette to its default palette") {
      val slot = new CompareSlotState(CardPalette.PurplePink)
      assertTrue(!slot.mirror.now(), slot.palette.now() == CardPalette.PurplePink)
    },

    test("the baseline starts with the default palette, and the comparison cards with the other two, in order") {
      val state = new CompareState
      assertTrue(
        state.baselinePalette.now() == CardPalette.Default,
        state.slots.map(_.palette.now()) == CompareState.slotDefaultPalettes,
        CompareState.slotDefaultPalettes == Vector(CardPalette.TangerineEmerald, CardPalette.PurplePink)
      )
    },

    test("removeRow resets the slot's target, hidden, mirror and palette, leaves its card owed nothing, and drops only that row") {
      val state = new CompareState
      state.addRow()
      state.addRow()
      state.slots(0).target.set(CompareTarget.Target(coord(BranchChoice.Scenario(scenarioA), Some(tid))))
      state.slots(0).hidden.set(true)
      state.slots(0).mirror.set(true)
      state.slots(0).palette.set(CardPalette.OrangeAqua)
      state.slots(0).pendingSeed.set(CardSeed.Copied(grid))
      state.removeRow(0)
      assertTrue(
        state.rows.now() == Vector(1),
        state.slots(0).target.now() == CompareTarget.NotChosen,
        !state.slots(0).hidden.now(),
        !state.slots(0).mirror.now(),
        state.slots(0).palette.now() == state.slots(0).defaultPalette,
        state.slots(0).pendingSeed.now() == CardSeed.NotOwed,
        state.slots(1).target.now() == CompareTarget.NotChosen
      )
    },

    test("MaxBranches is three, one card per palette") {
      assertTrue(CompareState.MaxBranches == CardPalette.values.length, CompareState.MaxBranches == 3)
    },

    test("addRow claims the lowest free slot, and changes nothing once every slot is in use") {
      val state = new CompareState
      state.addRow()
      state.addRow()
      state.removeRow(0)
      state.addRow()
      val reclaimed = state.rows.now()
      (0 until CompareState.ComparedSlotCount).foreach(_ => state.addRow())
      assertTrue(
        reclaimed == Vector(1, 0),
        state.rows.now().sorted == (0 until CompareState.ComparedSlotCount).toVector
      )
    },

    test("an observer sampling a slot's target sees the value now() gives, when the target is written before or after the event in one emission") {
      val owner   = new ManualOwner
      val slot    = new CompareSlotState(CardPalette.PurplePink)
      val chosen  = CompareTarget.Target(coord(BranchChoice.Main, None))
      val trigger = new EventBus[Int]
      var seen    = Vector.empty[(CompareTarget, CompareTarget)]
      trigger.events.withCurrentValueOf(slot.target.signal).foreach { case (_, sampled) =>
        seen :+= (sampled -> slot.target.now())
      }(using owner)
      trigger.emit(0)
      val writeThenEmit = new EventBus[Unit]
      writeThenEmit.events.foreach { _ => slot.target.set(chosen); trigger.emit(1) }(using owner)
      writeThenEmit.emit(())
      slot.target.set(CompareTarget.NotChosen)
      val emitThenWrite = new EventBus[Unit]
      emitThenWrite.events.foreach { _ => trigger.emit(2); slot.target.set(chosen) }(using owner)
      emitThenWrite.emit(())
      owner.killSubscriptions()
      assertTrue(
        seen.size == 3,
        seen.forall((sampled, now) => sampled == now),
        seen(1)._1 == chosen
      )
    },

    test("an observer sampling a signal combined from several Vars sees each Var's now(), when one is written before or after the event") {
      val owner   = new ManualOwner
      val slot    = new CompareSlotState(CardPalette.PurplePink)
      val chosen  = CompareTarget.Target(coord(BranchChoice.Main, None))
      val trigger = new EventBus[Int]
      var seen    = Vector.empty[((CompareTarget, Boolean), (CompareTarget, Boolean))]
      trigger.events.withCurrentValueOf(slot.target.signal.combineWith(slot.mirror.signal)).foreach {
        case (_, target, mirror) => seen :+= ((target, mirror) -> (slot.target.now(), slot.mirror.now()))
      }(using owner)
      val writeThenEmit = new EventBus[Unit]
      writeThenEmit.events.foreach { _ => slot.target.set(chosen); slot.mirror.set(true); trigger.emit(1) }(using owner)
      writeThenEmit.emit(())
      val emitThenWrite = new EventBus[Unit]
      emitThenWrite.events.foreach { _ => trigger.emit(2); slot.mirror.set(false) }(using owner)
      emitThenWrite.emit(())
      owner.killSubscriptions()
      assertTrue(
        seen.size == 2,
        seen.forall((sampled, now) => sampled == now),
        seen.head._1 == (chosen, true)
      )
    },

    test("an observer triggered by a Var's changes and sampling a signal combined from that same Var sees the Var's new value") {
      val owner   = new ManualOwner
      val slot    = new CompareSlotState(CardPalette.PurplePink)
      val source  = Var(0)
      val other   = Var(0)
      val combined: Signal[(CompareTarget, Boolean, Int)] =
        slot.target.signal
          .combineWith(slot.mirror.signal)
          .combineWith(source.signal)
          .map((target, mirror, s) => (target, mirror, s))
      var seen    = Vector.empty[(Int, Int)]
      source.signal.changes
        .collect { case s if s > 0 => s }
        .withCurrentValueOf(other.signal, combined)
        .foreach { (_, _, sampled) => seen = seen :+ (sampled._3 -> source.now()) }(using owner)
      source.set(1)
      val writeInObserver = new EventBus[Unit]
      writeInObserver.events.foreach { _ => source.set(2) }(using owner)
      writeInObserver.emit(())
      owner.killSubscriptions()
      assertTrue(
        seen.map(_._2) == Vector(1, 2),
        seen.forall((sampled, now) => sampled == now)
      )
    },

    test("of two observers of one event, the second samples a Var as it was before the first observer wrote it") {
      val owner   = new ManualOwner
      val written = Var(0)
      val trigger = new EventBus[Int]
      var seen    = Vector.empty[Int]
      trigger.events.withCurrentValueOf(written.signal).foreach { case (_, _) => written.update(_ + 1) }(using owner)
      trigger.events.withCurrentValueOf(written.signal).foreach { case (_, sampled) => seen :+= sampled }(using owner)
      trigger.emit(0)
      val afterEvent = written.now()
      owner.killSubscriptions()
      assertTrue(seen == Vector(0), afterEvent == 1)
    },

    test("the cards start side by side, and the card layout is independent of the chart layout") {
      val state = new CompareState
      val startsSideBySide = state.cardLayout.now() == CardLayout.SideBySide
      state.cardLayout.set(CardLayout.Stacked)
      assertTrue(
        startsSideBySide,
        state.cardLayout.now() == CardLayout.Stacked,
        state.layout.now() == CompareLayout.Overlay
      )
    }
  )
