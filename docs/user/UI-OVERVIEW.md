# Risquanter Register — UI Overview

This guide explains how the Analyze view shows its data, one topic per section. For a guided tour of the view, see [MITIGATION-WALKTHROUGH.md, step 11](MITIGATION-WALKTHROUGH.md#step-11--examine-the-mitigations-in-the-browser).

## Curve colours

A curve's colour says which card drew it. Nothing else changes a curve's colour, except a colour you pick yourself.

A curve is one node of the tree under one column of a card. A column is a [selection](TERMINOLOGY.md#45-selection), the set of mitigations the curve is computed under.

### What each visual sign means

| Sign | Meaning |
|---|---|
| The colour family of a curve | The card the curve belongs to. The first card is orange. Each card you add with **+ Compare tree** has a family of its own. |
| The shade inside the family | Nothing by itself. It tells one curve of the card from another. |
| The marker shape on a curve | The column: a circle for **Inherent**, an upward triangle for **Residual**, and one further shape for each column of your own. |
| A yellow **Inherent** cell in the card | The card's last query run matched this node. |

A colour never says who checked a box. A curve the query drew and a curve you drew yourself look the same.

### Seeing what a query matched

A query's matches are shown in two places.

In the card, the **Inherent** cell of each matched node is yellow. The cell stays yellow while its box is unchecked, so the mark shows the match and not the curve.

On the chart, the matches are shown on demand. The chart's control panel, at the left of the chart, has a **Highlight query matches** switch. While it is on, every curve of a matched node keeps its full colour and all other curves are faded. Switching it off returns every curve to full colour. No curve changes colour at any point.

The pointer over a curve or over its cell takes over while it rests there: that curve is drawn in full and the others fade. The switch is disabled while no card draws a curve of a matched node.

An example. The card draws `Outage`, which you checked yourself. A query then matches `Fraud` and `Cyber` and checks their **Inherent** boxes. You check `Fraud` under **Residual** as well.

| Curve | Colour | With the highlight on |
|---|---|---|
| `Outage` | orange | faded |
| `Cyber` | orange, another shade | full colour |
| `Fraud` | orange, another shade | full colour |
| `Fraud (Residual)` | orange, another shade, triangle markers | full colour |

### Switches and boxes

A setting that takes effect the moment you change it is a switch: the controls of the chart's control panel, **Pin curves** on a card, the instant validation of the query pane, and **Show preview** on the Design view's leaf form. The boxes in a card's table are checkboxes, because each one selects what a column applies or what is drawn.

### Picking a colour

Move the pointer over a checked cell and click the swatch to pick a colour for that one curve. A picked colour replaces the automatic one, and the curve keeps it through later query runs. Removing the curve's column forgets the colour.

### Colours with several cards

Each card has its own colour family, shown on the card's header. Click the header's swatch to change the family. In the **Overlay** chart, which draws all cards together, the family therefore says which card a curve comes from. In the **Side by side** layout each card has its own chart, in that card's family.
