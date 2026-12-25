# Plan: a browser test suite runs the browser checks

**Status:** Written 2026-12-25. Not presented for approval. Eight decisions
are open (§8), each with a recommendation. They are ruled in one finalization
session with the user. The values marked "chosen at finalization" in §5 are
filled in at the same session.

**Plan code:** BTH. **Inventory:** `docs/dev/plans/PLAN-BTH-BROWSER-TEST-HARNESS-INVENTORY.md`,
which does not exist yet. `.claude/bin/approve-inventory` writes it from the
agent's block in `.claude/protocol/pending`, once the decisions are ruled.

---

## 1. Objective

Every plan that changes the app ends with browser checks: numbered steps the
user carries out by hand in a browser, each with the result it must show.
`PLAN-MITIGATION-TREE-ROWS.md` (plan code MTR) holds 55 such checks under its
heading "Browser checks", and five more under "What the browser checks
found". The user has carried them out in several rounds, because every round
of fixes makes the earlier results stale.

This plan adds a suite of tests that carries out those checks in a real
browser, with no person at the screen. The suite is called suite U in this
plan, after the letter it is run by (§5.6). The glossary has no term for it.

The suite has four parts:

1. **A runner image.** A container image holding Chromium, Node and the test
   library. It reaches the app over the host's network, as the BATS runner
   image does.
2. **A run script.** It starts the persistent compose stack, builds the two
   demo workspaces with the existing demo scripts, runs the tests, and tears
   the stack down.
3. **Names in the app.** The app's cards and charts get accessible names, and
   a chart says while it is being drawn. Tests find elements by those names.
   Users of a screen reader get the same names.
4. **The tests.** One test for each MTR browser check that a script can judge.

### 1.1 What the suite can and cannot judge

A browser check judges one of three things.

**State.** Which boxes are checked, which leaves are marked, which curves are
drawn, what is disabled, and what a hover text says. A test reads these from
the page's elements and from the chart's drawn marks.

**Layout and rendering.** Whether the header stays in view while scrolling,
whether a control is aligned under its column, whether a menu is clipped,
whether a focus ring shows, whether the old chart stays visible. A real
browser lays the page out, so a test can measure positions and read computed
styles.

**Judgement.** Whether something looks right to a person. Of the MTR checks
that are still in force, two are of this kind: check 46 ("None is dark") and
check 54 ("look and behave as before"). Part H replaced checks 39, 41 and 44,
in the MTR text "Part H replaces checks 39, 41 and 44". §8, BTH-D-5, decides
what happens to the two.

So the suite runs in a real browser. A simulated document in Node would reach
only the state checks. §8, BTH-D-1, holds that choice.

---

## 2. When this plan runs

The approval gate requires that plans worked at the same time have disjoint
inventories. An inventory is the list of files a plan may edit. This plan
edits `AnalyzeView.scala`, `LECChartView.scala`, `ChartFramesView.scala` and
`BranchCard.scala`. MTR's inventory holds the first three. So this plan's
first edit comes after MTR has closed and its line has left the approval
token.

The user named these as the work that follows MTR:

- the rework of the hover texts and the app's sizes, which MTR-D-47 names as
  the next plan after MTR, and which is not written yet;
- the close-out of the threat-model plans;
- this plan;
- the remaining mitigation interface work, whose written plan is
  `PLAN-MITIGATION-DESIGN-VIEW.md` (plan code MDV);
- the governance, risk and compliance (GRC) interface and backend work, for
  which `docs/ROADMAP.md` holds a direction and no plan exists.

The hover-text plan edits the hover boxes that checks 3, 12, 30, 42, 52 and
the added blue-box check judge. If it runs before this plan, the tests are
written against the new hover boxes, and no test is written twice. MDV edits
`AnalyzeView.scala` and `DesignView.scala`, so it cannot run beside this plan
either. §8, BTH-D-7, decides whether this plan runs before MDV. The
threat-model close-out shares no file with this plan.

---

## 3. What exists today

**The app's tests.** `sbt app/test` runs the app's tests in Node with no
document. `build.sbt` sets no JavaScript environment for the app.
`modules/app/package.json` holds Vite, the Vega libraries and the Geist font,
and no test library.

**The BATS suites.** `tests/bats/run-suites.sh` builds the server image and
the frontend image one at a time, then runs the named suites (`A`, `B`, `C`)
in the image `local/bats-runner:1.14`. That image is built from
`containers/dev/Dockerfile.bats-runner`. It holds bash, curl, jq, httpie and
the Docker CLI, and its entry point is `bats`. It runs with `--network host`,
so it reaches the frontend at `http://localhost:18080` and the server at
`http://localhost:8090`. Those ports come from `docker-compose.yml`, as
`tests/bats/helpers/setup.bash` records.

**The demo scripts.** `examples/demo-mitigations-curl.sh` builds the
walkthrough's workspace and `examples/demo-enterprise-curl.sh` builds the
enterprise workspace. Each takes the frontend address as its first argument,
`http://localhost:18080` by default, and ends with a line of this form:

```
Open in app   : http://localhost:18080/w/<key>
```

**How a test can find an element.** Most controls already carry an
accessible name. A button with text is named by its text. An icon button
carries a `title`, as the mirror toggle in `AnalyzeView.scala` does with
`title <-- mirror.map { ... }`. `Switch` wraps its checkbox in a `label`
with the switch's text, so the checkbox is named by that text. The card's
grid is a `table` with a header row of column titles and one row per node.
A grid cell's control is `CurveSampleToggle`, a button whose `aria-pressed`
says whether it is on, off or partly on.

Three things carry no name. The cards are `div`s built by `BranchCard`, so a
test cannot tell the baseline card from a comparison card except by CSS
class. The charts are `div`s built by `LECChartView`. And nothing says
whether a chart is still being drawn: `ChartFramesView` marks a frame being
drawn with the class `chart-frame--pending` only.

**How a chart is drawn.** `vegaEmbed` draws each chart with the SVG renderer,
so every curve and every marker is an element in the page.

---

## 4. Design

### 4.1 One run, step by step

`tests/bats/run-suites.sh U` runs the suite. It first builds the server and
frontend images, as it does for every suite. It then calls
`tests/browser/run-browser-suite.sh`, which does five things:

1. clears the `register` compose stack, as before every BATS suite;
2. starts the persistent stack with the frontend;
3. runs both demo scripts inside `local/bats-runner:1.14` and keeps each
   script's `Open in app` address;
4. runs the tests inside `local/browser-runner:<tag>`, passing the two
   addresses as the variables `WALKTHROUGH_URL` and `ENTERPRISE_URL`;
5. tears the stack down with its volumes, whatever step 4 returned.

The tests run one at a time (`workers: 1`). Checks 28, 29 and 32 change the
walkthrough's tree on a scenario `scratch`, and two tests changing one
workspace at once would see each other's changes.

Each test opens a new browser context. A browser context is Playwright's
name for a fresh browser profile: no cookies, no storage, no history. A test
therefore never inherits a card, a column or a checked box from the test
before it. A test that needs a comparison card adds it in its own steps.

### 4.2 How a test finds what it judges

A test locates each element by its accessible role and name, the way a
screen reader announces it. Playwright's `getByRole` does this. The helpers
of §5.5 give each lookup one name:

- a card is `getByRole('region', { name: 'Baseline card' })`, or the n-th
  `getByRole('region', { name: 'Comparison card' })`;
- a grid cell is the cell in the card's table whose row holds the node's
  name and whose column is the one under the header with the column's title;
- a chart is `getByRole('region', { name: 'Loss exceedance curves' })`, or a
  side-by-side panel's chart named after its card.

A test waits for a chart to finish drawing before it reads the chart. It
waits until no element inside the chart carries `aria-busy="true"`. §5.3
adds that attribute.

### 4.3 How a test reads a chart

A curve is a Vega line mark, drawn as a `path` element inside a group with
the class `mark-line`. A marker is a Vega point mark, drawn as a `path`
element inside a group with the class `mark-symbol`. The legend's entries
are text elements inside the group with the class `role-legend`. These class
names are Vega's own. They do not change between draws, and they change only
when the pinned Vega version moves.

Three readings follow:

- **how many curves are drawn**: the number of line paths;
- **a curve's colour**: the path's `stroke` attribute;
- **a marker's shape**: the path's `d` attribute. A circle is drawn with arc
  commands (`A`), a square with four straight segments, a triangle with
  three.

These three readings are premises P2 and P3 of §6. The first test of
phase 1 checks them.

### 4.4 How a test judges a colour

The checks name colours by family: "a shade of orange", "a shade of aqua".
`CardPalette` in `modules/app/src/main/scala/app/chart/` holds each family's
shades as hex values. A test judges a family by hue band. A colour is in a
family when its hue lies inside that family's band. Each band is derived
from `CardPalette` by one rule: the lowest hue among the family's shades
minus 10 degrees, to the highest plus 10 degrees. The margin of 10 degrees is
chosen here. It keeps neighbouring families apart, and `colours.spec.ts`
fails if two bands overlap.

Two checks judge a relation and not a family. Check 35 says the Residual
curve "and its cell take the colour". A test compares the cell's
`--curve-colour` with the curve's `stroke` for equality.

### 4.5 What the stack's keys mean for test output

A workspace key is the secret that opens a workspace (`docs/dev/CONCEPTS.md`,
6.2). The two workspace addresses carry keys, and a failed test's trace
records the page address. Step 5 of §4.1 tears the stack down with
`down -v`, which deletes the store's volume. So every key in a trace names a
workspace that no longer exists once the run ends. The traces are written to
`tests/browser/test-results/`, which `.gitignore` lists.

---

## 5. Exact content

### 5.1 The runner image: `containers/dev/Dockerfile.browser-runner`

This is the content for the recommended option of BTH-D-2: Alpine 3.24,
Chromium from Alpine's package branch, and the Node base the frontend image
already pins. The base line is the one `containers/prod/Dockerfile.frontend-prod`
carries.

```dockerfile
# ============================================================================
# Browser test runner — runs suite U against the compose stack
# ============================================================================
# Contains: Node and npm (from the base), Chromium and its fonts (Alpine
#           packages), and the test library installed from
#           tests/browser/package-lock.json with npm ci.
# Reaches the app over the host's network; drives no Docker daemon.
#
# Build:  docker build -f containers/dev/Dockerfile.browser-runner \
#           -t local/browser-runner:<PLAYWRIGHT_VERSION> .
# ============================================================================

# The Node base the frontend image pins, so every place npm runs uses the Node
# that tests/browser/package.json's engines field names (ADR-020 §1, §9).
FROM node:26.13.1-alpine3.24@sha256:6bd9ab43c0ec0190ca7b2d193906cb8b7edf6e7f4afa43ddeccd6452710bffb5

LABEL maintainer="risquanter"
LABEL description="Browser test runner for suite U"

# Chromium and a font set for its text, exact revisions from the Alpine 3.24
# branch (ADR-020 §1). Revisions chosen at finalization with
# `apk policy chromium font-noto`.
RUN apk add --no-cache \
    chromium=<CHROMIUM_REVISION> \
    font-noto=<FONT_NOTO_REVISION>

# The test library, exactly as tests/browser/package-lock.json locks it.
# ignore-scripts in tests/browser/.npmrc blocks install scripts (ADR-020 §3),
# so no browser is downloaded: the tests launch the Chromium above.
WORKDIR /opt/browser-tests
COPY tests/browser/package.json tests/browser/package-lock.json tests/browser/.npmrc ./
RUN npm ci

ENV CHROMIUM_PATH=/usr/bin/chromium-browser

# Non-root, as the other images (UID 65532).
RUN addgroup -g 65532 -S browser && \
    adduser -u 65532 -S -G browser -h /opt/browser-tests -s /bin/sh browser
USER 65532

ENTRYPOINT ["npx", "playwright", "test"]
```

### 5.2 The test project: `tests/browser/`

`tests/browser/package.json`:

```json
{
  "name": "register-browser-tests",
  "version": "0.1.0",
  "private": true,
  "type": "module",
  "engines": { "npm": "11.20.0", "node": "26.13.1" },
  "devDependencies": {
    "@playwright/test": "<PLAYWRIGHT_VERSION>"
  }
}
```

`<PLAYWRIGHT_VERSION>` is chosen at finalization: the newest version
published at least 14 days earlier (ADR-020 §10), found with
`npm view @playwright/test time --json`. The user runs ADR-020 §8's sequence
to produce `package-lock.json`.

`tests/browser/.npmrc` holds the same four settings as `modules/app/.npmrc`:

```ini
# Supply chain hardening — see ADR-020
ignore-scripts=true
save-exact=true
legacy-peer-deps=true
engine-strict=true
```

`tests/browser/playwright.config.ts`:

```ts
import { defineConfig } from '@playwright/test';

/** Suite U runs one test at a time: checks 28, 29 and 32 change the
  * walkthrough's tree, and a second test would see the change. */
export default defineConfig({
  testDir: './specs',
  workers: 1,
  retries: 0,
  /** A chart draws within a few seconds on the development machine; 30 s
    * is chosen here as the bound for one test. */
  timeout: 30_000,
  outputDir: './test-results',
  use: {
    launchOptions: { executablePath: process.env.CHROMIUM_PATH },
    trace: 'retain-on-failure',
    /** The development machine's browser window size, chosen here so that
      * the side-by-side layout shows two panels. */
    viewport: { width: 1600, height: 1000 },
  },
});
```

`retries: 0` is chosen here: a test that passes only on a second try has a
waiting defect, and a retry would hide it.

### 5.3 The app: names and the drawing state

These are the only changes to the app. None changes what a user sees.

**`BranchCard`** gains a name, and its two defaulted parameters lose their
defaults. A default lets a caller leave a choice unwritten, and both callers
already write both values.

```scala
object BranchCard:

  /** The ARIA role that makes a card a named landmark, a contract with the
    * browser's accessibility tree. */
  private val RegionRole: String = "region"

  /** @param name          The card's accessible name
    * @param header        ... (unchanged)
    * @param body          ... (unchanged)
    * @param initiallyOpen Whether the card starts expanded
    * @param expandOn      Each event expands the card
    */
  def apply(
    name:          String,
    header:        HtmlElement,
    body:          HtmlElement,
    initiallyOpen: Boolean,
    expandOn:      EventStream[Unit]
  ): HtmlElement
```

The root `div` gains `role := RegionRole` and `aria.label := name`.

**`LECChartView`** gains a name:

```scala
  def apply(
      name:        String,
      specSignal:  Signal[LoadState[js.Dynamic]],
      frames:      ChartFrames,
      hoverBridge: ChartHoverBridge,
      paramStore:  ChartParamStore
  ): HtmlElement
```

Its root element gains `role := RegionRole` and `aria.label := name`, with
`RegionRole` declared in `LECChartView`'s companion as in `BranchCard`.

**`ChartFrames`** gains one predicate in its companion:

```scala
  /** Whether a frame is still being drawn.
    * {{{
    * drawing(List(ChartFrame(0, a, true), ChartFrame(1, b, false)))   // true
    * drawing(List(ChartFrame(0, a, true)))                            // false
    * }}}
    */
  def drawing(frames: List[ChartFrame]): Boolean = frames.exists(!_.drawn)
```

**`ChartFramesView`**'s cell gains
`aria.busy <-- frames.frames.map(ChartFrames.drawing)`. Its signature does
not change.

**`AnalyzeView`**'s companion gains the names:

```scala
  /** The accessible names of the cards and charts. */
  private[views] val BaselineCardName: String   = "Baseline card"
  private[views] val ComparisonCardName: String = "Comparison card"
  private[views] val CurvesName: String         = "Loss exceedance curves"
  private[views] def panelCurvesName(cardName: String): String = s"$cardName curves"
```

`TERMINOLOGY.md` names the loss exceedance curve (1.7). It has no term for
a card. The names say what the element is in ordinary words.

Every comparison card carries the same name, and a test picks one by
position. A number in the name would follow the slot's pool index, which
does not follow the order on screen after a card is removed.

The private `chartPanel` gains `name: String` as its first parameter and
passes it to `LECChartView`. The overlay chart passes `CurvesName`. The
baseline's panel passes `panelCurvesName(BaselineCardName)`, and each slot's
panel passes `panelCurvesName(ComparisonCardName)`.

### 5.4 Structure check and family search

```
No action (none): `BranchCard.apply`, `LECChartView.apply` and
  `chartPanel` gain a plain parameter. No operation is added.
No action (none): `ChartFrames.drawing` is a predicate over a list. Tested
  with the empty list, which gives false, and with one frame being drawn,
  which gives true.
No action (keep): `ChartFrames.drawing` stays a new function. The nearest
  member is `ChartFrames.settle`, which finds one frame by number. No
  member asks whether any frame is being drawn:
  `grep -rn "exists(!_.drawn)\|drawn)" modules/app/src/main/scala` returns
  only `ChartFrames.receive`'s `filter(_.drawn)`.
No action (keep): the four names stay new constants. The one accessible
  name in the app is `Sidebar`'s literal `aria.label := "Risquanter logo"`,
  which names the logo. `grep -rn "aria.label" modules/app/src/main/scala`
  returns only that line.
No action (keep): `RegionRole` stays a new constant in each of the two
  companions. The nearest member is `Switch.SwitchRole`, which names
  another role.
```

### 5.5 The test helpers: `tests/browser/helpers/app.ts`

```ts
import { Locator, Page } from '@playwright/test';

/** The walkthrough's and the enterprise workspace's addresses, from the run
  * script. A missing variable fails the run before any test. */
export const WalkthroughUrl: string;
export const EnterpriseUrl: string;

/** Opens a workspace address and chooses Analyze. */
export async function openAnalyze(page: Page, workspaceUrl: string): Promise<void>;

/** The baseline card, and the n-th comparison card counted from 0. */
export function baselineCard(page: Page): Locator;
export function comparisonCard(page: Page, n: number): Locator;

/** Chooses a scenario and then a tree on a card. */
export async function chooseScenarioAndTree(card: Locator, scenario: string, tree: string): Promise<void>;

/** The control of the cell under `column` in the row of `node`. */
export function cell(card: Locator, node: string, column: string): Locator;

/** The overlay chart, and a side-by-side panel's chart. */
export function curvesChart(page: Page): Locator;
export function panelChart(page: Page, cardName: string, n: number): Locator;

/** Resolves once no element in the chart is being drawn. */
export async function settled(chart: Locator): Promise<void>;

/** The drawn curves, the drawn markers and the legend's entries. */
export function curves(chart: Locator): Locator;
export function markers(chart: Locator): Locator;
export function legendEntries(chart: Locator): Locator;

/** Types a query into the query pane and clicks Run. Resolves once the
  * result card shows. */
export async function runQuery(page: Page, query: string): Promise<void>;
```

`tests/browser/helpers/colours.ts` holds the hue bands of §4.4 and one
function:

```ts
/** Whether a CSS colour's hue lies in the named family's band. */
export function inFamily(colour: string, family: Family): boolean;
```

`Family` is a union of the family names `CardPalette` declares.

### 5.6 The run script and the suite letter

`tests/bats/run-suites.sh` gains one arm. `all` keeps its meaning, so suite
U runs only when named:

```bash
    U)   suites+=("U") ;;
```

and its loop runs `tests/browser/run-browser-suite.sh` for that entry in
place of the BATS runner. The usage lines at the top of the file and the
error message name `U`.

`tests/browser/run-browser-suite.sh`:

```bash
#!/usr/bin/env bash
# Runs suite U: starts the persistent stack, builds the two demo workspaces,
# runs the browser tests against them, and tears the stack down with its
# volumes whatever the tests returned.
set -euo pipefail
cd "$(dirname "$0")/../.."

docker compose -p register down -v --remove-orphans 2>/dev/null || true
trap 'docker compose --profile persistence --profile frontend --env-file .env.irmin down -v' EXIT
docker compose --profile persistence --profile frontend --env-file .env.irmin up -d --wait

# The demo scripts need bash, curl and jq, which the BATS runner holds.
demo() {
  docker run --rm --network host --entrypoint bash \
    -v "$(pwd)":"$(pwd)" -w "$(pwd)" local/bats-runner:1.14 "$1" \
    | sed -n 's/.*Open in app *: *//p'
}
walkthrough_url=$(demo examples/demo-mitigations-curl.sh)
enterprise_url=$(demo examples/demo-enterprise-curl.sh)
: "${walkthrough_url:?the walkthrough demo printed no address}"
: "${enterprise_url:?the enterprise demo printed no address}"

app_version=$(sed -n 's/^APP_VERSION=//p' .env)
docker run --rm --network host \
  -e WALKTHROUGH_URL="$walkthrough_url" -e ENTERPRISE_URL="$enterprise_url" \
  -v "$(pwd)/tests/browser/specs":/opt/browser-tests/specs:ro \
  -v "$(pwd)/tests/browser/helpers":/opt/browser-tests/helpers:ro \
  -v "$(pwd)/tests/browser/playwright.config.ts":/opt/browser-tests/playwright.config.ts:ro \
  -v "$(pwd)/tests/browser/test-results":/opt/browser-tests/test-results \
  local/browser-runner:<PLAYWRIGHT_VERSION>
```

`app_version` is read so the script can print which images it tested. The
print line is written in phase 1.

### 5.7 The tests

Each test carries out one MTR check, as the check reads when MTR closes. A
test's title says what it shows, in the check's words, and carries no check
number: a test name is code, and code names no plan. The table below is the
mapping, and it lives here only.

| Spec file | MTR checks |
|---|---|
| `specs/grid.spec.ts` | 3, 5, 6, 7, 8, 9 |
| `specs/mirror-and-copy.spec.ts` | 10, 11, 12, 13; the added checks on a mirrored card expanding and on the blue box |
| `specs/node-limit.spec.ts` | 14, 15 |
| `specs/comparison-cards.spec.ts` | 16, 17, 18 |
| `specs/query.spec.ts` | 19, 20, 21, 22, 23, 24 |
| `specs/comparison-fill.spec.ts` | 25, 26, 27, 28, 29 |
| `specs/pinned-baseline.spec.ts` | 30, 31, 32 |
| `specs/colours-and-cells.spec.ts` | 33, 34, 35, 36, 37, 38, 40, 46, 47, 48, 49, 50, 51 |
| `specs/highlight-and-switches.spec.ts` | 42, 43, 45, 55 |
| `specs/hover-texts.spec.ts` | 52 |
| `specs/scenario-control.spec.ts` | 53, 54 |
| `specs/charts.spec.ts` | the added checks on one legend and on no white area |
| `specs/name-click.spec.ts` | the added check on a click on a node's name |
| `specs/colours.spec.ts` | none: it checks that no two hue bands of §4.4 overlap |

Check 4 is a setup step and is the helper `chooseScenarioAndTree`. Checks 1,
2 and the teardown are the run script's steps 2 and 5. Checks 39, 41 and 44
are replaced by Part H and have no test. Checks 46 and 54 are judgement
checks, and BTH-D-5 decides their form.

Check 19 shows the form one test takes:

```ts
test('a query run checks its matches, and an uncheck keeps the marks', async ({ page }) => {
  await openAnalyze(page, WalkthroughUrl);
  const card = baselineCard(page);
  await chooseScenarioAndTree(card, 'with-controls', 'Regional Bank Risk Register');

  await runQuery(page, QueryA);
  await expect(cell(card, 'Cloud Outage', 'Inherent')).toHaveAttribute('aria-pressed', 'true');
  // ... the other two leaves, then their marks
  await settled(curvesChart(page));
  await expect(curves(curvesChart(page))).toHaveCount(3);

  await cell(card, 'Payment Fraud', 'Inherent').click();
  await settled(curvesChart(page));
  await expect(curves(curvesChart(page))).toHaveCount(2);
  // ... the marks stay on all three leaves; the remaining rows of the table
});
```

`QueryA` is the query MTR's browser checks state under "The data", declared
once in `helpers/queries.ts` with `QueryB` and the residual query.

---

## 6. Premises and how each is checked

**P1. Playwright drives Alpine's Chromium.** Playwright's documentation lists
Ubuntu and Debian as the supported systems, and its own browser builds need
glibc. Alpine uses musl. Launching the Chromium from Alpine's packages
through `executablePath` is not checked. Phase 1's first test settles it. If
it fails, the runner image takes the other option of BTH-D-2.

**P2. A curve and a marker are SVG paths under Vega's mark classes.** The
classes `mark-line` and `mark-symbol` are not checked against Vega 6.4.0.
Phase 1's first test counts the curves of one drawn chart.

**P3. A marker's shape can be read from its path.** Not checked. Phase 1's
first test draws one curve under Inherent and one under a column, and reads
the circle and the square from their paths.

If P2 or P3 fails, the chart readings need another source, and that is a
decision at that point.

---

## 7. ADR alignment

- **ADR-020 (supply chain).** Compliant. `@playwright/test` is pinned
  exactly, after the 14-day cooldown, and installed by the user through §8's
  sequence, then checked with `npm audit signatures`. The base image is
  digest-pinned. Chromium and the fonts are exact Alpine revisions, which the
  apk waiver of §10 covers. The image joins the Alpine 3.24 branch, as §1
  asks of a new base image. Playwright's publisher is Microsoft, an
  established organisation under §11.
- **ADR-026 (container images).** Compliant in placement and naming: a test
  image in `containers/dev/`, named `Dockerfile.{service}-{tier}` in the
  bats-runner's form. §1 says "A third image, `local/bats-runner:1.14`, is
  neither", so its text becomes stale (§9).
- **ADR-019 (frontend components).** Compliant. `BranchCard` and
  `LECChartView` take their name as a parameter and own no new state.
- **ADR-037 (constants and closed sets).** Compliant. The names and the two
  role values are named constants in their owners' companions (§3). §4 of
  the record forbids a defaulted `Option` only. Removing `BranchCard`'s two
  defaults follows the project's code-style rule that a parameter has no
  default value, which binds a signature being changed.
- **ADR-011 (imports).** Compliant: no new import outside the top of a file.
- **ADR-025 (browser addresses).** Compliant. The tests open `/w/<key>` as a
  user does.
- **ADR-027 (the frontend's nginx).** Not touched. The tests reach the app
  through it.
- **ADR-022 (secret handling).** Compliant, by §4.5. A key reaches only a
  trace of a stack that `down -v` deletes, and no server log.

---

## 8. Open decisions

Each is ruled at the finalization session. Each recommendation is mine.

### BTH-D-1 — Real browser or simulated document

**Goal.** Choose what runs the tests.

A test would carry out 57 MTR checks: checks 3 and 5 to 55, and the five
added. Checks 1, 2 and 4 are setup steps. Part H replaced three of the 57, so
54 are in force.

**Option A: a real browser (Playwright with headless Chromium).** It reaches
52 of the 54 in full, layout included, against the real server and data. The
other two are the judgement checks of BTH-D-5. Example: check 8 scrolls the table and measures that the header row
stays at the top. Cost: a runner image and a second language in the
repository (BTH-D-3).

**Option B: a simulated document (jsdom inside `sbt app/test`).** It reaches
36 checks in full and the state part of 16 more, with the server replaced by
stubs. Example: check 8 cannot run, and check 19 asserts what the app does
with three given matches without asking the server. Cost: stubs for every
state class's requests, and the ES module question of the test environment,
which is not checked.

**My recommendation: A,** under the condition that P1 holds or the official
image is accepted. Pros: it covers layout, runs the real query engine, and
does not depend on the state classes' constructors, which MDV changes. Cons:
more supply chain and a slower tier.

### BTH-D-2 — The runner image's base

**Goal.** Choose where Chromium and Node come from.

**Option A: Alpine with Chromium from the package branch (§5.1).** It joins
the one Alpine branch, reuses the frontend's Node pin, and the apk waiver
covers Chromium. Cost: P1 is not checked, and Playwright does not support
it.

**Option B: Microsoft's Playwright image** (`mcr.microsoft.com/playwright`,
Ubuntu). Supported, with matching browser builds. Cost: it leaves the Alpine
branch, which ADR-020 §1 then has to state, and its Node is not the pinned
26.13.1, so `engine-strict` refuses the install unless `tests/browser` pins
that image's Node.

**My recommendation: A,** if phase 1's first test passes. B otherwise.

### BTH-D-3 — The language of the tests

**Option A: TypeScript with Playwright Test.** Playwright's own runner, with
waiting, assertions and traces. Cost: a second language in the repository.

**Option B: Scala.js driving Playwright through facades.** One language.
Cost: facades for the library's interface, written and kept up by hand,
about a week more.

**My recommendation: A.** The tests are short scripts with no domain types,
and the facades would be more code than the tests.

### BTH-D-4 — How tests find elements

**Option A: accessible roles and names (§4.2, §5.3).** Four app files gain
names, and screen readers gain them too. Cost: a renamed label breaks a
test.

**Option B: `data-testid` attributes.** Independent of visible text. Cost: a
test-only attribute on many elements, and a new closed set of identifiers.

**Option C: CSS classes as they are.** No app change. Cost: a style rename
breaks tests.

**My recommendation: A.**

### BTH-D-5 — The two judgement checks

**Option A: stand-ins.** Check 46 becomes a lightness bound on every curve
colour. Check 54 becomes a screenshot compared with one the user approved.
**Option B: they stay by hand,** two checks in place of 57.

**My recommendation: B for check 54 and A for check 46.** MDV replaces the
Design view, so an approved screenshot of it would be thrown away. A
lightness bound on curve colours outlives MDV.

### BTH-D-6 — Whether suite U is a required tier

**Option A: required at BATS timing.** It runs when BATS runs, at the end of
a plan phase and after a set of review fixes, and the work is not done until
it is green. The hand checks it covers are no longer carried out.
**Option B: run on request.** The hand checks stay the gate.

**My recommendation: A.** Option B keeps the cost this plan exists to
remove.

### BTH-D-7 — Order against MDV

**Option A: this plan before MDV.** MDV writes its browser checks as tests
from the start, and its new views carry names from their first version.
**Option B: MDV first.** The mitigation interface work starts sooner. Its
checks are carried out by hand and become tests afterwards.

**My recommendation: A.**

### BTH-D-8 — Later plans write their checks as tests

**Option A: yes.** A plan that changes the app states each browser check as
a test of suite U, and keeps a hand check only for judgement. The wording
belongs in the `plan-protocol` skill, register's column, item 5, which the
user edits. **Option B: no.** Each plan decides.

**My recommendation: A,** once BTH-D-6 is ruled A.

---

## 9. Document impact

`TERMINOLOGY.md` and `CONCEPTS.md`: no passage becomes stale.

These passages become stale, each by the decision named:

- `docs/dev/decision-records/ADR-026-container-image-strategy.md` §1 ("A
  third image ... is neither"), §2's folder tree and the Implementation
  table: a fourth image. By the plan as a whole. The amendment is written
  in this plan when BTH-D-2 is ruled.
- `docs/dev/decision-records/ADR-020-supply-chain-security.md` §1: only under
  BTH-D-2 option B, which leaves the Alpine branch.
- `docs/dev/TESTING.md`: the tiers gain suite U. By BTH-D-6.
- `docs/dev/VERSION-UPGRADE-PROTOCOL.md`: a new npm project and a new image
  to rebuild. By the plan as a whole.
- `docs/dev/DOCKER-DEVELOPMENT.md`: the runner image's build command.
- `.claude/skills/register-dev/SKILL.md`, "When each tier runs" and "BATS
  Smoke Tests": suite U. By BTH-D-6. The user edits this file, and the
  agent hands the edit over in the hand-edit form.
- `docs/dev/plans/PLAN-MITIGATION-DESIGN-VIEW.md`, its status line, which
  names the plans it waits for. By BTH-D-7 option A. MDV is a plan not yet
  implemented, so the change is presented to the user.

---

## 10. Phases

**Phase 1 — the runner and one test.** The image, the test project, the run
script and one test that opens the walkthrough, draws `Cyber` under Inherent
and under A, and reads two curves, a circle and a square. It settles P1, P2
and P3.

**Phase 2 — the names.** §5.3's app changes, with the `ChartFrames.drawing`
tests.

**Phase 3 — the tests.** The spec files of §5.7, in the table's order.

---

## 11. Files

Every file below goes on the inventory.

Created:

- `containers/dev/Dockerfile.browser-runner`
- `tests/browser/package.json`
- `tests/browser/package-lock.json` (written by the user's install)
- `tests/browser/.npmrc`
- `tests/browser/playwright.config.ts`
- `tests/browser/run-browser-suite.sh`
- `tests/browser/helpers/app.ts`
- `tests/browser/helpers/colours.ts`
- `tests/browser/helpers/queries.ts`
- each spec file of §5.7

Changed:

- `modules/app/src/main/scala/app/components/BranchCard.scala`
- `modules/app/src/main/scala/app/views/LECChartView.scala`
- `modules/app/src/main/scala/app/views/ChartFramesView.scala`
- `modules/app/src/main/scala/app/state/ChartFrames.scala`
- `modules/app/src/main/scala/app/views/AnalyzeView.scala`
- `modules/app/src/test/scala/app/state/ChartFramesSpec.scala`
- `tests/bats/run-suites.sh`
- `.gitignore`
- the documents of §9

---

## 12. Verification

```bash
sbt app/compile                                   # pass
sbt app/test                                      # pass, with the ChartFrames.drawing tests
sbt 'commonJVM/test; server/test; tmCheck/test'   # pass
sbt serverIt/test                                 # pass, after the Docker cleanup
docker build -f containers/dev/Dockerfile.browser-runner \
  -t local/browser-runner:<PLAYWRIGHT_VERSION> .  # builds
tests/bats/run-suites.sh C A U                    # every suite passes
```

`ChartFramesSpec` gains two cases: `drawing` of the empty list is false, and
`drawing` of a drawn frame and a frame being drawn is true.

Suite U passes when every test of §5.7 passes, in one run, with no retry.
