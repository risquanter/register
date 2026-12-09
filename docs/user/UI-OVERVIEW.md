# Risquanter Register — UI Overview

This guide explains how the Analyze view shows its data, one topic per section. For a guided tour of the view, see [MITIGATION-WALKTHROUGH.md, step 11](MITIGATION-WALKTHROUGH.md#step-11--examine-the-mitigations-in-the-browser).

## Curve colours

A curve's colour says which card drew it and under which column. Nothing else changes a curve's colour, except a colour you pick yourself.

A curve is one node of the tree under one column of a card. A column is a [selection](TERMINOLOGY.md#45-selection), the set of mitigations the curve is computed under.

### What each visual sign means

| Sign | Meaning |
|---|---|
| The colour family of a curve | The card the curve belongs to, and the column it is under. Each column of a card has a family of its own. |
| The shade inside the family | Nothing by itself. It tells one node's curve from another's. Only the four lightest shades of a family are used, so no curve is dark. |
| The marker shape on a curve | The column: a circle for **Inherent**, an upward triangle for **Residual**, and one further shape for each column of your own. |
| A yellow **Inherent** cell in the card | The card's last query run matched this node. |

A colour never says who checked a control. A curve the query drew and a curve you drew yourself look the same.

### The colours of each card

The Analyze view holds up to three cards. Each has a palette, which names one colour family for each column:

| Card | Inherent | Residual | A | B | C | D | E | F |
|---|---|---|---|---|---|---|---|---|
| First | Orange | Aqua | Lime | Red | Purple | Green | Blue | Pink |
| Second | Tangerine | Emerald | Blue | Lemon | Purple | Pink | Lime | Aqua |
| Third | Purple | Pink | Green | Yellow | Aqua | Tangerine | Blue | Red |

Within one card, no two columns share a family. Across cards, no family is used twice among Inherent, Residual, A and B. The families of C to F may repeat a family of another card.

### Seeing what a query matched

A query's matches are shown in two places.

In the card, the **Inherent** cell of each matched node is yellow. The cell stays yellow while its control is unchecked, so the mark shows the match and not the curve.

On the chart, the matches are shown on demand. The chart's control panel, at the left of the chart, has a **Highlight query matches** switch. While it is on, every curve of a matched node keeps its full colour and all other curves are faded. Switching it off returns every curve to full colour. No curve changes colour at any point.

The pointer over a curve or over its cell takes over while it rests there: that curve is drawn in full and the others fade. The switch is disabled while no card draws a curve of a matched node.

An example on the first card. The card draws `Outage`, which you checked yourself. A query then matches `Fraud` and `Cyber` and checks their **Inherent** controls. You check `Fraud` under **Residual** as well.

| Curve | Colour | With the highlight on |
|---|---|---|
| `Outage` | orange | faded |
| `Cyber` | orange, perhaps another shade | full colour |
| `Fraud` | orange, perhaps another shade | full colour |
| `Fraud (Residual)` | aqua, triangle markers | full colour |

### The controls of a card's table

Every cell that draws or applies something holds the same control: a framed box with the column's marker. The marker is faint while the control is unchecked. While it is checked, the box shows a short line with the marker, in colour.

- **In a node's row**, the control draws that node's curve under the column. Beside it stands a second framed box holding a square. The square is empty while the curve is not drawn, and filled with the curve's colour while it is.
- **In a mitigation's row**, under a column of your own, the control applies the mitigation in that column's selection. It draws nothing. Under **Inherent** and **Residual** a mitigation's row is empty, because Inherent applies no mitigation and Residual applies all of them.
- **A mitigation's line in the Mitigations section** shows its control at half strength, in a dashed frame, while the mitigation is applied at only some of the nodes it is scoped at. A click then applies it at all of them.

Hovering over a control says what a click on it does.

### Switches

A setting that takes effect the moment you change it is a switch: the controls of the chart's control panel, **Pin curves** on a card, the instant validation of the query pane, and **Show preview** on the Design view's leaf form. Every switch of the chart's control panel is off when the view opens.

### The name of a curve

Move the pointer over a curve, or over its cell in the card. The curve's name is drawn above it on the chart, in the curve's colour. The name is the one the legend shows.

The name stands near the left end of the curve, at a height where no label of the chart is drawn. A curve that starts high on the chart carries its name where it has fallen to about four fifths of the axis. A curve that starts lower carries it where it has fallen to about a fifth. The percentile and AAL labels, and the no-loss line, stay clear of the name whichever of them are switched on.

### Picking a colour

Click the filled square beside a checked control to pick a colour for that one curve. A picked colour replaces the automatic one, and the curve keeps it through later query runs. Removing the curve's column forgets the colour.

### Changing a card's palette

A card's header ends with a framed box holding two squares, in the colours of its Inherent and Residual families. Click it to give the card another of the three palettes. In the **Overlay** chart, which draws all cards together, the palette therefore says which card a curve comes from. In the **Side by side** layout each card has its own chart.

## Choosing a scenario and a tree

A scenario is a branch of the whole workspace: it holds every tree the workspace had when the scenario was created, each as its own copy. A tree list is therefore the list of one scenario, and the scenario is chosen first.

Every card shows the scenario control and then the tree select. The scenario control is the one the Design view shows above the tree builder. In the Design view its menu also creates, deletes and merges scenarios. On a card its menu only picks one.

A new comparison card's scenario control reads **Choose a scenario**, and its tree select is disabled. Once you pick a scenario, the tree select lists that scenario's trees.
