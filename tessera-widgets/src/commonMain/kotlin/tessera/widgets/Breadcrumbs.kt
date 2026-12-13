package tessera.widgets

import tessera.core.Canvas
import tessera.core.Glyphs
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.takeWidth
import tessera.core.truncateToWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * A drawn piece of a [breadcrumbs] trail: a crumb ([index] >= 0) or an ellipsis standing for [hidden] crumbs,
 * at column [x] of the content. [separated] says whether a separator is drawn before it.
 */
internal class BreadcrumbSegment(
    val index: Int,
    val text: String,
    val x: Int,
    val width: Int,
    val hidden: IntRange,
    val separated: Boolean,
)

/** What a [breadcrumbs] trail keeps between frames. */
internal class BreadcrumbsState {
    /** The crumbs the state belongs to; the cursor is reset when they change. */
    var items: List<String>? = null

    /** The crumb under the keyboard cursor, or -1 for the default (the parent of the current crumb). */
    var cursor: Int = -1

    /** Column of the mouse inside the trail (content coordinates), for the hover underline. */
    var hoverX: Int = -1

    /** The layout drawn last, and the content width it was made for: what the user sees and clicks. */
    var drawn: List<BreadcrumbSegment>? = null
    var drawnWidth: Int = -1

    /** The crumb a left press landed on, as drawn at that moment; a release over it activates it. */
    var pressed: BreadcrumbSegment? = null
}

/** A trail of crumbs; see [breadcrumbs]. */
public class BreadcrumbsNode internal constructor(
    /** The crumbs from the root to the current location; the last one is the current one. */
    public val items: List<String>,
    /** Drawn between two crumbs, with a space on each side. */
    public val separator: String,
    private val isEnabled: Boolean,
    private val state: BreadcrumbsState,
    private val onSelect: (Int) -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled && items.size > 1
    override val enabled: Boolean get() = isEnabled

    private val sepWidth = separator.displayWidth() + 2

    /**
     * The crumb Left/Right move and Enter activates: one of the crumbs before the current one (the parent of
     * the current crumb until the keys move it), or -1 when there is no such crumb.
     */
    public val cursor: Int
        get() = when {
            items.size < 2 -> -1
            state.cursor in 0 until items.size - 1 -> state.cursor
            else -> items.size - 2
        }

    /** The segments for the given visible crumb indices, with an ellipsis for every gap. */
    private fun build(visible: List<Int>, glyphs: Glyphs): Pair<List<BreadcrumbSegment>, Int> {
        val segs = ArrayList<BreadcrumbSegment>()
        var x = 0
        var prev = -1
        fun push(index: Int, text: String, hidden: IntRange) {
            if (segs.isNotEmpty()) x += sepWidth
            val w = text.displayWidth()
            segs += BreadcrumbSegment(index, text, x, w, hidden, segs.isNotEmpty())
            x += w
        }
        for (i in visible) {
            if (i > prev + 1) push(-1, glyphs.ellipsis, prev + 1 until i)
            push(i, items[i], IntRange.EMPTY)
            prev = i
        }
        return segs to x
    }

    /**
     * The trail laid out in [width] cells: all crumbs if they fit, otherwise the first and the last two with
     * an ellipsis in between (keeping the cursor's crumb when there is room), then fewer. Narrower than
     * `… › current`, the separator goes (`… curr…`), and at last only the current crumb is left.
     */
    private fun segments(width: Int, glyphs: Glyphs): List<BreadcrumbSegment> {
        val n = items.size
        if (n == 0 || width <= 0) return emptyList()
        val last = n - 1
        val candidates = ArrayList<List<Int>>()
        candidates += (0 until n).toList()
        if (n >= 4) {
            val c = cursor
            if (isFocused && c in 1..n - 3) candidates += listOf(0, c, n - 2, last).distinct()
            candidates += listOf(0, n - 2, last)
        }
        if (n >= 3) candidates += listOf(0, last)
        if (n >= 2) candidates += listOf(last)
        for (visible in candidates) {
            val (segs, total) = build(visible, glyphs)
            if (total <= width) return segs
        }
        val ew = glyphs.ellipsis.displayWidth()
        if (n >= 2 && width >= ew + 2) {
            // Keep the ellipsis (it carries the keyboard cursor) as long as a piece of the label fits too.
            val room = width - ew - 1
            if (items[last].displayWidth() <= room || items[last].takeWidth(room - ew).isNotEmpty()) {
                val label = items[last].truncateToWidth(room, glyphs.ellipsis)
                return listOf(
                    BreadcrumbSegment(-1, glyphs.ellipsis, 0, ew, 0 until last, false),
                    BreadcrumbSegment(last, label, ew + 1, label.displayWidth(), IntRange.EMPTY, false),
                )
            }
        }
        val text = items[last].truncateToWidth(width, glyphs.ellipsis)
        return listOf(BreadcrumbSegment(last, text, 0, text.displayWidth(), IntRange.EMPTY, false))
    }

    /** The layout the user sees: the one drawn last, or a fresh one before the first frame or after a resize. */
    private fun shown(ctx: UiContext): List<BreadcrumbSegment> {
        val d = state.drawn
        return if (d != null && state.drawnWidth == contentBounds.width) d else segments(contentBounds.width, ctx.theme.glyphs)
    }

    /** Whether the keyboard cursor is visible: on its crumb or on the ellipsis that hides it. */
    private fun cursorShown(ctx: UiContext): Boolean {
        val c = cursor
        return shown(ctx).any { it.index == c || c in it.hidden }
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        if (items.isEmpty()) return Size.Zero
        val total = build(items.indices.toList(), ctx.theme.glyphs).second
        return Size(minOf(total, available.width), 1)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val focused = isFocused && isEnabled
        val c = cursor
        val last = items.size - 1
        // Without colors accent and strong can look the same; links are then told apart by an underline.
        val link = if (t.accent == t.strong) t.accent + Style(underline = true) else t.accent
        val segs = segments(contentBounds.width, t.glyphs)
        state.drawn = segs
        state.drawnWidth = contentBounds.width
        for (s in segs) {
            if (s.separated) canvas.text(ox + s.x - sepWidth + 1, oy, separator, t.muted)
            val hovered = isHovered && isEnabled && s.index in 0 until last && state.hoverX in s.x until s.x + s.width
            val style: Style = when {
                s.index < 0 -> if (focused && c in s.hidden) t.selection else t.muted
                !isEnabled -> t.disabled
                s.index == last -> t.strong
                focused && s.index == c -> t.selection
                hovered -> link + Style(underline = true)
                else -> link
            }
            canvas.text(ox + s.x, oy, s.text, style, contentBounds.width - s.x)
        }
    }

    private fun move(to: Int) {
        state.cursor = to.coerceIn(0, items.size - 2)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        // With the cursor nowhere on screen (a trail cut down to the current crumb) the keys do nothing.
        if (!event.isPlain || items.size < 2 || !cursorShown(ctx)) return false
        when {
            event.code == KeyCode.Left -> move(cursor - 1)
            event.code == KeyCode.Right -> move(cursor + 1)
            event.code == KeyCode.Home -> move(0)
            event.code == KeyCode.End -> move(items.size - 2)
            event.isActivate -> onSelect(cursor)
            else -> return false
        }
        return true
    }

    /**
     * The crumb that can be activated drawn at absolute column [x] in the layout the user sees, or null. The
     * press is hit-tested against that layout, not a new one: focusing the trail on the press may lay it out
     * again (the cursor's crumb comes into view), which would move the crumbs under the pointer.
     */
    private fun crumbAt(x: Int, ctx: UiContext): BreadcrumbSegment? {
        val lx = x - contentBounds.x
        val s = shown(ctx).firstOrNull { lx >= it.x && lx < it.x + it.width }
        return if (s != null && s.index in 0 until items.size - 1) s else null
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (event.action == MouseAction.Move || event.action == MouseAction.Press) state.hoverX = event.x - contentBounds.x
        if (event.action == MouseAction.Move) return false
        if (event.action == MouseAction.Press) state.pressed = crumbAt(event.x, ctx)
        val pressed = state.pressed
        if (event.action == MouseAction.Release) state.pressed = null
        return handleClick(event) {
            val lx = event.x - contentBounds.x
            if (pressed != null && lx >= pressed.x && lx < pressed.x + pressed.width) {
                state.cursor = pressed.index
                onSelect(pressed.index)
            }
        }
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.arrowLeft + g.arrowRight, "choose"), KeyHint(g.enter, "open"))
    }
}

/**
 * A breadcrumb trail such as `Home › Projects › Tessera`. The last of [items] is the current location, drawn
 * strong; the others are accented and lead back up: a click on one, or Enter while it is under the keyboard
 * cursor, calls [onSelect] with its index. The trail is one focus stop: Left/Right (and Home/End) move the
 * cursor over the crumbs before the current one, starting at its parent; a new list of [items] puts it back
 * there. Without colors (Theme.Mono) the crumbs that lead back are underlined, so they differ from the current one.
 *
 * When the trail is too wide, the middle collapses into an ellipsis, keeping the first crumb and the last two
 * (`Home › … › Tessera › src`); narrower still, fewer crumbs are kept, then `… src` without the separator. An
 * ellipsis that hides the cursor's crumb is highlighted while focused. In a space too small even for that only
 * the current crumb is drawn and the keys do nothing, since the cursor cannot be shown.
 *
 * ```
 * var path by remember { mutableStateOf(listOf("Home", "Projects", "Tessera")) }
 * breadcrumbs(path, onSelect = { path = path.take(it + 1) })
 * ```
 */
public fun Ui.breadcrumbs(
    items: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    separator: String = theme.glyphs.prompt,
    enabled: Boolean = true,
): BreadcrumbsNode {
    val state = rememberForChild<BreadcrumbsNode, BreadcrumbsState>(modifier) { BreadcrumbsState() }
    if (state.items != items) {
        // A new trail: the cursor goes back to the parent of the new current crumb.
        state.items = items
        state.cursor = -1
        state.drawn = null
        state.pressed = null
    }
    return add(BreadcrumbsNode(items, separator, enabled, state, onSelect), modifier)
}
