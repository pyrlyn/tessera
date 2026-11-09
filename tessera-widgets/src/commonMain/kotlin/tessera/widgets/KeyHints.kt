package tessera.widgets

import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Size
import tessera.core.Span
import tessera.ui.Dimension
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** A row of key hints; see [keyHints]. */
public class KeyHintsNode(
    /** Hints to show; null shows the hints of the focused node ([UiContext.hints]). */
    public val hints: List<KeyHint>?,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val w = hintsLine(hints ?: ctx.hints, ctx.theme, Int.MAX_VALUE).width
        return Size(w.coerceAtMost(available.width), 1)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.width <= 0 || cb.height <= 0) return
        canvas.line(cb.x - bounds.x, cb.y - bounds.y, hintsLine(hints ?: ctx.hints, ctx.theme, cb.width))
    }

    /** Formatting shared with other hint bars. */
    public companion object {
        /**
         * Formats [hints] as `key desc · key desc`, keys in the strong accent and descriptions muted. Only
         * whole hints that fit in [maxWidth] are kept; a first hint that is too long is cut.
         */
        public fun hintsLine(hints: List<KeyHint>, theme: Theme, maxWidth: Int): Line {
            if (maxWidth <= 0) return Line.Empty
            val separator = Span(" ${theme.glyphs.dot} ", theme.muted)
            var line = Line.Empty
            for ((i, h) in hints.withIndex()) {
                var part = Line(listOf(Span(h.key, theme.accentStrong)))
                if (h.description.isNotEmpty()) part += Span(" " + h.description, theme.muted)
                val next = if (i == 0) part else line + separator + part
                if (next.width > maxWidth) {
                    return if (i == 0) part.truncate(maxWidth, theme.glyphs.ellipsis) else line
                }
                line = next
            }
            return line
        }
    }
}

/**
 * A row of key hints such as `↑↓ move · ↵ open · q quit`. By default it shows the hints of the focused
 * widget and its containers (bindings made with a description and widgets' own hints); pass [hints] to show
 * a fixed list. Hints that don't fit are left out.
 *
 * ```
 * column {
 *     box("Files", modifier = Modifier.fillHeight()) { button("Open") { open() } }
 *     keyHints()
 * }
 * ```
 */
public fun Ui.keyHints(
    modifier: Modifier = Modifier,
    hints: List<KeyHint>? = null,
): KeyHintsNode = add(KeyHintsNode(hints), modifier)
