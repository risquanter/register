package app.views

import com.raquo.laminar.api.L.*

import app.chart.{ColorAssigner, CurveKey, GridColumn}
import app.state.{TreeViewState, LoadState, ChartHoverBridge, CoverageBadge, LECChartState, MitigationReadout, MitigationToggle, SelectionEdit}
import app.components.{Icons, ColorSwatchPicker, CurveSampleToggle, FailureNotice, FormInputs, MitigationPanel, TreeNodeRow}
import com.risquanter.register.domain.data.{Mitigation, MitigationSpec, RiskTree, RiskNode, RiskLeaf, RiskPortfolio}
import com.risquanter.register.domain.data.iron.{MitigationId, NodeId, SafeName}
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.http.responses.{TreeHistoryEntry, TreeStructureResponse}

/** One tree card's body: a grid whose rows are the tree's mitigations and
  * nodes and whose columns are selections.
  *
  * The columns are the card's `CurveGrid` columns: Inherent, Residual, and the
  * ones the user added. A control in a node's row draws that node's curve
  * under the column's selection. A control in a mitigation's line, or in a
  * mitigation's row under a node, changes what a user column's selection
  * applies, and draws nothing. A mitigation's cells under Inherent and
  * Residual are empty, because neither column's selection can be changed.
  *
  * {{{
  *                      Inherent  Residual    A    [+]
  * v Mitigations
  *     MFA                                   [x]
  * v Tree structure
  *     Cyber              [x]       [ ]      [x]        Cyber is drawn under Inherent and under A
  *       - MFA                               [x]        A applies MFA at Cyber
  * }}}
  *
  * A node row's cell shows its curve in the curve's colour from
  * `curveColorMap`, with the column's marker. Beside the control stands a
  * swatch: an empty square while the curve is not drawn, and the curve's own
  * colour, opening its colour picker, while it is. A mitigation row under a
  * leaf, in a user column, has a swatch of the leaf's curve too: while the
  * curve is drawn and the row is checked it shows the curve's mitigated
  * colour and opens that colour's picker. Hovering a cell emphasises
  * its curve in the chart, and hovering a row's name every curve its node has
  * drawn. A node the card's last query run matched carries a mark on its
  * Inherent cell, whether or not its control is checked.
  *
  * Receives shared `TreeViewState` (ADR-019 Pattern 2 consumer), and changes
  * the grid only through its `chartState`. Owns local UI state: the open
  * picker, the two sections' open flags and the hovered column.
  *
  * @param state             Tree navigation and chart state.
  * @param queryMatchedNodes Signal of the node IDs the card's last query run
  *                          matched. Their Inherent cells carry the mark.
  * @param changedNodeIds    Signal of node IDs the Compare diff reports changed
  *                          (renders the ✎ marker).
  * @param selectionLocked   When true (the card mirrors the baseline), every
  *                          box, the add button and the remove buttons are
  *                          disabled, each gives the mirror sentence in its
  *                          reason box, and a header hint marks the mirrored
  *                          state. The column titles stay enabled.
  * @param structure         The structure read the tree is rendered from, with
  *                          each mitigation's resolved scope and the stale ids.
  * @param staleAction       What a stale statement's badge offers on this card.
  */
object TreeDetailView:

  /** A colour square of one curve: its node cell's, or a mitigation row's
    * under its leaf. The kind of colour it edits follows from where it is. */
  private[views] enum SwatchAt:
    case Node(curve: CurveKey)
    case Mitigation(curve: CurveKey, mitigation: MitigationId)

    def curve: CurveKey
    def kind: ColorAssigner.CurveColorKind = this match
      case Node(_)          => ColorAssigner.CurveColorKind.Own
      case Mitigation(_, _) => ColorAssigner.CurveColorKind.Mitigated
    def key: ColorAssigner.CurveColorKey = ColorAssigner.CurveColorKey(curve, kind)

  /** How long a transient notice beside the tree stays up, in milliseconds.
    * Chosen by this project: long enough to read one sentence. */
  private val TransientNoticeMillis: Int = 2200

  /** The titles of a loaded card's two sections. */
  private val MitigationsTitle: String = "Mitigations"
  private val StructureTitle: String   = "Tree structure"

  private val NoTreeSelected: String   = "Select a tree to view its structure."
  private val LoadingStructure: String = "Loading tree structure…"
  private val MirroringHint: String    = "mirroring baseline"

  private val AddColumnGlyph: String      = "+"
  private val AddColumnTooltip: String    = "Add a column"
  private val RemoveColumnGlyph: String   = "×"
  private val RemoveColumnTooltip: String = "Remove this column"
  private val HideColumnTooltip: String   = "Hide this column's curves"
  private val ShowColumnTooltip: String   = "Show this column's curves"

  /** A native hover text that shows nothing. On a control it also hides the
    * hover text of the cell around it. */
  private val NoTooltip: String = ""

  /** The grid's columns that are not selections: the name column and the
    * column holding the add button. */
  private val FixedColumns: Int = 2

  /** The CSS `display` of a shown table row and of a hidden one. */
  private val ShownRow: String  = "table-row"
  private val HiddenRow: String = "none"

  /** How many leading characters of a commit hash the pinned banner shows.
    * Chosen by this project; the history slider's tooltip shows as many. */
  private val ShortHashChars: Int = 8

  /** The banner over a card pinned to an earlier commit. */
  private def pinnedBanner(entry: TreeHistoryEntry): String =
    s"Viewing ${entry.at} · ${entry.commitHash.value.take(ShortHashChars)}"

  /** `KeyboardEvent.key` of the Escape key, fixed by the UI Events specification. */
  private val EscapeKey: String = "Escape"

  private val ChangedGlyph: String   = "✎"
  private val ChangedTooltip: String = "Changed vs. compared branch"
  private val CoverageGlyph: String  = "◆"
  private val ScopedHereHeading: String  = "Mitigations scoped here"
  private val ScopedBelowHeading: String = "Mitigations scoped below"

  // ── Node display helpers (mirrors TreePreview.TreeNode pattern) ──

  private def nodeLabel(node: RiskNode): String = node match
    case leaf: RiskLeaf =>
      s"${leaf.name} (id: ${leaf.id.value})"
    case portfolio: RiskPortfolio =>
      s"${portfolio.name} (id: ${portfolio.id.value})"

  /** Build a structured tooltip showing all node params, shown as the native title. */
  private def nodeTooltip(node: RiskNode): String = node match
    case leaf: RiskLeaf =>
      TreeNodeRow.leafTooltip(
        name        = leaf.name,
        probability = leaf.probability,
        shape       = leaf.shape,
        id          = Some(leaf.id)
      )
    case portfolio: RiskPortfolio =>
      TreeNodeRow.portfolioTooltip(
        name       = portfolio.name,
        id         = Some(portfolio.id),
        childCount = Some(portfolio.childIds.length)
      )

  private def isPortfolio(node: RiskNode): Boolean = node match
    case _: RiskPortfolio => true
    case _: RiskLeaf      => false

  /** A grid row's name content: hovering it emphasises every curve
    * `curveNode` has drawn, read from the grid as it is when the pointer
    * enters. */
  private def decorateRow(row: HtmlElement, curveNode: NodeId, view: NodeView): HtmlElement =
    row.amend(
      cls := "tree-detail-inline",
      onMouseEnter.compose(_.sample(view.state.chartState.grid)) --> { grid =>
        view.hoverBridge.hoveredCurves.set(grid.shownCurves.filter(_.node == curveNode))
      },
      onMouseLeave --> { _ => view.hoverBridge.hoveredCurves.set(Set.empty) },
      position.relative
    )

  /** The empty expand-arrow slot of a row with no children. */
  private def toggleSpacer(): HtmlElement =
    span(cls := "node-toggle node-toggle-spacer", Icons.chevronRight("toggle-icon"))

  // ── Public API ────────────────────────────────────────────────

  def apply(
    state: TreeViewState,
    queryMatchedNodes: Signal[Set[NodeId]],
    hoverBridge: ChartHoverBridge,
    changedNodeIds: Signal[Set[NodeId]],
    selectionLocked: Signal[Boolean],
    pinnedAt: Signal[Option[TreeHistoryEntry]],
    structure: Signal[LoadState[TreeStructureResponse]],
    staleAction: MitigationPanel.StaleBadgeAction
  ): HtmlElement =
    // Local state: which curve's picker popover is open (if any)
    val pickerOpenFor: Var[Option[SwatchAt]] = Var(None)
    // Pulsed true when a checked box is refused because the limit of checked nodes
    // is reached; auto-hides shortly after so the notice is transient.
    val capNoticeVisible: Var[Boolean] = Var(false)
    // Whether each section of the card is open. Held here rather than in the
    // loaded render, so a reload, a branch switch or a pin keeps them.
    val mitigationsOpen: Var[Boolean] = Var(true)
    val structureOpen: Var[Boolean]   = Var(true)
    // The column the pointer is over, for the column tint.
    val hoveredColumn: Var[Option[GridColumn]] = Var(None)
    val columns: Signal[List[GridColumn]] = state.chartState.grid.map(_.columns).distinct

    div(
      cls := "tree-detail-view",
      position.relative,
      // Historical-view banner while a history stop other than the head is
      // pinned. Informational only — the pin is a read dimension, not a lock:
      // a checked box still draws the curve at the pinned commit.
      child.maybe <-- pinnedAt.map {
        case Some(entry) =>
          Some(div(cls := "pinned-banner", pinnedBanner(entry)))
        case None => None
      },
      // Close picker when clicking outside (attached to the container).
      // Guarded: this fires on EVERY click in the tree, and Var.set emits
      // even when the value is unchanged. An unguarded None-over-None write
      // here would ripple through clearPreview into the chart-spec chain and
      // draw the Vega chart again on every click.
      // The picker is read as it is at the click.
      onClick --> { _ => pickerOpenFor.now().foreach(_ => pickerOpenFor.set(None)) },
      // The Escape key closes the picker, read as it is at the key press.
      onKeyDown --> { ev =>
        (ev.key, pickerOpenFor.now()) match
          case (EscapeKey, Some(_)) => pickerOpenFor.set(None)
          case _                    => ()
      },
      // Closing the picker clears its colour preview.
      pickerOpenFor.signal.changes.filter(_.isEmpty) --> { _ => state.chartState.clearPreview() },
      // A refused checked box shows its notice here, beside the tree the click was
      // on. Each fresh refusal restarts the auto-hide timer (flatMapSwitch
      // drops the previous delay).
      state.chartState.selectionCapReached --> { _ => capNoticeVisible.set(true) },
      capNoticeVisible.signal.changes.filter(identity)
        .flatMapSwitch(_ => EventStream.fromValue(false).delay(TransientNoticeMillis)) --> capNoticeVisible.writer,
      child.maybe <-- capNoticeVisible.signal.map { visible =>
        Option.when(visible)(div(cls := "selection-cap-notice", BlockedMessages.selectionCapReached(LECChartState.MaxCheckedNodes)))
      },
      child <-- structure.map {
        case LoadState.Idle        => renderPlaceholder(NoTreeSelected)
        case LoadState.Loading     => renderPlaceholder(LoadingStructure)
        // The selected tree is held but absent at the branch or commit read.
        // There is nothing to show, and the sentence says where it was looked for,
        // composed from the kind of absence the server's answer names.
        case LoadState.TreeAbsent(failure) => renderPlaceholder(ErrorMessages.viewFailed(failure))
        case LoadState.Failed(failure) => FailureNotice(failure, None)
        case LoadState.Loaded(response) =>
          val view = NodeView(state, queryMatchedNodes, hoverBridge, pickerOpenFor, changedNodeIds,
            selectionLocked, response, staleAction, columns, hoveredColumn)
          renderGrid(response, view, mitigationsOpen, structureOpen)
      }
    )

  /** What every row of one rendered grid reads: the tree view's state, the
    * card's signals, and the structure read the tree came from. */
  private final case class NodeView(
    state:             TreeViewState,
    queryMatchedNodes: Signal[Set[NodeId]],
    hoverBridge:       ChartHoverBridge,
    pickerOpenFor:     Var[Option[SwatchAt]],
    changedNodeIds:    Signal[Set[NodeId]],
    selectionLocked:   Signal[Boolean],
    response:          TreeStructureResponse,
    staleAction:       MitigationPanel.StaleBadgeAction,
    columns:           Signal[List[GridColumn]],
    hoveredColumn:     Var[Option[GridColumn]]
  )

  private def renderPlaceholder(message: String): HtmlElement =
    div(cls := "tree-detail-placeholder", p(message))

  /** How many columns a cell spanning the whole grid covers. */
  private def fullSpan(view: NodeView): Signal[Int] =
    view.columns.map(_.size + FixedColumns)

  /** Shows a table row while `shown` holds. */
  private def rowDisplay(shown: Signal[Boolean]): Modifier[HtmlElement] =
    display <-- shown.map(if _ then ShownRow else HiddenRow)

  /** The loaded card: one table whose columns are the grid's. */
  private def renderGrid(
    response:        TreeStructureResponse,
    view:            NodeView,
    mitigationsOpen: Var[Boolean],
    structureOpen:   Var[Boolean]
  ): HtmlElement =
    val tree: RiskTree = response.tree
    val childrenOf: Map[Option[NodeId], Seq[RiskNode]] =
      tree.nodes.groupBy(_.parentId)

    val structureRows: List[HtmlElement] = tree.nodes.find(_.id == tree.rootId) match
      case Some(root) => nodeRows(root, childrenOf, view, depth = 0, ancestors = Nil, structureOpen.signal)
      case None =>
        List(tr(
          rowDisplay(structureOpen.signal),
          td(colSpan <-- fullSpan(view), FailureNotice.lines(List(ErrorMessages.RootNodeMissing), None))
        ))

    table(
      cls := "tree-grid",
      thead(headerRow(tree.name.value, view)),
      tbody(
        sectionRow(MitigationsTitle, mitigationsOpen, view),
        MitigationReadout.mitigations(response).map(mitigationLineRow(_, view, mitigationsOpen.signal)),
        sectionRow(StructureTitle, structureOpen, view),
        structureRows
      )
    )

  /** The header row: the tree's name, one title per column, and the add button. */
  private def headerRow(treeName: String, view: NodeView): HtmlElement =
    val chart = view.state.chartState
    tr(
      th(
        cls := "tree-grid-name tree-grid-corner",
        span(cls := "tree-name", treeName),
        child.maybe <-- view.selectionLocked.map { locked =>
          Option.when(locked)(span(cls := "selection-lock-hint", MirroringHint))
        }
      ),
      children <-- view.columns.split(identity)((column, _, _) => columnHeader(column, view)),
      th(
        cls := "tree-grid-add",
        FormInputs.blockableInViewport(
          button(
            cls := "tree-grid-add-btn",
            tpe := "button",
            title := AddColumnTooltip,
            AddColumnGlyph,
            onClick --> (_ => chart.addColumn())
          ),
          chart.grid.combineWith(view.selectionLocked).map { (grid, locked) =>
            (locked, grid.addColumn) match
              case (true, _)        => List(NoticeMessages.SelectionMirrored)
              case (false, None)    => List(BlockedMessages.columnsFull(GridColumn.all.size))
              case (false, Some(_)) => Nil
          }.distinct
        )
      )
    )

  /** What tints a cell of the column the pointer is over, and tracks the
    * pointer entering and leaving the cell. */
  private def columnHover(column: GridColumn, view: NodeView): List[Modifier[HtmlElement]] =
    List(
      cls("tree-grid-cell--col-hover") <-- view.hoveredColumn.signal.map(_.contains(column)),
      onMouseEnter --> { _ => view.hoveredColumn.set(Some(column)) },
      onMouseLeave --> { _ => view.hoveredColumn.set(None) }
    )

  /** One column's title: its marker and label, a click on which hides or shows
    * its curves, and a remove button on a user column. */
  private def columnHeader(column: GridColumn, view: NodeView): HtmlElement =
    val chart    = view.state.chartState
    val isHidden = chart.grid.map(_.isHidden(column)).distinct
    val removeButton: Option[HtmlElement] = column match
      case GridColumn.User(user) =>
        Some(FormInputs.blockableInViewport(
          button(
            cls := "tree-grid-col-remove",
            tpe := "button",
            title := RemoveColumnTooltip,
            RemoveColumnGlyph,
            onClick --> (_ => chart.removeColumn(user))
          ),
          lockReasons(view)
        ))
      case GridColumn.Inherent | GridColumn.Residual => None
    th(
      cls := "tree-grid-col",
      columnHover(column, view),
      button(
        cls := "tree-grid-col-title",
        cls("tree-grid-col-title--hidden") <-- isHidden,
        tpe := "button",
        title <-- isHidden.map(if _ then ShowColumnTooltip else HideColumnTooltip),
        span(cls := "tree-grid-col-glyph", GridColumn.glyph(column)),
        span(GridColumn.label(column)),
        onClick --> (_ => chart.toggleHidden(column))
      ),
      removeButton
    )

  /** A section's title row. A click shows or hides the section's rows. */
  private def sectionRow(heading: String, open: Var[Boolean], view: NodeView): HtmlElement =
    tr(
      cls := "tree-grid-section",
      td(
        colSpan <-- fullSpan(view),
        button(
          cls := "tree-section-title",
          tpe := "button",
          onClick --> { _ => open.update(v => !v) },
          child <-- open.signal.map {
            case true  => Icons.chevronDown("tree-section-chevron")
            case false => Icons.chevronRight("tree-section-chevron")
          },
          span(heading)
        )
      )
    )

  /** The cell under the add button, which holds nothing. */
  private def fillerCell(): HtmlElement = td(cls := "tree-grid-filler")

  /** One mitigation's line in the Mitigations section. */
  private def mitigationLineRow(mitigation: Mitigation, view: NodeView, shown: Signal[Boolean]): HtmlElement =
    tr(
      cls := "tree-grid-row",
      rowDisplay(shown),
      td(cls := "tree-grid-name", MitigationPanel.nameCell(view.response, mitigation, view.staleAction)),
      children <-- view.columns.split(identity)((column, _, _) => wholeScopeCell(column, mitigation, view)),
      fillerCell()
    )

  /** A node's row, the rows of the mitigations scoped at it, and its children's. */
  private def nodeRows(
    node:        RiskNode,
    childrenOf:  Map[Option[NodeId], Seq[RiskNode]],
    view:        NodeView,
    depth:       Int,
    ancestors:   List[NodeId],
    sectionOpen: Signal[Boolean]
  ): List[HtmlElement] =
    val NodeView(state, _, _, _, changedNodeIds, _, response, _, _, _) = view
    val nodeId      = node.id
    val childNodes  = childrenOf.getOrElse(Some(nodeId), Seq.empty)
    val hasChildren = isPortfolio(node) && childNodes.nonEmpty

    val isExpanded: Signal[Boolean] = state.expandedNodes.signal.map(_.contains(nodeId))
    val isSelected: Signal[Boolean] = state.selectedNodeId.signal.map(_.contains(nodeId))

    // The row is shown while its section is open and every ancestor of its
    // node is expanded.
    val shown: Signal[Boolean] =
      sectionOpen.combineWith(state.expandedNodes.signal)
        .map((open, expanded) => open && ancestors.forall(expanded.contains))
        .distinct

    val isChanged: Signal[Boolean] = changedNodeIds.map(_.contains(nodeId))

    val nodeKind = node match
      case _: RiskPortfolio => TreeNodeRow.NodeKind.Portfolio
      case _: RiskLeaf      => TreeNodeRow.NodeKind.Leaf

    val toggleSpan: HtmlElement =
      if hasChildren then
        span(
          cls := "node-toggle",
          cursor.pointer,
          child <-- isExpanded.map {
            case true  => Icons.chevronDown("toggle-icon")
            case false => Icons.chevronRight("toggle-icon")
          },
          onClick --> (_ => state.toggleExpanded(nodeId))
        )
      else toggleSpacer()

    val row = TreeNodeRow(
      label         = nodeLabel(node),
      kind          = nodeKind,
      depth         = depth,
      tooltip       = Some(nodeTooltip(node)),
      onRemove      = None,
      onNodeClick   = Some(_ => clickNode(state, nodeId, hasChildren)),
      isSelected    = isSelected,
      prefixContent = List(toggleSpan),
      suffixContent = List(
        MitigationReadout.badgeAt(response, nodeId).map(renderCoverageBadge),
        child.maybe <-- isChanged.map(renderChangedMarker)
      )
    )

    val nodeRow = tr(
      cls := "tree-grid-row",
      rowDisplay(shown),
      td(cls := "tree-grid-name", decorateRow(row, nodeId, view)),
      children <-- view.columns.split(identity)((column, _, _) => checkCell(column, node, view)),
      fillerCell()
    )

    nodeRow
      :: MitigationReadout.scopingAt(response, nodeId).map(mitigationRow(node, _, view, depth + 1, shown))
      ::: childNodes.toList.flatMap(nodeRows(_, childrenOf, view, depth + 1, nodeId :: ancestors, sectionOpen))

  /** What a click on a node's icon or name does: it selects the node and, on a
    * node with children, expands or collapses it as the chevron does. */
  private[views] def clickNode(state: TreeViewState, nodeId: NodeId, hasChildren: Boolean): Unit =
    state.selectNode(nodeId)
    hasChildren match
      case true  => state.toggleExpanded(nodeId)
      case false => ()

  /** One mitigation scoped at `node`, as a row under it. Its controls apply
    * the mitigation at this node in a user column. The stale badge marks an
    * absolute statement whose leaf has changed. */
  private def mitigationRow(node: RiskNode, mitigation: Mitigation, view: NodeView, depth: Int, shown: Signal[Boolean]): HtmlElement =
    val id    = mitigation.id
    val scope = MitigationReadout.scopeOf(view.response, id)
    val stale = mitigation.spec match
      case _: MitigationSpec.LeafAbsolute                                 => view.response.staleMitigationIds.contains(id)
      case _: MitigationSpec.LeafRelative | _: MitigationSpec.ResultStage => false

    val row = TreeNodeRow(
      label         = mitigation.name.value,
      kind          = TreeNodeRow.NodeKind.Mitigation,
      depth         = depth,
      tooltip       = None,
      onRemove      = None,
      onNodeClick   = None,
      prefixContent = List(toggleSpacer()),
      suffixContent = List(Option.when(stale)(MitigationPanel.staleBadge(id, view.staleAction)))
    )
    tr(
      cls := "tree-grid-row",
      rowDisplay(shown),
      td(cls := "tree-grid-name", decorateRow(row, node.id, view)),
      children <-- view.columns.split(identity)((column, _, _) => atNodeCell(column, mitigation, node, scope, view)),
      fillerCell()
    )

  /** A cell of `column`, tinted while the pointer is over the column. */
  private def gridCell(column: GridColumn, view: NodeView, content: Modifier[HtmlElement]*): HtmlElement =
    td(cls := "tree-grid-cell", columnHover(column, view), content)

  /** A control's native hover text: the cell's note, or nothing while the
    * card is locked, when the reason box gives the reason. */
  private def boxTooltip(note: String, locked: Boolean): String =
    locked match
      case true  => NoTooltip
      case false => note

  /** Why a grid control is disabled: the mirror sentence while the card is
    * locked, and nothing otherwise. */
  private def lockReasons(view: NodeView): Signal[List[String]] =
    view.selectionLocked.map(locked => Option.when(locked)(NoticeMessages.SelectionMirrored).toList)

  /** A node cell's hover text: what a click on its control draws. The
    * Inherent cell of a matched node says so instead, and the Residual cell
    * of a node no mitigation reaches says that its curve equals the Inherent
    * one.
    *
    * @param matched Whether the card's last query run matched the node
    * @param reached Whether a mitigation is scoped at the node or below it
    */
  private[views] def nodeCellNote(
    column: GridColumn, node: SafeName.SafeName, matched: Boolean, reached: Boolean
  ): String =
    (column, matched, reached) match
      case (GridColumn.Inherent, true, _)  => NoticeMessages.MatchedByQuery
      case (GridColumn.Inherent, false, _) => NoticeMessages.ShowInherent
      case (GridColumn.Residual, _, false) => NoticeMessages.ResidualEqualsInherent
      case (GridColumn.Residual, _, true)  => NoticeMessages.ShowResidual
      case (GridColumn.User(_), _, _)      => NoticeMessages.showSelected(node)

  private def isOn(toggle: MitigationToggle): Boolean = toggle match
    case MitigationToggle.On                             => true
    case MitigationToggle.Off | MitigationToggle.Partial => false

  private def isPartial(toggle: MitigationToggle): Boolean = toggle match
    case MitigationToggle.Partial                   => true
    case MitigationToggle.Off | MitigationToggle.On => false

  /** A mitigation row's control under a user column, which edits that
    * column's selection: a checkbox in the frame of the curve control,
    * checked while the mitigation is On and showing the mixed state while it
    * is Partial. It draws no curve, so it takes no colour from the card's
    * palette. It is drawn from the selection, so a click the edit refuses
    * leaves it as it was.
    * While the card is locked it is disabled and the reason box gives the
    * reason. */
  private def mitigationControl(
    toggle: Signal[MitigationToggle], tooltip: Signal[String], onToggle: () => Unit, view: NodeView
  ): HtmlElement =
    FormInputs.blockable(
      input(
        typ := "checkbox",
        cls := "mitigation-check",
        indeterminate <-- toggle.map(isPartial),
        title <-- tooltip.combineWith(view.selectionLocked).map(boxTooltip),
        controlled(
          checked <-- toggle.map(isOn),
          onInput --> (_ => onToggle())
        )
      ),
      lockReasons(view)
    )

  /** The place a node cell's swatch takes, held empty in a mitigation row's
    * cell so that its control stands under the node rows' controls. */
  private def swatchPlace(): HtmlElement =
    span(cls := "node-swatch-trigger node-swatch-trigger--empty")

  /** The control of a node row's cell: it shows whether `curve` is drawn and
    * in which colour, and a click draws or removes it. While the card is
    * locked it is disabled and the reason box gives the reason. */
  private def curveControl(
    curve:   CurveKey,
    on:      Signal[Boolean],
    colour:  Signal[Option[HexColor]],
    tooltip: Signal[String],
    view:    NodeView
  ): HtmlElement =
    FormInputs.blockable(
      CurveSampleToggle(
        column   = curve.column,
        on       = on,
        colour   = colour,
        disabled = Val(false),
        tooltip  = tooltip.combineWith(view.selectionLocked).map(boxTooltip),
        onSet    = view.state.chartState.setChecked(curve.column, curve.node, _)
      ),
      lockReasons(view)
    )

  /** A swatch and, while it is open, its colour picker: the square in
    * `colour` while it is `Some`, and an empty square while it is not. */
  private def swatchWithPicker(swatch: SwatchAt, colour: Signal[Option[HexColor]], view: NodeView): List[Modifier[HtmlElement]] =
    val pickerOpen: Signal[Boolean] = view.pickerOpenFor.signal.map(_.contains(swatch)).distinct
    List(
      child <-- colour.map {
        case Some(hex) => renderSwatchTrigger(swatch, view.pickerOpenFor, hex)
        case None      => span(cls := "node-swatch-trigger node-swatch-trigger--idle")
      },
      child.maybe <-- pickerOpen.combineWith(colour).map {
        case (true, Some(current)) => Some(renderPickerPopover(swatch, view.state, view.pickerOpenFor, current))
        case _                     => None
      }
    )

  /** A node row's cell: the control that draws `node`'s curve under `column`,
    * and beside it the swatch, which opens the picker of the curve's own
    * colour while the control is checked and is an empty square otherwise.
    * The control shows the colour the curve is drawn in. The Inherent cell
    * of a node the card's last query run matched carries the mark. The
    * control is drawn from the grid, so a check the limit refuses leaves it
    * off. The pointer over the cell emphasises its curve, and a cell whose
    * curve is hovered is marked. */
  private def checkCell(column: GridColumn, node: RiskNode, view: NodeView): HtmlElement =
    val curve      = CurveKey(node.id, column)
    val chart      = view.state.chartState
    val boxChecked = chart.grid.map(_.isChecked(column, node.id)).distinct
    val drawn: Signal[Option[HexColor]] = chart.curveColorMap.map(_.get(curve)).distinct
    val own: Signal[Option[HexColor]]   = chart.ownColorMap.map(_.get(curve)).distinct
    val hovered: Signal[Boolean]        = view.hoverBridge.hoveredCurves.signal.map(_.contains(curve)).distinct
    val matched: Signal[Boolean] = column match
      case GridColumn.Inherent                      => view.queryMatchedNodes.map(_.contains(node.id)).distinct
      case GridColumn.Residual | GridColumn.User(_) => Val(false)
    val reached: Boolean     = MitigationReadout.badgeAt(view.response, node.id).nonEmpty
    val note: Signal[String] = matched.map(nodeCellNote(column, node.name, _, reached))
    gridCell(column, view,
      cls("tree-grid-cell--matched") <-- matched,
      cls("tree-grid-cell--hovered") <-- hovered,
      // A disabled control takes no pointer, so the cell's own hover text
      // would show beside the reason box. It is empty while the card is locked.
      title <-- note.combineWith(view.selectionLocked).map(boxTooltip),
      onMouseEnter --> { _ => view.hoverBridge.hoveredCurves.set(Set(curve)) },
      onMouseLeave --> { _ => view.hoverBridge.hoveredCurves.set(Set.empty) },
      curveControl(curve, boxChecked, drawn, note, view),
      // While the curve is not drawn the swatch is an empty square, so the
      // control and the swatch stand at one position in every row.
      swatchWithPicker(SwatchAt.Node(curve), own, view)
    )

  /** A Mitigations line's cell: empty under Inherent and Residual, and a
    * three-state control under a user column. */
  private def wholeScopeCell(column: GridColumn, mitigation: Mitigation, view: NodeView): HtmlElement =
    column match
      case GridColumn.Inherent | GridColumn.Residual => gridCell(column, view)
      case GridColumn.User(user) =>
        val chart  = view.state.chartState
        val id     = mitigation.id
        val toggle = chart.grid.map(grid => SelectionEdit.toggleOf(grid.userSelection(user), id)).distinct
        val tooltip = toggle.map {
          case MitigationToggle.Partial                   => NoticeMessages.AppliedAtSome
          case MitigationToggle.On | MitigationToggle.Off => NoticeMessages.applyEverywhere(mitigation.name)
        }
        gridCell(column, view,
          mitigationControl(toggle, tooltip, () => chart.editSelection(user, SelectionEdit.toggleWhole(_, id)), view),
          swatchPlace())

  /** A mitigation row's cell: empty under Inherent and Residual, and a
    * control applying the mitigation at `node` under a user column. Under a
    * leaf the cell also holds the swatch of the leaf's curve in that column:
    * while the curve is drawn and the row is checked it shows the curve's
    * colour, which is then its mitigated colour, and opens that colour's
    * picker. Otherwise it is an empty square. Under a portfolio the swatch's
    * place stays empty. */
  private def atNodeCell(
    column: GridColumn, mitigation: Mitigation, node: RiskNode, scope: Set[NodeId], view: NodeView
  ): HtmlElement =
    column match
      case GridColumn.Inherent | GridColumn.Residual => gridCell(column, view)
      case GridColumn.User(user) =>
        val chart  = view.state.chartState
        val id     = mitigation.id
        val toggle = chart.grid.map { grid =>
          SelectionEdit.appliesAt(grid.userSelection(user), id, node.id) match
            case true  => MitigationToggle.On
            case false => MitigationToggle.Off
        }.distinct
        val curve = CurveKey(node.id, column)
        val swatch: List[Modifier[HtmlElement]] = node match
          case _: RiskLeaf =>
            val shown: Signal[Option[HexColor]] =
              chart.curveColorMap.map(_.get(curve)).distinct.combineWith(toggle).map {
                case (colour, MitigationToggle.On)                            => colour
                case (_, MitigationToggle.Off | MitigationToggle.Partial) => None
              }.distinct
            swatchWithPicker(SwatchAt.Mitigation(curve, id), shown, view)
          case _: RiskPortfolio => List(swatchPlace())
        gridCell(column, view,
          mitigationControl(toggle, Val(NoticeMessages.applyAt(mitigation.name, node.name)),
            () => chart.editSelection(user, SelectionEdit.toggleAt(_, id, node.id, scope)), view),
          swatch)

  /** The node's coverage badge: solid where a mitigation is scoped at the node,
    * faint where one is scoped only below it. Its tooltip lists them. */
  private def renderCoverageBadge(badge: CoverageBadge): HtmlElement =
    val (modifier, mitigations, heading) = badge match
      case CoverageBadge.Scoped(ms)    => ("coverage-badge--scoped", ms, ScopedHereHeading)
      case CoverageBadge.BelowOnly(ms) => ("coverage-badge--below", ms, ScopedBelowHeading)
    span(
      cls := s"coverage-badge $modifier",
      title := (heading :: mitigations.toList.map(_.name.value)).mkString("\n"),
      CoverageGlyph
    )

  // ── View helpers ──

  /** ✎ marker for a node the active Compare diff reports as changed.
    * Identical and unchanged nodes render nothing. */
  private def renderChangedMarker(changed: Boolean): Option[HtmlElement] =
    Option.when(changed)(span(cls := "node-changed-marker", title := ChangedTooltip, ChangedGlyph))

  /** A swatch of a drawn curve, in `colour`. A click opens this swatch's
    * picker, or closes it when it is already open. */
  private def renderSwatchTrigger(
    swatch:        SwatchAt,
    pickerOpenFor: Var[Option[SwatchAt]],
    colour:        HexColor
  ): HtmlElement =
    span(
      cls := "node-swatch-trigger",
      styleAttr := s"background-color: ${colour.value};",
      onClick.stopPropagation --> { _ =>
        pickerOpenFor.update(openFor => Option.unless(openFor.contains(swatch))(swatch))
      }
    )

  /** The colour picker popover of one swatch, which edits the colour of the
    * kind the swatch stands for. */
  private def renderPickerPopover(
    swatch:        SwatchAt,
    state:         TreeViewState,
    pickerOpenFor: Var[Option[SwatchAt]],
    colour:        HexColor
  ): HtmlElement =
    val chart = state.chartState
    ColorSwatchPicker(
      currentColor = colour,
      onSelect = hex => {
        chart.setColorOverride(swatch.key, hex)
        pickerOpenFor.set(None)
      },
      onReset = () => {
        chart.clearColorOverride(swatch.key)
        pickerOpenFor.set(None)
      },
      onPreview = hex => chart.setPreview(swatch.key, hex),
      onPreviewClear = () => chart.clearPreview()
    )
