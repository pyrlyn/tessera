package tessera.ui

import tessera.core.Canvas
import tessera.core.Insets
import tessera.core.Rect
import tessera.core.Size
import tessera.terminal.KeyBinding
import tessera.terminal.KeyEvent
import tessera.terminal.MouseEvent
import tessera.terminal.PasteEvent

/** Marks the UI-building DSL so that inner blocks cannot call outer receivers by accident. */
@DslMarker
public annotation class TesseraDsl

/** A key and what it does, shown by key-hint bars. */
public data class KeyHint(public val key: String, public val description: String)

/** What nodes can see and do while they are laid out, drawn and handle input. */
public interface UiContext {
    public val theme: Theme

    /** Milliseconds since the app started (frozen within a frame; controlled by tests). */
    public val time: Long

    /** Size of the screen. */
    public val screen: Size

    /** Key of the focused node, if any. */
    public val focusedKey: String?

    /** Moves focus to the node with [key] (applied before the next frame). */
    public fun requestFocus(key: String)

    /** Asks for another frame after [delayMillis] — for animations such as spinners. */
    public fun requestFrame(delayMillis: Long = 0)

    /** Places the terminal's text cursor at an absolute screen position for this frame. */
    public fun setCursor(x: Int, y: Int)

    /** Ends the app after the current event. */
    public fun quit()

    /** Key hints of the focused node and its ancestors, as of the last frame. */
    public val hints: List<KeyHint>
}

internal class Binding(val binding: KeyBinding, val description: String?, val handler: () -> Unit)

/**
 * An element of the UI tree. The tree is rebuilt on every frame by the [Ui] DSL, so nodes are cheap,
 * short-lived descriptions; long-lived state lives in state objects (`remember { … }`).
 *
 * To write a widget, subclass [Node], override what you need and add a builder function:
 *
 * ```
 * class BadgeNode(val label: String) : Node() {
 *     override fun measureContent(available: Size, ctx: UiContext) = Size(label.displayWidth() + 2, 1)
 *     override fun render(canvas: Canvas, ctx: UiContext) {
 *         canvas.text(0, 0, " $label ", ctx.theme.onAccent)
 *     }
 * }
 * fun Ui.badge(label: String, modifier: Modifier = Modifier) = add(BadgeNode(label), modifier)
 * ```
 *
 * Coordinates: [bounds] are absolute screen coordinates. The canvas passed to [render] covers [bounds] with
 * local coordinates (0, 0 at the node's top-left corner).
 */
public abstract class Node {
    public var modifier: Modifier = Modifier
        internal set

    /** Stable identity: `modifier.key` or the node's position in the tree. */
    public var key: String = ""
        internal set

    public var parent: Node? = null
        internal set

    internal val childList: ArrayList<Node> = ArrayList()
    public val children: List<Node> get() = childList

    internal val bindings: ArrayList<Binding> = ArrayList()
    internal var rememberCount: Int = 0

    /** Absolute area given by the parent's layout. */
    public var bounds: Rect = Rect.Empty
        internal set

    /** [bounds] minus padding and [chromeInsets]: where children go. */
    public var contentBounds: Rect = Rect.Empty
        internal set

    /** The part of [bounds] that is actually on screen (after clipping by scroll areas and parents). */
    public var visibleBounds: Rect = Rect.Empty
        internal set

    public var isFocused: Boolean = false
        internal set

    /** True when this node or a descendant has focus. */
    public var isFocusWithin: Boolean = false
        internal set

    /** True while the mouse is over this node or a descendant (mouse mode [tessera.terminal.MouseMode.Motion]). */
    public var isHovered: Boolean = false
        internal set

    /** True while the left mouse button was pressed on this node and not yet released. */
    public var isPressed: Boolean = false
        internal set

    /** Width used when the modifier does not set one. */
    public open val defaultWidth: Dimension get() = Dimension.Auto

    /** Height used when the modifier does not set one. */
    public open val defaultHeight: Dimension get() = Dimension.Auto

    /** Whether the node accepts keyboard focus. */
    public open val focusable: Boolean get() = false

    /** Disabled nodes are skipped by focus and ignore input. */
    public open val enabled: Boolean get() = true

    /** Space taken by decorations such as borders, between padding and content. */
    public open val chromeInsets: Insets get() = Insets.Zero

    /** Area that children are clipped to. */
    public open val childClip: Rect get() = contentBounds

    /** True for overlay layers, which are laid out by the runtime instead of the parent. */
    public open val isOverlay: Boolean get() = false

    /** Key hints this node offers while it (or a descendant) has focus. */
    public open fun hints(ctx: UiContext): List<KeyHint> = emptyList()

    /**
     * Size of the content (without padding and chrome) when at most [available] is offered.
     * The default stacks children on top of each other.
     */
    public open fun measureContent(available: Size, ctx: UiContext): Size {
        var w = 0
        var h = 0
        for (c in children) {
            if (c.isOverlay) continue
            val s = c.measure(available, ctx)
            w = maxOf(w, s.width)
            h = maxOf(h, s.height)
        }
        return Size(w, h)
    }

    /** Places children inside [content]. The default gives every child the whole area. */
    public open fun layoutChildren(content: Rect, ctx: UiContext) {
        for (c in children) if (!c.isOverlay) c.layout(content, ctx)
    }

    /** Draws the node itself (under its children). */
    public open fun render(canvas: Canvas, ctx: UiContext) {}

    /** Draws over the children (scrollbars, focus marks). */
    public open fun renderOver(canvas: Canvas, ctx: UiContext) {}

    /** Handles a key press; return true to stop it from reaching the parent. */
    public open fun onKey(event: KeyEvent, ctx: UiContext): Boolean = false

    /**
     * Handles a mouse event at absolute (event.x, event.y). Return true to consume it; consuming a press also
     * captures the pointer, so the drag and release go to this node.
     */
    public open fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = false

    /** Handles pasted text; return true to consume it. */
    public open fun onPaste(event: PasteEvent, ctx: UiContext): Boolean = false

    /** The width this node resolves to: [Modifier.width] or [defaultWidth]. */
    public val widthDimension: Dimension get() = modifier.width ?: defaultWidth
    public val heightDimension: Dimension get() = modifier.height ?: defaultHeight

    /** Padding plus chrome. */
    public val insets: Insets get() = modifier.padding + chromeInsets

    /** The size this node wants when at most [available] is offered, honoring the modifier. */
    public fun measure(available: Size, ctx: UiContext): Size {
        val ins = insets
        val aw = available.width.coerceAtLeast(0)
        val ah = available.height.coerceAtLeast(0)
        // A fixed size is clamped to the available space before measuring, so content (wrapped text) is
        // measured at the size it is laid out with.
        val fixedW = resolveFixed(widthDimension, aw)?.coerceAtMost(aw)
        val fixedH = resolveFixed(heightDimension, ah)?.coerceAtMost(ah)
        val needContent = fixedW == null || fixedH == null
        val content = if (needContent) {
            val cw = ((fixedW ?: aw).coerceAtMost(modifier.maxWidth) - ins.horizontal).coerceAtLeast(0)
            val ch = ((fixedH ?: ah).coerceAtMost(modifier.maxHeight) - ins.vertical).coerceAtLeast(0)
            measureContent(Size(cw, ch), ctx)
        } else {
            Size.Zero
        }
        val w = (fixedW ?: (content.width + ins.horizontal)).coerceIn(modifier.minWidth, modifier.maxWidth.coerceAtLeast(modifier.minWidth))
        val h = (fixedH ?: (content.height + ins.vertical)).coerceIn(modifier.minHeight, modifier.maxHeight.coerceAtLeast(modifier.minHeight))
        return Size(w.coerceAtMost(aw), h.coerceAtMost(ah))
    }

    private fun resolveFixed(d: Dimension, available: Int): Int? = when (d) {
        is Dimension.Fixed -> d.cells
        is Dimension.Percent -> available * d.percent / 100
        is Dimension.Fill -> available
        Dimension.Auto -> null
    }

    /** Assigns [bounds] and lays out the children. */
    public fun layout(bounds: Rect, ctx: UiContext) {
        this.bounds = bounds
        contentBounds = bounds.inset(insets)
        layoutChildren(contentBounds, ctx)
    }

    /** Converts an absolute mouse position to coordinates local to [bounds]. */
    public fun local(event: MouseEvent): tessera.core.Position = tessera.core.Position(event.x - bounds.x, event.y - bounds.y)

    /** Ancestors from the parent up to the root. */
    public fun ancestors(): Sequence<Node> = generateSequence(parent) { it.parent }

    /** This node and all descendants, depth first. */
    public fun descendants(): Sequence<Node> = sequence {
        yield(this@Node)
        for (c in childList) yieldAll(c.descendants())
    }
}
