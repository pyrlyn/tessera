package tessera.widgets

import tessera.core.Canvas
import tessera.core.Glyphs
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** What a [pagination] keeps between frames: the mouse column, for the hover underline. */
internal class PaginationState {
    var hoverX: Int = -1
}

/**
 * The page numbers to show for [page] of [count] in [slots] places: -1 stands for an ellipsis. The first and
 * last pages stay visible when there are at least 5 slots; fewer slots show consecutive pages around [page].
 */
internal fun pageWindow(page: Int, count: Int, slots: Int): List<Int> {
    if (count <= 0 || slots <= 0) return emptyList()
    if (count <= slots) return (0 until count).toList()
    if (slots < 5) {
        val start = (page - (slots - 1) / 2).coerceIn(0, count - slots)
        return (start until start + slots).toList()
    }
    val inner = slots - 4
    val start = page - (inner - 1) / 2
    val end = start + inner - 1
    return when {
        start <= 2 -> (0 until slots - 2).toList() + listOf(-1, count - 1)
        end >= count - 3 -> listOf(0, -1) + (count - (slots - 2) until count).toList()
        else -> listOf(0, -1) + (start..end).toList() + listOf(-1, count - 1)
    }
}

/** Page buttons with previous/next arrows; see [pagination]. */
public class PaginationNode internal constructor(
    page: Int,
    /** Number of pages. */
    public val pageCount: Int,
    private val isEnabled: Boolean,
    /** Most page numbers and ellipses shown at once. */
    public val maxButtons: Int,
    private val state: PaginationState,
    private val onPage: (Int) -> Unit,
) : Node() {
    /** The current page (0-based), clamped to the pages there are. */
    public val page: Int = if (pageCount <= 0) 0 else page.coerceIn(0, pageCount - 1)

    override val focusable: Boolean get() = isEnabled && pageCount > 1
    override val enabled: Boolean get() = isEnabled

    private enum class Kind { Prev, Next, Page, Gap }

    /** A drawn piece: an arrow, a page number or an ellipsis; [target] is the page it leads to, or -1. */
    private class Token(val kind: Kind, val target: Int, val text: String, val x: Int, val width: Int)

    private fun build(pages: List<Int>, arrows: Boolean, glyphs: Glyphs): Pair<List<Token>, Int> {
        val out = ArrayList<Token>()
        var x = 0
        fun push(kind: Kind, target: Int, text: String) {
            if (out.isNotEmpty()) x += 1
            val w = text.displayWidth()
            out += Token(kind, target, text, x, w)
            x += w
        }
        if (arrows) push(Kind.Prev, if (page > 0) page - 1 else -1, glyphs.arrowLeft)
        for (p in pages) if (p < 0) push(Kind.Gap, -1, glyphs.ellipsis) else push(Kind.Page, p, (p + 1).toString())
        if (arrows) push(Kind.Next, if (page < pageCount - 1) page + 1 else -1, glyphs.arrowRight)
        return out to x
    }

    /**
     * The tokens that fit in [width]: fewer page numbers as it shrinks, and only the current page at last;
     * the second value tells whether the arrows are among them.
     */
    private fun tokens(width: Int, glyphs: Glyphs): Pair<List<Token>, Boolean> {
        for (slots in maxButtons.coerceAtLeast(1) downTo 1) {
            val (tokens, total) = build(pageWindow(page, pageCount, slots), true, glyphs)
            if (total <= width) return tokens to true
        }
        return build(pageWindow(page, pageCount, 1), false, glyphs).first to false
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val total = build(pageWindow(page, pageCount, maxButtons.coerceAtLeast(1)), true, ctx.theme.glyphs).second
        return Size(minOf(total, available.width), 1)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        val focused = isFocused && isEnabled
        val (tokens, arrows) = tokens(cw, t.glyphs)
        // Focus is shown by the arrows; without them, the current page is underlined instead.
        val markCurrent = focused && !arrows
        for (tk in tokens) {
            val live = isEnabled && tk.target >= 0
            val hovered = live && isHovered && state.hoverX in tk.x until tk.x + tk.width
            val style: Style = when (tk.kind) {
                Kind.Gap -> t.muted
                Kind.Page -> when {
                    tk.target == page -> if (isEnabled) t.selection else t.disabled + Style(reverse = true)
                    !isEnabled -> t.disabled
                    hovered -> t.accent + Style(underline = true)
                    else -> t.text
                }
                Kind.Prev, Kind.Next -> when {
                    !live -> t.muted
                    hovered -> t.accentStrong + Style(underline = true)
                    focused -> t.accentStrong
                    else -> t.text
                }
            }
            if (tk.kind == Kind.Page && tk.target == page) {
                // The highlight takes in the spaces around the number, staying inside the content.
                val from = (tk.x - 1).coerceAtLeast(0)
                val to = (tk.x + tk.width + 1).coerceAtMost(cw)
                canvas.fill(Rect(ox + from, oy, to - from, 1), " ", style)
            }
            val textStyle = if (markCurrent && tk.kind == Kind.Page && tk.target == page) style + Style(underline = true) else style
            canvas.text(ox + tk.x, oy, tk.text, textStyle, cw - tk.x)
        }
    }

    private fun go(target: Int) {
        val p = target.coerceIn(0, pageCount - 1)
        if (p != page) onPage(p)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain || pageCount <= 1) return false
        when (event.code) {
            KeyCode.Left -> go(page - 1)
            KeyCode.Right -> go(page + 1)
            KeyCode.Home -> go(0)
            KeyCode.End -> go(pageCount - 1)
            else -> return false
        }
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (event.action == MouseAction.Move || event.action == MouseAction.Press) state.hoverX = event.x - contentBounds.x
        if (event.action == MouseAction.Move) return false
        return handleClick(event) {
            val lx = event.x - contentBounds.x
            val tk = tokens(contentBounds.width, ctx.theme.glyphs).first.firstOrNull { lx >= it.x && lx < it.x + it.width }
            if (tk != null && tk.target >= 0) go(tk.target)
        }
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.arrowLeft + g.arrowRight, "page"), KeyHint("Home/End", "first/last"))
    }
}

/**
 * Page navigation: `← 1 … 4 5 6 7 8 … 20 →` with the current [page] (0-based) highlighted in the selection
 * style. At most [maxButtons] page numbers and ellipses are shown; the first and last pages always are. The
 * arrows are muted at the ends. Left/Right go to the previous/next page and Home/End to the first/last; a
 * click on a number or an arrow goes there. [onPage] receives the new page; the caller keeps it.
 *
 * In a narrow space fewer numbers are shown, down to the current page alone (underlined while focused, since
 * the arrows that show focus are gone). With [pageCount] 0 or 1 there is
 * nothing to choose and the widget is not focusable.
 *
 * ```
 * var page by remember { mutableStateOf(0) }
 * pagination(page, pageCount = 20, onPage = { page = it })
 * ```
 */
public fun Ui.pagination(
    page: Int,
    pageCount: Int,
    onPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxButtons: Int = 7,
): PaginationNode {
    val state = rememberForChild<PaginationNode, PaginationState>(modifier) { PaginationState() }
    return add(PaginationNode(page, pageCount.coerceAtLeast(0), enabled, maxButtons, state, onPage), modifier)
}
