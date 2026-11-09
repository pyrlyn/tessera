package tessera.ui

import tessera.core.BorderStyle
import tessera.core.Canvas
import tessera.core.Insets
import tessera.core.Line
import tessera.core.Size
import tessera.core.Style
import tessera.terminal.KeyBinding

/**
 * The UI-building scope. Your content function runs on every frame and describes the whole screen:
 *
 * ```
 * runApp(args) {
 *     var count by remember { mutableStateOf(0) }
 *     column(gap = 1) {
 *         text("Clicked $count times")
 *         button("Click me") { count++ }
 *     }
 *     onKey("q", "quit") { quit() }
 * }
 * ```
 *
 * Containers ([column], [row], [box], [scroll], …) take a block that builds their children. Widgets are
 * extension functions on [Ui] (see the `tessera-widgets` module) and custom ones are made with [add].
 */
@TesseraDsl
public class Ui internal constructor(
    private val runtime: UiRuntime,
    root: Node,
) : UiContext by runtime {
    private var current: Node = root

    /** The node whose children are being built. */
    public val parentNode: Node get() = current

    /**
     * Adds [node] as a child of the current container, assigns its [modifier] and key, and builds its
     * children with [content]. Returns the node.
     */
    public fun <T : Node> add(node: T, modifier: Modifier = Modifier, content: (Ui.() -> Unit)? = null): T {
        val parent = current
        node.modifier = modifier
        node.parent = parent
        val index = parent.childList.size
        node.key = modifier.key ?: "${parent.key}/$index${typeTag(node)}"
        parent.childList.add(node)
        if (content != null) {
            current = node
            try {
                content()
            } finally {
                current = parent
            }
        }
        return node
    }

    private fun typeTag(node: Node): String = node::class.simpleName?.let { ":$it" } ?: ""

    // ---- state ----------------------------------------------------------------------------------------

    /**
     * Keeps a value between frames. The value is identified by where `remember` is called in the tree
     * on every frame); it is created by [init] the first time and dropped when a frame doesn't ask for it.
     */
    public fun <T> remember(init: () -> T): T = rememberIn(emptyList(), init)

    /** [remember] that starts over with a fresh value when [key] changes. */
    public fun <T> remember(key: Any?, init: () -> T): T = rememberIn(listOf(key), init)

    /** [remember] that starts over with a fresh value when [key1] or [key2] changes. */
    public fun <T> remember(key1: Any?, key2: Any?, init: () -> T): T = rememberIn(listOf(key1, key2), init)

    private fun <T> rememberIn(keys: List<Any?>, init: () -> T): T {
        val n = current
        val slot = "${n.key}#${n.rememberCount++}"
        return runtime.remember(slot, keys, init)
    }

    /**
     * Remembers state that belongs to the next child added with [modifier] and node type [T]: it is
     * identified like that child's key, not by the container's `remember` counter. Widgets use it for
     * default state parameters, so a widget shown conditionally can't take another value's slot.
     */
    public inline fun <reified N : Node, S> rememberForChild(modifier: Modifier, noinline init: () -> S): S =
        rememberForChild(modifier, N::class.simpleName ?: "", init)

    /** [rememberForChild] with the child's type tag given explicitly. */
    public fun <S> rememberForChild(modifier: Modifier, typeName: String, init: () -> S): S {
        val p = current
        val key = modifier.key ?: "${p.key}/${p.childList.size}:$typeName"
        return runtime.remember("$key#state", emptyList(), init)
    }

    /** Like [remember], but identified by an explicit [key], independent of position. */
    public fun <T> rememberKeyed(key: String, init: () -> T): T = runtime.remember("key:$key", emptyList(), init)

    // ---- input ----------------------------------------------------------------------------------------

    /**
     * Binds [key] (for example `"q"`, `"ctrl+s"`, `"f5"`) while focus is inside the current container.
     * Bindings at the top level work everywhere except inside modal overlays. With a [description] the
     * binding appears in key-hint bars.
     */
    public fun onKey(key: String, description: String? = null, handler: () -> Unit) {
        current.bindings.add(Binding(KeyBinding.parse(key), description, handler))
    }

    /** Whether the node with [key] has focus. */
    public fun isFocused(key: String): Boolean = focusedKey == key

    // ---- time -----------------------------------------------------------------------------------------

    /**
     * Runs [action] every [intervalMillis] for as long as frames keep calling `every` from this spot.
     * The UI is rebuilt after each run.
     */
    public fun every(intervalMillis: Long, action: () -> Unit) {
        require(intervalMillis > 0) { "Interval must be positive" }
        val n = current
        runtime.every("${n.key}#t${n.rememberCount++}", intervalMillis, action)
    }

    /** A counter that increases every [intervalMillis] and keeps frames coming: drives simple animations. */
    public fun ticker(intervalMillis: Long): Long {
        require(intervalMillis > 0) { "Interval must be positive" }
        val t = time
        requestFrame(intervalMillis - t % intervalMillis)
        return t / intervalMillis
    }

    // ---- layout -----------------------------------------------------------------------------------------

    public fun column(
        modifier: Modifier = Modifier,
        gap: Int = 0,
        align: Alignment = Alignment.Start,
        justify: Justify = Justify.Start,
        content: Ui.() -> Unit,
    ): FlexNode = add(FlexNode(Axis.Vertical, gap, align, justify), modifier, content)

    public fun row(
        modifier: Modifier = Modifier,
        gap: Int = 0,
        align: Alignment = Alignment.Start,
        justify: Justify = Justify.Start,
        content: Ui.() -> Unit,
    ): FlexNode = add(FlexNode(Axis.Horizontal, gap, align, justify), modifier, content)

    /** A bordered column. [title] goes in the top border, [titleRight] at its right end, [footer] at the bottom. */
    public fun box(
        title: String? = null,
        modifier: Modifier = Modifier,
        titleRight: String? = null,
        footer: String? = null,
        border: BorderStyle? = null,
        padding: Insets = Insets.symmetric(horizontal = 1),
        gap: Int = 0,
        highlightFocus: Boolean = true,
        content: Ui.() -> Unit = {},
    ): BoxNode = box(
        title = title?.let { Line(it) },
        modifier = modifier,
        titleRight = titleRight?.let { Line(it) },
        footer = footer?.let { Line(it) },
        border = border,
        padding = padding,
        gap = gap,
        highlightFocus = highlightFocus,
        content = content,
    )

    /** A bordered column with styled titles. */
    public fun box(
        title: Line?,
        modifier: Modifier = Modifier,
        titleRight: Line? = null,
        footer: Line? = null,
        border: BorderStyle? = null,
        padding: Insets = Insets.symmetric(horizontal = 1),
        gap: Int = 0,
        highlightFocus: Boolean = true,
        borderStyle: Style? = null,
        content: Ui.() -> Unit = {},
    ): BoxNode = add(
        BoxNode(
            title = title,
            titleRight = titleRight,
            footer = footer,
            border = border ?: theme.borderStyle,
            innerPadding = padding,
            gap = gap,
            highlightFocus = highlightFocus,
            borderStyleOverride = borderStyle,
        ),
        modifier,
        content,
    )

    /** Children drawn on top of each other in the same area. */
    public fun stack(modifier: Modifier = Modifier, content: Ui.() -> Unit): StackNode = add(StackNode(), modifier, content)

    /** Centers its content in the available space. */
    public fun center(modifier: Modifier = Modifier, content: Ui.() -> Unit): CenterNode = add(CenterNode(), modifier, content)

    /** Empty space that takes a [weight]ed share of the free space in a row or column. */
    public fun spacer(weight: Int = 1, modifier: Modifier = Modifier): SpacerNode = add(SpacerNode(weight), modifier)

    /** A vertically scrolling area; its content is laid out as a column. */
    public fun scroll(
        state: ScrollState,
        modifier: Modifier = Modifier,
        scrollbar: Boolean = true,
        gap: Int = 0,
        content: Ui.() -> Unit,
    ): ScrollNode = add(ScrollNode(state, scrollbar, gap), modifier, content)

    /**
     * A layer above the rest of the UI. Build it only while it should be shown:
     *
     * ```
     * if (confirmOpen) overlay(onDismiss = { confirmOpen = false }) { box("Delete?") { … } }
     * ```
     *
     * A [modal] overlay takes all input and focus until it is gone; focus returns where it was.
     */
    public fun overlay(
        placement: Placement = Placement.Center,
        modal: Boolean = true,
        dimBackground: Boolean = modal,
        onDismiss: (() -> Unit)? = null,
        modifier: Modifier = Modifier,
        content: Ui.() -> Unit,
    ): OverlayNode = add(OverlayNode(placement, modal, dimBackground, onDismiss), modifier, content)

    // ---- text -------------------------------------------------------------------------------------------

    public fun text(
        text: String,
        style: Style = Style.Default,
        modifier: Modifier = Modifier,
        wrap: Boolean = true,
        align: TextAlign = TextAlign.Start,
        maxLines: Int = Int.MAX_VALUE,
    ): TextNode = add(TextNode(text.split('\n').map { Line(it) }, style, wrap, align, maxLines), modifier)

    public fun text(
        line: Line,
        style: Style = Style.Default,
        modifier: Modifier = Modifier,
        wrap: Boolean = true,
        align: TextAlign = TextAlign.Start,
        maxLines: Int = Int.MAX_VALUE,
    ): TextNode = add(TextNode(listOf(line), style, wrap, align, maxLines), modifier)

    public fun text(
        lines: List<Line>,
        style: Style = Style.Default,
        modifier: Modifier = Modifier,
        wrap: Boolean = true,
        align: TextAlign = TextAlign.Start,
        maxLines: Int = Int.MAX_VALUE,
    ): TextNode = add(TextNode(lines, style, wrap, align, maxLines), modifier)

    /** Free-form drawing in an area of [width]×[height] cells (use modifiers to fill instead). */
    public fun draw(
        width: Int = 0,
        height: Int = 1,
        modifier: Modifier = Modifier,
        onDraw: (Canvas, UiContext) -> Unit,
    ): DrawNode = add(DrawNode(Size(width, height), onDraw), modifier)
}
