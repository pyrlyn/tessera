package tessera.widgets

import tessera.core.Canvas
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.ui.Dimension
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** A separator line; see [divider]. */
public class DividerNode(
    /** Text set into a horizontal line; ignored when [vertical]. */
    public val label: String?,
    /** A full-height line instead of a full-width one. */
    public val vertical: Boolean,
) : Node() {
    override val defaultWidth: Dimension get() = if (vertical) Dimension.Fixed(1) else Dimension.Fill()
    override val defaultHeight: Dimension get() = if (vertical) Dimension.Fill() else Dimension.Fixed(1)

    override fun measureContent(available: Size, ctx: UiContext): Size =
        if (vertical) Size(1, available.height) else Size(available.width, 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val w = canvas.width
        val h = canvas.height
        if (w <= 0 || h <= 0) return
        val b = popupBorder(t)
        if (vertical) {
            canvas.vline(0, 0, h, b.vertical, t.border)
            return
        }
        canvas.hline(0, 0, w, b.horizontal, t.border)
        if (!label.isNullOrEmpty() && w >= 6) {
            val text = label.truncateToWidth(w - 6, t.glyphs.ellipsis)
            if (text.isNotEmpty()) {
                canvas.text(2, 0, " ", t.border)
                canvas.text(3, 0, text, t.muted)
                canvas.text(3 + text.displayWidth(), 0, " ", t.border)
            }
        }
    }
}

/**
 * A thin separator line in the border color: horizontal across the available width (`── Label ─────`) or,
 * with [vertical], a full-height line in a row. The [label] is shown only on horizontal dividers.
 *
 * ```
 * column {
 *     text("General")
 *     divider("Advanced")
 *     row { text("left"); divider(vertical = true); text("right") }
 * }
 * ```
 */
public fun Ui.divider(
    label: String? = null,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
): DividerNode = add(DividerNode(label, vertical), modifier)
