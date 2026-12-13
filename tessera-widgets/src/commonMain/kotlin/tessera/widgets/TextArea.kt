package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.graphemeWidth
import tessera.core.truncateToWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.terminal.PasteEvent
import tessera.ui.Dimension
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * The text, cursor and scroll position of a [textArea]. Create it once and keep it:
 *
 * ```
 * val notes = remember { TextAreaState("First line\nSecond line") }
 * textArea(notes)
 * ```
 *
 * Pasted `\r\n` becomes `\n` and tabs become four spaces.
 */
public class TextAreaState(
    initialText: String = "",
    maxLength: Int? = null,
) : TextEditState(initialText, maxLength, multiline = true) {
    /** First visible visual line. */
    internal var scrollY: Int = 0

    /** Cursor and version the view last scrolled to, so wheel scrolling is not undone by the next frame. */
    internal var revealedCursor: Int = -1
    internal var revealedVersion: Int = -1
}

/** One visual (soft-wrapped) line: graphemes `start until end`; the line break itself is not included. */
internal class VisualLine(val start: Int, val end: Int)

/**
 * Soft-wraps [chars] (graphemes, `"\n"` for line breaks) to [width] cells, breaking after spaces where
 * possible. Every logical line gives at least one visual line. One space at a break stays at the end of the
 * line, one cell past [width] (the editor keeps a spare column for it and for the cursor).
 */
internal fun wrapGraphemes(chars: List<String>, widths: List<Int>, width: Int): List<VisualLine> {
    val out = ArrayList<VisualLine>()
    val w = width.coerceAtLeast(1)
    var ls = 0
    while (true) {
        var le = ls
        while (le < chars.size && chars[le] != "\n") le++
        if (ls == le) out.add(VisualLine(ls, le))
        var s = ls
        while (s < le) {
            var used = 0
            var e = s
            var lastSpace = -1
            while (e < le && used + widths[e] <= w) {
                if (chars[e] == " ") lastSpace = e
                used += widths[e]
                e++
            }
            when {
                e == s -> e = s + 1
                // The space at the break hangs in the spare column instead of starting the next line.
                e < le && chars[e] == " " -> e++
                e < le && lastSpace >= s -> e = lastSpace + 1
            }
            out.add(VisualLine(s, e))
            s = e
        }
        if (le >= chars.size) break
        ls = le + 1
    }
    return out
}

/** A multi-line text editor; see [textArea]. */
public class TextAreaNode(
    /** The edited text. */
    public val state: TextAreaState,
    private val placeholder: String,
    private val label: String?,
    private val minLines: Int,
    private val maxLines: Int,
    private val isEnabled: Boolean,
    private val onChange: ((String) -> Unit)?,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled
    override val defaultWidth: Dimension get() = Dimension.Fill()

    private var cacheKey = Long.MIN_VALUE
    private var cache: List<VisualLine> = emptyList()

    private fun widths(): List<Int> = state.chars.map { if (it == "\n") 0 else graphemeWidth(it) }

    private fun lines(wrapWidth: Int): List<VisualLine> {
        val key = (state.version.toLong() shl 32) or wrapWidth.toLong()
        if (key != cacheKey) {
            cache = wrapGraphemes(state.chars, widths(), wrapWidth)
            cacheKey = key
        }
        return cache
    }

    /** Text area relative to [bounds]: inside the border, one cell of padding left, a gutter column right. */
    private fun textRect(): Rect {
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        return Rect(ox + 2, oy + 1, (contentBounds.width - 3).coerceAtLeast(0), (contentBounds.height - 2).coerceAtLeast(0))
    }

    /** Text wraps one cell before the gutter, so the cursor after a full line stays inside. */
    private fun wrapWidth(areaWidth: Int): Int = (areaWidth - 1).coerceAtLeast(1)

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val count = lines(wrapWidth(available.width - 3)).size
        val rows = count.coerceIn(minLines, maxOf(minLines, maxLines)) + 2
        val natural = maxOf(placeholder.displayWidth(), (label?.displayWidth() ?: 0) + 4) + 4
        return Size(minOf(available.width, maxOf(natural, 12)), rows)
    }

    private fun isLastSegment(l: VisualLine): Boolean = l.end >= state.length || state.chars[l.end] == "\n"

    private fun rowOf(lines: List<VisualLine>, index: Int): Int {
        var r = 0
        while (r + 1 < lines.size && lines[r + 1].start <= index) r++
        return r
    }

    private fun columnOf(l: VisualLine, index: Int, widths: List<Int>): Int {
        var c = 0
        for (i in l.start until index.coerceAtMost(l.end)) c += widths[i]
        return c
    }

    /** The grapheme index in [l] closest to column [col], never past a soft break. */
    private fun indexIn(l: VisualLine, col: Int, widths: List<Int>): Int {
        val i = indexAtColumn(widths, l.start, l.end, col)
        return if (i == l.end && !isLastSegment(l) && l.end > l.start) l.end - 1 else i
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        val focused = isFocused && isEnabled
        val frame = t.fieldFrame(focused, isEnabled)
        canvas.border(Rect(ox, oy, cw, contentBounds.height), t.borderStyle, frame)
        if (label != null && cw >= 7) {
            canvas.text(ox + 2, oy, " ", frame)
            val labelStyle = if (!isEnabled) t.disabled else if (focused) t.title + t.accentStrong else t.title
            val n = canvas.text(ox + 3, oy, label.truncateToWidth(cw - 7, g.ellipsis), labelStyle)
            canvas.text(ox + 3 + n, oy, " ", frame)
        }
        val area = textRect()
        if (area.width < 2 || area.height < 1) return
        val ww = wrapWidth(area.width)
        val lines = lines(ww)
        val widths = widths()
        val row = rowOf(lines, state.cursor)
        val col = columnOf(lines[row], state.cursor, widths)
        val h = area.height
        if (state.cursor != state.revealedCursor || state.version != state.revealedVersion) {
            if (row < state.scrollY) state.scrollY = row
            if (row >= state.scrollY + h) state.scrollY = row - h + 1
            state.revealedCursor = state.cursor
            state.revealedVersion = state.version
        }
        state.scrollY = state.scrollY.coerceIn(0, (lines.size - h).coerceAtLeast(0))
        if (state.isEmpty && placeholder.isNotEmpty()) {
            canvas.text(area.x, area.y, placeholder.truncateToWidth(ww, g.ellipsis), t.muted, ww)
        }
        val style = if (isEnabled) t.text else t.disabled
        for (i in 0 until h) {
            val li = state.scrollY + i
            if (li >= lines.size) break
            val l = lines[li]
            val s = buildString { for (k in l.start until l.end) append(state.chars[k]) }
            canvas.text(area.x, area.y + i, s, style, ww)
        }
        if (lines.size > h) {
            val x = area.x + area.width - 1
            val thumb = (h * h / lines.size).coerceIn(1, h)
            val max = lines.size - h
            val top = (h - thumb) * state.scrollY / max
            for (i in 0 until h) {
                val on = i in top until top + thumb
                canvas.put(x, area.y + i, if (on) g.scrollThumb else g.scrollTrack, if (on) t.accent else t.border)
            }
        }
        if (focused && row - state.scrollY in 0 until h) {
            showCursor(ctx, bounds.x + area.x + col, bounds.y + area.y + row - state.scrollY)
        }
    }

    private fun moveVertical(delta: Int) {
        val area = textRect()
        val lines = lines(wrapWidth(area.width))
        val widths = widths()
        val row = rowOf(lines, state.cursor)
        val target = row + delta
        if (target < 0) {
            state.moveToStart()
            return
        }
        if (target > lines.lastIndex) {
            state.moveToEnd()
            return
        }
        val pref = if (state.preferredColumn >= 0) state.preferredColumn else columnOf(lines[row], state.cursor, widths)
        state.cursor = indexIn(lines[target], pref, widths)
        state.preferredColumn = pref
    }

    private fun moveVisualLineEdge(end: Boolean) {
        val lines = lines(wrapWidth(textRect().width))
        val l = lines[rowOf(lines, state.cursor)]
        state.cursor = when {
            !end -> l.start
            isLastSegment(l) || l.end == l.start -> l.end
            else -> l.end - 1
        }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        val before = state.version
        val page = (textRect().height - 1).coerceAtLeast(1)
        val handled = when {
            event.code == KeyCode.Enter && event.isPlain -> { state.insert("\n"); true }
            event.code == KeyCode.Up && event.isPlain -> { moveVertical(-1); true }
            event.code == KeyCode.Down && event.isPlain -> { moveVertical(1); true }
            event.code == KeyCode.PageUp && event.isPlain -> { moveVertical(-page); true }
            event.code == KeyCode.PageDown && event.isPlain -> { moveVertical(page); true }
            event.code == KeyCode.Home && event.ctrl -> { state.moveToStart(); true }
            event.code == KeyCode.End && event.ctrl -> { state.moveToEnd(); true }
            event.code == KeyCode.Home && event.isPlain -> { moveVisualLineEdge(false); true }
            event.code == KeyCode.End && event.isPlain -> { moveVisualLineEdge(true); true }
            else -> state.handleEditKey(event)
        }
        if (state.version != before) onChange?.invoke(state.text)
        return handled
    }

    override fun onPaste(event: PasteEvent, ctx: UiContext): Boolean {
        val before = state.version
        state.insert(event.text)
        if (state.version != before) onChange?.invoke(state.text)
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        val area = textRect()
        val lines = lines(wrapWidth(area.width))
        when (event.action) {
            MouseAction.Press, MouseAction.Drag -> {
                if (event.action == MouseAction.Press && event.button != MouseButton.Left) return false
                if (event.action == MouseAction.Drag && !isOwnDrag(event)) return false
                val row = (state.scrollY + event.y - bounds.y - area.y).coerceIn(0, lines.lastIndex)
                state.cursor = indexIn(lines[row], event.x - bounds.x - area.x, widths())
                // Clicking moves the cursor where the user looks: no scrolling needed.
                state.revealedCursor = state.cursor
                return true
            }
            MouseAction.Release -> return true
            MouseAction.ScrollUp, MouseAction.ScrollDown -> {
                val max = (lines.size - area.height).coerceAtLeast(0)
                if (max == 0) return false
                val d = if (event.action == MouseAction.ScrollUp) -1 else 1
                state.scrollY = (state.scrollY + d).coerceIn(0, max)
                return true
            }
            else -> return false
        }
    }

    override fun hints(ctx: UiContext): List<KeyHint> = listOf(KeyHint(ctx.theme.glyphs.enter, "new line"))
}

/**
 * A multi-line text editor in a box. Long lines wrap softly at word boundaries; the box grows with the text
 * from [minLines] to [maxLines] rows (or takes the height from [modifier]) and scrolls to keep the cursor
 * visible.
 *
 * Keys: characters insert, Enter starts a new line, Up/Down move by visual line, Home/End to the start/end
 * of the visual line, Ctrl+Home/Ctrl+End to the start/end of the text, PageUp/PageDown, plus the editing keys
 * of [textField]. Tab still moves focus. A click places the cursor; the mouse wheel scrolls.
 *
 * ```
 * val message = remember { TextAreaState() }
 * textArea(message, placeholder = "Write a message", label = "Message")
 * ```
 */
public fun Ui.textArea(
    state: TextAreaState,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    minLines: Int = 3,
    maxLines: Int = 10,
    enabled: Boolean = true,
    onChange: ((String) -> Unit)? = null,
): TextAreaNode = add(TextAreaNode(state, placeholder, label, minLines.coerceAtLeast(1), maxLines, enabled, onChange), modifier)
