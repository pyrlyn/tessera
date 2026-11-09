package tessera.ui

import kotlin.reflect.KProperty

/**
 * A value that survives between frames. Create it inside `remember { mutableStateOf(…) }` or keep it in
 * your own model; the UI is rebuilt after every event and timer, so a plain holder is enough.
 */
public class MutableState<T>(public var value: T) {
    override fun toString(): String = "MutableState($value)"
}

// Extension operators (not members) so that `var x by remember { mutableStateOf(0) }` infers its type.
public operator fun <T> MutableState<T>.getValue(thisRef: Any?, property: KProperty<*>): T = value

public operator fun <T> MutableState<T>.setValue(thisRef: Any?, property: KProperty<*>, value: T) {
    this.value = value
}

public fun <T> mutableStateOf(value: T): MutableState<T> = MutableState(value)

/**
 * Scroll position of a [Ui.scroll] area. Hoist it to scroll programmatically or to keep the position when
 * the area is rebuilt.
 */
public class ScrollState(
    offset: Int = 0,
    /** Keeps the view at the bottom while new content arrives (logs, chats), until the user scrolls up. */
    public var stickToBottom: Boolean = false,
) {
    /** First visible row of the content. */
    public var offset: Int = offset
        internal set

    /** Height of the content, known after layout. */
    public var contentHeight: Int = 0
        internal set

    /** Height of the visible area, known after layout. */
    public var viewportHeight: Int = 0
        internal set

    public val maxOffset: Int get() = (contentHeight - viewportHeight).coerceAtLeast(0)
    public val atBottom: Boolean get() = offset >= maxOffset

    private var pending: Int? = null
    private var pendingToEnd = false

    public fun scrollTo(row: Int) {
        pending = row
        pendingToEnd = false
    }

    public fun scrollBy(rows: Int) {
        pending = (pending ?: offset) + rows
        pendingToEnd = false
    }

    public fun scrollToTop(): Unit = scrollTo(0)

    public fun scrollToBottom() {
        pendingToEnd = true
        pending = null
    }

    /** Makes rows `top until bottom` of the content visible, scrolling as little as possible. */
    public fun reveal(top: Int, bottom: Int) {
        val target = pending ?: offset
        pending = when {
            top < target -> top
            bottom > target + viewportHeight -> bottom - viewportHeight
            else -> return
        }
    }

    /** Applies pending requests for a new layout. Called by the scroll node. */
    internal fun update(content: Int, viewport: Int) {
        val wasAtBottom = contentHeight == 0 || offset >= (contentHeight - viewportHeight).coerceAtLeast(0)
        contentHeight = content
        viewportHeight = viewport
        val max = maxOffset
        offset = when {
            pendingToEnd -> max
            pending != null -> pending!!
            stickToBottom && wasAtBottom -> max
            else -> offset
        }.coerceIn(0, max)
        pending = null
        pendingToEnd = false
    }
}
