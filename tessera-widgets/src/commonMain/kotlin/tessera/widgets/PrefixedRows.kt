package tessera.widgets

import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Size
import tessera.core.Style
import tessera.ui.Dimension
import tessera.ui.Node
import tessera.ui.TextNode
import tessera.ui.UiContext

/**
 * One logical line of a [PrefixedRowsNode]: [body] after the [first] prefix, and continuation rows (when the
 * body wraps) after [rest], which defaults to blanks as wide as [first] so wrapped text hangs under the body.
 */
internal class PrefixedLine(
    val body: Line,
    val first: Line = Line.Empty,
    val rest: Line = blank(first.width),
    val base: Style = Style.Default,
    val wrap: Boolean = true,
) {
    companion object {
        fun blank(width: Int): Line = if (width <= 0) Line.Empty else Line(" ".repeat(width))
    }
}

/** A screen row of a [PrefixedRowsNode]: what to draw, over which base style. */
internal class PrefixedRow(val prefix: Line, val body: Line, val base: Style)

/** Shapes [PrefixedLine]s into screen rows: wraps or cuts each body to the room its prefix leaves. */
internal object PrefixedRows {
    fun shape(lines: List<PrefixedLine>, width: Int, ellipsis: String): List<PrefixedRow> {
        val out = ArrayList<PrefixedRow>()
        for (l in lines) {
            // Wrapped rows share one room, so a continuation prefix wider than the first can't overflow.
            val room = width - maxOf(l.first.width, if (l.wrap) l.rest.width else 0)
            when {
                room <= 0 -> out.add(PrefixedRow(l.first.truncate(width.coerceAtLeast(0), ellipsis), Line.Empty, l.base))
                !l.wrap || l.body.width <= room -> out.add(PrefixedRow(l.first, l.body.truncate(room, ellipsis), l.base))
                else -> for ((i, part) in TextNode.wrapLine(l.body, room).withIndex()) {
                    out.add(PrefixedRow(if (i == 0) l.first else l.rest, part, l.base))
                }
            }
        }
        return out
    }

    fun draw(canvas: Canvas, x: Int, y: Int, width: Int, height: Int, rows: List<PrefixedRow>) {
        for ((i, r) in rows.withIndex()) {
            if (i >= height) break
            val after = canvas.line(x, y + i, r.prefix, r.base, width)
            val used = after - x
            if (used < width) canvas.line(after, y + i, r.body, r.base, width - used)
        }
    }
}

/** Rows of text with a prefix column (a rail, a tag, a check mark) and hanging continuation rows. */
internal class PrefixedRowsNode(private val lines: List<PrefixedLine>) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    private var shaped: List<PrefixedRow> = emptyList()
    private var shapedWidth = -1
    private var shapedEllipsis = ""

    private fun rows(width: Int, ellipsis: String): List<PrefixedRow> {
        if (width != shapedWidth || ellipsis != shapedEllipsis) {
            shaped = PrefixedRows.shape(lines, width, ellipsis)
            shapedWidth = width
            shapedEllipsis = ellipsis
        }
        return shaped
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val rows = rows(available.width, ctx.theme.glyphs.ellipsis)
        val w = rows.maxOfOrNull { it.prefix.width + it.body.width } ?: 0
        return Size(w.coerceAtMost(available.width), rows.size.coerceAtMost(available.height))
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.width <= 0 || cb.height <= 0) return
        PrefixedRows.draw(canvas, cb.x - bounds.x, cb.y - bounds.y, cb.width, cb.height, rows(cb.width, ctx.theme.glyphs.ellipsis))
    }
}
