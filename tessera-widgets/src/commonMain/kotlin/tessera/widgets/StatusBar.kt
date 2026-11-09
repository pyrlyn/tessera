package tessera.widgets

import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Size
import tessera.core.Span
import tessera.core.Style
import tessera.ui.Dimension
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** Looks of a [statusBar]. */
public enum class StatusBarStyle {
    /**
     * A raised bar in [tessera.ui.Theme.surface] (reverse video by default, which works with every color
     * scheme). Span colors are dropped there, so text stays readable; bold and underline are kept.
     */
    Surface,

    /** No background: muted text with the spans' own colors. */
    Plain,
}

/** A one-row status bar; see [statusBar]. */
public class StatusBarNode(
    /** Text at the left end. */
    public val left: Line,
    /** Text at the right end; it wins when space is short. */
    public val right: Line,
    /** Raised or plain look. */
    public val style: StatusBarStyle,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    override fun measureContent(available: Size, ctx: UiContext): Size = Size(available.width, 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val w = canvas.width
        if (w <= 0 || canvas.height <= 0) return
        val t = ctx.theme
        val ellipsis = t.glyphs.ellipsis
        val base: Style
        val l: Line
        val r: Line
        if (style == StatusBarStyle.Surface) {
            base = t.surface
            canvas.fill(canvas.bounds.copy(height = 1), " ", base)
            l = attributesOnly(left)
            r = attributesOnly(right)
        } else {
            base = t.muted
            l = left
            r = right
        }
        // One cell of padding at each end; the right part wins when space is short.
        val inner = (w - 2).coerceAtLeast(0)
        val rw = r.width.coerceAtMost(inner)
        if (rw > 0) canvas.line(w - 1 - rw, 0, r.truncate(rw, ellipsis), base)
        val lw = (inner - rw - (if (rw > 0) 1 else 0)).coerceAtLeast(0)
        if (lw > 0) canvas.line(1, 0, l.truncate(lw, ellipsis), base)
    }

    private fun attributesOnly(line: Line): Line =
        Line(line.spans.map { Span(it.text, Style(bold = it.style.bold, underline = it.style.underline)) })
}

/**
 * A one-row bar with [left] and right-aligned [right] text, typically at the bottom of the screen. The
 * default [StatusBarStyle.Surface] is a reverse-video bar that looks right on any terminal; use
 * [StatusBarStyle.Plain] for a quieter row that keeps span colors.
 *
 * ```
 * column {
 *     box("Log", modifier = Modifier.fillHeight()) { text(log) }
 *     statusBar(Line("main.kt"), line { span("Ln 12, Col 4"); span("  UTF-8") })
 * }
 * ```
 */
public fun Ui.statusBar(
    left: Line,
    right: Line = Line.Empty,
    modifier: Modifier = Modifier,
    style: StatusBarStyle = StatusBarStyle.Surface,
): StatusBarNode = add(StatusBarNode(left, right, style), modifier)

/** [statusBar] with plain strings. */
public fun Ui.statusBar(
    left: String,
    right: String = "",
    modifier: Modifier = Modifier,
    style: StatusBarStyle = StatusBarStyle.Surface,
): StatusBarNode = statusBar(Line(left), Line(right), modifier, style)
