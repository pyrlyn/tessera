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
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** A group of mutually exclusive options; see [radioGroup]. */
public class RadioGroupNode(
    /** The option labels. */
    public val options: List<String>,
    /** Index of the selected option, or -1 for none. */
    public val selected: Int,
    /** Lays the options out in a row instead of a column. */
    public val horizontal: Boolean,
    private val isEnabled: Boolean,
    private val onSelect: (Int) -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled && options.isNotEmpty()
    override val enabled: Boolean get() = isEnabled

    private val widths = options.map { 2 + it.displayWidth() }

    /** Start column of each option (horizontal layout). */
    private val starts: IntArray = IntArray(options.size).also { a ->
        var x = 0
        for (i in options.indices) {
            a[i] = x
            x += widths[i] + GAP
        }
    }

    private val current: Int get() = if (selected in options.indices) selected else 0

    override fun measureContent(available: Size, ctx: UiContext): Size {
        if (options.isEmpty()) return Size.Zero
        return if (horizontal) {
            Size(widths.sum() + GAP * (options.size - 1), 1)
        } else {
            Size(widths.max(), options.size)
        }
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val right = ox + contentBounds.width
        val focused = isFocused && isEnabled
        for ((i, option) in options.withIndex()) {
            val x = ox + if (horizontal) starts[i] else 0
            val y = oy + if (horizontal) 0 else i
            if (x >= right) break
            val on = i == selected
            val bulletStyle = when {
                !isEnabled -> t.disabled
                on -> t.accent + Style(bold = true)
                else -> t.border
            }
            val plain = if (on) t.text + Style(bold = true) else t.text
            val labelStyle = when {
                !isEnabled -> t.disabled
                // Where the theme draws focus like selection (Theme.Mono: both bold), underline the focus.
                focused && i == current -> if (t.accentStrong == plain) plain + Style(underline = true) else t.accentStrong
                else -> plain
            }
            canvas.text(x, y, if (on) g.bullet else g.bulletEmpty, bulletStyle, right - x)
            canvas.text(x + 2, y, fitLabel(option, right - x - 2, g), labelStyle, right - x - 2)
        }
    }

    private fun select(index: Int) {
        val i = index.coerceIn(0, options.lastIndex)
        if (i != selected) onSelect(i)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain || options.isEmpty()) return false
        val prev = if (horizontal) KeyCode.Left else KeyCode.Up
        val next = if (horizontal) KeyCode.Right else KeyCode.Down
        when {
            event.code == prev -> select(if (selected !in options.indices) 0 else selected - 1)
            event.code == next -> select(if (selected !in options.indices) 0 else selected + 1)
            event.code == KeyCode.Home -> select(0)
            event.code == KeyCode.End -> select(options.lastIndex)
            event.isActivate -> select(current)
            else -> return false
        }
        return true
    }

    /** Index of the option at an absolute position, or -1. */
    private fun optionAt(x: Int, y: Int): Int {
        val lx = x - contentBounds.x
        val ly = y - contentBounds.y
        if (horizontal) {
            if (ly != 0) return -1
            for (i in options.indices) if (lx >= starts[i] && lx < starts[i] + widths[i]) return i
            return -1
        }
        return if (ly in options.indices && lx in 0 until widths[ly]) ly else -1
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (event.button != MouseButton.Left || event.action != MouseAction.Press) {
            return event.action == MouseAction.Release
        }
        val i = optionAt(event.x, event.y)
        if (i >= 0) select(i)
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        val keys = if (horizontal) g.arrowLeft + g.arrowRight else g.arrowUp + g.arrowDown
        return listOf(KeyHint(keys, "choose"))
    }

    private companion object {
        const val GAP = 2
    }
}

/**
 * A group of radio buttons (`● One  ○ Two`) that is a single focus stop. Up/Down (Left/Right when
 * [horizontal]) and Home/End move the selection, a click picks an option; [onSelect] receives its index.
 *
 * ```
 * var size by remember { mutableStateOf(1) }
 * radioGroup(listOf("Small", "Medium", "Large"), size, onSelect = { size = it })
 * ```
 */
public fun Ui.radioGroup(
    options: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
): RadioGroupNode = add(RadioGroupNode(options, selected, horizontal, enabled, onSelect), modifier)
