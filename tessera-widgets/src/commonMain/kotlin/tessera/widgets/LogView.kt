package tessera.widgets

import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Dimension
import tessera.ui.Intent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.TextNode
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** Severity of a log entry; shown as a short colored tag in a [logView]. */
public enum class LogLevel(
    /** The three-cell tag drawn before the message. */
    public val tag: String,
) {
    Debug("DBG"),
    Info("INF"),
    Ok(" OK"),
    Warn("WRN"),
    Error("ERR"),
    ;

    /** The theme intent the tag is drawn with. */
    public val intent: Intent
        get() = when (this) {
            Debug -> Intent.Neutral
            Info -> Intent.Info
            Ok -> Intent.Success
            Warn -> Intent.Warning
            Error -> Intent.Danger
        }
}

/** One line of a [LogState]: an optional [level] and the styled text. */
public class LogEntry(
    /** The severity tag, or null for a plain line. */
    public val level: LogLevel?,
    /** The message text. */
    public val line: Line,
) {
    // Wrapped rows for the width they were computed for.
    internal var cacheWidth: Int = -1
    internal var cache: List<Line> = emptyList()

    // Rows this entry took in the last layout (0 if it was not laid out yet).
    internal var laidOutRows: Int = 0

    override fun toString(): String = (level?.let { "${it.tag} " } ?: "") + line.plainText
}

/**
 * The lines of a [logView], at most [maxLines] (the oldest are dropped), and its scroll position.
 *
 * The view sticks to the bottom while it is there: new lines scroll into view. Scrolling up stops that and
 * counts [unseen] lines; scrolling back down to the bottom resumes it.
 *
 * ```
 * val log = remember { LogState(maxLines = 500) }
 * log.append(LogLevel.Info, "Server started on :8080")
 * log.append(Line("plain line"))
 * ```
 */
public class LogState(
    /** The most entries kept; older ones are dropped. */
    public val maxLines: Int = 1000,
) {
    init {
        require(maxLines > 0) { "maxLines must be positive" }
    }

    private val buffer = ArrayDeque<LogEntry>()

    /** The entries, oldest first. */
    public val entries: List<LogEntry> get() = buffer

    /** Number of entries. */
    public val size: Int get() = buffer.size

    /** True while the view follows new lines (it is at the bottom). */
    public var following: Boolean = true
        private set

    /** Entries appended while the view was not following. */
    public var unseen: Int = 0
        private set

    /** First visible row (after wrapping), as of the last frame. */
    public var offset: Int = 0
        private set

    /** Total rows after wrapping, as of the last frame. */
    public var totalRows: Int = 0
        private set

    /** Visible rows, as of the last frame. */
    public var viewportHeight: Int = 0
        private set

    /** The largest useful [offset]. */
    public val maxOffset: Int get() = (totalRows - viewportHeight).coerceAtLeast(0)

    private var droppedRows = 0
    private var scrolled = false
    internal var draggingScrollbar: Boolean = false

    /** Appends a line without a level. */
    public fun append(line: Line) {
        add(LogEntry(null, line))
    }

    /** Appends a line with a [level] tag. */
    public fun append(level: LogLevel, line: Line) {
        add(LogEntry(level, line))
    }

    /** Appends [message] without a level; each `\n` starts a new entry. */
    public fun append(message: String) {
        for (part in message.split('\n')) add(LogEntry(null, Line(clean(part))))
    }

    /** Appends [message] with a [level] tag; each `\n` starts a new entry. */
    public fun append(level: LogLevel, message: String) {
        for (part in message.split('\n')) add(LogEntry(level, Line(clean(part))))
    }

    private fun clean(text: String): String = text.replace("\t", "    ").trimEnd('\r')

    private fun add(entry: LogEntry) {
        buffer.addLast(entry)
        if (!following) unseen++
        while (buffer.size > maxLines) {
            val dropped = buffer.removeFirst()
            // Only rows that were laid out count towards the offset.
            droppedRows += dropped.laidOutRows
        }
    }

    /** Removes every entry and follows new lines again. */
    public fun clear() {
        buffer.clear()
        offset = 0
        unseen = 0
        droppedRows = 0
        following = true
    }

    /** Makes [row] the first visible row. Reaching the bottom resumes following. */
    public fun scrollTo(row: Int) {
        offset = row.coerceIn(0, maxOffset)
        following = false
        scrolled = true
    }

    /** Scrolls by [rows] (negative: up). */
    public fun scrollBy(rows: Int) {
        scrollTo(offset + rows)
    }

    /** Scrolls to the oldest line. */
    public fun scrollToTop() {
        scrollTo(0)
    }

    /** Scrolls to the newest line and follows new lines. */
    public fun scrollToBottom() {
        following = true
        unseen = 0
    }

    internal fun rows(entry: LogEntry, width: Int, wrap: Boolean): List<Line> {
        if (!wrap) return listOf(entry.line)
        if (entry.cacheWidth != width) {
            val room = width - if (entry.level != null) TAG_WIDTH else 0
            entry.cache = if (room <= 0) listOf(entry.line) else TextNode.wrapLine(entry.line, room).ifEmpty { listOf(Line.Empty) }
            entry.cacheWidth = width
        }
        return entry.cache
    }

    internal fun sync(width: Int, viewport: Int, wrap: Boolean) {
        viewportHeight = viewport.coerceAtLeast(0)
        var total = 0
        for (e in buffer) {
            val n = rows(e, width, wrap).size
            e.laidOutRows = n
            total += n
        }
        totalRows = total
        offset -= droppedRows
        droppedRows = 0
        if (following) {
            offset = maxOffset
        } else {
            offset = offset.coerceIn(0, maxOffset)
            if (scrolled && offset >= maxOffset) scrollToBottom()
        }
        scrolled = false
    }

    internal companion object {
        /** Cells taken by a level tag and the space after it. */
        const val TAG_WIDTH: Int = 4
    }
}

/** A scrolling, wrapping log; see [logView]. */
public class LogViewNode(
    /** The lines and scroll position; kept by the caller across frames. */
    public val state: LogState,
    /** Whether long lines wrap (true) or are cut with an ellipsis (false). */
    public val wrap: Boolean,
    /** Shown in the muted style when the log is empty. */
    public val emptyText: String,
    /** Whether a scrollbar column is kept on the right (turn off inside boxes that already frame the log). */
    public val scrollbar: Boolean = true,
) : Node() {
    override val focusable: Boolean get() = true
    override val defaultWidth: Dimension get() = Dimension.Fill()
    override val defaultHeight: Dimension get() = Dimension.Fill()

    private var barVisible = false
    private var textWidth = 0

    /** Where the "new lines" indicator is, relative to the content, or null when it is hidden. */
    private var indicator: Rect? = null

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(available.width, state.size.coerceAtLeast(1).coerceAtMost(available.height))

    override fun layoutChildren(content: Rect, ctx: UiContext) {
        // The last column is kept for the scrollbar, so lines wrap the same way whether it shows or not.
        textWidth = if (scrollbar && content.width >= 2) content.width - 1 else content.width
        state.sync(textWidth, content.height, wrap)
        barVisible = scrollbar && state.totalRows > content.height && content.height > 0 && content.width >= 2
        indicator = if (!state.following && state.unseen > 0 && content.height > 0) {
            val w = indicatorText(ctx.theme).displayWidth().coerceAtMost(textWidth)
            Rect(((textWidth - w) / 2).coerceAtLeast(0), content.height - 1, w, 1)
        } else {
            null
        }
    }

    private fun indicatorText(theme: Theme): String {
        val n = state.unseen
        return " $n new line${if (n == 1) "" else "s"} ${theme.glyphs.arrowDown} "
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.isEmpty) return
        val c = canvas.sub(cb.x - bounds.x, cb.y - bounds.y, cb.width, cb.height)
        val t = ctx.theme
        if (state.size == 0) {
            CollectionRows.drawEmpty(c, 0, 0, cb.width, emptyText, t)
            return
        }
        val entries = state.entries
        // Find the entry and wrapped row at the top of the view.
        var skip = state.offset
        var index = 0
        while (index < entries.size) {
            val n = state.rows(entries[index], textWidth, wrap).size
            if (skip < n) break
            skip -= n
            index++
        }
        var y = 0
        while (y < cb.height && index < entries.size) {
            val entry = entries[index]
            val rows = state.rows(entry, textWidth, wrap)
            for (k in skip until rows.size) {
                if (y >= cb.height) break
                drawRow(c, y, entry, k == 0, rows[k], t)
                y++
            }
            skip = 0
            index++
        }
        if (barVisible) {
            CollectionRows.drawScrollbar(c, cb.width - 1, 0, cb.height, state.offset, state.totalRows, cb.height, isFocused, t)
        }
        indicator?.let { c.text(it.x, it.y, indicatorText(t), t.onAccent, it.width) }
    }

    private fun drawRow(c: Canvas, y: Int, entry: LogEntry, first: Boolean, line: Line, t: Theme) {
        val level = entry.level
        var x = 0
        if (level != null) {
            if (first) {
                val tagStyle = if (level == LogLevel.Debug) t.muted else t.intent(level.intent) + Style.Bold
                c.text(0, y, level.tag, tagStyle, textWidth)
            }
            x = LogState.TAG_WIDTH
        }
        val room = textWidth - x
        if (room <= 0) return
        val base = if (level == LogLevel.Debug) t.muted else t.text
        c.line(x, y, line.truncate(room, t.glyphs.ellipsis), base, room)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.ctrl || event.alt) return false
        val page = (state.viewportHeight - 1).coerceAtLeast(1)
        when {
            event.code == KeyCode.Up || CollectionRows.isChar(event, "k") -> state.scrollBy(-1)
            event.code == KeyCode.Down || CollectionRows.isChar(event, "j") -> state.scrollBy(1)
            event.code == KeyCode.PageUp -> state.scrollBy(-page)
            event.code == KeyCode.PageDown -> state.scrollBy(page)
            event.code == KeyCode.Home || CollectionRows.isChar(event, "g") -> state.scrollToTop()
            event.code == KeyCode.End || CollectionRows.isChar(event, "G") -> state.scrollToBottom()
            else -> return false
        }
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        val cb = contentBounds
        when (event.action) {
            MouseAction.ScrollUp -> {
                state.scrollBy(-CollectionRows.WHEEL_STEP)
                return true
            }
            MouseAction.ScrollDown -> {
                state.scrollBy(CollectionRows.WHEEL_STEP)
                return true
            }
            MouseAction.Drag -> {
                if (state.draggingScrollbar) {
                    state.scrollTo(CollectionRows.scrollbarOffset(event.y - cb.y, cb.height, state.totalRows, cb.height))
                }
                return true
            }
            MouseAction.Release -> {
                state.draggingScrollbar = false
                return true
            }
            MouseAction.Press -> if (event.button != MouseButton.Left) return false
            else -> return false
        }
        val lx = event.x - cb.x
        val ly = event.y - cb.y
        if (indicator?.contains(lx, ly) == true) {
            state.scrollToBottom()
            return true
        }
        if (barVisible && lx == cb.width - 1 && ly in 0 until cb.height) {
            state.draggingScrollbar = true
            state.scrollTo(CollectionRows.scrollbarOffset(ly, cb.height, state.totalRows, cb.height))
        }
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return buildList {
            add(KeyHint("${g.arrowUp}${g.arrowDown}", "scroll"))
            if (!state.following) add(KeyHint("End", "follow"))
        }
    }
}

/**
 * A log: lines from [state] with level tags (`ERR`, `WRN`, …) in the theme's intent colors. It fills the
 * available space by default, wraps long lines (or cuts them with an ellipsis when [wrap] is false) and
 * sticks to the bottom while new lines arrive. When scrolled up, a "N new lines" marker appears at the
 * bottom; clicking it, pressing End or scrolling back down follows new lines again.
 *
 * Keys (while focused): Up/Down or k/j, PageUp/PageDown, Home/End or g/G. The wheel scrolls.
 *
 * ```
 * val log = remember { LogState() }
 * every(1000) { log.append(LogLevel.Info, "tick") }
 * box("Log", Modifier.fill()) { logView(log) }
 * ```
 */
public fun Ui.logView(
    state: LogState,
    modifier: Modifier = Modifier,
    wrap: Boolean = true,
    emptyText: String = "No messages",
    scrollbar: Boolean = true,
): LogViewNode = add(LogViewNode(state, wrap, emptyText, scrollbar), modifier)
