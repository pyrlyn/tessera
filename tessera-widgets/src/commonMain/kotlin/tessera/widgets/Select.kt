package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Placement
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * Whether a [select] is open, and where its dropdown is. [select] remembers one by itself; hoist it to open
 * or close the dropdown from code:
 *
 * ```
 * val colorSelect = remember { SelectState() }
 * select(colors, color, { color = it }, state = colorSelect)
 * onKey("c", "color") { colorSelect.expanded = true }
 * ```
 */
public class SelectState {
    /** True while the dropdown is shown. */
    public var expanded: Boolean = false
        set(value) {
            if (value && !field) pendingOpen = true
            field = value
        }

    /** The option under the dropdown's highlight. */
    internal var highlighted: Int = 0

    /** First option shown in the dropdown. */
    internal var scroll: Int = 0

    /** Set when the dropdown opens; the next build moves the highlight to the selected option. */
    internal var pendingOpen: Boolean = false

    /** Closes the dropdown. */
    public fun close() {
        expanded = false
    }
}

/** Index of the next option after [from] (wrapping around) that starts with [key], or -1. */
internal fun typeAhead(options: List<String>, from: Int, key: String): Int {
    if (options.isEmpty() || key.isBlank()) return -1
    for (k in 1..options.size) {
        val i = (from + k).mod(options.size)
        if (options[i].startsWith(key, ignoreCase = true)) return i
    }
    return -1
}

/** The closed field of a [select]. */
public class SelectNode(
    /** The option labels. */
    public val options: List<String>,
    /** Index of the selected option, or -1 for none (an index outside [options] counts as none). */
    selected: Int,
    private val placeholder: String?,
    private val label: String?,
    private val compact: Boolean,
    private val isEnabled: Boolean,
    /** Whether the dropdown is open. */
    public val state: SelectState,
    private val onSelect: (Int) -> Unit,
) : Node() {
    /** Index of the selected option, or -1 for none. */
    public val selected: Int = if (selected in options.indices) selected else -1

    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled

    private fun placeholderText(ctx: UiContext): String = placeholder ?: ("Select" + ctx.theme.glyphs.ellipsis)

    private fun value(): String? = options.getOrNull(selected)

    private fun labelWidth(): Int = label?.let { it.displayWidth() + 1 } ?: 0

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val valueW = maxOf(options.maxOfOrNull { it.displayWidth() } ?: 0, placeholderText(ctx).displayWidth())
        val size = if (compact) {
            Size(labelWidth() + valueW + 6, 1)
        } else {
            Size(maxOf(valueW + 6, (label?.displayWidth() ?: 0) + 6), 3)
        }
        return Size(minOf(size.width, available.width), size.height)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        val focused = (isFocused || state.expanded) && isEnabled
        val v = value()
        val valueStyle = when {
            !isEnabled -> t.disabled
            v == null -> t.muted
            else -> t.text
        }
        val shown = v ?: placeholderText(ctx)
        val arrow = if (state.expanded) g.triangleUp else g.triangleDown
        val arrowStyle = if (focused) t.accentStrong else t.muted
        val labelStyle = when {
            !isEnabled -> t.disabled
            focused -> t.title + t.accentStrong
            else -> t.title
        }
        if (compact) {
            var x = ox
            val right = ox + cw
            if (label != null) x += canvas.text(x, oy, label, labelStyle, cw) + 1
            val bracket = when {
                !isEnabled -> t.disabled
                focused -> t.accentStrong
                else -> t.border
            }
            val room = right - x - 6
            canvas.text(x, oy, "[", bracket, right - x)
            if (room > 0) canvas.text(x + 2, oy, shown.truncateToWidth(room, g.ellipsis), valueStyle)
            if (right - 3 > x) canvas.text(right - 3, oy, arrow, arrowStyle)
            if (right - 1 > x) canvas.text(right - 1, oy, "]", bracket)
        } else {
            val frame = t.fieldFrame(focused, isEnabled)
            canvas.border(Rect(ox, oy, cw, 3), t.borderStyle, frame)
            if (label != null && cw >= 7) {
                canvas.text(ox + 2, oy, " ", frame)
                val n = canvas.text(ox + 3, oy, label.truncateToWidth(cw - 7, g.ellipsis), labelStyle)
                canvas.text(ox + 3 + n, oy, " ", frame)
            }
            val room = cw - 6
            if (room > 0) canvas.text(ox + 2, oy + 1, shown.truncateToWidth(room, g.ellipsis), valueStyle)
            if (cw >= 5) canvas.text(ox + cw - 3, oy + 1, arrow, arrowStyle)
        }
    }

    private fun open() {
        if (options.isNotEmpty()) state.expanded = true
    }

    private fun choose(i: Int) {
        if (i in options.indices && i != selected) onSelect(i)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.alt && !event.ctrl && event.code == KeyCode.Down) {
            open()
            return true
        }
        if (!event.isPlain || options.isEmpty()) return false
        when {
            event.isActivate -> open()
            event.code == KeyCode.Up -> choose(if (selected < 0) 0 else (selected - 1).coerceAtLeast(0))
            event.code == KeyCode.Down -> choose(if (selected < 0) 0 else (selected + 1).coerceAtMost(options.lastIndex))
            event.isPrintable -> {
                val i = typeAhead(options, selected, event.char)
                if (i < 0) return false
                choose(i)
            }
            else -> return false
        }
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = when (event.action) {
        MouseAction.Press -> {
            if (event.button == MouseButton.Left) open()
            event.button == MouseButton.Left
        }
        MouseAction.Release -> true
        else -> false
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.enter, "open"), KeyHint(g.arrowUp + g.arrowDown, "change"))
    }
}

/** The dropdown list of an open [select]. */
internal class SelectMenuNode(
    private val field: SelectNode,
    /** Cells of the field left of the menu (the label of a compact select). */
    private val fieldOffset: Int,
    private val options: List<String>,
    private val selected: Int,
    private val maxVisible: Int,
    private val state: SelectState,
    private val onSelect: (Int) -> Unit,
) : Node() {
    override val focusable: Boolean get() = true

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val textW = options.maxOfOrNull { it.displayWidth() } ?: 0
        val w = maxOf(field.bounds.width - fieldOffset, textW + 6)
        val h = minOf(options.size, maxVisible.coerceAtLeast(1)) + 2
        return Size(minOf(w, available.width), minOf(h, available.height))
    }

    private val visibleRows: Int get() = (bounds.height - 2).coerceAtLeast(0)

    private fun reveal() {
        val v = visibleRows
        if (v <= 0) return
        val h = state.highlighted
        if (h < state.scroll) state.scroll = h
        if (h >= state.scroll + v) state.scroll = h - v + 1
        state.scroll = state.scroll.coerceIn(0, (options.size - v).coerceAtLeast(0))
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val w = canvas.width
        val h = canvas.height
        state.highlighted = state.highlighted.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        reveal()
        canvas.border(canvas.bounds, t.borderStyle, t.borderFocused)
        val rows = visibleRows
        for (r in 0 until rows) {
            val i = state.scroll + r
            if (i >= options.size) break
            val y = 1 + r
            val hl = i == state.highlighted
            if (hl) canvas.fill(Rect(1, y, (w - 2).coerceAtLeast(0), 1), " ", t.selection)
            val rowStyle = if (hl) t.selection else t.text
            if (i == selected) canvas.text(2, y, checkMark(g), if (hl) t.selection else t.accent, w - 3)
            if (w > 5) canvas.text(4, y, options[i].truncateToWidth(w - 5, g.ellipsis), rowStyle)
        }
        if (w >= 4) {
            if (state.scroll > 0) canvas.text(w - 3, 0, g.triangleUp, t.muted)
            if (state.scroll + rows < options.size) canvas.text(w - 3, h - 1, g.triangleDown, t.muted)
        }
    }

    private fun highlight(i: Int) {
        state.highlighted = i.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        reveal()
    }

    private fun pick(i: Int) {
        state.close()
        if (i in options.indices && i != selected) onSelect(i)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain) return false
        val page = (visibleRows - 1).coerceAtLeast(1)
        when {
            event.isActivate -> pick(state.highlighted)
            event.code == KeyCode.Up -> highlight(state.highlighted - 1)
            event.code == KeyCode.Down -> highlight(state.highlighted + 1)
            event.code == KeyCode.Home -> highlight(0)
            event.code == KeyCode.End -> highlight(options.lastIndex)
            event.code == KeyCode.PageUp -> highlight(state.highlighted - page)
            event.code == KeyCode.PageDown -> highlight(state.highlighted + page)
            event.code == KeyCode.Tab -> state.close()
            event.isPrintable -> {
                val i = typeAhead(options, state.highlighted, event.char)
                if (i < 0) return true
                highlight(i)
            }
            else -> return false
        }
        return true
    }

    private fun rowAt(x: Int, y: Int): Int {
        val lx = x - bounds.x
        val ly = y - bounds.y - 1
        if (lx < 1 || lx >= bounds.width - 1 || ly !in 0 until visibleRows) return -1
        val i = state.scroll + ly
        return if (i < options.size) i else -1
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        when (event.action) {
            MouseAction.Press, MouseAction.Drag -> {
                if (event.action == MouseAction.Press && event.button != MouseButton.Left) return false
                if (event.action == MouseAction.Drag && !isOwnDrag(event)) return false
                val i = rowAt(event.x, event.y)
                if (i >= 0) highlight(i)
            }
            MouseAction.Release -> {
                // Only a release that ends a left press on the list picks (not a right click).
                if (!isPressed) return false
                val i = rowAt(event.x, event.y)
                if (i >= 0) pick(i)
            }
            MouseAction.ScrollUp -> highlight(state.highlighted - 1)
            MouseAction.ScrollDown -> highlight(state.highlighted + 1)
            else -> return false
        }
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.arrowUp + g.arrowDown, "move"), KeyHint(g.enter, "pick"), KeyHint("Esc", "close"))
    }
}

/**
 * A drop-down select: a closed field showing the selected option and a `▾`. Enter, Space, Alt+Down or a click
 * opens a list under the field (above it when there is no room) with the selection marked and highlighted;
 * Up/Down/Home/End/PageUp/PageDown move, Enter or a click picks, Esc or a click outside closes, and typing a
 * letter jumps to the next option starting with it. While closed, Up/Down and letters change the selection
 * directly. [onSelect] receives the picked index.
 *
 * The dropdown is a modal overlay, so focus returns to the field when it closes. Its open state lives in
 * [state], remembered automatically unless you pass your own.
 *
 * ```
 * val sizes = listOf("Small", "Medium", "Large")
 * var size by remember { mutableStateOf(0) }
 * select(sizes, size, onSelect = { size = it }, label = "Size")
 * ```
 */
public fun Ui.select(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    label: String? = null,
    compact: Boolean = false,
    enabled: Boolean = true,
    maxVisible: Int = 8,
    state: SelectState = rememberForChild<SelectNode, SelectState>(modifier) { SelectState() },
): SelectNode {
    val field = add(SelectNode(options, selected, placeholder, label, compact, enabled, state, onSelect), modifier)
    if (state.expanded && (!enabled || options.isEmpty())) state.close()
    if (state.expanded) {
        val selectedIndex = field.selected
        if (state.pendingOpen) {
            state.highlighted = if (selectedIndex >= 0) selectedIndex else 0
            state.scroll = 0
            state.pendingOpen = false
        }
        // A compact select opens its list under the brackets, not under the label.
        val offset = if (compact && label != null) label.displayWidth() + 1 else 0
        overlay(
            placement = Placement.Anchored(field.key, offsetX = offset),
            modal = true,
            dimBackground = false,
            onDismiss = { state.close() },
        ) {
            add(SelectMenuNode(field, offset, options, selectedIndex, maxVisible, state, onSelect))
        }
    }
    return field
}
