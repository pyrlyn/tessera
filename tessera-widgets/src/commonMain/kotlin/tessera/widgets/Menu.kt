package tessera.widgets

import tessera.core.BorderStyle
import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.graphemes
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
import tessera.ui.OverlayNode
import tessera.ui.Placement
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * An entry of a [menu]. [shortcut] is only displayed (right-aligned); bind it yourself with `onKey`.
 * A [separator] is drawn as a line and cannot be selected.
 *
 * ```
 * MenuItem("Open…", shortcut = "Ctrl+O") { openFile() }
 * MenuItem.separator()
 * ```
 */
public class MenuItem(
    /** The text of the entry. */
    public val label: String,
    /** Key shown right-aligned, for example `Ctrl+O`; display only. */
    public val shortcut: String? = null,
    /** Disabled items are drawn muted and cannot be highlighted or chosen. */
    public val enabled: Boolean = true,
    /** Draws a divider line instead of an entry. */
    public val separator: Boolean = false,
    /** Called after the menu closed when the item is chosen. */
    public val onSelect: () -> Unit = {},
) {
    /** Whether the item can be highlighted and chosen. */
    public val selectable: Boolean get() = enabled && !separator

    /** Factories. */
    public companion object {
        /** A divider line between groups of items. */
        public fun separator(): MenuItem = MenuItem("", separator = true)
    }
}

/** Whether a [menu] is open and which item is highlighted. Hoist it with `remember { MenuState() }`. */
public class MenuState {
    /** Whether the menu is shown. */
    public var isOpen: Boolean = false
        private set

    /** Index of the highlighted item, or -1 before the menu is shown. */
    public var highlighted: Int = -1
        internal set

    /** First item shown when the menu is taller than the screen. */
    internal var scroll: Int = 0

    /** Opens the menu with the first item highlighted. */
    public fun open() {
        isOpen = true
        highlighted = -1
        scroll = 0
    }

    /** Hides the menu. */
    public fun close() {
        isOpen = false
    }

    /** Opens the menu when it is closed and closes it when it is open. */
    public fun toggle() {
        if (isOpen) close() else open()
    }

    /** Makes [highlighted] point at a selectable item of [items] (or -1 if there is none). */
    internal fun normalize(items: List<MenuItem>) {
        if (highlighted !in items.indices || !items[highlighted].selectable) {
            highlighted = items.indexOfFirst { it.selectable }
        }
    }
}

/** The border used for popups: the theme's, or a visible one when the theme draws none. */
internal fun popupBorder(t: Theme): BorderStyle = when {
    t.borderStyle.isVisible -> t.borderStyle
    t.glyphs.isAscii() -> BorderStyle.Ascii
    else -> BorderStyle.Single
}

/**
 * How disabled entries look: the muted color, plus dim when the theme's muted style has no color of its own
 * (as in [Theme.Mono]), so that they still differ from enabled ones.
 */
internal fun disabledStyle(t: Theme): Style = if (t.muted.fg == null) t.muted + Style(dim = true) else t.muted

/**
 * The popup list of a [menu]. When it is taller than the space it gets, it scrolls to keep the highlighted
 * item visible and shows arrows in its border where more items are hidden.
 */
public class MenuNode(
    /** The entries, top to bottom. */
    public val items: List<MenuItem>,
    /** Highlight and open state, kept between frames. */
    public val state: MenuState,
    private val onLeft: (() -> Unit)? = null,
    private val onRight: (() -> Unit)? = null,
) : Node() {
    override val focusable: Boolean get() = true

    /** Item rows that fit inside the border, known after layout. */
    private var rows = 0

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val labelW = items.maxOfOrNull { it.label.displayWidth() } ?: 0
        val shortcutW = items.maxOfOrNull { it.shortcut?.displayWidth() ?: 0 } ?: 0
        val inner = labelW + if (shortcutW > 0) shortcutW + SHORTCUT_GAP else 0
        return Size((inner + 4).coerceAtLeast(MIN_WIDTH), items.size + 2)
    }

    override fun layoutChildren(content: Rect, ctx: UiContext) {
        rows = (bounds.height - 2).coerceAtLeast(0)
        // Scroll as little as possible so that the highlighted item is in view.
        var top = state.scroll.coerceIn(0, (items.size - rows).coerceAtLeast(0))
        val h = state.highlighted
        if (h in items.indices && rows > 0) {
            if (h < top) top = h
            if (h >= top + rows) top = h - rows + 1
        }
        state.scroll = top
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val w = canvas.width
        if (w <= 0 || canvas.height <= 0) return
        val b = popupBorder(t)
        val borderStyle = if (isFocused) t.borderFocused else t.border
        canvas.border(canvas.bounds, b, borderStyle)
        val ellipsis = t.glyphs.ellipsis
        val visibleRows = (canvas.height - 2).coerceAtLeast(0)
        val first = state.scroll.coerceIn(0, items.size)
        for (r in 0 until visibleRows) {
            val i = first + r
            if (i >= items.size) break
            val item = items[i]
            val y = 1 + r
            if (item.separator) {
                canvas.put(0, y, b.teeLeft, borderStyle)
                canvas.hline(1, y, w - 2, b.horizontal, t.border)
                canvas.put(w - 1, y, b.teeRight, borderStyle)
                continue
            }
            val active = i == state.highlighted && item.selectable
            val rowStyle = if (isFocused) t.selection else t.selectionInactive
            if (active) canvas.fill(Rect(1, y, (w - 2).coerceAtLeast(0), 1), " ", rowStyle)
            val sc = item.shortcut.orEmpty()
            val scW = sc.displayWidth()
            val labelMax = (w - 4 - (if (scW > 0) scW + SHORTCUT_GAP else 0)).coerceAtLeast(0)
            val labelStyle = when {
                active -> rowStyle
                !item.enabled -> disabledStyle(t)
                else -> t.text
            }
            canvas.text(2, y, item.label.truncateToWidth(labelMax, ellipsis), labelStyle)
            if (scW > 0 && w - 2 - scW > 2) {
                canvas.text(w - 2 - scW, y, sc, if (active) rowStyle else t.muted)
            }
        }
        // Arrows in the border tell that more items are hidden above or below.
        if (w >= 4 && canvas.height >= 2) {
            if (first > 0) canvas.put(w - 2, 0, t.glyphs.triangleUp, borderStyle)
            if (first + visibleRows < items.size) canvas.put(w - 2, canvas.height - 1, t.glyphs.triangleDown, borderStyle)
        }
    }

    private fun move(delta: Int) {
        if (items.none { it.selectable }) return
        var i = state.highlighted
        repeat(items.size) {
            i = (i + delta).mod(items.size)
            if (items[i].selectable) {
                state.highlighted = i
                return
            }
        }
    }

    /** Moves the highlight [steps] selectable items in the direction of [delta], stopping at the ends. */
    private fun step(delta: Int, steps: Int = 1) {
        repeat(steps) {
            var i = state.highlighted + delta
            while (i in items.indices && !items[i].selectable) i += delta
            if (i !in items.indices) return
            state.highlighted = i
        }
    }

    private fun activate(index: Int) {
        val item = items.getOrNull(index) ?: return
        if (!item.selectable) return
        state.close()
        item.onSelect()
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.ctrl || event.alt) return false
        when (event.code) {
            KeyCode.Up -> move(-1)
            KeyCode.Down -> move(1)
            KeyCode.Home -> { state.highlighted = -1; move(1) }
            KeyCode.End -> { state.highlighted = items.size; move(-1) }
            KeyCode.PageUp -> step(-1, (rows - 1).coerceAtLeast(1))
            KeyCode.PageDown -> step(1, (rows - 1).coerceAtLeast(1))
            KeyCode.Enter -> activate(state.highlighted)
            KeyCode.Left -> onLeft?.invoke() ?: return false
            KeyCode.Right -> onRight?.invoke() ?: return false
            KeyCode.Char -> {
                if (event.char == " ") activate(state.highlighted) else return jumpTo(event.char)
            }
            else -> return false
        }
        return true
    }

    /** Highlights the next item starting with [c]; chooses it right away when it is the only one. */
    private fun jumpTo(c: String): Boolean {
        val matches = items.indices.filter { i ->
            items[i].selectable && items[i].label.trimStart().graphemes().firstOrNull()?.equals(c, ignoreCase = true) == true
        }
        if (matches.isEmpty()) return false
        if (matches.size == 1) {
            state.highlighted = matches[0]
            activate(matches[0])
        } else {
            state.highlighted = matches.firstOrNull { it > state.highlighted } ?: matches[0]
        }
        return true
    }

    private fun indexAt(event: MouseEvent): Int {
        val row = event.y - bounds.y - 1
        val inside = event.x > bounds.x && event.x < bounds.right - 1 && row in 0 until rows
        val i = state.scroll + row
        return if (inside && i in items.indices) i else -1
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        val i = indexAt(event)
        val selectable = i >= 0 && items[i].selectable
        return when (event.action) {
            MouseAction.Move, MouseAction.Drag -> {
                if (selectable) state.highlighted = i
                true
            }
            MouseAction.Press -> {
                if (event.button != MouseButton.Left) return false
                if (selectable) state.highlighted = i
                true
            }
            MouseAction.Release -> {
                // Only a release that ends a left press on the menu chooses (not a right click).
                if (!isPressed) return false
                if (selectable && visibleBounds.contains(event.x, event.y)) activate(i)
                true
            }
            MouseAction.ScrollUp -> { step(-1); true }
            MouseAction.ScrollDown -> { step(1); true }
            else -> false
        }
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.arrowUp + g.arrowDown, "move"), KeyHint(g.enter, "select"), KeyHint("Esc", "close"))
    }

    internal companion object {
        const val SHORTCUT_GAP: Int = 3
        const val MIN_WIDTH: Int = 8
    }
}

/**
 * A popup menu, shown while [state] is open. It opens below the node built just before it (or the node with
 * [anchorKey]) and flips above when there is no room; a menu taller than the screen scrolls. It takes focus
 * while open: Up/Down move, Home/End and PageUp/PageDown jump, Enter or Space chooses, a letter jumps to the next item starting with it (and chooses it when it is
 * the only one), Escape or a click outside closes it. The mouse highlights items on hover and chooses on
 * click, the wheel moves the highlight. Choosing an item closes the menu, then calls its `onSelect`.
 *
 * ```
 * val fileMenu = remember { MenuState() }
 * button("File") { fileMenu.toggle() }
 * menu(fileMenu, listOf(
 *     MenuItem("New", "Ctrl+N") { newFile() },
 *     MenuItem("Open…", "Ctrl+O") { openFile() },
 *     MenuItem.separator(),
 *     MenuItem("Quit", "Q") { quit() },
 * ))
 * ```
 */
public fun Ui.menu(
    state: MenuState,
    items: List<MenuItem>,
    modifier: Modifier = Modifier,
    anchorKey: String? = null,
): OverlayNode? {
    if (!state.isOpen) return null
    state.normalize(items)
    return overlay(Placement.Anchored(anchorKey), modal = true, dimBackground = false, onDismiss = { state.close() }) {
        add(MenuNode(items, state), modifier)
    }
}

// ---- menu bar -------------------------------------------------------------------------------------------

/** Which menu of a [menuBar] is selected and whether it is open. */
public class MenuBarState {
    /** State of the open drop-down. */
    public val menu: MenuState = MenuState()

    /** Index of the selected title. */
    public var selected: Int = 0
        internal set

    /** Index of the open menu, or null. */
    public val openIndex: Int? get() = if (menu.isOpen) selected else null

    /** Selects and opens the menu at [index]. */
    public fun open(index: Int) {
        selected = index
        menu.open()
    }

    /** Closes the open menu (the title stays selected). */
    public fun close() {
        menu.close()
    }
}

/** The title row of a [menuBar]. */
public class MenuBarNode(
    /** The menu titles, left to right. */
    public val titles: List<String>,
    /** Selection and open menu, kept between frames. */
    public val state: MenuBarState,
) : Node() {
    override val focusable: Boolean get() = titles.isNotEmpty()
    override val defaultWidth: Dimension get() = Dimension.Fill()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(titleOffsets(titles).last().coerceAtMost(available.width), 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        if (canvas.width <= 0 || canvas.height <= 0) return
        val t = ctx.theme
        val offsets = titleOffsets(titles)
        val keys = mnemonics(titles)
        for ((i, title) in titles.withIndex()) {
            val x = offsets[i]
            if (x >= canvas.width) break
            val active = i == state.openIndex || (isFocused && i == state.selected)
            val style = when {
                active && (isFocused || state.openIndex != null) -> t.selection
                active -> t.selectionInactive
                else -> t.text
            }
            val w = title.displayWidth() + 2
            if (active) canvas.fill(Rect(x, 0, w, 1), " ", style)
            val gs = title.graphemes()
            val m = keys[i]
            if (m == null) {
                canvas.text(x + 1, 0, title, style)
                continue
            }
            // Underline the letter that Alt opens the menu with.
            var cx = x + 1
            cx += canvas.text(cx, 0, gs.subList(0, m).joinToString(""), style)
            cx += canvas.text(cx, 0, gs[m], style + Style(underline = true))
            canvas.text(cx, 0, gs.subList(m + 1, gs.size).joinToString(""), style)
        }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.ctrl || event.alt || titles.isEmpty()) return false
        when {
            event.code == KeyCode.Left -> state.selected = (state.selected - 1).mod(titles.size)
            event.code == KeyCode.Right -> state.selected = (state.selected + 1).mod(titles.size)
            event.code == KeyCode.Enter || event.code == KeyCode.Down || (event.code == KeyCode.Char && event.char == " ") ->
                state.open(state.selected)
            else -> return false
        }
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (event.action != MouseAction.Press || event.button != MouseButton.Left) return false
        val x = event.x - bounds.x
        val offsets = titleOffsets(titles)
        val i = titles.indices.firstOrNull { x >= offsets[it] && x < offsets[it + 1] } ?: return false
        state.open(i)
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.arrowLeft + g.arrowRight, "menu"), KeyHint(g.enter, "open"))
    }

    /** Layout helpers shared with [menuBar]. */
    public companion object {
        /** X offset of each title (each drawn as ` Title `), plus the total width as the last element. */
        public fun titleOffsets(titles: List<String>): List<Int> {
            val out = ArrayList<Int>(titles.size + 1)
            var x = 0
            out.add(0)
            for (t in titles) {
                x += t.displayWidth() + 2
                out.add(x)
            }
            return out
        }

        /**
         * For each title, the index of the grapheme that opens it with Alt (its first non-blank letter or
         * digit), or null when it has none or an earlier title already uses that letter.
         */
        internal fun mnemonics(titles: List<String>): List<Int?> {
            val used = HashSet<String>()
            return titles.map { title ->
                val gs = title.graphemes()
                val i = gs.indexOfFirst { it.isNotBlank() }
                val g = gs.getOrNull(i)
                if (g != null && g.length == 1 && g[0].isLetterOrDigit() && used.add(g.lowercase())) i else null
            }
        }
    }
}

/**
 * A menu bar: a row of menu titles (` File  Edit  View `), each opening a drop-down [menu] below it.
 * F10 opens the selected menu and Alt plus a title's underlined first letter opens that menu (when two titles
 * start with the same letter, the first one gets it). These two shortcuts work while focus is anywhere inside
 * the container that builds the bar, so build it at the top level of the screen for app-wide shortcuts.
 * With the bar focused, Left/Right select a title and Enter or Down opens it; inside an open menu,
 * Left/Right switch to the neighbouring menu. Clicking a title opens it. The bar takes part in Tab focus
 * order; pass `Modifier.focusable(false)` to keep it out (F10 and Alt still work).
 *
 * ```
 * menuBar(listOf(
 *     "File" to listOf(MenuItem("Open…", "Ctrl+O") { openFile() }, MenuItem("Quit") { quit() }),
 *     "Help" to listOf(MenuItem("About") { showAbout = true }),
 * ))
 * ```
 */
public fun Ui.menuBar(
    menus: List<Pair<String, List<MenuItem>>>,
    modifier: Modifier = Modifier,
    state: MenuBarState = rememberForChild<MenuBarNode, MenuBarState>(modifier) { MenuBarState() },
): MenuBarNode {
    val titles = menus.map { it.first }
    if (state.selected !in titles.indices) state.selected = 0
    val bar = add(MenuBarNode(titles, state), modifier)
    if (menus.isEmpty()) return bar
    onKey("f10") { state.open(state.selected) }
    val keys = MenuBarNode.mnemonics(titles)
    for ((i, title) in titles.withIndex()) {
        val k = keys[i] ?: continue
        onKey("alt+${title.graphemes()[k].lowercase()}") { state.open(i) }
    }
    val open = state.openIndex
    if (open != null) {
        val items = menus[open].second
        state.menu.normalize(items)
        val offsetX = MenuBarNode.titleOffsets(titles)[open]
        overlay(Placement.Anchored(bar.key, offsetX), modal = true, dimBackground = false, onDismiss = { state.close() }) {
            add(
                MenuNode(
                    items,
                    state.menu,
                    onLeft = { state.open((open - 1).mod(menus.size)) },
                    onRight = { state.open((open + 1).mod(menus.size)) },
                ),
            )
        }
    }
    return bar
}
