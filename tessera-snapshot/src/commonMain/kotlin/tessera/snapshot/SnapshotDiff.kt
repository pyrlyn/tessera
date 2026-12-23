package tessera.snapshot

import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Position
import tessera.core.Style
import tessera.core.export.SvgOptions
import tessera.core.export.toSvg
import kotlin.math.max

/** What changed between the [expected] snapshot and the [actual] one: as text ([report]) or a picture ([toSvg]). */
public class SnapshotDiff internal constructor(public val expected: Snapshot, public val actual: Snapshot) {
    private val width = max(expected.width, actual.width)
    private val height = max(expected.height, actual.height)

    /** The cells that look different, row by row. Cells only one of the two screens has are included. */
    public val changedCells: List<Position> = buildList {
        for (y in 0 until height) for (x in 0 until width) if (textChanged(x, y) || styleChanged(x, y)) add(Position(x, y))
    }

    /** Whether the snapshots look the same. */
    public val isEmpty: Boolean get() = expected == actual

    private fun Snapshot.has(x: Int, y: Int) = x < width && y < height

    private fun textChanged(x: Int, y: Int): Boolean =
        !expected.has(x, y) || !actual.has(x, y) || expected.symbol(x, y) != actual.symbol(x, y)

    private fun styleChanged(x: Int, y: Int): Boolean {
        if (!expected.has(x, y) || !actual.has(x, y)) return false
        val before = expected.style(x, y)
        val after = actual.style(x, y)
        if (before == after) return false
        // Where text appears or goes away, its own color is part of that change; the background is not.
        val blank = expected.symbol(x, y) == " " || actual.symbol(x, y) == " "
        return !blank || before.asDisplayed(" ") != after.asDisplayed(" ")
    }

    /**
     * The differences for a person to read: rows whose text changed as `-` expected and `+` actual lines with
     * the changed cells marked `^`, then style changes as `x 2..7: bold -> bold underline`. Coordinates start
     * at 0, as everywhere in Tessera. At most [maxRows] rows are listed.
     */
    public fun report(maxRows: Int = 20): String = buildString {
        if (isEmpty) return "no differences"
        val lines = ArrayList<String>()
        if (expected.width != actual.width || expected.height != actual.height) {
            lines.add("size: ${expected.width}x${expected.height} -> ${actual.width}x${actual.height}")
        }
        if (expected.cursor != actual.cursor) {
            lines.add("cursor: ${expected.cursor.describe()} -> ${actual.cursor.describe()}")
        }
        if (changedCells.isNotEmpty()) lines.add("cells: ${changedCells.size} of ${width * height} differ")
        val rows = changedCells.map { it.y }.distinct()
        for (y in rows.take(maxRows)) {
            lines.add("")
            lines.add("row $y")
            addRow(lines, y)
        }
        if (rows.size > maxRows) {
            lines.add("")
            lines.add("… and ${rows.size - maxRows} more rows")
        }
        append(lines.joinToString("\n"))
    }

    private fun addRow(lines: MutableList<String>, y: Int) {
        val marks = (0 until width).joinToString("") { if (textChanged(it, y)) "^" else " " }.trimEnd()
        if (marks.isEmpty()) {
            lines.add("    |${actual.row(y)}|")
        } else {
            if (y < expected.height) lines.add("  - |${expected.row(y)}|")
            if (y < actual.height) lines.add("  + |${actual.row(y)}|")
            lines.add("     $marks")
        }
        var x = 0
        while (x < width) {
            if (!styleChanged(x, y)) {
                x++
                continue
            }
            val before = expected.style(x, y)
            val after = actual.style(x, y)
            val start = x
            while (x < width && styleChanged(x, y) && expected.style(x, y) == before && actual.style(x, y) == after) x++
            val range = if (x - start == 1) "$start" else "$start..${x - 1}"
            lines.add("    x $range: ${before.describe()} -> ${after.describe()}")
        }
    }

    private fun Position?.describe(): String = if (this == null) "hidden" else "$x,$y"

    /**
     * Expected, actual and a map of the changes in one buffer. In the map, red cells have other text and yellow
     * cells only another style; the rest of the screen is dimmed. The three are side by side, or one above the
     * other when the screens are wide.
     */
    public fun toBuffer(): Buffer {
        val stacked = width > 60
        val paneWidth = max(width, MIN_PANE_WIDTH)
        val stepX = if (stacked) 0 else paneWidth + 3
        val stepY = if (stacked) height + 2 else 0
        val out = Buffer(paneWidth + stepX * 2, height + 1 + stepY * 2)

        fun pane(index: Int, title: String, source: Snapshot, style: (x: Int, y: Int) -> Style) {
            val left = index * stepX
            val top = index * stepY
            title.forEachIndexed { i, c -> out.setCell(left + i, top, c.toString(), Style.Bold) }
            for (y in 0 until height) for (x in 0 until width) {
                val symbol = if (source.has(x, y)) source.symbol(x, y) else " "
                if (symbol == Buffer.CONTINUATION) out.setStyle(left + x, top + 1 + y, style(x, y))
                else out.setCell(left + x, top + 1 + y, symbol, style(x, y))
            }
        }

        fun Snapshot.shown(x: Int, y: Int): Style = when {
            !has(x, y) -> Style.Default
            cursor == Position(x, y) -> style(x, y).let { it + Style(reverse = !it.isReverse) }
            else -> style(x, y)
        }
        pane(0, "expected", expected) { x, y -> expected.shown(x, y) }
        pane(1, "actual", actual) { x, y -> actual.shown(x, y) }
        val cursors = if (expected.cursor == actual.cursor) emptyList() else listOf(expected.cursor, actual.cursor)
        pane(2, "changes", actual) { x, y ->
            when {
                textChanged(x, y) -> Style(fg = Color.Black, bg = Color.Red)
                styleChanged(x, y) || Position(x, y) in cursors -> Style(fg = Color.Black, bg = Color.Yellow)
                else -> Style(fg = Color.BrightBlack)
            }
        }
        return out
    }

    /** [toBuffer] as a picture that any browser opens. */
    public fun toSvg(title: String = ""): String = toBuffer().toSvg(SvgOptions(title = title))

    private companion object {
        /** Room for the longest pane title. */
        const val MIN_PANE_WIDTH = 8
    }
}
