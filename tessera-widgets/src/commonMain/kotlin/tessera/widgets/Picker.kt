package tessera.widgets

import tessera.core.BorderStyle
import tessera.core.Line
import tessera.core.Span
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.graphemes
import tessera.core.truncateToWidth
import tessera.ui.Axis
import tessera.ui.FlexNode
import tessera.ui.Modifier
import tessera.ui.Theme
import tessera.ui.Ui

/**
 * An entry of a [picker]: the [label] it is matched by, optional muted [secondary] text after it, a
 * right-aligned [meta] text, and [children] drawn under it with a tree connector.
 */
public class PickerItem(
    /** The main text; the query is matched against it. */
    public val label: String,
    /** Muted text after the label, behind the picker's separator. */
    public val secondary: String? = null,
    /** Muted text at the right end of the row. */
    public val meta: String? = null,
    /** Entries nested under this one. */
    public val children: List<PickerItem> = emptyList(),
) {
    override fun toString(): String = label
}

/** A visible row of a [picker]: the [item], its nesting [depth] and the label graphemes the query matched. */
public class PickerRow(
    public val item: PickerItem,
    public val depth: Int,
    public val matched: List<Int> = emptyList(),
)

/** A [picker]: its title row and the list of [rows]. */
public class PickerNode(
    /** The title row, or null for none. */
    public val title: String?,
    /** The rows shown, after filtering, in display order. */
    public val rows: List<PickerRow>,
) : FlexNode(Axis.Vertical) {
    public companion object {
        /**
         * The rows of [items] for [query]: with a blank query every item in order, children under their parent;
         * otherwise every item at any depth whose label matches ([FuzzyMatch]), best first and without nesting.
         */
        public fun rows(items: List<PickerItem>, query: String): List<PickerRow> {
            val all = ArrayList<PickerRow>()
            fun walk(list: List<PickerItem>, depth: Int) {
                for (i in list) {
                    all.add(PickerRow(i, depth))
                    walk(i.children, depth + 1)
                }
            }
            walk(items, 0)
            if (query.isBlank()) return all
            return FuzzyMatch.filter(query, all) { it.item.label }.map { (row, m) -> PickerRow(row.item, 0, m.positions) }
        }
    }
}

/**
 * A titled list to pick from, such as a file or command finder:
 *
 * ```
 * resume:
 * ▸ auth work · /tmp/work · 3h
 *   └ auth: try b · /tmp/work · 2h
 *   docs · /tmp/work · 9d
 * ```
 *
 * The [title] row (in the title style) is followed by a [list] of [items], at most [maxVisible] rows tall,
 * that scrolls with [state]. Children are drawn under their parent after a tree [connector] (`└`, `+` with
 * ASCII borders), two cells deeper per level. A row is the label, then the muted [PickerItem.secondary]
 * behind [separator] (` · ` with the theme's dot), and [PickerItem.meta] right-aligned. With a [query] the
 * rows are filtered and ranked by [FuzzyMatch] at every depth, drawn flat, with the matched characters
 * highlighted; pass an empty query if you rank them yourself.
 *
 * The cursor row has the theme's pointer (`▸`). The list behaves like [list]: arrows, PageUp/PageDown and
 * Home/End move while it has focus, the wheel scrolls, Enter or a click on the selected row calls
 * [onChoose]. It can also be driven from a text field elsewhere: move `state.selected` yourself and call
 * your own handler on Enter.
 *
 * ```
 * val files = remember { ListState() }
 * picker(items, files, title = "@" + query.text, query = query.text, onChoose = { insert(it.label) })
 * ```
 */
public fun Ui.picker(
    items: List<PickerItem>,
    state: ListState,
    modifier: Modifier = Modifier,
    title: String? = null,
    query: String = "",
    maxVisible: Int = 10,
    separator: String? = null,
    connector: String? = null,
    emptyText: String = "No matches",
    enabled: Boolean = true,
    onChoose: ((PickerItem) -> Unit)? = null,
): PickerNode {
    val t = theme
    val rows = PickerNode.rows(items, query)
    val sep = separator ?: " ${t.glyphs.dot} "
    // A rounded corner would read as a curve, not a branch, so rounded borders use the square one.
    val corner = connector ?: popupBorder(t).let { if (it == BorderStyle.Rounded) BorderStyle.Single.bottomLeft else it.bottomLeft }
    val height = rows.size.coerceIn(1, maxVisible.coerceAtLeast(1))
    return add(PickerNode(title, rows), modifier) {
        if (!title.isNullOrEmpty()) text(Line(title), t.title, wrap = false)
        list(
            state,
            rows,
            Modifier.height(height),
            emptyText = emptyText,
            enabled = enabled,
            onActivate = onChoose?.let { choose -> { row: PickerRow -> choose(row.item) } },
        ) { row, info -> pickerLine(row, info.width, info.isSelected, t, sep, corner) }
    }
}

/** The text of one picker row at [width] cells: connector, label, secondary text, right-aligned meta. */
private fun pickerLine(row: PickerRow, width: Int, selected: Boolean, t: Theme, sep: String, corner: String): Line {
    val spans = ArrayList<Span>()
    if (row.depth > 0) spans.add(Span("  ".repeat(row.depth - 1) + corner + " "))
    spans.addAll(labelSpans(row.item.label, row.matched, selected, t))
    row.item.secondary?.takeIf { it.isNotEmpty() }?.let {
        spans.add(Span(sep, t.muted))
        spans.add(Span(it, t.muted))
    }
    val left = Line(spans)
    val meta = row.item.meta?.takeIf { it.isNotEmpty() } ?: return left
    val mw = meta.displayWidth()
    // The meta text keeps its place at the right; the left part gives way first.
    if (width < mw + 2) return left
    val room = width - mw - 1
    val l = left.truncate(room, t.glyphs.ellipsis)
    return l + Span(" ".repeat(width - l.width - mw)) + Span(meta.truncateToWidth(mw), t.muted)
}

// The selected row is recolored by the list, so its matches are marked without color.
private fun labelSpans(label: String, matched: List<Int>, selected: Boolean, t: Theme): List<Span> {
    if (matched.isEmpty()) return listOf(Span(label))
    val marks = matched.toSet()
    val match: Style = matchStyle(t, onHighlight = selected)
    return label.graphemes().mapIndexed { i, g -> Span(g, if (i in marks) match else Style.Default) }
}
