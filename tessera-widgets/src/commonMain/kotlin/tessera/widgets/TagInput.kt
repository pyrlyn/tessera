package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.dropWidth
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
 * The pending text and the chip selection of a [tagInput]. [tagInput] remembers one by itself; hoist it to
 * read or change the text being typed:
 *
 * ```
 * val tagsState = remember { TagInputState() }
 * tagInput(tags, { tags = it }, state = tagsState)
 * text("typing: ${tagsState.input.text}")
 * ```
 */
public class TagInputState {
    /** The text typed after the chips, not yet a tag. */
    public val input: TextFieldState = TextFieldState()

    /** Index of the selected chip, or -1 while the text entry is active. */
    public var selectedTag: Int = -1

    /** The message from the last rejected tag; cleared when the text changes. */
    public var error: String? = null
        internal set
}

/** Where a [tagInput] draws its chips and its text entry, relative to the flow area. */
private class TagFlow(
    val chipX: IntArray,
    val chipY: IntArray,
    val chipW: IntArray,
    val chipLabel: List<String>,
    val entryX: Int,
    val entryY: Int,
    val entryW: Int,
    val rows: Int,
)

/** A list of tags edited as chips followed by a text entry; see [tagInput]. */
public class TagInputNode(
    /** The tags, in order. */
    public val tags: List<String>,
    /** The pending text and chip selection. */
    public val state: TagInputState,
    private val placeholder: String,
    private val label: String?,
    private val compact: Boolean,
    private val isEnabled: Boolean,
    private val suggestions: List<String>?,
    private val validate: ((String) -> String?)?,
    private val onChange: (List<String>) -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled
    override val defaultWidth: Dimension get() = Dimension.Fill()

    init {
        if (state.selectedTag !in tags.indices) state.selectedTag = -1
    }

    /** The selected chip, or -1. */
    private val selectedTag: Int get() = if (state.selectedTag in tags.indices) state.selectedTag else -1

    /** The suggestion that completes the pending text, or null. */
    public val completion: String? = run {
        val typed = state.input.text
        if (suggestions == null || typed.isBlank()) {
            null
        } else {
            suggestions.firstOrNull { it.length > typed.length && it.startsWith(typed, ignoreCase = true) && it !in tags }
        }
    }

    private fun prefixWidth(ctx: UiContext): Int =
        if (!compact) 0 else (label?.let { it.displayWidth() + 1 } ?: 0) + ctx.theme.glyphs.prompt.displayWidth() + 1

    /** Width of the flow area for a content width of [contentWidth]. */
    private fun flowWidth(contentWidth: Int, ctx: UiContext): Int =
        if (compact) contentWidth - prefixWidth(ctx) else contentWidth - 4

    private fun flow(width: Int): TagFlow {
        val w = width.coerceAtLeast(1)
        val n = tags.size
        val xs = IntArray(n)
        val ys = IntArray(n)
        val ws = IntArray(n)
        val labels = ArrayList<String>(n)
        var x = 0
        var y = 0
        for ((i, tag) in tags.withIndex()) {
            var cw = tag.displayWidth() + CHIP_EXTRA
            var shown = tag
            if (cw > w) {
                shown = tag.truncateToWidth((w - CHIP_EXTRA).coerceAtLeast(0), "")
                cw = shown.displayWidth() + CHIP_EXTRA
            }
            if (x > 0 && x + cw > w) {
                x = 0
                y++
            }
            xs[i] = x
            ys[i] = y
            ws[i] = cw
            labels += shown
            x += cw + 1
        }
        val need = minOf(w, ENTRY_MIN)
        if (x > 0 && w - x < need) {
            x = 0
            y++
        }
        return TagFlow(xs, ys, ws, labels, x, y, (w - x).coerceAtLeast(0), y + 1)
    }

    private fun errorRows(): Int = if (state.error != null) 1 else 0

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val fw = flowWidth(available.width, ctx)
        val f = flow(fw)
        val natural = tags.sumOf { it.displayWidth() + CHIP_EXTRA + 1 } +
            maxOf(ENTRY_MIN, placeholder.displayWidth() + 1, state.input.text.displayWidth() + 1)
        val w = if (compact) prefixWidth(ctx) + natural else maxOf(natural + 4, (label?.displayWidth() ?: 0) + 6)
        val h = f.rows + (if (compact) 0 else 2) + errorRows()
        return Size(minOf(w, available.width), h)
    }

    /** The flow area relative to [bounds]. */
    private fun flowOrigin(ctx: UiContext): Pair<Int, Int> {
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        return if (compact) Pair(ox + prefixWidth(ctx), oy) else Pair(ox + 2, oy + 1)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        if (cw <= 0) return
        val focused = isFocused && isEnabled
        val error = state.error
        val f = flow(flowWidth(cw, ctx))
        val labelStyle = when {
            !isEnabled -> t.disabled
            focused -> t.title + t.accentStrong
            else -> t.title
        }
        if (compact) {
            var x = ox
            if (label != null) x += canvas.text(x, oy, label, labelStyle, cw) + 1
            val promptStyle = when {
                !isEnabled -> t.disabled
                error != null -> t.danger
                focused -> t.accentStrong
                else -> t.muted
            }
            canvas.text(x, oy, g.prompt, promptStyle, ox + cw - x)
        } else {
            val frame = t.fieldFrame(focused, isEnabled, error != null)
            canvas.border(Rect(ox, oy, cw, f.rows + 2), t.borderStyle, frame)
            if (label != null && cw >= 7) {
                canvas.text(ox + 2, oy, " ", frame)
                val n = canvas.text(ox + 3, oy, label.truncateToWidth(cw - 7, g.ellipsis), labelStyle)
                canvas.text(ox + 3 + n, oy, " ", frame)
            }
        }
        val (fx, fy) = flowOrigin(ctx)
        val fw = flowWidth(cw, ctx)
        if (fw > 0) {
            drawChips(canvas, ctx, f, fx, fy, fw, focused)
            drawEntry(canvas, ctx, f, fx, fy, focused)
        }
        if (error != null) {
            val ey = oy + f.rows + if (compact) 0 else 2
            canvas.text(ox, ey, "${g.cross} $error".truncateToWidth(cw, g.ellipsis), t.danger, cw)
        }
    }

    private fun drawChips(canvas: Canvas, ctx: UiContext, f: TagFlow, fx: Int, fy: Int, fw: Int, focused: Boolean) {
        val t = ctx.theme
        val g = t.glyphs
        val ascii = isAscii(g.cross)
        for (i in tags.indices) {
            val style = when {
                !isEnabled -> t.disabled + t.surface
                i == selectedTag && focused -> t.selection + Style(bold = true, underline = true)
                else -> t.surface
            }
            val chip = if (ascii) "[${f.chipLabel[i]} ${g.cross}]" else " ${f.chipLabel[i]} ${g.cross} "
            val x = fx + f.chipX[i]
            val y = fy + f.chipY[i]
            canvas.fill(Rect(x, y, minOf(f.chipW[i], fw - f.chipX[i]), 1), " ", style)
            canvas.text(x, y, chip, style, fw - f.chipX[i])
        }
    }

    private fun drawEntry(canvas: Canvas, ctx: UiContext, f: TagFlow, fx: Int, fy: Int, focused: Boolean) {
        val t = ctx.theme
        val input = state.input
        val w = f.entryW
        val x = fx + f.entryX
        val y = fy + f.entryY
        if (w <= 0) return
        val editing = focused && selectedTag < 0
        if (input.isEmpty) {
            input.scrollX = 0
            if (tags.isEmpty() && placeholder.isNotEmpty()) {
                canvas.text(x, y, placeholder.truncateToWidth(w, t.glyphs.ellipsis), t.muted, w)
            }
            if (editing) showCursor(ctx, bounds.x + x, bounds.y + y)
            return
        }
        val widths = input.chars.map { graphemeWidth(it) }
        var cursorCol = 0
        for (i in 0 until input.cursor) cursorCol += widths[i]
        val total = widths.sum()
        var scroll = input.scrollX
        if (cursorCol < scroll) scroll = cursorCol
        if (cursorCol >= scroll + w) scroll = cursorCol - w + 1
        scroll = scroll.coerceAtMost((total + 1 - w).coerceAtLeast(0)).coerceAtLeast(0)
        input.scrollX = scroll
        val drawn = canvas.text(x, y, input.text.dropWidth(scroll), if (isEnabled) t.text else t.disabled, w)
        val c = completion
        if (c != null && editing && input.cursor == input.length && drawn < w) {
            val rest = c.drop(input.text.length)
            canvas.text(x + drawn, y, rest, t.muted, w - drawn)
        }
        if (editing) showCursor(ctx, bounds.x + x + cursorCol - scroll, bounds.y + y)
    }

    /**
     * Adds the comma-separated parts of the pending text as tags, except the last one when [keepLast] (it is
     * still being typed). Empty parts and duplicates are dropped; parts [validate] rejects stay in the text and
     * set [TagInputState.error].
     */
    private fun commit(keepLast: Boolean) {
        val input = state.input
        val parts = input.text.split(',')
        val complete = if (keepLast) parts.dropLast(1) else parts
        val pending = if (keepLast) parts.last() else ""
        val next = tags.toMutableList()
        val rejected = ArrayList<String>()
        var error: String? = null
        for (p in complete) {
            val tag = p.trim()
            if (tag.isEmpty() || tag in next) continue
            val message = validate?.invoke(tag)
            if (message != null) {
                rejected += tag
                error = message
            } else {
                next += tag
            }
        }
        if (next != tags) onChange(next)
        val keep = rejected.joinToString(", ")
        input.text = when {
            keep.isEmpty() -> pending.trimStart()
            pending.isBlank() -> keep
            else -> "$keep, ${pending.trimStart()}"
        }
        state.error = error
    }

    private fun remove(i: Int, keepSelection: Boolean) {
        if (i !in tags.indices) return
        onChange(tags.filterIndexed { j, _ -> j != i })
        val left = tags.size - 1
        state.selectedTag = if (keepSelection && left > 0) minOf(i, left - 1) else -1
    }

    private fun acceptCompletion(): Boolean {
        val c = completion ?: return false
        state.input.text = c
        state.error = null
        return true
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!isEnabled) return false
        val input = state.input
        val sel = selectedTag
        if (event.isPlain) {
            when {
                sel >= 0 && event.code == KeyCode.Left -> { state.selectedTag = (sel - 1).coerceAtLeast(0); return true }
                sel >= 0 && event.code == KeyCode.Right -> {
                    state.selectedTag = if (sel + 1 < tags.size) sel + 1 else -1
                    return true
                }
                sel >= 0 && event.code == KeyCode.Delete -> { remove(sel, keepSelection = true); return true }
                sel >= 0 && event.code == KeyCode.Backspace -> { remove(sel, keepSelection = false); return true }
                sel >= 0 && event.code == KeyCode.Escape -> { state.selectedTag = -1; return true }
                sel < 0 && tags.isNotEmpty() && input.cursor == 0 && event.code == KeyCode.Left -> {
                    state.selectedTag = tags.lastIndex
                    return true
                }
                sel < 0 && tags.isNotEmpty() && input.isEmpty && event.code == KeyCode.Backspace -> {
                    state.selectedTag = tags.lastIndex
                    return true
                }
                event.code == KeyCode.Enter -> {
                    if (input.isEmpty) return false
                    state.selectedTag = -1
                    commit(keepLast = false)
                    return true
                }
                event.code == KeyCode.Tab && !event.shift && sel < 0 && acceptCompletion() -> return true
                event.code == KeyCode.Right && sel < 0 && input.cursor == input.length && acceptCompletion() -> return true
                event.code == KeyCode.Home -> { state.selectedTag = -1; input.moveToStart(); return true }
                event.code == KeyCode.End -> { state.selectedTag = -1; input.moveToEnd(); return true }
            }
        }
        val before = input.version
        val handled = input.handleEditKey(event)
        if (handled) state.selectedTag = -1
        if (input.version != before) {
            state.error = null
            if (event.isPrintable && event.char == ",") commit(keepLast = true)
        }
        return handled
    }

    override fun onPaste(event: PasteEvent, ctx: UiContext): Boolean {
        if (!isEnabled) return false
        val text = event.text.replace("\r\n", ",").replace('\r', ',').replace('\n', ',')
        state.selectedTag = -1
        state.input.insert(text)
        state.error = null
        if (',' in text) commit(keepLast = true)
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (!isEnabled) return false
        when (event.action) {
            MouseAction.Press -> {
                if (event.button != MouseButton.Left) return false
                val (fx, fy) = flowOrigin(ctx)
                val f = flow(flowWidth(contentBounds.width, ctx))
                val lx = event.x - bounds.x - fx
                val ly = event.y - bounds.y - fy
                for (i in tags.indices) {
                    if (ly != f.chipY[i] || lx < f.chipX[i] || lx >= f.chipX[i] + f.chipW[i]) continue
                    if (lx >= f.chipX[i] + f.chipW[i] - 2) remove(i, keepSelection = false) else state.selectedTag = i
                    return true
                }
                state.selectedTag = -1
                if (ly == f.entryY && lx >= f.entryX) {
                    val widths = state.input.chars.map { graphemeWidth(it) }
                    state.input.cursor = indexAtColumn(widths, 0, widths.size, lx - f.entryX + state.input.scrollX)
                }
                return true
            }
            MouseAction.Release -> return true
            else -> return false
        }
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        if (selectedTag >= 0) {
            return listOf(KeyHint(g.arrowLeft + g.arrowRight, "tag"), KeyHint("Del", "remove"), KeyHint("Esc", "back"))
        }
        val hints = mutableListOf(KeyHint(g.enter, "add"))
        if (completion != null) hints += KeyHint("Tab", "complete")
        // Left reaches the chips only from the start of the text (Backspace only from an empty entry).
        if (tags.isNotEmpty() && state.input.cursor == 0) hints += KeyHint(g.arrowLeft, "tags")
        return hints
    }

    private companion object {
        /** Cells a chip adds around its label: `[label x]` or ` label ✗ `. */
        const val CHIP_EXTRA = 4

        /** The narrowest text entry next to chips before it moves to its own line. */
        const val ENTRY_MIN = 10
    }
}

/**
 * Tags edited as chips followed by a text entry: `[ kotlin ✗ ][ native ✗ ] tui│`. By default it is a box with
 * [label] in the top border, like [textField]; [compact] makes it borderless with a `›` prompt. Chips wrap onto
 * more lines when they do not fit, and the widget grows.
 *
 * Typing edits the pending text (with the [textField] editing keys); Enter or `,` turns it into a tag
 * (trimmed; empty text and duplicates are dropped, and text that [validate] rejects stays with the message
 * under the field). Pasted text is split at commas and line breaks. Backspace in an empty entry selects the
 * last chip and removes it on the next press; Left at the start of the text selects the last chip, Left/Right
 * move the chip selection (Right past the last chip returns to the text), Delete removes the selected chip and
 * Esc returns to the text. With [suggestions], the first one that starts with the typed text (ignoring case
 * and the tags already added) is shown after the cursor, and Tab or Right at the end accepts it. Clicking a
 * chip selects it, clicking its `✗` removes it. [onChange] receives the new list.
 *
 * ```
 * var tags by remember { mutableStateOf(listOf("kotlin", "native")) }
 * tagInput(tags, onChange = { tags = it }, placeholder = "Add a topic", label = "Topics",
 *     suggestions = listOf("kotlin", "multiplatform", "terminal", "tui"))
 * ```
 */
public fun Ui.tagInput(
    tags: List<String>,
    onChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    compact: Boolean = false,
    enabled: Boolean = true,
    suggestions: List<String>? = null,
    validate: ((String) -> String?)? = null,
    state: TagInputState = rememberForChild<TagInputNode, TagInputState>(modifier) { TagInputState() },
): TagInputNode = add(
    TagInputNode(tags, state, placeholder, label, compact, enabled, suggestions, validate, onChange),
    modifier,
)
