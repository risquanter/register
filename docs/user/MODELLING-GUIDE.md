# Modelling guide

This guide explains how to state a risk and a mitigation so that the figures
say what the expert believes. It needs no statistics: every input is a statement
in the expert's own terms. The fields are shown in the API's JSON. The Design
view's leaf form asks for the same things, as the [UI guide](UI-GUIDE.md)
describes.

## Stating a risk

A [risk](TERMINOLOGY.md#11-risk) is a leaf of the tree. It needs a name, a
likelihood and a loss distribution. Portfolios above it group risks, such as
business units, regions or categories of threat, and need only a name: a
portfolio's loss is the sum of its children's losses.

The **likelihood** is the top-level `probability` field: the chance the event
happens in the modelling period, a year. `0.2` means a 1-in-5 chance per year.

The [loss distribution](TERMINOLOGY.md#14-loss-distribution) says how large the
loss is when the event happens. It is the nested `distributionShape` object, and
it comes in two modes. Pick the one that matches how the expert states what they
know.

### A 90% range (`distributionType: "Lognormal"`)

Use this mode when the expert can give a credible range for the loss:

| Field | What it means |
|---|---|
| `minLoss` | The lower end of a **90% confidence interval** on the loss: "when this event happens, I would be surprised if the loss were below this." |
| `maxLoss` | The upper end of the same interval: "when this event happens, I would be surprised if the loss exceeded this." |

A cyber team says: "there is a 20% chance of a breach this year. If one happens,
we are 90% confident the damage falls between $500K and $8M."

```json
{
  "name": "Cyber Breach",
  "probability": 0.2,
  "distributionShape": {
    "distributionType": "Lognormal",
    "minLoss": 500000,
    "maxLoss": 8000000
  }
}
```

Risquanter fits a lognormal curve through the two bounds, read as the 5th and
the 95th percentile. The curve is skewed to the right and never negative, so a
loss below `minLoss` happens one time in twenty, and a loss above `maxLoss` one
time in twenty, with a long tail of rare, larger losses beyond it. The only rule
is that `minLoss` is below `maxLoss`.

### Several percentiles (`distributionType: "Metalog"`)

Use this mode when the expert can speak to several points of the loss, not only
a range:

| Field | What it means |
|---|---|
| `percentiles` | The levels the expert states, as fractions. `[0.25, 0.5, 0.75, 0.95]` means the 25th, 50th, 75th and 95th percentile. |
| `quantiles` | The loss at each of those levels, in the same order. |
| `terms` | Optional. The number of terms of the fitted curve. `null` fits one term per point, so the curve passes through every point given. |

An analyst says: "there is a 10% chance of a ransomware attack this year. If it
happens, only one time in twenty (P95) would the loss exceed $15M,
three-quarters of the time (P75) it stays below $4M, about half the time (P50)
below $1M, and only in one case out of four (P25) is it as low as $200K."

```json
{
  "name": "Ransomware",
  "probability": 0.1,
  "distributionShape": {
    "distributionType": "Metalog",
    "percentiles": [0.25, 0.5, 0.75, 0.95],
    "quantiles": [200000, 1000000, 4000000, 15000000],
    "terms": null
  }
}
```

Risquanter fits a metalog curve through the points. Between two and twenty
points are accepted, each higher than the one before in both percentile and
loss. A median and a 95th percentile are enough to start. Each further point the
expert can support sharpens the shape.

### Which mode to use

A range is the quicker statement: two numbers that an insurance or risk
committee already uses. Several percentiles carry more of what the expert knows,
such as a view on the median, a tail estimate or a regulatory threshold. The
Design view's **Show preview** draws the distribution either mode gives, so the
shape can be checked against what the expert meant.

## Choosing what a mitigation says

A [mitigation](TERMINOLOGY.md#21-mitigation) records a control's effect. "This
control dampens the losses" can mean several different things about the world.
Each one is written as a different `spec`, and each gives different figures.
Find the row that states what you believe the control does:

| What you believe | What to write |
|---|---|
| Every loss is proportionally smaller. | `LeafRelative`, with `severity` `{"op": "ScaleSeverity", "factor": f}` |
| The event happens less often. | `LeafRelative`, with `likelihood` `{"op": "Scale", "factor": f}` |
| The bad case is much better, and the typical case is a little better. | `LeafAbsolute`, replacing `Severity` with the range you now expect |
| No loss above a figure reaches you. | `ResultStage`, with `{"op": "CapLosses", "cap": n}` |
| You bear a fraction of every loss, and the rest is transferred. | `ResultStage`, with `{"op": "ScaleLosses", "factor": f}` |
| You bear the first part of every loss, and nothing beyond it. | `ResultStage`, with `{"op": "ApplyDeductible", "deductible": n}` |
| You bear the first part, a counterparty covers the next part up to a limit, and the rest is yours again. | `ResultStage`, with `{"op": "InsurancePolicy", "deductible": n, "limit": n}` |
| Every loss is smaller, and there is also a hard maximum. | Two mitigations: one `LeafRelative` with `ScaleSeverity`, and one `ResultStage` with `CapLosses` |
| You understand the loss better, and it is no smaller. | No mitigation. Re-estimate the leaf's bounds. |
| The risk no longer exists. | No mitigation. Delete the node. |

The fields of each kind are listed in the
[API guide](API-GUIDE.md#what-a-mitigation-holds). What each result-stage step
leaves you bearing is in
[the five result-stage operations](TERMINOLOGY.md#24-the-five-result-stage-operations).

A mitigation cannot remove a risk. Every factor is greater than 0, and an
absolute likelihood is greater than 0, because a control can fail. A risk that
has gone, because the system was retired or the business line exited, is deleted
from the tree.

Two pairs of rows are the ones most often confused.

### A measurement is not a mitigation

An assessment, a monitoring tool or an audit tells you more about a risk. It
does not make the loss smaller when the event happens. Recorded as a mitigation,
for example as a `ScaleSeverity` because the range now looks tighter, it lowers
the residual figures. The control is then credited with a reduction that came
from learning.

The question that decides it: after this control, if the event happens, is the
loss smaller? If the answer is "no, but we are more confident about how large it
is", re-estimate the leaf's bounds. The leaf then states what is now known, and
no control is credited with it.

### A lower upper bound and a cap are different claims

A `LeafAbsolute` statement with a lower `maxLoss` says that losses above the new
bound are less likely. They are still possible, one time in twenty, and larger
ones beyond that. A `CapLosses` step says that no loss above the cap reaches
you. Every trial whose loss would exceed the cap records the cap instead.

Both lower the figures, and usually only one is true of a given control. An
engineering change that makes bad outcomes rarer is a lower bound. A contract
that limits what you owe is a cap.

## Narrowing a leaf's range

A control can make an outcome more predictable as well as smaller: the worst
case improves more than the typical case. This is a change to the leaf's spread,
and `ScaleSeverity` does not make it.

A lognormal leaf's loss distribution has a spread, written σ (sigma, the
standard deviation of the loss measured on a logarithmic scale). The fit
computes it from the two bounds:

```
σ = (ln maxLoss − ln minLoss) / 3.29
```

The 3.29 is fixed by the fitting method. It is the distance, in standard
deviations, between the 5th and the 95th percentile of a normal distribution,
which is 2 × 1.645. The formula depends on the bounds only through their ratio,
`maxLoss / minLoss`. So:

- `ScaleSeverity` multiplies both bounds by one factor. The ratio stays the
  same, so the spread stays the same. Every loss moves down in the same
  proportion.
- Narrowing the range means changing the ratio. Write a `LeafAbsolute`
  statement that keeps `minLoss` and lowers `maxLoss` to the upper bound you
  believe after the control.

Here is one illustrative leaf, bounded at 1 000 and 50 000, under each:

| | bounds | σ | median | mean |
|---|---|---|---|---|
| the leaf as stated | 1 000 to 50 000 | 1.19 | 7 071 | 14 339 |
| `ScaleSeverity` with factor 0.6 | 600 to 30 000 | 1.19 | 4 243 | 8 603 |
| `LeafAbsolute`, `Severity` 1 000 to 7 071 | 1 000 to 7 071 | 0.59 | 2 659 | 3 173 |

The scaled leaf has the same spread at a lower level. The absolute statement
keeps the lower bound where it was and halves the spread.

Narrowing a range does not lower every loss. The fit places the 5th percentile
at `minLoss`, so keeping `minLoss` and lowering `maxLoss` turns the whole
distribution about that point. Losses above the 5th percentile fall, and the
smallest losses below it rise:

| percentile | the leaf as stated | after the statement |
|---|---|---|
| 0.1st | 179 | 423 |
| 1st | 445 | 667 |
| 5th | 1 000 | 1 000 |
| 10th | 1 541 | 1 241 |
| 50th | 7 071 | 2 659 |
| 95th | 49 991 | 7 070 |

Any change of spread behaves this way. The one way to reduce the spread without
raising any loss is to clip the simulated losses, which is what `CapLosses`
does.

An absolute statement applies to the one leaf it names. To narrow fifty leaves,
write fifty statements, each with that leaf's own bounds. Each one becomes
[stale](TERMINOLOGY.md#26-relative-and-absolute-statements) if its leaf is later
re-estimated, as the [API guide](API-GUIDE.md#absolute-statements) describes.
