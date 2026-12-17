package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseEvent
import tessera.ui.Axis
import tessera.ui.Dimension
import tessera.ui.FlexNode
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** A [collapsible] section: its [CollapsibleHeaderNode] followed, while expanded, by the indented content. */
public class CollapsibleNode(
    /** The header text. */
    public val title: String,
    /** Whether the content is shown. */
    public val expanded: Boolean,
) : FlexNode(Axis.Vertical)

/** The focusable header row of a [collapsible] section: a triangle and the title. */
public class CollapsibleHeaderNode(
    /** The header text. */
    public val title: String,
    /** Whether the section is expanded. */
    public val expanded: Boolean,
    private val isEnabled: Boolean,
    private val onToggle: (Boolean) -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled
    override val defaultWidth: Dimension get() = Dimension.Fill()

    private val titleWidth = title.displayWidth()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(minOf(2 + titleWidth, available.width), minOf(1, available.height))

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        if (cw <= 0) return
        val focused = isFocused && isEnabled
        val triangleStyle = when {
            !isEnabled -> t.disabled
            focused -> t.selection
            else -> t.accent
        }
        val titleStyle = when {
            !isEnabled -> t.disabled
            focused -> t.selection
            isHovered -> t.title + Style(underline = true)
            else -> t.title
        }
        if (focused) canvas.fill(Rect(ox, oy, minOf(cw, 2 + titleWidth), 1), " ", t.selection)
        canvas.text(ox, oy, if (expanded) g.triangleDown else g.triangleRight, triangleStyle, cw)
        if (cw > 2) canvas.text(ox + 2, oy, fitLabel(title, cw - 2, g), titleStyle, cw - 2)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain) return false
        when {
            event.isActivate -> onToggle(!expanded)
            event.code == KeyCode.Right && !expanded -> onToggle(true)
            event.code == KeyCode.Left && expanded -> onToggle(false)
            else -> return false
        }
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = handleClick(event) { onToggle(!expanded) }

    override fun hints(ctx: UiContext): List<KeyHint> =
        listOf(KeyHint(ctx.theme.glyphs.enter, if (expanded) "collapse" else "expand"))
}

/**
 * An accordion section: a header row `▾ Title` (`▸ Title` while collapsed; `v`/`>` with ASCII glyphs) and,
 * only while [expanded], the [content] below it, indented by two cells. The header is focusable: Enter or
 * Space toggles, Right expands, Left collapses, and a click toggles. [onToggle] receives the new state; the
 * caller keeps it.
 *
 * ```
 * var advanced by remember { mutableStateOf(false) }
 * collapsible("Advanced", advanced, onToggle = { advanced = it }) {
 *     checkbox(verbose, "Verbose output") { verbose = it }
 * }
 * ```
 */
public fun Ui.collapsible(
    title: String,
    expanded: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: Ui.() -> Unit,
): CollapsibleNode = add(CollapsibleNode(title, expanded), modifier) {
    add(CollapsibleHeaderNode(title, expanded, enabled, onToggle))
    if (expanded) column(Modifier.padding(top = 0, right = 0, bottom = 0, left = 2)) { content() }
}
