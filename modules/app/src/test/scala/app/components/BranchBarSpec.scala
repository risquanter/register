package app.components

import zio.test.*

import app.components.BranchBar.CreateSource
import com.risquanter.register.domain.data.iron.{BranchChoice, ScenarioName}

/** Pure tests for `BranchBar`: what the "Create from main" and "Create from
  * current" menu items fork, which collapse to the identical operation while
  * on main, and the scenario button's text.
  */
object BranchBarSpec extends ZIOSpecDefault:

  private val scenarioName = ScenarioName.fromString("stress-2026").toOption.get

  def spec = suite("BranchBar")(
    test("the scenario button names the chosen branch, and asks for one while none is chosen") {
      assertTrue(
        BranchBar.triggerText(None) == BranchBar.ChooseScenario,
        BranchBar.triggerText(Some(BranchChoice.Main)).endsWith(BranchBar.branchDisplayName(BranchChoice.Main)),
        BranchBar.triggerText(Some(BranchChoice.Scenario(scenarioName))).endsWith("stress-2026")
      )
    },
    test("on main, Create-from-current forks from the same place as Create-from-main") {
      val current = BranchChoice.Main
      assertTrue(BranchBar.forkTarget(CreateSource.Current, current) == BranchBar.forkTarget(CreateSource.Main, current))
    },
    test("Create-from-main always forks from main regardless of current branch") {
      assertTrue(
        BranchBar.forkTarget(CreateSource.Main, BranchChoice.Main) == None,
        BranchBar.forkTarget(CreateSource.Main, BranchChoice.Scenario(scenarioName)) == None
      )
    },
    test("on a scenario branch, Create-from-current forks from that branch, not main") {
      val current = BranchChoice.Scenario(scenarioName)
      assertTrue(BranchBar.forkTarget(CreateSource.Current, current) == Some(scenarioName))
    }
  )
