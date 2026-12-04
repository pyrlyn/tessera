package tessera.widgets

import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Span
import tessera.core.Style
import tessera.terminal.KeyEvent
import tessera.terminal.MouseEvent
import tessera.ui.Axis
import tessera.ui.Dimension
import tessera.ui.FlexNode
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** What a [DiffLine] is. */
public enum class DiffKind {
    /** An unchanged line, drawn after a space. */
    Context,

    /** A line only in the new version, after `+`, in the success color. */
    Added,

    /** A line only in the old version, after `-`, in the danger color. */
    Removed,

    /** A hunk header such as `@@ -1,2 +1,2 @@`, drawn as given in the info color. */
    Hunk,

    /** Any other header (`--- a/file`, `index …`), drawn as given, muted. */
    Meta,
}

/** A piece of a [DiffLine]'s text; [emphasized] pieces are the words that changed. */
public data class DiffSegment(
    public val text: String,
    public val emphasized: Boolean = false,
)

/** A row of a [diffBlock]: a [DiffLine] across the whole width, or a [DiffPair] of old and new lines. */
public sealed interface DiffRow

/**
 * One line of a diff, already computed by the caller: its [kind], its text as [segments] (mark the changed
 * words as emphasized for a word diff) and its line numbers in the old and new file, if known.
 */
public class DiffLine(
    public val kind: DiffKind,
    public val segments: List<DiffSegment>,
    public val oldNumber: Int? = null,
    public val newNumber: Int? = null,
) : DiffRow {
    /** A line with plain [text]. */
    public constructor(kind: DiffKind, text: String, oldNumber: Int? = null, newNumber: Int? = null) :
        this(kind, listOf(DiffSegment(text)), oldNumber, newNumber)

    /** The whole text, without the `+`/`-` sign. */
    public val text: String get() = segments.joinToString("") { it.text }

    override fun toString(): String = sign() + text

    internal fun sign(): String = when (kind) {
        DiffKind.Context -> " "
        DiffKind.Added -> "+"
        DiffKind.Removed -> "-"
        DiffKind.Hunk, DiffKind.Meta -> ""
    }
}

/**
 * An old line and the new line it became, for [DiffLayout.SideBySide]: either side may be null, which draws
 * an empty pad row on that side. In [DiffLayout.Stacked] the old line is drawn above the new one.
 */
public class DiffPair(
    public val old: DiffLine?,
    public val new: DiffLine?,
) : DiffRow

/** How a [diffBlock] lays out its rows. */
public enum class DiffLayout {
    /** One column: every line under the previous one. */
    Stacked,

    /** Two panes, old left and new right, with a divider; [DiffLine] rows still span both. */
    SideBySide,
}

/** The header row of a [diffBlock]; focusable when the block can be toggled. */
public class DiffHeaderNode(
    /** The header text. */
    public val text: String,
    /** Whether the rows are shown. */
    public val expanded: Boolean,
    private val onToggle: ((Boolean) -> Unit)?,
) : Node() {
    override val focusable: Boolean get() = onToggle != null
    override val defaultWidth: Dimension get() = Dimension.Fill()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(minOf(Line(text).width, available.width), minOf(1, available.height))

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.width <= 0 || cb.height <= 0) return
        val t = ctx.theme
        val ox = cb.x - bounds.x
        val oy = cb.y - bounds.y
        val line = Line(text).truncate(cb.width, t.glyphs.ellipsis)
        val style = if (isFocused) t.selection else t.strong
        if (isFocused) canvas.fill(Rect(ox, oy, line.width, 1), " ", style)
        canvas.line(ox, oy, line, style, cb.width)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        val toggle = onToggle ?: return false
        if (!event.isActivate) return false
        toggle(!expanded)
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        val toggle = onToggle ?: return false
        return handleClick(event) { toggle(!expanded) }
    }

    override fun hints(ctx: UiContext): List<KeyHint> =
        if (onToggle == null) emptyList() else listOf(KeyHint(ctx.theme.glyphs.enter, if (expanded) "collapse" else "expand"))
}

/** The rows of a [diffBlock], laid out for one width. */
public class DiffRowsNode(
    /** The rows, in display order. */
    public val rows: List<DiffRow>,
    /** Stacked or side by side. */
    public val layout: DiffLayout,
    /** Whether line numbers are drawn before the signs. */
    public val lineNumbers: Boolean,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    private val oldDigits = digits(rows) { it.oldNumber }
    private val newDigits = digits(rows) { it.newNumber }

    /** Screen rows: a full-width line, or the two halves of a pair (null halves are pad rows). */
    private val screen: List<Pair<DiffLine?, DiffLine?>> = buildList {
        for (r in rows) when (r) {
            is DiffLine -> add(r to null)
            is DiffPair -> if (layout == DiffLayout.SideBySide) {
                add(Pair(r.old ?: PAD, r.new ?: PAD))
            } else {
                r.old?.let { add(it to null) }
                r.new?.let { add(it to null) }
            }
        }
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val w = screen.maxOfOrNull { (a, b) -> if (b == null) lineFor(a!!, Side.Both, ctx.theme).width else available.width } ?: 0
        return Size(w.coerceAtMost(available.width), screen.size.coerceAtMost(available.height))
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.width <= 0 || cb.height <= 0) return
        val t = ctx.theme
        val ox = cb.x - bounds.x
        val oy = cb.y - bounds.y
        val w = cb.width
        val left = (w - 1) / 2
        val divider = popupBorder(t).vertical
        for ((i, row) in screen.withIndex()) {
            if (i >= cb.height) break
            val (a, b) = row
            val y = oy + i
            if (b == null) {
                canvas.line(ox, y, lineFor(a!!, Side.Both, t).truncate(w, t.glyphs.ellipsis), maxWidth = w)
                continue
            }
            if (a !== PAD && left > 0) canvas.line(ox, y, lineFor(a!!, Side.Old, t).truncate(left, t.glyphs.ellipsis), maxWidth = left)
            if (left < w) canvas.text(ox + left, y, divider, t.border)
            val right = w - left - 1
            if (b !== PAD && right > 0) canvas.line(ox + left + 1, y, lineFor(b, Side.New, t).truncate(right, t.glyphs.ellipsis), maxWidth = right)
        }
    }

    private enum class Side { Old, New, Both }

    /** [line] as drawn: line numbers (muted), the sign and the text in the kind's style, changed words reversed. */
    private fun lineFor(line: DiffLine, side: Side, t: Theme): Line {
        val base = kindStyle(line.kind, t)
        val spans = ArrayList<Span>()
        val numbered = lineNumbers && line.kind != DiffKind.Hunk && line.kind != DiffKind.Meta
        if (numbered) {
            // A column is as wide as the block's largest number on that side, and absent when it has none.
            fun num(n: Int?, digits: Int) = if (digits == 0) null else (n?.toString() ?: "").padStart(digits)
            val nums = when (side) {
                Side.Old -> listOfNotNull(num(line.oldNumber, oldDigits))
                Side.New -> listOfNotNull(num(line.newNumber, newDigits))
                Side.Both -> listOfNotNull(num(line.oldNumber, oldDigits), num(line.newNumber, newDigits))
            }
            if (nums.isNotEmpty()) spans.add(Span(nums.joinToString(" ") + " ", t.muted))
        }
        spans.add(Span(line.sign(), base))
        val changed = line.segments.any { it.emphasized }
        for (s in line.segments) {
            val style = when {
                !changed -> base
                // Changed words stand out, the rest of a changed line steps back.
                s.emphasized -> base + Style(reverse = true)
                else -> base + Style(dim = true)
            }
            spans.add(Span(s.text, style))
        }
        return Line(spans)
    }

    private companion object {
        // Marks the empty half of a pair; never drawn.
        val PAD = DiffLine(DiffKind.Context, "")

        fun digits(rows: List<DiffRow>, number: (DiffLine) -> Int?): Int {
            var max = 0
            fun see(l: DiffLine?) {
                val n = l?.let(number) ?: return
                max = maxOf(max, n.toString().length)
            }
            for (r in rows) when (r) {
                is DiffLine -> see(r)
                is DiffPair -> { see(r.old); see(r.new) }
            }
            return max
        }

        fun kindStyle(kind: DiffKind, t: Theme): Style = when (kind) {
            DiffKind.Context -> t.text
            DiffKind.Added -> t.success
            DiffKind.Removed -> t.danger
            DiffKind.Hunk -> t.info
            DiffKind.Meta -> t.muted
        }
    }
}

/** A [diffBlock]: its header and, while expanded, its rows. */
public class DiffBlockNode(
    /** The file the diff is for. */
    public val path: String,
    /** Whether the rows are shown. */
    public val expanded: Boolean,
    /** The layout of the rows. */
    public val layout: DiffLayout,
) : FlexNode(Axis.Vertical)

/**
 * One file's diff, already computed and paired by the caller: a header `± path  +n −m` (in the strong
 * style) and, while [expanded], the [rows]. The block draws; it never diffs, and it uses the [layout] it is
 * given (pick [DiffLayout.SideBySide] on wide screens yourself).
 *
 * - A [DiffLine] row spans the width: `+`/`-`/space and the text for added, removed and context lines, the
 *   text alone for hunk headers (info color) and other headers (muted).
 * - A [DiffPair] is drawn as two panes split by a vertical line when side by side, the old line left and
 *   the new one right, an empty half for a missing side; stacked, the old line comes first.
 * - Segments marked [DiffSegment.emphasized] are drawn in reverse video and the rest of that line dimmed,
 *   for word-level changes.
 * - [lineNumbers] (on by default side by side) puts the old number (left pane) or new number (right pane)
 *   before each sign; stacked rows get both.
 *
 * [added] and [removed] are shown in the header when given. With [onToggle] the header is focusable and
 * Enter, Space or a click toggles [expanded]. Long lines are cut with an ellipsis; put blocks in a
 * [Ui.scroll] area to scroll through a long diff.
 *
 * ```
 * diffBlock(
 *     "src/lib.rs",
 *     listOf(
 *         DiffLine(DiffKind.Hunk, "@@ -1,2 +1,2 @@"),
 *         DiffLine(DiffKind.Removed, "fn old() {}"),
 *         DiffLine(DiffKind.Added, "fn new() {}"),
 *         DiffLine(DiffKind.Context, "fn keep() {}"),
 *     ),
 *     added = 1, removed = 1,
 * )
 * ```
 */
public fun Ui.diffBlock(
    path: String,
    rows: List<DiffRow>,
    modifier: Modifier = Modifier,
    added: Int? = null,
    removed: Int? = null,
    layout: DiffLayout = DiffLayout.Stacked,
    lineNumbers: Boolean = layout == DiffLayout.SideBySide,
    expanded: Boolean = true,
    onToggle: ((Boolean) -> Unit)? = null,
    icon: String? = null,
    minus: String? = null,
): DiffBlockNode {
    val ascii = theme.glyphs.isAscii()
    val counts = buildString {
        if (added != null) append('+').append(added)
        if (removed != null) {
            if (isNotEmpty()) append(' ')
            append(minus ?: if (ascii) "-" else "−").append(removed)
        }
    }
    val header = buildString {
        append(icon ?: if (ascii) "*" else "±").append(' ').append(path)
        if (counts.isNotEmpty()) append("  ").append(counts)
    }
    return add(DiffBlockNode(path, expanded, layout), modifier) {
        add(DiffHeaderNode(header, expanded, onToggle))
        if (expanded && rows.isNotEmpty()) add(DiffRowsNode(rows, layout, lineNumbers))
    }
}
