package tessera.widgets

import tessera.core.Canvas
import tessera.core.Glyphs
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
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
 * Whether a [multiSelect] is open, and where its dropdown is. [multiSelect] remembers one by itself; hoist it
 * to open or close the dropdown from code (`state.expanded = true`).
 */
public class MultiSelectState {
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

    /** Set when the dropdown opens; the next build moves the highlight to the first selected option. */
    internal var pendingOpen: Boolean = false

    /** Closes the dropdown. */
    public fun close() {
        expanded = false
    }
}

/**
 * The selected [labels] joined with `, ` in at most [width] cells. When they do not fit, the text is cut with
 * the ellipsis and ends with `+N`, the number of labels not shown in full.
 */
internal fun summarizeLabels(labels: List<String>, width: Int, glyphs: Glyphs): String {
    if (labels.isEmpty() || width <= 0) return ""
    val full = labels.joinToString(", ")
    if (full.displayWidth() <= width) return full
    val suffix = " +${labels.size}"
    val room = width - suffix.length
    if (room < glyphs.ellipsis.displayWidth() + 1) return "+${labels.size}".truncateToWidth(width, glyphs.ellipsis)
    val cut = full.truncateToWidth(room, glyphs.ellipsis)
    val kept = cut.removeSuffix(glyphs.ellipsis).displayWidth()
    // A label counts as shown when all of it is left of the cut.
    var end = 0
    var shown = 0
    for ((i, l) in labels.withIndex()) {
        end += l.displayWidth() + if (i > 0) 2 else 0
        if (end <= kept) shown++ else break
    }
    return "$cut +${labels.size - shown}"
}

/** The closed field of a [multiSelect]. */
public class MultiSelectNode(
    /** The option labels. */
    public val options: List<String>,
    selected: Set<Int>,
    private val placeholder: String?,
    private val label: String?,
    private val compact: Boolean,
    private val isEnabled: Boolean,
    /** Whether the dropdown is open. */
    public val state: MultiSelectState,
    private val onChange: (Set<Int>) -> Unit,
) : Node() {
    /** Indices of the selected options, ascending (indices outside [options] are dropped). */
    public val selected: Set<Int> = selected.filter { it in options.indices }.sorted().toSet()

    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled

    private fun placeholderText(ctx: UiContext): String = placeholder ?: ("Select" + ctx.theme.glyphs.ellipsis)

    private fun labelWidth(): Int = label?.let { it.displayWidth() + 1 } ?: 0

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val valueW = maxOf(options.maxOfOrNull { it.displayWidth() } ?: 0, placeholderText(ctx).displayWidth()) + 4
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
        val labels = selected.map { options[it] }
        val valueStyle = if (!isEnabled) t.disabled else if (labels.isEmpty()) t.muted else t.text
        val arrow = if (state.expanded) g.triangleUp else g.triangleDown
        val arrowStyle = if (focused) t.accentStrong else t.muted
        val labelStyle = when {
            !isEnabled -> t.disabled
            focused -> t.title + t.accentStrong
            else -> t.title
        }
        fun shown(room: Int): String =
            if (labels.isEmpty()) placeholderText(ctx).truncateToWidth(room, g.ellipsis) else summarizeLabels(labels, room, g)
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
            if (room > 0) canvas.text(x + 2, oy, shown(room), valueStyle)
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
            if (room > 0) canvas.text(ox + 2, oy + 1, shown(room), valueStyle)
            if (cw >= 5) canvas.text(ox + cw - 3, oy + 1, arrow, arrowStyle)
        }
    }

    private fun open() {
        if (isEnabled && options.isNotEmpty()) state.expanded = true
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.alt && !event.ctrl && event.code == KeyCode.Down) {
            open()
            return true
        }
        if (!event.isActivate || options.isEmpty()) return false
        open()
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

    override fun hints(ctx: UiContext): List<KeyHint> =
        if (options.isEmpty()) emptyList() else listOf(KeyHint(ctx.theme.glyphs.enter, "open"))
}

/** The dropdown list of an open [multiSelect]: one check box per option. */
internal class MultiSelectMenuNode(
    private val field: MultiSelectNode,
    /** Cells of the field left of the menu (the label of a compact field). */
    private val fieldOffset: Int,
    private val options: List<String>,
    private val selected: Set<Int>,
    private val maxVisible: Int,
    private val state: MultiSelectState,
    private val onChange: (Set<Int>) -> Unit,
) : Node() {
    override val focusable: Boolean get() = true

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val textW = options.maxOfOrNull { it.displayWidth() } ?: 0
        val w = maxOf(field.bounds.width - fieldOffset, textW + 8)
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
            val bracket = if (hl) t.selection else t.border
            val mark = if (hl) t.selection else t.accent + Style(bold = true)
            canvas.text(2, y, "[", bracket, w - 3)
            canvas.text(3, y, if (i in selected) checkMark(g) else " ", mark, w - 4)
            canvas.text(4, y, "]", bracket, w - 5)
            if (w > 7) canvas.text(6, y, options[i].truncateToWidth(w - 7, g.ellipsis), rowStyle)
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

    private fun toggle(i: Int) {
        if (i !in options.indices) return
        onChange(if (i in selected) selected - i else (selected + i).sorted().toSet())
    }

    private fun toggleAll() {
        onChange(if (selected.size == options.size) emptySet() else options.indices.toSet())
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain) return false
        val page = (visibleRows - 1).coerceAtLeast(1)
        when {
            event.isSpace -> toggle(state.highlighted)
            event.code == KeyCode.Enter -> state.close()
            event.code == KeyCode.Tab -> state.close()
            event.code == KeyCode.Up -> highlight(state.highlighted - 1)
            event.code == KeyCode.Down -> highlight(state.highlighted + 1)
            event.code == KeyCode.Home -> highlight(0)
            event.code == KeyCode.End -> highlight(options.lastIndex)
            event.code == KeyCode.PageUp -> highlight(state.highlighted - page)
            event.code == KeyCode.PageDown -> highlight(state.highlighted + page)
            CollectionRows.isChar(event, "a") -> toggleAll()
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
            MouseAction.Move, MouseAction.Drag -> {
                if (event.action == MouseAction.Drag && !isOwnDrag(event)) return false
                val i = rowAt(event.x, event.y)
                if (i >= 0) highlight(i)
            }
            MouseAction.Press -> {
                if (event.button != MouseButton.Left) return false
                val i = rowAt(event.x, event.y)
                if (i >= 0) highlight(i)
            }
            MouseAction.Release -> {
                // Only a release that ends a left press on the list toggles (not a right click).
                if (!isPressed) return false
                val i = rowAt(event.x, event.y)
                if (i >= 0) toggle(i)
            }
            MouseAction.ScrollUp -> highlight(state.highlighted - 1)
            MouseAction.ScrollDown -> highlight(state.highlighted + 1)
            else -> return false
        }
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(
            KeyHint("Space", "toggle"),
            KeyHint("a", "all"),
            KeyHint(g.arrowUp + g.arrowDown, "move"),
            KeyHint(g.enter, "done"),
            KeyHint("Esc", "close"),
        )
    }
}

/**
 * A drop-down for choosing several options. The closed field shows the selected labels joined with `, `
 * (cut with an ellipsis and a `+N` count of the labels left out when they do not fit), or [placeholder].
 * Enter, Space, Alt+Down or a click opens a list under the field (above it when there is no room) with a check
 * box per option: Up/Down/Home/End/PageUp/PageDown move, Space or a click toggles the highlighted option, `a`
 * selects all options (or none when all are selected), Enter, Tab, Esc or a click outside closes. The wheel
 * moves the highlight. [onChange] receives the new set of indices, in ascending order.
 *
 * The dropdown is a modal overlay, so focus returns to the field when it closes. Its open state lives in
 * [state], remembered automatically unless you pass your own.
 *
 * ```
 * val langs = listOf("Kotlin", "Rust", "Go", "Zig")
 * var picked by remember { mutableStateOf(setOf(0)) }
 * multiSelect(langs, picked, onChange = { picked = it }, label = "Languages")
 * ```
 */
public fun Ui.multiSelect(
    options: List<String>,
    selected: Set<Int>,
    onChange: (Set<Int>) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    label: String? = null,
    compact: Boolean = false,
    enabled: Boolean = true,
    maxVisible: Int = 8,
    state: MultiSelectState = rememberForChild<MultiSelectNode, MultiSelectState>(modifier) { MultiSelectState() },
): MultiSelectNode {
    val field = add(MultiSelectNode(options, selected, placeholder, label, compact, enabled, state, onChange), modifier)
    if (state.expanded && (!enabled || options.isEmpty())) state.close()
    if (state.expanded) {
        if (state.pendingOpen) {
            state.highlighted = field.selected.firstOrNull() ?: 0
            state.scroll = 0
            state.pendingOpen = false
        }
        // A compact field opens its list under the brackets, not under the label.
        val offset = if (compact && label != null) label.displayWidth() + 1 else 0
        overlay(
            placement = Placement.Anchored(field.key, offsetX = offset),
            modal = true,
            dimBackground = false,
            onDismiss = { state.close() },
        ) {
            add(MultiSelectMenuNode(field, offset, options, field.selected, maxVisible, state, onChange))
        }
    }
    return field
}
