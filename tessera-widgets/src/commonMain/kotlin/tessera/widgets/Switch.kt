package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseEvent
import tessera.ui.Intent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** An on/off toggle; see [switch]. */
public class SwitchNode(
    /** Whether the switch is on. */
    public val on: Boolean,
    /** Text after the switch. */
    public val label: String,
    private val isEnabled: Boolean,
    private val onChange: (Boolean) -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled

    private val labelWidth = label.displayWidth()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(if (label.isEmpty()) PILL else PILL + 1 + labelWidth, 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val focused = isFocused && isEnabled
        val width = contentBounds.width
        if (on) {
            // A filled pill with the knob on the right: ` ON ●`.
            var style = if (isEnabled) t.intentFilled(Intent.Accent) else t.disabled + Style(reverse = true)
            if (focused) style += Style(underline = true)
            canvas.fill(Rect(ox, oy, minOf(PILL, width), 1), " ", style)
            canvas.text(ox, oy, " ON ", style, width)
            canvas.text(ox + 4, oy, g.bullet, style, width - 4)
        } else {
            // An outlined pill with the knob on the left: `○ OFF`.
            val knob = when {
                !isEnabled -> t.disabled
                focused -> t.accentStrong
                else -> t.border
            }
            val text = if (focused) t.accent else t.muted
            canvas.text(ox, oy, g.bulletEmpty, knob, width)
            canvas.text(ox + 2, oy, "OFF", text, width - 2)
        }
        if (label.isNotEmpty()) {
            val room = width - PILL - 1
            canvas.text(ox + PILL + 1, oy, fitLabel(label, room, g), t.controlLabel(focused, isEnabled, isHovered), room)
        }
    }

    private fun set(value: Boolean) {
        if (value != on) onChange(value)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain) return false
        when {
            event.isActivate -> set(!on)
            event.code == KeyCode.Left -> set(false)
            event.code == KeyCode.Right -> set(true)
            else -> return false
        }
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = handleClick(event) { set(!on) }

    override fun hints(ctx: UiContext): List<KeyHint> = listOf(KeyHint("Space", if (on) "turn off" else "turn on"))

    private companion object {
        const val PILL = 5
    }
}

/**
 * A compact on/off switch: a filled ` ON ●` pill when on, an outlined `○ OFF` when off (reverse video
 * without colors). Space, Enter or a click toggles it, Left/Right turn it off/on; [onChange] receives the new
 * value.
 *
 * ```
 * var wifi by remember { mutableStateOf(true) }
 * switch(wifi, "Wi-Fi") { wifi = it }
 * ```
 */
public fun Ui.switch(
    on: Boolean,
    label: String = "",
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
): SwitchNode = add(SwitchNode(on, label, enabled, onChange), modifier)
