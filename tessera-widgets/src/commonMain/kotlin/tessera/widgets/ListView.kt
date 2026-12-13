package tessera.widgets

import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Span
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Dimension
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * Cursor, scroll position and optional multi-selection of a [list]. [TableState] extends it for tables.
 *
 * Nodes are rebuilt on every frame, so keep the state across frames:
 *
 * ```
 * val state = remember { ListState() }
 * list(state, files) { file, _ -> Line(file.name) }
 * text("Selected: ${files.getOrNull(state.selected)}")
 * ```
 *
 * Indices refer to positions in the item list; [checked] is not adjusted when items move.
 */
public open class ListState(selected: Int = 0) {
    private var cursor: Int = selected.coerceAtLeast(0)

    /** Index of the highlighted item (the cursor). Setting it scrolls that item into view on the next frame. */
    public var selected: Int
        get() = cursor
        set(value) {
            cursor = value.coerceAtLeast(0)
            revealPending = true
        }

    /** Index of the first visible item. */
    public var offset: Int = 0
        private set

    /** Number of items, as of the last frame. */
    public var itemCount: Int = 0
        private set

    /** Number of visible rows, as of the last frame. */
    public var viewportHeight: Int = 0
        private set

    /** The largest useful [offset]. */
    public val maxOffset: Int get() = (itemCount - viewportHeight).coerceAtLeast(0)

    private val checkedSet = LinkedHashSet<Int>()

    /** Indices checked in a multi-select list, in the order they were checked. */
    public val checked: Set<Int> get() = checkedSet

    /** Whether the item at [index] is checked. */
    public fun isChecked(index: Int): Boolean = index in checkedSet

    /** Checks the item at [index] if it is unchecked, and unchecks it otherwise. */
    public fun toggle(index: Int) {
        if (!checkedSet.remove(index)) checkedSet.add(index)
    }

    /** Checks or unchecks the item at [index]. */
    public fun setChecked(index: Int, checked: Boolean) {
        if (checked) checkedSet.add(index) else checkedSet.remove(index)
    }

    /** Unchecks every item. */
    public fun clearChecked() {
        checkedSet.clear()
    }

    /** Makes [row] the first visible item, without moving the cursor. */
    public fun scrollTo(row: Int) {
        offset = if (viewportHeight > 0) row.coerceIn(0, maxOffset) else row.coerceAtLeast(0)
        revealPending = false
    }

    /** Scrolls the view by [rows] (negative: up), without moving the cursor. */
    public fun scrollBy(rows: Int) {
        scrollTo(offset + rows)
    }

    internal var revealPending: Boolean = true
    internal var draggingScrollbar: Boolean = false

    /** Moves the cursor without asking to reveal it. */
    internal fun setCursorQuietly(index: Int) {
        cursor = index.coerceAtLeast(0)
    }

    /** Moves the cursor to [index], clamped to the items. */
    internal fun moveTo(index: Int) {
        selected = if (itemCount == 0) 0 else index.coerceIn(0, itemCount - 1)
    }

    /** Adopts the item count and viewport of a new layout: clamps the cursor and offset, reveals the cursor. */
    internal fun sync(count: Int, viewport: Int) {
        itemCount = count.coerceAtLeast(0)
        viewportHeight = viewport.coerceAtLeast(0)
        cursor = if (itemCount == 0) 0 else cursor.coerceIn(0, itemCount - 1)
        if (revealPending && viewportHeight > 0) {
            if (cursor < offset) {
                offset = cursor
            } else if (cursor >= offset + viewportHeight) {
                offset = cursor - viewportHeight + 1
            }
            revealPending = false
        }
        offset = offset.coerceIn(0, maxOffset)
    }
}

/** Shared drawing and input helpers of the collection widgets (list, table, tree, log). */
internal object CollectionRows {
    /** Rows scrolled per mouse-wheel notch. */
    const val WHEEL_STEP: Int = 3

    /** Width of the pointer column at the start of each row. */
    fun gutter(theme: Theme): Int = theme.glyphs.pointer.displayWidth() + 1

    fun isChar(event: KeyEvent, c: String): Boolean = event.code == KeyCode.Char && event.char == c

    /**
     * [line] with every span's colors replaced by [style]. Attributes such as bold are kept; reverse video is
     * dropped because it would swap the highlight's own colors.
     */
    fun highlight(line: Line, style: Style): Line =
        Line(line.spans.map { Span(it.text, it.style.copy(fg = null, bg = null, reverse = null) + style) })

    /** Handles cursor movement keys (arrows, j/k, PageUp/PageDown, Home/End, g/G). Returns true if handled. */
    fun navigate(event: KeyEvent, state: ListState): Boolean {
        if (event.ctrl || event.alt) return false
        val page = (state.viewportHeight - 1).coerceAtLeast(1)
        val target = when {
            event.code == KeyCode.Up || isChar(event, "k") -> state.selected - 1
            event.code == KeyCode.Down || isChar(event, "j") -> state.selected + 1
            event.code == KeyCode.PageUp -> state.selected - page
            event.code == KeyCode.PageDown -> state.selected + page
            event.code == KeyCode.Home || isChar(event, "g") -> 0
            event.code == KeyCode.End || isChar(event, "G") -> state.itemCount - 1
            else -> return false
        }
        state.moveTo(target)
        return true
    }

    /**
     * Draws one selectable row at local row [y], [width] cells wide: the pointer gutter, then [content].
     * The cursor row is a full-width [Theme.selection] bar while [focused], otherwise a pointer and
     * [Theme.selectionInactive] text.
     */
    fun drawRow(
        canvas: Canvas,
        y: Int,
        width: Int,
        content: Line,
        cursor: Boolean,
        focused: Boolean,
        theme: Theme,
        base: Style = theme.text,
    ) {
        if (width <= 0) return
        val g = theme.glyphs
        val gw = gutter(theme)
        val room = width - gw
        when {
            cursor && focused -> {
                canvas.fill(Rect(0, y, width, 1), " ", theme.selection)
                if (room > 0) canvas.line(gw, y, highlight(content, theme.selection).truncate(room, g.ellipsis), maxWidth = room)
            }
            cursor -> {
                canvas.text(0, y, g.pointer, theme.selectionInactive, width)
                if (room > 0) {
                    canvas.line(gw, y, highlight(content, theme.selectionInactive).truncate(room, g.ellipsis), maxWidth = room)
                }
            }
            else -> if (room > 0) canvas.line(gw, y, content.truncate(room, g.ellipsis), base, room)
        }
    }

    /** Draws a vertical scrollbar at local column [x] when [total] rows do not fit in [viewport]. */
    fun drawScrollbar(
        canvas: Canvas,
        x: Int,
        y: Int,
        height: Int,
        offset: Int,
        total: Int,
        viewport: Int,
        focused: Boolean,
        theme: Theme,
    ) {
        if (height <= 0 || total <= viewport) return
        val g = theme.glyphs
        val thumb = (height.toLong() * viewport / total).toInt().coerceIn(1, height)
        val maxOff = (total - viewport).coerceAtLeast(1)
        val top = ((height - thumb).toLong() * offset.coerceIn(0, maxOff) / maxOff).toInt()
        val thumbStyle = if (focused) theme.accent else theme.muted
        for (i in 0 until height) {
            val on = i in top until top + thumb
            canvas.put(x, y + i, if (on) g.scrollThumb else g.scrollTrack, if (on) thumbStyle else theme.border)
        }
    }

    /** The offset that a click or drag at row [localY] of a scrollbar [height] rows tall asks for. */
    fun scrollbarOffset(localY: Int, height: Int, total: Int, viewport: Int): Int {
        val maxOff = (total - viewport).coerceAtLeast(0)
        if (height <= 1) return 0
        val y = localY.coerceIn(0, height - 1)
        return ((y.toLong() * maxOff + (height - 1) / 2) / (height - 1)).toInt()
    }

    /** Draws [text] in the muted style as the empty-state message. */
    fun drawEmpty(canvas: Canvas, x: Int, y: Int, width: Int, text: String, theme: Theme) {
        val room = width - x
        if (room <= 0) return
        canvas.text(x, y, text.truncateToWidth(room, theme.glyphs.ellipsis), theme.muted, room)
    }
}

/** What a [list] item builder knows about the item it draws. */
public data class ItemInfo(
    /** Position of the item in the list. */
    public val index: Int,
    /** True for the item under the cursor. */
    public val isSelected: Boolean,
    /** True when the item is checked in a multi-select list. */
    public val isChecked: Boolean,
    /** True when the list has keyboard focus. */
    public val isFocused: Boolean,
    /** Cells available for the item's line (after the pointer, check mark and scrollbar), for right-aligned parts. */
    public val width: Int = 0,
)

/**
 * A virtualized, keyboard- and mouse-driven list; see [list]. Only visible rows are built and drawn, so
 * it handles any number of items.
 */
public class ListNode<T>(
    /** Cursor, scroll position and checked items; kept by the caller across frames. */
    public val state: ListState,
    /** All items; only the visible ones are passed to the item builder. */
    public val items: List<T>,
    /** Whether items can be checked with Space or a click on their mark. */
    public val multiSelect: Boolean,
    /** Shown in the muted style when there are no items. */
    public val emptyText: String,
    private val onActivate: ((T) -> Unit)?,
    private val itemContent: (T, ItemInfo) -> Line,
    /** A disabled list is skipped by focus, ignores input and is drawn muted without a cursor. */
    private val isEnabled: Boolean = true,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled
    override val defaultWidth: Dimension get() = Dimension.Fill()
    override val defaultHeight: Dimension get() = Dimension.Fill()

    private var barVisible = false

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(available.width, items.size.coerceAtLeast(1).coerceAtMost(available.height))

    override fun layoutChildren(content: Rect, ctx: UiContext) {
        state.sync(items.size, content.height)
        barVisible = items.size > content.height && content.height > 0 && content.width >= 2
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.isEmpty) return
        val c = canvas.sub(cb.x - bounds.x, cb.y - bounds.y, cb.width, cb.height)
        val t = ctx.theme
        val g = t.glyphs
        if (items.isEmpty()) {
            CollectionRows.drawEmpty(c, CollectionRows.gutter(t), 0, cb.width, emptyText, t)
            return
        }
        val w = if (barVisible) cb.width - 1 else cb.width
        val itemWidth = (w - CollectionRows.gutter(t) - if (multiSelect) g.bullet.displayWidth() + 1 else 0).coerceAtLeast(0)
        for (row in 0 until cb.height) {
            val i = state.offset + row
            if (i >= items.size) break
            val isCursor = isEnabled && i == state.selected
            val isChecked = multiSelect && state.isChecked(i)
            var line = itemContent(items[i], ItemInfo(i, isCursor, isChecked, isFocused, itemWidth))
            if (multiSelect) {
                val mark = if (isChecked) Span(g.bullet, t.accent) else Span(g.bulletEmpty, t.muted)
                line = Line(listOf(mark, Span(" "))) + line
            }
            CollectionRows.drawRow(c, row, w, line, isCursor, isFocused, t, if (isEnabled) t.text else t.disabled)
        }
        if (barVisible) {
            CollectionRows.drawScrollbar(c, cb.width - 1, 0, cb.height, state.offset, items.size, cb.height, isFocused, t)
        }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.ctrl || event.alt) return false
        if (CollectionRows.navigate(event, state)) return true
        val index = state.selected
        val valid = index in items.indices
        return when {
            multiSelect && CollectionRows.isChar(event, " ") -> {
                if (valid) state.toggle(index)
                true
            }
            event.code == KeyCode.Enter && onActivate != null -> {
                if (valid) onActivate.invoke(items[index])
                true
            }
            else -> false
        }
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        val cb = contentBounds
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
                    state.scrollTo(CollectionRows.scrollbarOffset(event.y - cb.y, cb.height, items.size, cb.height))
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
        if (barVisible && lx == cb.width - 1) {
            state.draggingScrollbar = true
            state.scrollTo(CollectionRows.scrollbarOffset(ly, cb.height, items.size, cb.height))
            return true
        }
        val i = state.offset + ly
        if (i !in items.indices) return true
        if (multiSelect && lx < CollectionRows.gutter(ctx.theme) + ctx.theme.glyphs.bullet.displayWidth()) {
            state.toggle(i)
            state.selected = i
            return true
        }
        if (i == state.selected && isFocused) {
            if (onActivate != null) onActivate.invoke(items[i]) else if (multiSelect) state.toggle(i)
        } else {
            state.selected = i
        }
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return buildList {
            add(KeyHint("${g.arrowUp}${g.arrowDown}", "move"))
            if (multiSelect) add(KeyHint("Space", "toggle"))
            if (onActivate != null) add(KeyHint(g.enter, "open"))
        }
    }
}

/**
 * A scrolling list of [items] with a cursor. It fills the available space by default and only builds the
 * rows that are visible, so it stays fast with thousands of items.
 *
 * Keys: Up/Down or k/j move, PageUp/PageDown, Home/End or g/G jump, Space checks an item when
 * [multiSelect] is on, Enter calls [onActivate]. The mouse wheel scrolls; a click selects an item and a
 * click on the already selected item activates it. A scrollbar appears when the items overflow.
 *
 * ```
 * val state = remember { ListState() }
 * list(state, files, onActivate = { open(it) }) { file, info ->
 *     Line(file.name, if (file.isDirectory) theme.accent else theme.text)
 * }
 * ```
 *
 * @param itemContent builds the visible text of an item; defaults to `toString()`. The cursor row's colors
 *   are replaced by the theme's selection style, so span colors never clash with the selection bar.
 * @param emptyText shown when [items] is empty.
 * @param enabled when false the list is skipped by focus, ignores keys and the mouse, and is drawn muted.
 */
public fun <T> Ui.list(
    state: ListState,
    items: List<T>,
    modifier: Modifier = Modifier,
    multiSelect: Boolean = false,
    emptyText: String = "No items",
    enabled: Boolean = true,
    onActivate: ((T) -> Unit)? = null,
    itemContent: (item: T, info: ItemInfo) -> Line = { item, _ -> Line(item.toString()) },
): ListNode<T> = add(ListNode(state, items, multiSelect, emptyText, onActivate, itemContent, enabled), modifier)
