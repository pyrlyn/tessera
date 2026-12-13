package tessera.widgets

import tessera.core.Canvas
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyEvent
import tessera.terminal.MouseEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** Clickable underlined text; see [link]. */
public class LinkNode(
    /** The link text; cut with an ellipsis when the node is narrower. */
    public val text: String,
    private val isEnabled: Boolean,
    private val onClick: () -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled

    private val textWidth = text.displayWidth()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(minOf(textWidth, available.width), minOf(1, available.height))

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val cw = contentBounds.width
        if (cw <= 0) return
        val underline = Style(underline = true)
        val style = when {
            !isEnabled -> t.disabled
            isFocused || isPressed -> t.selection + underline
            isHovered -> t.accentStrong + underline
            else -> t.accent + underline
        }
        canvas.text(contentBounds.x - bounds.x, contentBounds.y - bounds.y, fitLabel(text, cw, t.glyphs), style, cw)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isActivate) return false
        onClick()
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = handleClick(event) { onClick() }

    override fun hints(ctx: UiContext): List<KeyHint> = listOf(KeyHint(ctx.theme.glyphs.enter, "open"))
}

/**
 * Inline clickable text, underlined in the accent color: `Open documentation`. It is focusable; Enter or
 * Space (like a button) or a click runs [onClick]. Focus draws it in the selection style, hover in the strong accent; disabled, it is
 * muted and not underlined.
 *
 * ```
 * row(gap = 1) {
 *     text("Build failed.")
 *     link("Show log") { showLog = true }
 * }
 * ```
 */
public fun Ui.link(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
): LinkNode = add(LinkNode(text, enabled, onClick), modifier)
