package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Axis
import tessera.ui.Dimension
import tessera.ui.FlexNode
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * The selected tab of a [tabs] container, for when you do not keep it yourself.
 *
 * ```
 * val tabsState = remember { TabsState() }
 * tabs(tabsState, listOf("Files", "Log")) { selected -> if (selected == 0) files() else log() }
 * ```
 */
public class TabsState(selected: Int = 0) {
    /** Index of the selected tab. */
    public var selected: Int = selected
}

/** Wraps [i] into `0 until n`. */
private fun wrapIndex(i: Int, n: Int): Int = if (n == 0) 0 else i.mod(n)

/**
 * A [tabs] container: the [TabBarNode] followed by the selected tab's content. Handles the tab switching
 * keys that work while focus is anywhere inside: Ctrl+PageUp/PageDown, `[` / `]` and Alt+1…9.
 */
public class TabsNode(
    /** The tab titles, left to right. */
    public val titles: List<String>,
    /** Index of the selected tab (already clamped to [titles]). */
    public val selected: Int,
    private val onSelect: (Int) -> Unit,
) : FlexNode(Axis.Vertical) {
    private val bar: Node? get() = children.firstOrNull { it is TabBarNode }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        val n = titles.size
        if (n == 0) return false
        val plain = !event.ctrl && !event.alt
        val target = when {
            event.ctrl && !event.alt && event.code == KeyCode.PageUp -> wrapIndex(selected - 1, n)
            event.ctrl && !event.alt && event.code == KeyCode.PageDown -> wrapIndex(selected + 1, n)
            plain && CollectionRows.isChar(event, "[") -> wrapIndex(selected - 1, n)
            plain && CollectionRows.isChar(event, "]") -> wrapIndex(selected + 1, n)
            event.alt && !event.ctrl && event.code == KeyCode.Char && event.char.length == 1 && event.char[0] in '1'..'9' -> {
                val i = event.char[0] - '1'
                if (i >= n) return false
                i
            }
            else -> return false
        }
        if (target != selected) {
            onSelect(target)
            // The focused node belonged to the old tab; keep focus inside the tabs.
            val b = bar
            if (b != null && !b.isFocused) ctx.requestFocus(b.key)
        }
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> =
        if (titles.size > 1 && bar?.isFocused != true) listOf(KeyHint("[ ]", "tab")) else emptyList()
}

/**
 * The bar of a [tabs] container: one row of titles and an underline row that marks the selected tab.
 * Focusable: Left/Right (or h/l), Home/End and the digits 1…9 select tabs.
 */
public class TabBarNode(
    /** The tab titles, left to right. */
    public val titles: List<String>,
    /** Index of the selected tab. */
    public val selected: Int,
    private val onSelect: (Int) -> Unit,
) : Node() {
    override val focusable: Boolean get() = titles.isNotEmpty()
    override val defaultWidth: Dimension get() = Dimension.Fill()

    private val widths = IntArray(titles.size) { titles[it].displayWidth() + 2 }
    private val starts = IntArray(titles.size).also { s ->
        var x = 0
        for (i in titles.indices) {
            s[i] = x
            x += widths[i] + GAP
        }
    }
    private val total = if (titles.isEmpty()) 0 else starts.last() + widths.last()

    /** How far the titles are shifted left so that the selected one fits in [width]. */
    private fun shift(width: Int): Int {
        if (total <= width || titles.isEmpty()) return 0
        val sel = selected.coerceIn(0, titles.size - 1)
        val end = starts[sel] + widths[sel] + if (sel < titles.size - 1) 1 else 0
        return (end - width).coerceIn(0, (total - width).coerceAtLeast(0))
    }

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(minOf(total, available.width), minOf(2, available.height))

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val w = canvas.width
        if (w <= 0 || canvas.height <= 0 || titles.isEmpty()) return
        val sel = selected.coerceIn(0, titles.size - 1)
        val dx = shift(w)
        if (canvas.height >= 2) {
            canvas.hline(0, 1, w, g.barEmpty, t.border)
            for (x in starts[sel] - dx until starts[sel] - dx + widths[sel]) {
                if (x in 0 until w) canvas.put(x, 1, g.barFull, t.accentStrong)
            }
        }
        for ((i, title) in titles.withIndex()) {
            val x = starts[i] - dx
            if (x >= w || x + widths[i] <= 0) continue
            val style = when {
                i == sel && isFocused -> t.selection
                i == sel -> t.accentStrong
                else -> t.muted
            }
            if (i == sel && isFocused) canvas.fill(Rect(x, 0, widths[i], 1), " ", style)
            canvas.text(x + 1, 0, title, style, widths[i] - 2)
        }
        if (dx > 0) canvas.text(0, 0, g.arrowLeft, t.muted)
        if (total - dx > w) canvas.text(w - 1, 0, g.arrowRight, t.muted)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        val n = titles.size
        if (n == 0 || event.ctrl || event.alt) return false
        val target = when {
            event.code == KeyCode.Left || CollectionRows.isChar(event, "h") -> wrapIndex(selected - 1, n)
            event.code == KeyCode.Right || CollectionRows.isChar(event, "l") -> wrapIndex(selected + 1, n)
            event.code == KeyCode.Home -> 0
            event.code == KeyCode.End -> n - 1
            event.code == KeyCode.Char && event.char.length == 1 && event.char[0] in '1'..'9' -> {
                val i = event.char[0] - '1'
                if (i >= n) return false
                i
            }
            else -> return false
        }
        if (target != selected) onSelect(target)
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (event.action != MouseAction.Press || event.button != MouseButton.Left) return false
        val x = event.x - bounds.x + shift(bounds.width)
        val i = titles.indices.firstOrNull { x >= starts[it] && x < starts[it] + widths[it] } ?: return true
        if (i != selected) onSelect(i)
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return if (titles.size > 1) listOf(KeyHint("${g.arrowLeft}${g.arrowRight}", "tab")) else emptyList()
    }

    private companion object {
        /** Cells between two tab titles. */
        const val GAP = 1
    }
}

/**
 * Tabs: a bar of [titles] with the content of the [selected] tab below it. You keep the selection and
 * change it in [onSelect].
 *
 * The bar is focusable: Left/Right, Home/End and 1…9 switch tabs while it has focus. While focus is
 * anywhere inside, Ctrl+PageUp/PageDown, `[` / `]` and Alt+1…9 switch too. Clicking a title selects it.
 * The selected title is drawn in the accent color above a heavy underline (a selection bar when the
 * bar is focused); the others are muted.
 *
 * Each tab's content gets its own key scope, so `remember` calls in different tabs do not mix (they are
 * dropped while their tab is hidden; hoist state that must survive a switch).
 *
 * ```
 * var tab by remember { mutableStateOf(0) }
 * tabs(listOf("Overview", "Logs"), tab, onSelect = { tab = it }) { selected ->
 *     when (selected) {
 *         0 -> text("Everything is fine")
 *         else -> logView(logState)
 *     }
 * }
 * ```
 */
public fun Ui.tabs(
    titles: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: Ui.(selected: Int) -> Unit,
): TabsNode {
    val sel = if (titles.isEmpty()) 0 else selected.coerceIn(0, titles.size - 1)
    return add(TabsNode(titles, sel, onSelect), modifier) {
        add(TabBarNode(titles, sel, onSelect))
        if (titles.isNotEmpty()) {
            column(Modifier.key("${parentNode.key}/tab$sel")) { content(sel) }
        }
    }
}

/**
 * [tabs] that keep the selected tab in [state].
 *
 * ```
 * val state = remember { TabsState() }
 * tabs(state, listOf("Files", "Search")) { selected -> if (selected == 0) fileList() else search() }
 * ```
 */
public fun Ui.tabs(
    state: TabsState,
    titles: List<String>,
    modifier: Modifier = Modifier,
    content: Ui.(selected: Int) -> Unit,
): TabsNode = tabs(titles, state.selected, { state.selected = it }, modifier, content)
