package tessera.widgets

import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Size
import tessera.core.Span
import tessera.core.Style
import tessera.core.displayWidth
import tessera.ui.Dimension
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** Which end of a [statusLine] a segment belongs to. */
public enum class StatusSide {
    /** Left-aligned, in list order. */
    Start,

    /** Right-aligned, in list order. */
    End,
}

/**
 * One piece of a [statusLine]: its [content], how long it survives narrowing ([priority]: lower values are
 * dropped first, [PINNED] never) and its [side]. With [badge] set, the content is drawn as a [badge] in that
 * intent: `[label]` for [BadgeVariant.Outline], ` label ` on the intent color for [BadgeVariant.Filled].
 */
public class StatusSegment(
    /** The text of the segment, or the label of a badge. */
    public val content: Line,
    /** Lower priorities are dropped first when the line is too narrow; [PINNED] segments stay. */
    public val priority: Int = 0,
    /** The group the segment is drawn in. */
    public val side: StatusSide = StatusSide.Start,
    /** Draws the segment as a badge in this intent; null for plain text. */
    public val badge: Intent? = null,
    /** The badge's look; only used with [badge]. */
    public val badgeVariant: BadgeVariant = BadgeVariant.Outline,
) {
    /** A plain-text segment. */
    public constructor(text: String, priority: Int = 0, side: StatusSide = StatusSide.Start) :
        this(Line(text), priority, side)

    /** Cells the segment takes, badge brackets or padding included. */
    public val width: Int get() = content.width + if (badge != null) 2 else 0

    /** The segment as drawn with [theme], over the line's base style. */
    public fun render(theme: Theme): Line = when {
        badge == null -> content
        badgeVariant == BadgeVariant.Filled -> Line(" ${content.plainText} ", theme.intentFilled(badge))
        else -> Line(listOf(Span("[", theme.intent(badge)))) + content.withBase(theme.intent(badge)) +
            Span("]", theme.intent(badge))
    }

    override fun toString(): String = content.plainText

    public companion object {
        /** The priority of segments that are never dropped. */
        public const val PINNED: Int = Int.MAX_VALUE

        /** A badge segment: `[label]` (or ` label ` when [variant] is filled) in [intent]. */
        public fun badge(
            label: String,
            intent: Intent = Intent.Accent,
            variant: BadgeVariant = BadgeVariant.Outline,
            priority: Int = PINNED,
            side: StatusSide = StatusSide.Start,
        ): StatusSegment = StatusSegment(Line(label), priority, side, intent, variant)

        /**
         * The segments of [segments] that fit in [width] cells, in their original order. Segments are dropped
         * one at a time until the rest fits: the lowest [priority] first and, among equals, the one latest in
         * the list. [PINNED] segments are never dropped, so the result may still be too wide; [StatusLineNode]
         * then cuts it with an ellipsis. Segments of one side are joined by [separatorWidth] cells, and the
         * two sides are kept at least one cell apart.
         */
        public fun fit(segments: List<StatusSegment>, width: Int, separatorWidth: Int): List<StatusSegment> {
            val kept = segments.filter { it.width > 0 }.toMutableList()
            while (lineWidth(kept, separatorWidth) > width) {
                var drop = -1
                for (i in kept.indices) {
                    val p = kept[i].priority
                    if (p != PINNED && (drop < 0 || p <= kept[drop].priority)) drop = i
                }
                if (drop < 0) break
                kept.removeAt(drop)
            }
            return kept
        }

        /** The cells [segments] take on one line, with [separatorWidth]-cell separators. */
        public fun lineWidth(segments: List<StatusSegment>, separatorWidth: Int): Int {
            val start = groupWidth(segments.filter { it.side == StatusSide.Start }, separatorWidth)
            val end = groupWidth(segments.filter { it.side == StatusSide.End }, separatorWidth)
            return start + end + if (start > 0 && end > 0) 1 else 0
        }

        private fun groupWidth(group: List<StatusSegment>, sep: Int): Int =
            if (group.isEmpty()) 0 else group.sumOf { it.width } + sep * (group.size - 1)
    }
}

/** A one-row line of segments that fits its width by dropping segments; see [statusLine]. */
public class StatusLineNode(
    /** All segments, in display order. */
    public val segments: List<StatusSegment>,
    /** The text between two segments of one side. */
    public val separator: String,
    /** The base style under the segments; null for the theme's text style. */
    public val style: Style?,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    /** The segments drawn in the last frame, after fitting. */
    public var shown: List<StatusSegment> = emptyList()
        private set

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val sepW = separator.displayWidth()
        val w = StatusSegment.lineWidth(StatusSegment.fit(segments, available.width, sepW), sepW)
        return Size(w.coerceAtMost(available.width), minOf(1, available.height))
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        val w = cb.width
        if (w <= 0 || cb.height <= 0) return
        val t = ctx.theme
        val ox = cb.x - bounds.x
        val oy = cb.y - bounds.y
        val base = style ?: t.text
        val sepW = separator.displayWidth()
        shown = StatusSegment.fit(segments, w, sepW)
        val start = join(shown.filter { it.side == StatusSide.Start }, t)
        var end = join(shown.filter { it.side == StatusSide.End }, t)
        // Only pinned segments are left when this still overflows: the end group wins, the start one is cut.
        if (end.width > w) end = end.truncate(w, t.glyphs.ellipsis)
        val room = (w - end.width - if (end.width > 0) 1 else 0).coerceAtLeast(0)
        canvas.line(ox, oy, start.truncate(room, t.glyphs.ellipsis), base, room)
        if (end.width > 0) canvas.line(ox + w - end.width, oy, end, base, end.width)
    }

    private fun join(group: List<StatusSegment>, t: Theme): Line {
        var line = Line.Empty
        for ((i, s) in group.withIndex()) {
            if (i > 0) line += Span(separator, t.muted)
            line += s.render(t)
        }
        return line
    }
}

/**
 * A one-row status line of [segments], for example `model · ctx 41% · $4.20 · main +12 −3 · [default]`.
 * [StatusSide.Start] segments are drawn from the left, [StatusSide.End] ones right-aligned. It never wraps:
 * when the segments don't fit, the one with the lowest [StatusSegment.priority] (the latest of equals) is
 * dropped until they do, so the result depends only on the width. [StatusSegment.PINNED] segments always
 * stay; if they alone are too wide, the start group is cut with an ellipsis.
 *
 * Segments are joined by [separator] (` · ` with the theme's dot, ` . ` with ASCII glyphs) in the muted
 * style, over [style] (the theme's text style by default). [StatusSegment.badge] draws a segment as a
 * [badge]. [StatusSegment.fit] is the same fitting rule as a pure function, for plain-text output.
 *
 * ```
 * statusLine(listOf(
 *     StatusSegment("sonnet", priority = StatusSegment.PINNED),
 *     StatusSegment("cache 60%", priority = 1),
 *     StatusSegment.badge("plan", Intent.Info),
 * ))
 * ```
 */
public fun Ui.statusLine(
    segments: List<StatusSegment>,
    modifier: Modifier = Modifier,
    separator: String? = null,
    style: Style? = null,
): StatusLineNode = add(StatusLineNode(segments, separator ?: " ${theme.glyphs.dot} ", style), modifier)
