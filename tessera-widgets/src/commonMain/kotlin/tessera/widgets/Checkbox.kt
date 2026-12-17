package tessera.widgets

import tessera.core.Canvas
import tessera.core.Glyphs
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

// ---- helpers shared by the input controls ---------------------------------------------------------------

/** Style of a control's label: [Theme.disabled] when disabled, accented when focused, bold when hovered. */
internal fun Theme.controlLabel(focused: Boolean, enabled: Boolean, hovered: Boolean = false): Style = when {
    !enabled -> disabled
    focused -> accentStrong
    hovered -> text + Style(bold = true)
    else -> text
}

/** Style of a field frame (border, brackets). */
internal fun Theme.fieldFrame(focused: Boolean, enabled: Boolean, error: Boolean = false): Style = when {
    !enabled -> disabled
    error -> danger
    focused -> borderFocused
    else -> border
}

/** True when every character of [s] is 7-bit ASCII. */
internal fun isAscii(s: String): Boolean = s.all { it.code < 128 }

/** The mark inside a checked box: the check glyph, or the conventional `x` with an ASCII glyph set. */
internal fun checkMark(g: Glyphs): String = if (isAscii(g.check)) "x" else g.check

internal val KeyEvent.isPlain: Boolean get() = !ctrl && !alt

internal val KeyEvent.isSpace: Boolean get() = code == KeyCode.Char && char == " " && isPlain

/** Enter or Space without modifiers. */
internal val KeyEvent.isActivate: Boolean get() = isPlain && (code == KeyCode.Enter || isSpace)

/**
 * The usual click protocol: a left press captures the pointer, and the release inside the node runs [action].
 * A release that does not end a press on this node (a right click, or a drag that started elsewhere) does
 * nothing: [Node.isPressed] is only set while this node holds the pointer.
 */
internal inline fun Node.handleClick(event: MouseEvent, action: () -> Unit): Boolean = when (event.action) {
    MouseAction.Press -> event.button == MouseButton.Left
    MouseAction.Release -> {
        if (isPressed && visibleBounds.contains(event.x, event.y)) action()
        isPressed
    }
    else -> false
}

/**
 * Places the terminal cursor at the absolute cell ([x], [y]) if that cell is on screen inside this node, so a
 * field scrolled out of view does not show its cursor over other content.
 */
internal fun Node.showCursor(ctx: UiContext, x: Int, y: Int) {
    if (visibleBounds.contains(x, y)) ctx.setCursor(x, y)
}

/** True for a left-button drag that continues a press on this node. */
internal fun Node.isOwnDrag(event: MouseEvent): Boolean = event.action == MouseAction.Drag && isPressed

/** [label] cut to at most [width] cells, ending with the theme's ellipsis when something was removed. */
internal fun fitLabel(label: String, width: Int, glyphs: Glyphs): String = label.truncateToWidth(width, glyphs.ellipsis)

// ---- checkbox -------------------------------------------------------------------------------------------

/** A check box with a label; see [checkbox]. */
public class CheckboxNode(
    /** Whether the box is checked. */
    public val checked: Boolean,
    /** Text after the box. */
    public val label: String,
    private val isEnabled: Boolean,
    private val onChange: (Boolean) -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled

    private val labelWidth = label.displayWidth()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(if (label.isEmpty()) 3 else 4 + labelWidth, 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val focused = isFocused && isEnabled
        val bracket = when {
            !isEnabled -> t.disabled
            focused -> t.accentStrong
            else -> t.border
        }
        val mark = if (isEnabled) t.accent + Style(bold = true) else t.disabled
        canvas.text(ox, oy, "[", bracket)
        canvas.text(ox + 1, oy, if (checked) checkMark(t.glyphs) else " ", mark)
        canvas.text(ox + 2, oy, "]", bracket)
        if (label.isNotEmpty()) {
            val room = contentBounds.width - 4
            canvas.text(ox + 4, oy, fitLabel(label, room, t.glyphs), t.controlLabel(focused, isEnabled, isHovered), room)
        }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isActivate) return false
        onChange(!checked)
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = handleClick(event) { onChange(!checked) }

    override fun hints(ctx: UiContext): List<KeyHint> =
        listOf(KeyHint("Space", if (checked) "uncheck" else "check"))
}

/**
 * A check box: `[✓] Label` (`[x] Label` with ASCII glyphs). Space, Enter or a click toggles it and calls
 * [onChange] with the new value; the caller keeps the value.
 *
 * ```
 * var subscribe by remember { mutableStateOf(false) }
 * checkbox(subscribe, "Send me the newsletter") { subscribe = it }
 * ```
 */
public fun Ui.checkbox(
    checked: Boolean,
    label: String = "",
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
): CheckboxNode = add(CheckboxNode(checked, label, enabled, onChange), modifier)
