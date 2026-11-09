package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** A key cap; see [kbd]. */
public class KbdNode(
    /** The key or key combination shown, such as `Ctrl+S`. */
    public val keys: String,
) : Node() {
    private val keysWidth = keys.displayWidth()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(minOf(keysWidth + 2, available.width), minOf(1, available.height))

    override fun render(canvas: Canvas, ctx: UiContext) {
        // Never wider than the cap, even when the parent stretches the node.
        val cw = minOf(contentBounds.width, keysWidth + 2)
        if (cw <= 0 || contentBounds.height <= 0) return
        val t = ctx.theme
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        canvas.fill(Rect(ox, oy, cw, 1), " ", t.surface)
        if (cw > 2) canvas.text(ox + 1, oy, keys.truncateToWidth(cw - 2, t.glyphs.ellipsis), t.surface)
    }
}

/**
 * A key cap such as ` Ctrl+S ` on the theme's raised surface (reverse video by default), for help screens
 * and docs. Display only.
 *
 * ```
 * row(gap = 1) {
 *     kbd("Ctrl+S")
 *     text("save", theme.muted)
 * }
 * ```
 */
public fun Ui.kbd(
    keys: String,
    modifier: Modifier = Modifier,
): KbdNode = add(KbdNode(keys), modifier)
