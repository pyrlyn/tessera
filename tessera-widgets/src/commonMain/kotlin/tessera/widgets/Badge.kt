package tessera.widgets

import tessera.core.Canvas
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** Looks of a [badge]. */
public enum class BadgeVariant {
    /** Solid background in the intent color: ` NEW `. Reverse video without colors. */
    Filled,

    /** Text and brackets in the intent color: `[beta]`. */
    Outline,
}

/** A small status label; see [badge]. */
public class BadgeNode(
    /** The label; cut with an ellipsis when the badge is narrower. */
    public val text: String,
    /** Color of the badge. */
    public val intent: Intent,
    /** Filled or outlined look. */
    public val variant: BadgeVariant,
) : Node() {
    private val textWidth = text.displayWidth()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size((textWidth + 2).coerceAtMost(available.width), 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val w = canvas.width
        if (w <= 0 || canvas.height <= 0) return
        val t = ctx.theme
        val inner = text.truncateToWidth(w - 2, t.glyphs.ellipsis)
        when (variant) {
            BadgeVariant.Filled -> {
                val style = t.intentFilled(intent)
                canvas.fill(canvas.bounds.copy(height = 1), " ", style)
                canvas.text(1, 0, inner, style)
            }
            BadgeVariant.Outline -> {
                val style = t.intent(intent)
                canvas.text(0, 0, "[", style)
                canvas.text(1, 0, inner, style)
                if (w >= 2) canvas.text(1 + inner.displayWidth(), 0, "]", style)
            }
        }
    }
}

/**
 * A small label for a status or a count. [BadgeVariant.Filled] draws ` text ` on the intent color (reverse
 * video in [tessera.ui.Theme.Mono]); [BadgeVariant.Outline] draws `[text]` in the intent color.
 *
 * ```
 * row(gap = 1) {
 *     text("Build #42")
 *     badge("passed", Intent.Success)
 *     badge("beta", variant = BadgeVariant.Outline)
 * }
 * ```
 */
public fun Ui.badge(
    text: String,
    intent: Intent = Intent.Accent,
    variant: BadgeVariant = BadgeVariant.Filled,
    modifier: Modifier = Modifier,
): BadgeNode = add(BadgeNode(text, intent, variant), modifier)
