package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** A segmented control; see [segmented]. */
public class SegmentedNode(
    /** The segment labels, left to right. */
    public val options: List<String>,
    /** Index of the selected segment, or -1 for none (an index outside [options] counts as none). */
    selected: Int,
    private val isEnabled: Boolean,
    private val onSelect: (Int) -> Unit,
) : Node() {
    /** Index of the selected segment, or -1 for none. */
    public val selected: Int = if (selected in options.indices) selected else -1

    /** The segment last under the pointer; kept across frames, it counts only while the node [isHovered]. */
    internal var hover: SegmentHover = SegmentHover()

    override val focusable: Boolean get() = isEnabled && options.isNotEmpty()
    override val enabled: Boolean get() = isEnabled

    private val natural = IntArray(options.size) { options[it].displayWidth() + 2 }
    private val total = if (options.isEmpty()) 0 else natural.sum() + options.size - 1

    /**
     * Segment widths (label plus one space each side) for [width] cells. When the labels do not fit, short
     * segments keep their width, the others share the rest equally (at least one cell) and are cut.
     */
    private fun widths(width: Int): IntArray {
        if (total <= width || options.isEmpty()) return natural
        // Short labels keep their size; the rest share what is left equally.
        val result = IntArray(options.size)
        var avail = width - (options.size - 1)
        var left = options.size
        for (i in options.indices.sortedBy { natural[it] }) {
            result[i] = minOf(natural[i], (avail / left).coerceAtLeast(1))
            avail -= result[i]
            left--
        }
        return result
    }

    private fun starts(widths: IntArray): IntArray {
        val s = IntArray(widths.size)
        var x = 0
        for (i in widths.indices) {
            s[i] = x
            x += widths[i] + 1
        }
        return s
    }

    override fun measureContent(available: Size, ctx: UiContext): Size =
        if (options.isEmpty()) Size.Zero else Size(minOf(total, available.width), 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        if (cw <= 0 || options.isEmpty()) return
        val focused = isFocused && isEnabled
        val ws = widths(cw)
        val xs = starts(ws)
        val separator = t.borderStyle.vertical.ifEmpty { "|" }
        val sepStyle = when {
            !isEnabled -> t.disabled
            focused -> t.borderFocused
            else -> t.border
        }
        val right = ox + cw
        val hovered = if (isHovered) hover.index else -1
        for (i in options.indices) {
            val x = ox + xs[i]
            if (x >= right) break
            if (i > 0) canvas.text(x - 1, oy, separator, sepStyle, right - x + 1)
            val on = i == selected
            val style = when {
                !isEnabled && on -> t.disabled + Style(reverse = true)
                !isEnabled -> t.disabled
                on && focused -> t.selection + Style(bold = true)
                on -> t.surface
                i == hovered -> t.text + Style(bold = true)
                else -> t.text
            }
            val w = minOf(ws[i], right - x)
            if (on) canvas.fill(Rect(x, oy, w, 1), " ", style)
            if (ws[i] > 2) canvas.text(x + 1, oy, fitLabel(options[i], ws[i] - 2, g), style, w - 1)
            else canvas.text(x, oy, fitLabel(options[i], ws[i], g), style, w)
        }
    }

    private fun select(index: Int) {
        val i = index.coerceIn(0, options.lastIndex)
        if (i != selected) onSelect(i)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain || options.isEmpty()) return false
        when {
            event.code == KeyCode.Left -> select(if (selected < 0) 0 else selected - 1)
            event.code == KeyCode.Right -> select(if (selected < 0) 0 else selected + 1)
            event.code == KeyCode.Home -> select(0)
            event.code == KeyCode.End -> select(options.lastIndex)
            event.code == KeyCode.Char && event.char.length == 1 && event.char[0] in '1'..'9' -> {
                val i = event.char[0] - '1'
                if (i >= options.size) return false
                select(i)
            }
            else -> return false
        }
        return true
    }

    /** Index of the segment at absolute x, or -1 (separators belong to no segment). */
    private fun segmentAt(x: Int): Int {
        val lx = x - contentBounds.x
        val ws = widths(contentBounds.width)
        val xs = starts(ws)
        return options.indices.firstOrNull { lx >= xs[it] && lx < xs[it] + ws[it] } ?: -1
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (!isEnabled) return false
        if (event.action == MouseAction.Move) {
            hover.index = segmentAt(event.x)
            return false
        }
        if (event.action != MouseAction.Press || event.button != MouseButton.Left) {
            return event.action == MouseAction.Release
        }
        val i = segmentAt(event.x)
        hover.index = i
        if (i >= 0) select(i)
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return if (options.size > 1) listOf(KeyHint(g.arrowLeft + g.arrowRight, "choose")) else emptyList()
    }
}

/** Which segment of a [SegmentedNode] the pointer is over, remembered across frames. */
internal class SegmentHover {
    var index: Int = -1
}

/**
 * A segmented control: a one-row group of mutually exclusive buttons, ` Day │ Week │ Month ` (`|` with ASCII
 * borders), with the selected segment filled. It is a single focus stop: Left/Right, Home/End and 1…9 change
 * the selection, a click picks a segment; [onSelect] receives its index. The selected segment is drawn in the
 * theme's surface style (reverse video), and in the selection style with focus-colored separators while the
 * control has focus, like the bar of [tabs]. Labels that do not fit are cut so every segment stays visible.
 *
 * ```
 * var range by remember { mutableStateOf(1) }
 * segmented(listOf("Day", "Week", "Month"), range, onSelect = { range = it })
 * ```
 */
public fun Ui.segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
): SegmentedNode {
    val hover = rememberForChild<SegmentedNode, SegmentHover>(modifier) { SegmentHover() }
    return add(SegmentedNode(options, selected, enabled, onSelect).also { it.hover = hover }, modifier)
}
