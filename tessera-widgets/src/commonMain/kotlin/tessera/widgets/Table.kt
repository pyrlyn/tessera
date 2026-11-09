package tessera.widgets

import kotlin.jvm.JvmName
import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Span
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Alignment
import tessera.ui.Dimension
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** How wide a table [Column] is. */
public sealed class ColumnWidth {
    /** Exactly [cells] cells. */
    public data class Fixed(public val cells: Int) : ColumnWidth() {
        init {
            require(cells >= 0) { "Column width must not be negative" }
        }
    }

    /** A share of the width left after the other columns, proportional to [weight]. */
    public data class Fill(public val weight: Int = 1) : ColumnWidth() {
        init {
            require(weight > 0) { "Fill weight must be positive" }
        }
    }

    /** As wide as the widest cell or the title. Measures every row, so prefer [Fixed] for huge tables. */
    public data object Auto : ColumnWidth()
}

/**
 * A column of a [table].
 *
 * ```
 * Column("Size", ColumnWidth.Fixed(8), align = Alignment.End)
 * ```
 */
public data class Column(
    public val title: String,
    public val width: ColumnWidth = ColumnWidth.Auto,
    /** Where cells sit inside the column: [Alignment.Start], [Alignment.Center] or [Alignment.End]. */
    public val align: Alignment = Alignment.Start,
    /** Whether clicking the header (or pressing `s`) may sort by this column. Needs `onSort`. */
    public val sortable: Boolean = true,
)

/**
 * Cursor, scroll position and sort order of a [table]. Sorting the rows is up to the caller: read
 * [sortColumn] and [ascending] (or react in `onSort`) and pass the rows in that order.
 *
 * ```
 * val state = remember { TableState(sortColumn = 0) }
 * ```
 */
public class TableState(
    selected: Int = 0,
    sortColumn: Int? = null,
    ascending: Boolean = true,
) : ListState(selected) {
    /** Index of the column the rows are sorted by, or null when unsorted. Shown with an arrow in the header. */
    public var sortColumn: Int? = sortColumn

    /** Sort direction of [sortColumn]. */
    public var ascending: Boolean = ascending

    /** Sorts by [column]; when it already is the sort column the direction flips. */
    public fun sortBy(column: Int) {
        if (sortColumn == column) {
            ascending = !ascending
        } else {
            sortColumn = column
            ascending = true
        }
    }
}

/** A virtualized table with a header; see [table]. */
public class TableNode(
    /** Cursor, scroll position and sort order; kept by the caller across frames. */
    public val state: TableState,
    /** The columns, left to right. */
    public val columns: List<Column>,
    /** One list of cells per row; only the visible rows are read (unless a column is [ColumnWidth.Auto]). */
    public val rows: List<List<Line>>,
    /** Whether the header row and its divider are drawn. */
    public val showHeader: Boolean,
    /** Shown in the muted style when there are no rows. */
    public val emptyText: String,
    private val onSort: ((column: Int, ascending: Boolean) -> Unit)?,
    private val onActivate: ((row: Int) -> Unit)?,
    /** A disabled table is skipped by focus, ignores input and is drawn muted without a cursor. */
    private val isEnabled: Boolean = true,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled
    override val defaultWidth: Dimension get() = Dimension.Fill()
    override val defaultHeight: Dimension get() = Dimension.Fill()

    private var headerRows = 0
    private var bodyHeight = 0
    private var barVisible = false
    private var widths = IntArray(0)
    private var starts = IntArray(0)

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val head = if (showHeader) 2 else 0
        return Size(available.width, (head + rows.size.coerceAtLeast(1)).coerceAtMost(available.height))
    }

    override fun layoutChildren(content: Rect, ctx: UiContext) {
        headerRows = if (showHeader) minOf(2, content.height) else 0
        bodyHeight = content.height - headerRows
        state.sync(rows.size, bodyHeight)
        barVisible = rows.size > bodyHeight && bodyHeight > 0 && content.width >= 2
        val gw = CollectionRows.gutter(ctx.theme)
        val avail = (content.width - gw - if (barVisible) 1 else 0).coerceAtLeast(0)
        widths = resolveWidths(avail, ctx.theme)
        starts = IntArray(columns.size)
        var x = gw
        for (i in columns.indices) {
            starts[i] = x
            if (widths[i] > 0) x += widths[i] + GAP
        }
    }

    private fun sortMarkWidth(theme: Theme): Int = theme.glyphs.triangleUp.displayWidth() + 1

    private fun resolveWidths(avail: Int, theme: Theme): IntArray {
        val n = columns.size
        val w = IntArray(n)
        if (n == 0) return w
        var totalWeight = 0
        // Widths are capped at the available width, so the sums below cannot overflow.
        var used = GAP.toLong() * (n - 1)
        for ((i, col) in columns.withIndex()) {
            when (val cw = col.width) {
                is ColumnWidth.Fixed -> w[i] = minOf(cw.cells, avail)
                is ColumnWidth.Fill -> totalWeight += cw.weight
                ColumnWidth.Auto -> {
                    val marked = (col.sortable && onSort != null) || state.sortColumn == i
                    var m = col.title.displayWidth() + if (marked) sortMarkWidth(theme) else 0
                    for (r in rows) {
                        if (m >= avail) break
                        m = maxOf(m, r.getOrNull(i)?.width ?: 0)
                    }
                    w[i] = minOf(m, avail)
                }
            }
            if (col.width !is ColumnWidth.Fill) used += w[i]
        }
        if (totalWeight > 0) {
            val free = (avail - used).coerceAtLeast(0).toInt()
            var given = 0
            for ((i, col) in columns.withIndex()) {
                val cw = col.width
                if (cw is ColumnWidth.Fill) {
                    w[i] = free * cw.weight / totalWeight
                    given += w[i]
                }
            }
            var rest = free - given
            for ((i, col) in columns.withIndex()) {
                if (rest <= 0) break
                if (col.width is ColumnWidth.Fill) {
                    w[i]++
                    rest--
                }
            }
        }
        // Too wide: take cells from the widest column (down to the next widest), until the columns fit.
        var overflow = w.sumOf { it.toLong() } + GAP.toLong() * (w.count { it > 0 } - 1).coerceAtLeast(0) - avail
        while (overflow > 0) {
            var widest = 0
            for (i in 1 until n) if (w[i] > w[widest]) widest = i
            if (w[widest] == 0) break
            var next = 0
            for (i in 0 until n) if (i != widest && w[i] > next) next = w[i]
            val cut = minOf(overflow, (w[widest] - next).coerceAtLeast(1).toLong()).toInt()
            w[widest] -= cut
            overflow -= cut
            // A column that disappears also frees the gap next to it.
            if (w[widest] == 0 && w.count { it > 0 } > 0) overflow -= GAP
        }
        return w
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.isEmpty) return
        val c = canvas.sub(cb.x - bounds.x, cb.y - bounds.y, cb.width, cb.height)
        val t = ctx.theme
        val g = t.glyphs
        if (headerRows >= 1) {
            val headerStyle = t.muted + t.title
            for ((i, col) in columns.withIndex()) {
                val w = widths.getOrElse(i) { 0 }
                if (w <= 0) continue
                val sorted = state.sortColumn == i
                var label = Line(col.title, if (sorted) t.accentStrong else headerStyle)
                if (sorted) label += Span(" " + if (state.ascending) g.triangleUp else g.triangleDown, t.accent)
                drawCell(c, starts[i], 0, w, label, col.align, Style.Default, t)
            }
        }
        if (headerRows >= 2) {
            val bs = t.borderStyle
            c.hline(0, 1, cb.width, if (bs.isVisible) bs.horizontal else g.barEmpty, t.border)
        }
        val top = headerRows
        if (rows.isEmpty()) {
            if (bodyHeight > 0) CollectionRows.drawEmpty(c, CollectionRows.gutter(t), top, cb.width, emptyText, t)
            return
        }
        val rowWidth = if (barVisible) cb.width - 1 else cb.width
        for (r in 0 until bodyHeight) {
            val i = state.offset + r
            if (i >= rows.size) break
            val y = top + r
            val isCursor = isEnabled && i == state.selected
            val rowStyle = when {
                isCursor && isFocused -> t.selection
                isCursor -> t.selectionInactive
                else -> null
            }
            if (isCursor && isFocused) c.fill(Rect(0, y, rowWidth, 1), " ", t.selection)
            if (isCursor && !isFocused) c.text(0, y, g.pointer, t.selectionInactive, rowWidth)
            val cells = rows[i]
            for (col in columns.indices) {
                val w = widths.getOrElse(col) { 0 }
                if (w <= 0) continue
                val cell = cells.getOrNull(col) ?: continue
                val shown = if (rowStyle != null) CollectionRows.highlight(cell, rowStyle) else cell
                val base = if (isEnabled) t.text else t.muted
                drawCell(c, starts[col], y, minOf(w, rowWidth - starts[col]), shown, columns[col].align, base, t)
            }
        }
        if (barVisible) {
            CollectionRows.drawScrollbar(c, cb.width - 1, top, bodyHeight, state.offset, rows.size, bodyHeight, isFocused, t)
        }
    }

    private fun drawCell(c: Canvas, x: Int, y: Int, width: Int, line: Line, align: Alignment, base: Style, t: Theme) {
        if (width <= 0) return
        val cut = line.truncate(width, t.glyphs.ellipsis)
        val dx = when (align) {
            Alignment.Start -> 0
            Alignment.Center -> (width - cut.width) / 2
            Alignment.End -> width - cut.width
        }.coerceAtLeast(0)
        c.line(x + dx, y, cut, base, width - dx)
    }

    private val sortableColumns: List<Int> get() = columns.indices.filter { columns[it].sortable }

    private fun sort(column: Int) {
        state.sortBy(column)
        onSort?.invoke(column, state.ascending)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.ctrl || event.alt) return false
        if (CollectionRows.navigate(event, state)) return true
        val sortable = sortableColumns
        return when {
            event.code == KeyCode.Enter && onActivate != null -> {
                if (state.selected in rows.indices) onActivate.invoke(state.selected)
                true
            }
            CollectionRows.isChar(event, "s") && onSort != null && sortable.isNotEmpty() -> {
                val current = state.sortColumn ?: -1
                val next = sortable.firstOrNull { it > current } ?: sortable.first()
                state.sortColumn = next
                state.ascending = true
                onSort.invoke(next, true)
                true
            }
            CollectionRows.isChar(event, "S") && onSort != null && state.sortColumn != null -> {
                val current = state.sortColumn
                if (current != null) sort(current)
                true
            }
            else -> false
        }
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        val cb = contentBounds
        val bodyTop = cb.y + headerRows
        when (event.action) {
            MouseAction.ScrollUp -> {
                state.scrollBy(-CollectionRows.WHEEL_STEP)
                return true
            }
            MouseAction.ScrollDown -> {
                state.scrollBy(CollectionRows.WHEEL_STEP)
                return true
            }
            MouseAction.Drag -> {
                if (state.draggingScrollbar) {
                    state.scrollTo(CollectionRows.scrollbarOffset(event.y - bodyTop, bodyHeight, rows.size, bodyHeight))
                }
                return true
            }
            MouseAction.Release -> {
                state.draggingScrollbar = false
                return true
            }
            MouseAction.Press -> if (event.button != MouseButton.Left) return false
            else -> return false
        }
        val lx = event.x - cb.x
        val ly = event.y - cb.y
        if (lx !in 0 until cb.width || ly !in 0 until cb.height) return true
        if (ly < headerRows) {
            if (ly == 0 && onSort != null) {
                val col = columns.indices.firstOrNull {
                    val w = widths.getOrElse(it) { 0 }
                    w > 0 && lx >= starts[it] && lx < starts[it] + w + GAP
                }
                if (col != null && columns[col].sortable) sort(col)
            }
            return true
        }
        val by = ly - headerRows
        if (barVisible && lx == cb.width - 1) {
            state.draggingScrollbar = true
            state.scrollTo(CollectionRows.scrollbarOffset(by, bodyHeight, rows.size, bodyHeight))
            return true
        }
        val i = state.offset + by
        if (i !in rows.indices) return true
        if (i == state.selected && isFocused) onActivate?.invoke(i) else state.selected = i
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return buildList {
            add(KeyHint("${g.arrowUp}${g.arrowDown}", "move"))
            if (onSort != null && sortableColumns.isNotEmpty()) add(KeyHint("s", "sort"))
            if (onActivate != null) add(KeyHint(g.enter, "open"))
        }
    }

    private companion object {
        /** Cells between columns. */
        const val GAP = 2
    }
}

/**
 * A table: a header row, a divider and a virtualized, scrollable body with a row cursor. Only visible rows
 * are drawn. Cells that do not fit end with an ellipsis.
 *
 * Keys: Up/Down or k/j, PageUp/PageDown, Home/End or g/G move the cursor; Enter calls [onActivate]; with
 * [onSort], `s` sorts by the next sortable column and `S` flips the direction. Clicking a header sorts by
 * it (clicking again flips the direction); clicking a row selects it and clicking the selected row
 * activates it; the wheel scrolls.
 *
 * ```
 * val state = remember { TableState(sortColumn = 0) }
 * val sorted = files.sortedBy { it.name }.let { if (state.ascending) it else it.reversed() }
 * table(
 *     state,
 *     columns = listOf(Column("Name", ColumnWidth.Fill()), Column("Size", ColumnWidth.Fixed(8), Alignment.End)),
 *     rows = sorted.map { listOf(Line(it.name), Line(it.size.toString())) },
 *     onSort = { column, ascending -> /* rows are re-sorted on the next frame */ },
 * )
 * ```
 *
 * @param rows one list of cells per row; missing cells stay empty.
 * @param onSort called when the user changes the sort order; without it headers are not clickable.
 * @param onActivate called with the row index on Enter or a click on the selected row.
 * @param enabled when false the table is skipped by focus, ignores keys and the mouse, and is drawn muted.
 */
public fun Ui.table(
    state: TableState,
    columns: List<Column>,
    rows: List<List<Line>>,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    emptyText: String = "No rows",
    enabled: Boolean = true,
    onSort: ((column: Int, ascending: Boolean) -> Unit)? = null,
    onActivate: ((row: Int) -> Unit)? = null,
): TableNode = add(TableNode(state, columns, rows, showHeader, emptyText, onSort, onActivate, enabled), modifier)

/**
 * A [table] whose cells are plain strings, drawn in the theme's text style.
 *
 * ```
 * val state = remember { TableState() }
 * table(state, listOf(Column("Name"), Column("Role")), listOf(listOf("Ada", "Engineer"), listOf("Linus", "Maintainer")))
 * ```
 */
@JvmName("tableOfStrings")
public fun Ui.table(
    state: TableState,
    columns: List<Column>,
    rows: List<List<String>>,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    emptyText: String = "No rows",
    enabled: Boolean = true,
    onSort: ((column: Int, ascending: Boolean) -> Unit)? = null,
    onActivate: ((row: Int) -> Unit)? = null,
): TableNode = table(state, columns, StringRows(rows), modifier, showHeader, emptyText, enabled, onSort, onActivate)

/** Converts rows of strings to [Line]s lazily, so only the rows that are looked at are converted. */
private class StringRows(private val rows: List<List<String>>) : AbstractList<List<Line>>() {
    override val size: Int get() = rows.size
    override fun get(index: Int): List<Line> = rows[index].map { Line(it) }
}
