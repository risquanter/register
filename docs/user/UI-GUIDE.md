# UI guide

This guide describes the browser app, one view at a time. The app is served at
http://localhost:18080 by the stack the README starts, and a workspace's own
address is `http://localhost:18080/w/<workspace key>`, which the example
scripts print at the end. The sidebar switches between the two views: **Design**
builds a tree, and **Analyze** reads its figures.

For a guided sequence through both views, see
[Guided tour, step 11](GUIDED-TOUR.md#step-11--examine-the-mitigations-in-the-browser).
What to enter for a risk is explained in the [Modelling guide](MODELLING-GUIDE.md).

## The Design view

The Design view is where a tree is built and changed. Its form is headed
**Risk Tree Builder**, and the **Tree Preview** beside it shows the tree as it
stands.

A tree has one root, which is a portfolio. A [portfolio](TERMINOLOGY.md#12-portfolio)
has no figures of its own: its loss is the sum of its children's losses. A leaf
is one [risk](TERMINOLOGY.md#11-risk). Portfolios can be nested to any depth,
such as Third Party Risk, then Supplier Concentration, then Single-Source
Critical Components.

**Add Portfolio** opens a form with a name and a **Parent Portfolio**. **Add
Risk Leaf** opens the leaf form, which asks for:

- **Name** and **Parent Portfolio**;
- **Probability**, the chance the event happens in a year, between 0 and 1;
- **Distribution Type**, one of two ways to state the loss when the event
  happens:
  - **Lognormal (90% range)** takes a **Minimum Loss** and a **Maximum Loss**,
    read as the 5th and the 95th percentile of the loss;
  - **Metalog (expert estimate)** takes a list of **Percentiles** with the loss
    at each, and optionally a number of **Terms**.

**Show preview** draws the loss distribution the leaf's figures give, so the
shape can be checked before the leaf is submitted. **Submit Leaf** and **Submit
Portfolio** add the node to the tree in the form. **Create Risk Tree** saves a
new tree, and **Update Risk Tree** saves a change to an existing one.

### Scenarios

A scenario is a branch of the whole workspace: it holds every tree the
workspace had when the scenario was created, each as its own copy. The scenario
control above the tree builder picks the scenario the view works on. Its menu
also creates, deletes and merges scenarios. Scenarios need the persistent
stack.

### Reviewing an absolute statement

An [absolute statement](TERMINOLOGY.md#26-relative-and-absolute-statements) is a
mitigation that states one leaf's figures after a control, such as "with the
policy, the loss we bear is 1 to 5 million". When the tree holds any, the Design
view lists them under the tree preview, each with the leaf it was written
against and its figures. A statement whose leaf has been re-estimated since is
marked **stale**, because its figures were judged against the leaf as it was.

The list's **Edit** button opens a popup holding the statement's figures.
**Apply** records the edited figures, and the next save of the tree re-affirms
the statement against the leaf as it now is. **Cancel** closes the popup and
changes nothing.

## The Analyze view

The Analyze view draws [loss exceedance curves](TERMINOLOGY.md#17-loss-exceedance-curve)
and runs queries. Its **Load Trees** panel holds up to three cards. Each card
shows one tree, at one scenario and one point in history. The chart shows the
cards' curves either in one **Overlay** chart or **Side by side**, one chart per
card.

### Choosing a scenario and a tree

A tree list is the list of one scenario, so the scenario is chosen first. Every
card shows the scenario control and then the tree select. On a card, the
scenario control's menu only picks a scenario.

A new comparison card's scenario control reads **Choose a scenario**, and its
tree select is disabled. Once you pick a scenario, the tree select lists that
scenario's trees.

### The tree card is a table

The card's rows are the tree's mitigations and nodes. Its columns are
[selections](TERMINOLOGY.md#32-selection), each the set of mitigations a curve
is computed under. **Inherent** applies no mitigation and **Residual** applies
all of them. The `+` button adds up to six columns of your own, named `A` to
`F`.

Nothing is drawn until a box is checked. A box in a node's row draws that node's
curve under the column's selection, so one node can be compared under several
selections on one chart. A node keeps one colour in every column, and each
column has its own marker shape, shown in its title. A click on a column's title
hides or shows its curves. A card draws curves for at most 13 nodes.

### Mitigations in a card

The **Mitigations** section holds one line per mitigation in the order they
apply. Each line carries the mitigation's name and its stage, and the condition
it targets in its tooltip. Under a column of your own, the line's box applies
the mitigation across every node it reaches. A box shown half-filled means the
mitigation is applied at some of those nodes only. A line carries a warning when
its condition no longer fits the tree, and a **stale** badge when it is an
absolute statement whose leaf has changed. On the active tab's card, when it
shows the head of its branch, the badge is a link that opens the statement in
the Design view on that branch. The link is disabled while the Design view has
unsaved work, and its tooltip says to save that work first.

Under each node in the tree, one row per mitigation that reaches that node shows
whether each column applies it there. A box in that row applies or removes the
mitigation at that node alone, so a policy covering every leaf under a portfolio
can be tried on two of those leaves only. A node reached by a mitigation carries
a solid badge. A portfolio with a mitigation only somewhere below it carries a
faint one. Both list the mitigations in their tooltip.

### The controls of a card's table

Every cell that draws or applies something holds the same control: a framed box
with the column's marker. The marker is faint while the control is unchecked.
While it is checked, the box shows a short line with the marker, in colour.

- **In a node's row**, the control draws that node's curve under the column.
  Beside it stands a second framed box holding a square. The square is empty
  while the curve is not drawn, and filled with the curve's colour while it is.
- **In a mitigation's row**, under a column of your own, the control applies the
  mitigation in that column's selection. It draws nothing. Under **Inherent**
  and **Residual** a mitigation's row is empty, because Inherent applies no
  mitigation and Residual applies all of them.
- **A mitigation's line in the Mitigations section** shows its control at half
  strength, in a dashed frame, while the mitigation is applied at only some of
  the nodes it is scoped at. A click then applies it at all of them.

Hovering over a control says what a click on it does.

### Copy for compare

The ⧉ button on a card copies it into the next free comparison card: the same
branch, tree and point in time, with the source's columns and checked boxes. The
copy draws nothing until its branch, its point in time or its tree differs from
its source's. The button is disabled when every comparison card is in use.

### Queries

The query pane runs a [query](TERMINOLOGY.md#33-query) against a card's tree. A
query run checks the **Inherent** box of every node it matches, so the matches
are drawn on the chart. The [VQL reference](VQL-REFERENCE.md) explains the
language.

### Curve colours

A curve's colour says which card drew it and under which column. Nothing else
changes a curve's colour, except a colour you pick yourself.

| Sign | Meaning |
|---|---|
| The colour family of a curve | The card the curve belongs to, and the column it is under. Each column of a card has a family of its own. |
| The shade inside the family | Nothing by itself. It tells one node's curve from another's. Only the four lightest shades of a family are used, so no curve is dark. |
| The marker shape on a curve | The column: a circle for **Inherent**, an upward triangle for **Residual**, and one further shape for each column of your own. |
| A yellow **Inherent** cell in the card | The card's last query run matched this node. |

A colour never says who checked a control. A curve the query drew and a curve
you drew yourself look the same.

Each card has a palette, which names one colour family for each column:

| Card | Inherent | Residual | A | B | C | D | E | F |
|---|---|---|---|---|---|---|---|---|
| First | Orange | Aqua | Lime | Red | Purple | Green | Blue | Pink |
| Second | Tangerine | Emerald | Blue | Lemon | Purple | Pink | Lime | Aqua |
| Third | Purple | Pink | Green | Yellow | Aqua | Tangerine | Blue | Red |

Within one card, no two columns share a family. Across cards, no family is used
twice among Inherent, Residual, A and B. The families of C to F may repeat a
family of another card.

A card's header ends with a framed box holding two squares, in the colours of
its Inherent and Residual families. Click it to give the card another of the
three palettes. In the **Overlay** chart the palette therefore says which card a
curve comes from.

Click the filled square beside a checked control to pick a colour for that one
curve. A picked colour replaces the automatic one, and the curve keeps it
through later query runs. Removing the curve's column forgets the colour.

### Seeing what a query matched

A query's matches are shown in two places.

In the card, the **Inherent** cell of each matched node is yellow. The cell
stays yellow while its control is unchecked, so the mark shows the match and
not the curve.

On the chart, the matches are shown on demand. The chart's control panel, at the
left of the chart, has a **Highlight query matches** switch. While it is on,
every curve of a matched node keeps its full colour and all other curves are
faded. Switching it off returns every curve to full colour. No curve changes
colour at any point.

The pointer over a curve or over its cell takes over while it rests there: that
curve is drawn in full and the others fade. The switch is disabled while no card
draws a curve of a matched node.

An example on the first card. The card draws `Outage`, which you checked
yourself. A query then matches `Fraud` and `Cyber` and checks their **Inherent**
controls. You check `Fraud` under **Residual** as well.

| Curve | Colour | With the highlight on |
|---|---|---|
| `Outage` | orange | faded |
| `Cyber` | orange, perhaps another shade | full colour |
| `Fraud` | orange, perhaps another shade | full colour |
| `Fraud (Residual)` | aqua, triangle markers | full colour |

### The name of a curve

Move the pointer over a curve, or over its cell in the card. The curve's name is
drawn above it on the chart, in the curve's colour. The name is the one the
legend shows.

The name stands near the left end of the curve, at a height where no label of
the chart is drawn. A curve that starts high on the chart carries its name where
it has fallen to about four fifths of the axis. A curve that starts lower
carries it where it has fallen to about a fifth. The percentile and AAL labels,
and the no-loss line, stay clear of the name whichever of them are switched on.
AAL is the average annual loss.

### Switches

A setting that takes effect the moment you change it is a switch: the controls
of the chart's control panel, **Pin curves** on a card, the instant validation
of the query pane, and **Show preview** on the Design view's leaf form. Every
switch of the chart's control panel is off when the view opens.
