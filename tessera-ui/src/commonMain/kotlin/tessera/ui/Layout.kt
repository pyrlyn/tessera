package tessera.ui

import tessera.core.BorderStyle
import tessera.core.Canvas
import tessera.core.Insets
import tessera.core.Line
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Span
import tessera.core.Style
import tessera.core.graphemeWidth
import tessera.core.graphemes
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseEvent

/** Direction of a [FlexNode]. */
public enum class Axis { Horizontal, Vertical }

/**
 * Lays children out in a row or a column. Children with a [Dimension.Fill] main size share the free space by
 * weight; [Dimension.Fill] across the axis stretches a child to the full cross size.
 */
public open class FlexNode(
    public val axis: Axis,
    public val gap: Int = 0,
    /** Cross-axis placement of children that don't fill. */
    public val align: Alignment = Alignment.Start,
    public val justify: Justify = Justify.Start,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    /** Whether a child that fills the main axis makes this node report the whole available main size. */
    protected open val expandsForFill: Boolean get() = true

    private val vertical get() = axis == Axis.Vertical

    private fun main(s: Size) = if (vertical) s.height else s.width
    private fun cross(s: Size) = if (vertical) s.width else s.height
    private fun sizeOf(main: Int, cross: Int) = if (vertical) Size(cross, main) else Size(main, cross)
    private fun mainDim(n: Node) = if (vertical) n.heightDimension else n.widthDimension
    private fun crossDim(n: Node) = if (vertical) n.widthDimension else n.heightDimension

    private fun flowChildren() = children.filter { !it.isOverlay }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val kids = flowChildren()
        if (kids.isEmpty()) return Size.Zero
        val availMain = main(available)
        val availCross = cross(available)
        var used = gap * (kids.size - 1)
        var crossMax = 0
        var totalWeight = 0
        fun measureChild(c: Node, main: Int): Size =
            c.measure(sizeOf(main, availCross), ctx).also { s ->
                crossMax = maxOf(crossMax, if (crossDim(c) is Dimension.Fill) 0 else cross(s))
            }
        // Like layoutChildren: sized children first, then the fill children with their share of the rest,
        // so their cross size (the height of wrapped text in a row) is measured at the width they will get.
        for (c in kids) {
            val d = mainDim(c)
            if (d is Dimension.Fill) totalWeight += d.weight else used += main(measureChild(c, (availMain - used).coerceAtLeast(0)))
        }
        val free = (availMain - used).coerceAtLeast(0)
        val fills = kids.mapNotNull { c -> (mainDim(c) as? Dimension.Fill)?.let { c to free * it.weight / totalWeight } }
        var rest = free - fills.sumOf { it.second } // rounding cells, handed out as layoutChildren does
        for ((c, share) in fills) {
            val extra = if (rest > 0) 1 else 0
            rest -= extra
            measureChild(c, share + extra)
        }
        val hasFill = totalWeight > 0
        val m = if (hasFill && expandsForFill) maxOf(used, availMain) else used
        return sizeOf(m.coerceAtMost(availMain), crossMax)
    }

    override fun layoutChildren(content: Rect, ctx: UiContext) {
        val kids = flowChildren()
        if (kids.isEmpty()) return
        val avail = content.size
        val availMain = main(avail)
        val availCross = cross(avail)
        val sizes = IntArray(kids.size)
        val gaps = gap * (kids.size - 1)
        var used = gaps
        var totalWeight = 0
        for ((i, c) in kids.withIndex()) {
            val d = mainDim(c)
            if (d is Dimension.Fill) {
                totalWeight += d.weight
            } else {
                val s = main(c.measure(sizeOf((availMain - used).coerceAtLeast(0), availCross), ctx))
                sizes[i] = s
                used += s
            }
        }
        val free = (availMain - used).coerceAtLeast(0)
        if (totalWeight > 0) {
            var given = 0
            val fills = kids.indices.filter { mainDim(kids[it]) is Dimension.Fill }
            for (i in fills) {
                val w = (mainDim(kids[i]) as Dimension.Fill).weight
                sizes[i] = free * w / totalWeight
                given += sizes[i]
            }
            // Hand out the cells lost to rounding, one each, from the first fill child on.
            var rest = free - given
            for (i in fills) {
                if (rest <= 0) break
                sizes[i]++
                rest--
            }
            for (i in fills) {
                val c = kids[i]
                val max = if (vertical) c.modifier.maxHeight else c.modifier.maxWidth
                val min = if (vertical) c.modifier.minHeight else c.modifier.minWidth
                sizes[i] = sizes[i].coerceIn(min, max.coerceAtLeast(min))
            }
        }
        val total = sizes.sum() + gaps
        val leftover = (availMain - total).coerceAtLeast(0)
        var pos = when (justify) {
            Justify.Start, Justify.SpaceBetween -> 0
            Justify.Center -> leftover / 2
            Justify.End -> leftover
        }
        val extraGap = if (justify == Justify.SpaceBetween && kids.size > 1) leftover / (kids.size - 1) else 0
        var extraRest = if (justify == Justify.SpaceBetween && kids.size > 1) leftover % (kids.size - 1) else 0
        for ((i, c) in kids.withIndex()) {
            val m = sizes[i].coerceAtMost((availMain - pos).coerceAtLeast(0))
            val cd = crossDim(c)
            val crossSize = if (cd is Dimension.Fill) {
                // Fill, then apply the child's min/max bounds like Node.measure does.
                val max = if (vertical) c.modifier.maxWidth else c.modifier.maxHeight
                val min = if (vertical) c.modifier.minWidth else c.modifier.minHeight
                availCross.coerceIn(min, max.coerceAtLeast(min)).coerceAtMost(availCross)
            } else {
                cross(c.measure(sizeOf(m, availCross), ctx))
            }
            val a = c.modifier.alignSelf ?: align
            val crossPos = when (a) {
                Alignment.Start -> 0
                Alignment.Center -> (availCross - crossSize) / 2
                Alignment.End -> availCross - crossSize
            }.coerceAtLeast(0)
            val r = if (vertical) {
                Rect(content.x + crossPos, content.y + pos, crossSize, m)
            } else {
                Rect(content.x + pos, content.y + crossPos, m, crossSize)
            }
            c.layout(r, ctx)
            pos += m + gap + extraGap + if (extraRest > 0) 1 else 0
            if (extraRest > 0) extraRest--
        }
    }
}

/** Takes free space in a row or column. */
public class SpacerNode(weight: Int = 1) : Node() {
    private val fill = Dimension.Fill(weight)
    override val defaultWidth: Dimension get() = fill
    override val defaultHeight: Dimension get() = fill
}

/** Children on top of each other, all in the same area; later children are drawn above earlier ones. */
public open class StackNode : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()
}

/** Centers its children in the available area. */
public class CenterNode : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()
    override val defaultHeight: Dimension get() = Dimension.Fill()

    override fun layoutChildren(content: Rect, ctx: UiContext) {
        for (c in children) {
            if (c.isOverlay) continue
            val s = c.measure(content.size, ctx)
            c.layout(
                Rect(content.x + (content.width - s.width) / 2, content.y + (content.height - s.height) / 2, s.width, s.height),
                ctx,
            )
        }
    }
}

/** A column with a border, optional titles and a focus highlight. */
public open class BoxNode(
    public val title: Line? = null,
    /** Shown at the right end of the top border. */
    public val titleRight: Line? = null,
    /** Shown in the bottom border. */
    public val footer: Line? = null,
    public val border: BorderStyle = BorderStyle.Rounded,
    /** Padding inside the border. */
    public val innerPadding: Insets = Insets.symmetric(horizontal = 1),
    gap: Int = 0,
    align: Alignment = Alignment.Start,
    justify: Justify = Justify.Start,
    /** Draws the border in the focus color while a descendant has focus. */
    public val highlightFocus: Boolean = true,
    /** Overrides the border style (color). */
    public val borderStyleOverride: Style? = null,
) : FlexNode(Axis.Vertical, gap, align, justify) {
    override val chromeInsets: Insets
        get() = if (border === BorderStyle.None) innerPadding else Insets.all(1) + innerPadding

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val s = super.measureContent(available, ctx)
        // Matches render(): "╭─ title ─╮" needs title + 6, and a right title takes its width + 3 more.
        val tw = title?.width ?: 0
        val rw = titleRight?.width ?: 0
        val titleW = when {
            tw > 0 && rw > 0 -> tw + rw + 9
            tw > 0 -> tw + 6
            rw > 0 -> rw + 6
            else -> 0
        }
        return Size(maxOf(s.width, (titleW - chromeInsets.horizontal).coerceAtLeast(0)).coerceAtMost(available.width), s.height)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val b = border
        if (b === BorderStyle.None) return
        val t = ctx.theme
        val style = borderStyleOverride ?: if (highlightFocus && isFocusWithin) t.borderFocused else t.border
        canvas.border(canvas.bounds, b, style)
        val w = canvas.width
        if (w < 4) return
        var right = w - 2
        titleRight?.let {
            val lw = minOf(it.width, w - 6)
            if (lw > 0) {
                val x = w - 2 - lw - 1
                canvas.text(x - 1, 0, " ", style)
                canvas.line(x, 0, it.truncate(lw, t.glyphs.ellipsis), t.muted)
                canvas.text(x + lw, 0, " ", style)
                right = x - 2
            }
        }
        title?.let {
            val maxW = right - 4
            if (maxW > 0) {
                canvas.text(2, 0, " ", style)
                val n = canvas.line(3, 0, it.truncate(maxW, t.glyphs.ellipsis), if (isFocusWithin && highlightFocus) t.title + t.accentStrong else t.title)
                canvas.text(3 + n, 0, " ", style)
            }
        }
        footer?.let {
            if (canvas.height >= 2) {
                val lw = minOf(it.width, w - 7)
                if (lw > 0) {
                    canvas.text(2, canvas.height - 1, " ", style)
                    canvas.line(3, canvas.height - 1, it.truncate(lw, t.glyphs.ellipsis), t.muted)
                    canvas.text(3 + lw, canvas.height - 1, " ", style)
                }
            }
        }
    }
}

/** How [TextNode] places text horizontally. */
public enum class TextAlign { Start, Center, End }

/** Styled, optionally wrapped text. */
public class TextNode(
    public val lines: List<Line>,
    /** Base style under every span. */
    public val style: Style = Style.Default,
    /** Wrap long lines at word boundaries; otherwise cut them with an ellipsis. */
    public val wrap: Boolean = true,
    public val align: TextAlign = TextAlign.Start,
    /** At most this many lines; the last one ends with an ellipsis if text was cut. */
    public val maxLines: Int = Int.MAX_VALUE,
) : Node() {
    /** Centered or end-aligned text fills the width, so the alignment is relative to the parent. */
    override val defaultWidth: Dimension get() = if (align == TextAlign.Start) Dimension.Auto else Dimension.Fill()

    private var laidOut: List<Line> = emptyList()
    private var laidWidth = -1
    private var laidEllipsis = ""

    private fun shape(width: Int, ellipsis: String): List<Line> {
        if (width == laidWidth && ellipsis == laidEllipsis) return laidOut
        val out = ArrayList<Line>()
        for (l in lines) {
            if (!wrap || l.width <= width) out.add(if (l.width > width) l.truncate(width, ellipsis) else l) else out.addAll(wrapLine(l, width))
        }
        val result = if (maxLines <= 0) {
            mutableListOf()
        } else if (out.size > maxLines) {
            out.subList(0, maxLines).toMutableList().also { m ->
                val last = m.last()
                m[m.size - 1] = (last + Span(ellipsis)).truncate(width, ellipsis)
            }
        } else {
            out
        }
        laidOut = result
        laidWidth = width
        laidEllipsis = ellipsis
        return result
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val shaped = shape(available.width, ctx.theme.glyphs.ellipsis)
        val w = shaped.maxOfOrNull { it.width } ?: 0
        return Size(w, shaped.size)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        val shaped = shape(cb.width, ctx.theme.glyphs.ellipsis)
        val ox = cb.x - bounds.x
        val oy = cb.y - bounds.y
        for ((i, l) in shaped.withIndex()) {
            if (i >= cb.height) break
            val x = when (align) {
                TextAlign.Start -> 0
                TextAlign.Center -> (cb.width - l.width) / 2
                TextAlign.End -> cb.width - l.width
            }.coerceAtLeast(0)
            canvas.line(ox + x, oy + i, l, style, cb.width - x)
        }
    }

    public companion object {
        /** Greedy word wrap that keeps span styles. Words longer than [width] are broken. */
        public fun wrapLine(line: Line, width: Int): List<Line> {
            if (width <= 0) return emptyList()
            data class G(val g: String, val style: Style, val w: Int)
            val gs = line.spans.flatMap { s -> s.text.graphemes().map { G(it, s.style, graphemeWidth(it)) } }
            val result = ArrayList<Line>()
            var start = 0
            while (start < gs.size) {
                // Skip leading spaces of continuation lines.
                if (result.isNotEmpty()) while (start < gs.size && gs[start].g == " ") start++
                if (start >= gs.size) break
                var w = 0
                var end = start
                var lastBreak = -1
                while (end < gs.size && w + gs[end].w <= width) {
                    if (gs[end].g == " ") lastBreak = end
                    w += gs[end].w
                    end++
                }
                if (end < gs.size && gs[end].g != " " && lastBreak > start) end = lastBreak
                if (end == start) end = start + 1
                result.add(toLine(gs.subList(start, end).map { Span(it.g, it.style) }))
                start = end
            }
            return result.map { l -> Line(l.spans.dropLastWhile { it.text.isBlank() }.ifEmpty { l.spans }) }
        }

        private fun toLine(spans: List<Span>): Line {
            val merged = ArrayList<Span>()
            for (s in spans) {
                val last = merged.lastOrNull()
                if (last != null && last.style == s.style) merged[merged.size - 1] = Span(last.text + s.text, s.style)
                else merged.add(s)
            }
            // Trim trailing spaces of the line.
            if (merged.isNotEmpty()) {
                val l = merged.last()
                merged[merged.size - 1] = Span(l.text.trimEnd(), l.style)
            }
            return Line(merged)
        }
    }
}

/** Custom drawing: [onDraw] gets a canvas covering the node. */
public class DrawNode(
    private val preferred: Size,
    private val onDraw: (Canvas, UiContext) -> Unit,
) : Node() {
    override fun measureContent(available: Size, ctx: UiContext): Size = preferred
    override fun render(canvas: Canvas, ctx: UiContext): Unit = onDraw(canvas, ctx)
}

/**
 * A vertically scrolling viewport. Children are laid out as a column at their full height and moved by
 * [state]'s offset; the mouse wheel and PageUp/PageDown/Home/End (when focus is inside) scroll it.
 */
public class ScrollNode(
    public val state: ScrollState,
    public val showScrollbar: Boolean = true,
    gap: Int = 0,
) : FlexNode(Axis.Vertical, gap) {
    override val defaultHeight: Dimension get() = Dimension.Fill()
    override val expandsForFill: Boolean get() = false

    private var barVisible = false

    override val childClip: Rect get() = contentBounds

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val s = super.measureContent(Size(available.width, UNBOUNDED), ctx)
        return Size(s.width, s.height.coerceAtMost(available.height))
    }

    override fun layoutChildren(content: Rect, ctx: UiContext) {
        val inner = super.measureContent(Size(content.width, UNBOUNDED), ctx).height
        barVisible = showScrollbar && inner > content.height
        val width = if (barVisible) content.width - 1 else content.width
        val contentH = super.measureContent(Size(width, UNBOUNDED), ctx).height
        state.update(contentH, content.height)
        contentBounds = Rect(content.x, content.y, width.coerceAtLeast(0), content.height)
        super.layoutChildren(Rect(content.x, content.y - state.offset, width.coerceAtLeast(0), contentH), ctx)
    }

    override fun renderOver(canvas: Canvas, ctx: UiContext) {
        if (!barVisible) return
        val g = ctx.theme.glyphs
        val cb = contentBounds
        val x = cb.right - bounds.x
        val y0 = cb.y - bounds.y
        val h = cb.height
        if (h <= 0) return
        val total = state.contentHeight.coerceAtLeast(1)
        val thumb = (h * h / total).coerceIn(1, h)
        val top = if (state.maxOffset == 0) 0 else ((h - thumb) * state.offset / state.maxOffset)
        for (i in 0 until h) {
            val on = i in top until top + thumb
            canvas.put(x, y0 + i, if (on) g.scrollThumb else g.scrollTrack, if (on) ctx.theme.accent else ctx.theme.border)
        }
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = when (event.action) {
        MouseAction.ScrollUp -> { state.scrollBy(-3); true }
        MouseAction.ScrollDown -> { state.scrollBy(3); true }
        else -> false
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.ctrl || event.alt) return false
        val page = (state.viewportHeight - 1).coerceAtLeast(1)
        when (event.code) {
            KeyCode.PageUp -> state.scrollBy(-page)
            KeyCode.PageDown -> state.scrollBy(page)
            KeyCode.Home -> state.scrollToTop()
            KeyCode.End -> state.scrollToBottom()
            else -> return false
        }
        return true
    }

    public companion object {
        internal const val UNBOUNDED: Int = 1_000_000
    }
}

/** Where an overlay is placed on screen. */
public sealed class Placement {
    /** Centered on the screen. */
    public data object Center : Placement()

    /** In a screen corner, [margin] cells from the edges (toasts). */
    public data class Corner(public val corner: ScreenCorner, public val margin: Int = 1) : Placement()

    /**
     * Next to another node — the one with [anchorKey], or the node built just before the overlay. Opens
     * below the anchor and flips above when there is no room.
     */
    public data class Anchored(public val anchorKey: String? = null, public val offsetX: Int = 0) : Placement()

    /** At a fixed screen position. */
    public data class Absolute(public val x: Int, public val y: Int) : Placement()
}

public enum class ScreenCorner { TopLeft, TopRight, BottomLeft, BottomRight }

/** A layer drawn above the rest of the UI: dialogs, menus, dropdowns, toasts. */
public class OverlayNode(
    public val placement: Placement,
    /** A modal overlay takes all input and keeps focus inside. */
    public val modal: Boolean,
    /** Fades the content underneath (modal dialogs). */
    public val dimBackground: Boolean,
    /** Called on Escape or a click outside the overlay. */
    public val onDismiss: (() -> Unit)?,
) : StackNode() {
    override val isOverlay: Boolean get() = true
    override val defaultWidth: Dimension get() = Dimension.Auto

    internal var anchor: Node? = null

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.code == KeyCode.Escape && !event.ctrl && !event.alt && onDismiss != null) {
            onDismiss.invoke()
            return true
        }
        return false
    }
}
