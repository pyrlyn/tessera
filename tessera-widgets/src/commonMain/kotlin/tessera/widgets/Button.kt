package tessera.widgets

import tessera.core.Canvas
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Intent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** Looks of a [button]. */
public enum class ButtonVariant {
    /** Solid background in the intent color: `  Save  `. The primary action. */
    Filled,

    /** Label in brackets: `[ Cancel ]`. */
    Outlined,

    /** Just the label: ` Details `. For toolbars and secondary actions. */
    Ghost,

    /** Three rows with a border around the label. */
    Boxed,
}

/** A clickable button; see [button]. */
public class ButtonNode(
    public val label: String,
    public val variant: ButtonVariant,
    public val intent: Intent,
    private val isEnabled: Boolean,
    private val onClick: () -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled

    private val labelWidth = label.displayWidth()

    override fun measureContent(available: Size, ctx: UiContext): Size = when (variant) {
        ButtonVariant.Filled -> Size(labelWidth + 4, 1)
        ButtonVariant.Outlined -> Size(labelWidth + 4, 1)
        ButtonVariant.Ghost -> Size(labelWidth + 2, 1)
        ButtonVariant.Boxed -> Size(labelWidth + 4, 3)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val w = canvas.width
        val active = isFocused || isPressed
        val labelStyle: Style = when {
            !isEnabled -> t.disabled
            else -> t.intent(intent)
        }
        when (variant) {
            ButtonVariant.Filled -> {
                val base = if (!isEnabled) t.disabled + Style(reverse = true) else t.intentFilled(intent)
                // Hover underlines the label; keyboard focus also marks the edges, like a focus ring.
                val style = if ((active || isHovered) && isEnabled) base + Style(underline = true) else base
                canvas.fill(canvas.bounds.copy(height = 1), " ", base)
                val x = ((w - labelWidth) / 2).coerceAtLeast(0)
                canvas.text(x, 0, label, style, w - x)
                if (active && isEnabled && w >= labelWidth + 4) {
                    canvas.text(0, 0, t.glyphs.focusStart, base)
                    canvas.text(w - 1, 0, t.glyphs.focusEnd, base)
                }
            }
            ButtonVariant.Outlined -> {
                val bracket = if (!isEnabled) t.disabled else if (active) t.accentStrong else t.border
                val text = if (active && isEnabled) labelStyle + Style(bold = true) else labelStyle
                canvas.text(0, 0, "[", bracket)
                canvas.text(w - 1, 0, "]", bracket)
                val x = ((w - labelWidth) / 2).coerceAtLeast(1)
                canvas.text(x, 0, label, if (isHovered) text + Style(bold = true) else text, w - 1 - x)
            }
            ButtonVariant.Ghost -> {
                val style = when {
                    active && isEnabled -> t.selection
                    isHovered -> labelStyle + Style(bold = true)
                    else -> labelStyle
                }
                if (active && isEnabled) canvas.fill(canvas.bounds.copy(height = 1), " ", style)
                val x = ((w - labelWidth) / 2).coerceAtLeast(0)
                canvas.text(x, 0, label, style, w - x)
            }
            ButtonVariant.Boxed -> {
                val border = if (!isEnabled) t.disabled else if (active) t.borderFocused else t.border
                canvas.border(canvas.bounds, t.borderStyle, border)
                val x = ((w - labelWidth) / 2).coerceAtLeast(1)
                val text = if ((active || isHovered) && isEnabled) labelStyle + Style(bold = true) else labelStyle
                canvas.text(x, canvas.height / 2, label, text, w - 1 - x)
            }
        }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.ctrl || event.alt) return false
        if (event.code == KeyCode.Enter || (event.code == KeyCode.Char && event.char == " ")) {
            onClick()
            return true
        }
        return false
    }

    /** Only a full left click (press and release on the button) activates it. */
    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = handleClick(event) { onClick() }

    override fun hints(ctx: UiContext): List<KeyHint> = listOf(KeyHint(ctx.theme.glyphs.enter, label.lowercase()))
}

/**
 * A button. Activated by Enter or Space while focused, or by a click.
 *
 * ```
 * row(gap = 2) {
 *     button("Save", variant = ButtonVariant.Filled, intent = Intent.Accent) { save() }
 *     button("Cancel") { close() }
 * }
 * ```
 */
public fun Ui.button(
    label: String,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Outlined,
    intent: Intent = Intent.Neutral,
    enabled: Boolean = true,
    onClick: () -> Unit,
): ButtonNode = add(ButtonNode(label, variant, intent, enabled, onClick), modifier)
