package tessera.widgets

import tessera.core.Canvas
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.core.wrapToWidth
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Alignment
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.OverlayNode
import tessera.ui.Placement
import tessera.ui.ScreenCorner
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** A message shown by [toasts]; created with [ToastState.show]. */
public class Toast internal constructor(
    /** Identifies the toast for [ToastState.dismiss]. */
    public val id: Long,
    /** The text; it wraps to at most three lines. */
    public val message: String,
    /** Picks the icon and the border color. */
    public val intent: Intent,
    /** How long the toast stays after it first appears; 0 or less keeps it until dismissed. */
    public val durationMillis: Long,
) {
    /** UI time of the first frame that showed the toast, or null if it hasn't been shown yet. */
    public var shownAt: Long? = null
        internal set
}

/**
 * The queue of toast notifications. Hoist it with `remember { ToastState() }`, call [show] from event
 * handlers and render it with [toasts]. A toast's timeout starts when it first appears on screen.
 */
public class ToastState(
    /** At most this many toasts are on screen; older ones wait (or expire) until there is room. */
    public val maxVisible: Int = 4,
) {
    private val items = ArrayList<Toast>()
    private var nextId = 1L

    /** All queued toasts, oldest first. */
    public val toasts: List<Toast> get() = items.toList()

    /** True when there is nothing to show. */
    public val isEmpty: Boolean get() = items.isEmpty()

    /** Queues [message]; it disappears [durationMillis] after it is first shown. Returns the toast's id. */
    public fun show(message: String, intent: Intent = Intent.Info, durationMillis: Long = DEFAULT_TOAST_MILLIS): Long {
        val id = nextId++
        items.add(Toast(id, message, intent, durationMillis))
        return id
    }

    /** Removes the toast with [id] right away. */
    public fun dismiss(id: Long) {
        items.removeAll { it.id == id }
    }

    /** Removes every toast. */
    public fun clear() {
        items.clear()
    }

    /** The toasts on screen now, oldest first. */
    public fun visible(): List<Toast> = items.take(maxVisible.coerceAtLeast(0))

    /**
     * Drops toasts expired at [now] and starts the clock of newly visible ones. Returns the milliseconds
     * until the next expiry, or null when nothing is waiting to expire.
     */
    internal fun update(now: Long): Long? {
        items.removeAll { t -> t.durationMillis > 0 && t.shownAt.let { it != null && now >= it + t.durationMillis } }
        var next: Long? = null
        for (t in visible()) {
            if (t.shownAt == null) t.shownAt = now
            if (t.durationMillis > 0) {
                val left = t.shownAt!! + t.durationMillis - now
                next = next?.let { minOf(it, left) } ?: left
            }
        }
        return next
    }

    /** Defaults. */
    public companion object {
        /** Default display time: 4 seconds. */
        public const val DEFAULT_TOAST_MILLIS: Long = 4000
    }
}

/** One toast notification; see [toasts]. */
public class ToastNode(
    /** The toast this node shows. */
    public val toast: Toast,
    private val state: ToastState,
    /** Maximum width, including the border. */
    public val maxWidth: Int,
) : Node() {
    private fun lines(innerWidth: Int, ellipsis: String): List<String> {
        if (innerWidth <= 0) return emptyList()
        val wrapped = toast.message.wrapToWidth(innerWidth)
        if (wrapped.size <= MAX_LINES) return wrapped
        return wrapped.take(MAX_LINES - 1) + (wrapped[MAX_LINES - 1] + " " + wrapped[MAX_LINES]).truncateToWidth(innerWidth, ellipsis)
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val limit = minOf(maxWidth, available.width)
        val inner = limit - CHROME_WIDTH
        val ls = lines(inner, ctx.theme.glyphs.ellipsis)
        val w = (ls.maxOfOrNull { it.displayWidth() } ?: 0) + CHROME_WIDTH
        return Size(w.coerceAtMost(limit).coerceAtLeast(0), (ls.size.coerceAtLeast(1) + 2).coerceAtMost(available.height))
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val w = canvas.width
        if (w <= 0 || canvas.height <= 0) return
        val style = if (toast.intent == Intent.Neutral) t.border else t.intent(toast.intent)
        canvas.border(canvas.bounds, popupBorder(t), style)
        // The icon needs the cells between the border and its padding; skip it rather than cover the border.
        if (w >= 5 && canvas.height >= 3) canvas.put(2, 1, icon(t), style)
        val ls = lines(w - CHROME_WIDTH, t.glyphs.ellipsis)
        for ((i, l) in ls.withIndex()) {
            if (1 + i >= canvas.height - 1) break
            canvas.text(4, 1 + i, l.truncateToWidth(w - CHROME_WIDTH, t.glyphs.ellipsis), t.text)
        }
    }

    private fun icon(t: Theme): String = when (toast.intent) {
        Intent.Success -> t.glyphs.check
        Intent.Danger -> t.glyphs.cross
        Intent.Warning -> t.glyphs.diamond
        else -> t.glyphs.bullet
    }

    /** A click on the toast dismisses it. */
    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = handleClick(event) { state.dismiss(toast.id) }

    internal companion object {
        /** Border (2) + padding (2) + icon and its gap (2). */
        const val CHROME_WIDTH: Int = 6
        const val MAX_LINES: Int = 3
    }
}

/**
 * Shows the toasts of [state] as a stack of small bordered boxes in a screen [corner] (bottom-right by
 * default), the newest closest to the corner. Each one has an icon for its intent, disappears after its
 * timeout (measured with the UI clock) and can be dismissed with a click. Toasts never take focus.
 *
 * Call it once, anywhere in the tree; it adds nothing while the queue is empty.
 *
 * ```
 * val toasts = remember { ToastState() }
 * button("Save") { save(); toasts.show("Saved", Intent.Success) }
 * toasts(toasts)
 * ```
 */
public fun Ui.toasts(
    state: ToastState,
    corner: ScreenCorner = ScreenCorner.BottomRight,
    width: Int = DEFAULT_TOAST_WIDTH,
    margin: Int = 1,
): OverlayNode? {
    val wait = state.update(time)
    if (wait != null) requestFrame(wait)
    val visible = state.visible()
    if (visible.isEmpty()) return null
    val top = corner == ScreenCorner.TopLeft || corner == ScreenCorner.TopRight
    val right = corner == ScreenCorner.TopRight || corner == ScreenCorner.BottomRight
    return overlay(Placement.Corner(corner, margin), modal = false, dimBackground = false, onDismiss = null) {
        column(modifier = Modifier.wrapContent(), align = if (right) Alignment.End else Alignment.Start) {
            for (t in if (top) visible.asReversed() else visible) {
                add(ToastNode(t, state, width), Modifier.key("${parentNode.key}/toast${t.id}"))
            }
        }
    }
}

private const val DEFAULT_TOAST_WIDTH: Int = 40
