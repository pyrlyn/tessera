package tessera.terminal

import kotlin.time.TimeSource
import tessera.core.Buffer
import tessera.core.Canvas
import tessera.core.ColorDepth
import tessera.core.Line
import tessera.core.Position
import tessera.core.Rect
import tessera.core.Sgr
import tessera.core.Size
import tessera.core.Style

/**
 * Draws a live region at the bottom of the main screen instead of taking over the alternate screen, and
 * prints finished lines above it into the terminal's own scrollback, where the user scrolls, selects and
 * searches them like any shell output. Only the region is redrawn, diff-wise; what was printed above it is
 * never touched again.
 *
 * The terminal must be started without the alternate screen; the screen does not start or stop it:
 *
 * ```
 * terminal.start(TerminalOptions(alternateScreen = false))
 * val screen = InlineScreen(terminal, rows = 10)
 * screen.start()
 * try {
 *     while (!terminal.terminationRequested) {
 *         screen.draw(frameOf(screen.size), cursor)
 *         when (val event = screen.poll(100)) {
 *             is KeyEvent -> screen.insertAbove(listOf(Line("typed $event")))
 *             else -> {}
 *         }
 *     }
 * } finally {
 *     screen.stop()
 *     terminal.stop()
 * }
 * ```
 *
 * Read input through [poll], not the terminal's own: it answers the cursor position queries the screen sends,
 * and it turns the burst of resize events of a dragged window into one [ResizeEvent], delivered once the size
 * has stayed the same for [SETTLE_MS] and the region has been rebuilt for it. While a resize settles nothing
 * is drawn, and lines inserted meanwhile are held back until the rebuild, so neither a stale frame nor a line
 * reaches the scrollback twice.
 *
 * Lines above the region are inserted with scrolling regions (DECSTBM): one inserted block scrolls the rows
 * above the region once and is written into the rows that freed up, without repainting the region. While the
 * region is not yet at the bottom of the screen it moves down instead. A terminal without
 * [Capabilities.scrollUpSavesLines] gets a line feed per inserted row in place of that one scroll.
 *
 * @param rows the height of the live region for a terminal size; it is clamped to the screen.
 * @param clock milliseconds on a monotonic clock; injectable for tests.
 */
public class InlineScreen(
    private val terminal: Terminal,
    private val rows: (Size) -> Int,
    private val clock: () -> Long = monotonicClock(),
    private val depth: ColorDepth = terminal.capabilities.colorDepth,
    private val synchronizedOutput: Boolean = terminal.capabilities.synchronizedOutput,
) {
    /** A live region of a fixed number of [rows]. */
    public constructor(terminal: Terminal, rows: Int) : this(terminal, { rows })

    private val renderer = FrameRenderer(depth, synchronizedOutput, clearScreen = false)
    private val backlog = ArrayDeque<Event>()
    private val held = ArrayList<Pair<Buffer, Hyperlinks?>>()
    private var screen = Size.Zero
    private var top = 0
    private var height = 0
    private var cursor: Position? = null
    private var started = false
    private var settleSize: Size? = null
    private var settleSince = 0L
    private var cursorDeadline: Long? = null

    /** Where the live region is on the screen. */
    public val area: Rect get() = Rect(0, top, screen.width, height)

    /** The size of the frames [draw] takes: the terminal's width and the region's height. */
    public val size: Size get() = Size(screen.width, height)

    /** True while a resize settles: [draw] draws nothing and [insertAbove] holds its lines back. */
    public val settling: Boolean get() = settleSize != null || cursorDeadline != null

    /**
     * Reserves the live region. It starts on the cursor's row, which the screen asks the terminal for and
     * waits up to [timeoutMillis] to hear; when the rows below the cursor are too few, the screen scrolls up to
     * make room. A terminal that does not answer gets the region at the bottom of the screen. Input that
     * arrives meanwhile is kept for [poll].
     */
    public fun start(timeoutMillis: Int = CURSOR_QUERY_TIMEOUT_MS) {
        if (started) return
        started = true
        screen = terminal.size()
        terminal.write(CURSOR_QUERY)
        terminal.flush()
        place(awaitCursorRow(timeoutMillis) ?: (screen.height - 1))
        terminal.flush()
    }

    /**
     * Draws [frame] (of [size]) into the region, writing only what changed since the last frame, and places
     * the terminal cursor at [cursor] (frame coordinates) or hides it. [links] marks OSC 8 hyperlinks.
     */
    public fun draw(frame: Buffer, cursor: Position? = null, links: Hyperlinks? = null) {
        if (!started || settling) return
        terminal.write(renderer.render(frame, cursor, top, links))
        val shown = cursor?.takeIf { it.x in 0 until frame.width && it.y in 0 until frame.height }
        this.cursor = shown
        // A hidden cursor stays wherever the diff ended; parking it on the region's first row keeps it inside
        // the region, which is where a resize looks for it.
        if (shown == null) terminal.write(moveTo(top, 0))
        terminal.flush()
    }

    /**
     * Prints the rows of [lines] above the live region, into the terminal's scrollback. Trailing blank cells
     * of a row are not written, so a copied line has no trailing spaces. While a resize settles the lines are
     * held and printed after the rebuild.
     */
    public fun insertAbove(lines: Buffer, links: Hyperlinks? = null) {
        if (!started || lines.height == 0) return
        if (settling) {
            held += lines.copyOf() to links
            return
        }
        writeAbove(lines, links)
        terminal.flush()
    }

    /** Prints [lines] above the live region; a line wider than the terminal is cut, so wrap them first. */
    public fun insertAbove(lines: List<Line>) {
        if (lines.isEmpty()) return
        val buffer = Buffer(screen.width, lines.size)
        val canvas = Canvas(buffer, Rect(0, 0, buffer.width, buffer.height))
        lines.forEachIndexed { y, line -> canvas.line(0, y, line) }
        insertAbove(buffer)
    }

    /**
     * The next input event, like [Terminal.poll]: the input that arrived while the screen waited for the
     * terminal comes first. A resize arrives once, as the region's new size, after it settled and the region
     * was rebuilt; redraw then. While a resize settles this may return null before [timeoutMillis].
     */
    public fun poll(timeoutMillis: Int): Event? {
        backlog.removeFirstOrNull()?.let { return it }
        advance()?.let { return it }
        val event = terminal.poll(waitFor(timeoutMillis))
        return when {
            event is ResizeEvent -> {
                settleSize = terminal.size()
                settleSince = clock()
                null
            }
            cursorDeadline != null && event is CursorPositionEvent -> rebuild(event.y)
            // CSI 1;m R: a report for row 1 that reads like F3 with a modifier.
            cursorDeadline != null && event is KeyEvent && event.code == KeyCode.F3 -> rebuild(0)
            event is CursorPositionEvent -> null
            event == null -> advance()
            else -> event
        }
    }

    /**
     * Clears the live region and leaves the cursor on its first row, so the shell continues right below the
     * printed lines. Lines still held back by a resize are printed first.
     */
    public fun stop() {
        if (!started) return
        if (settling) rebuild(null)
        started = false
        terminal.write(moveTo(top, 0) + Sgr.RESET + CLEAR_BELOW)
        terminal.flush()
    }

    private fun awaitCursorRow(timeoutMillis: Int): Int? {
        val deadline = clock() + timeoutMillis
        while (!terminal.terminationRequested) {
            val left = (deadline - clock()).coerceAtLeast(0).toInt()
            when (val event = terminal.poll(left) ?: return null) {
                is CursorPositionEvent -> return event.y
                is KeyEvent -> if (event.code == KeyCode.F3) return 0 else backlog += event
                else -> backlog += event
            }
        }
        return null
    }

    /** Puts the region's first row on screen row [row], scrolling the screen up when the region does not fit. */
    private fun place(row: Int) {
        height = rows(screen).coerceIn(1, screen.height.coerceAtLeast(1))
        val overflow = row + height - screen.height
        top = if (overflow > 0) {
            terminal.write(moveTo(screen.height - 1, 0) + "\n".repeat(overflow))
            screen.height - height
        } else {
            row.coerceAtLeast(0)
        }
        terminal.write(moveTo(top, 0) + Sgr.RESET + CLEAR_BELOW)
        renderer.invalidate()
        cursor = null
    }

    /** Moves a settling resize on: a size that held still long enough asks where the cursor went. */
    private fun advance(): Event? {
        if (settleSize != null) {
            val now = terminal.size()
            if (now != settleSize) {
                settleSize = now
                settleSince = clock()
            } else if (clock() - settleSince >= SETTLE_MS) {
                settleSize = null
                cursorDeadline = clock() + CURSOR_QUERY_TIMEOUT_MS
                terminal.write(CURSOR_QUERY)
                terminal.flush()
            }
        }
        val deadline = cursorDeadline ?: return null
        return if (clock() >= deadline) rebuild(null) else null
    }

    private fun waitFor(timeoutMillis: Int): Int {
        val due = settleSize?.let { settleSince + SETTLE_MS } ?: cursorDeadline ?: return timeoutMillis
        val left = (due - clock()).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        return if (timeoutMillis < 0) left else minOf(timeoutMillis, left)
    }

    /**
     * Rebuilds the region after a resize. The terminal moved the cursor along with its line, so the old region
     * starts that many rows above the reported [cursorRow]; it is cleared from there down, so its stale frame
     * neither stays on screen nor scrolls into the scrollback, and the lines above it stay as they are.
     */
    private fun rebuild(cursorRow: Int?): Event {
        settleSize = null
        cursorDeadline = null
        val inRegion = cursor?.y ?: 0
        screen = terminal.size()
        val row = cursorRow ?: (top + inRegion).coerceAtMost(screen.height - 1)
        place((row - inRegion).coerceAtLeast(0))
        held.forEach { (lines, links) -> writeAbove(lines, links) }
        held.clear()
        terminal.flush()
        return ResizeEvent(screen.width, height)
    }

    private fun writeAbove(lines: Buffer, links: Hyperlinks?) {
        val out = StringBuilder()
        if (synchronizedOutput) out.append(SYNC_BEGIN)
        // Rows a scroll frees take the current background, so the pen is reset before any scroll.
        out.append(Sgr.RESET)
        var next = 0
        val below = screen.height - (top + height)
        if (below > 0) {
            // The region is not at the bottom yet: move it down and write into the rows it left.
            val n = minOf(lines.height, below)
            out.append(margins(top, screen.height)).append("\u001b[").append(n).append('T').append(RESET_MARGINS)
            for (k in 0 until n) writeRow(out, lines, k, top + k, links)
            top += n
            next = n
        }
        while (next < lines.height) {
            next += if (top == 0) writeOverFullScreen(out, lines, next, links) else scrollAbove(out, lines, next, links)
        }
        out.append(cursor?.let { moveTo(top + it.y, it.x) } ?: moveTo(top, 0))
        if (synchronizedOutput) out.append(SYNC_END)
        terminal.write(out.toString())
    }

    /** Scrolls the rows above the region up once and writes the next rows of [lines] into the freed rows. */
    private fun scrollAbove(out: StringBuilder, lines: Buffer, from: Int, links: Hyperlinks?): Int {
        val n = minOf(lines.height - from, top)
        out.append(margins(0, top))
        if (terminal.capabilities.scrollUpSavesLines) {
            out.append("\u001b[").append(n).append('S')
        } else {
            out.append(moveTo(top - 1, 0)).append("\n".repeat(n))
        }
        out.append(RESET_MARGINS)
        for (k in 0 until n) writeRow(out, lines, from + k, top - n + k, links)
        return n
    }

    /**
     * The region fills the screen, so there is no row above it to scroll: the lines are written over the
     * region's top and the whole screen scrolls them into the scrollback; the next [draw] repaints the region.
     */
    private fun writeOverFullScreen(out: StringBuilder, lines: Buffer, from: Int, links: Hyperlinks?): Int {
        val n = minOf(lines.height - from, height)
        for (k in 0 until n) writeRow(out, lines, from + k, k, links)
        out.append(moveTo(screen.height - 1, 0)).append("\n".repeat(n))
        renderer.invalidate()
        return n
    }

    private fun writeRow(out: StringBuilder, lines: Buffer, y: Int, screenRow: Int, links: Hyperlinks?) {
        out.append(moveTo(screenRow, 0)).append(CLEAR_LINE)
        val linkAt = { x: Int -> links?.at(x, y) }
        var end = lines.width
        while (end > 0 && lines.symbol(end - 1, y).let { it == " " || it == Buffer.CONTINUATION } &&
            lines.style(end - 1, y) == Style.Default && linkAt(end - 1) == null
        ) {
            end--
        }
        var style: Style? = null
        var link: String? = null
        for (x in 0 until end) {
            val symbol = lines.symbol(x, y)
            if (symbol == Buffer.CONTINUATION) continue
            val st = lines.style(x, y)
            if (st != style) {
                out.append(Sgr.sequence(st, depth))
                style = st
            }
            val target = linkAt(x)
            if (target != link) {
                out.append(FrameRenderer.osc8(target))
                link = target
            }
            out.append(symbol)
        }
        if (link != null) out.append(FrameRenderer.osc8(null))
        if (style != null) out.append(Sgr.RESET)
    }

    public companion object {
        /** How long a size must hold still before the region is rebuilt for it. */
        public const val SETTLE_MS: Long = 16

        /** How long the screen waits for the terminal to report the cursor position. */
        public const val CURSOR_QUERY_TIMEOUT_MS: Int = 100

        private const val CURSOR_QUERY = "\u001b[6n"
        private const val CLEAR_BELOW = "\u001b[J"
        private const val CLEAR_LINE = "\u001b[2K"
        private const val RESET_MARGINS = "\u001b[r"
        private const val SYNC_BEGIN = "\u001b[?2026h"
        private const val SYNC_END = "\u001b[?2026l"

        private fun moveTo(row: Int, column: Int): String = "\u001b[${row + 1};${column + 1}H"

        /** DECSTBM for the screen rows [from] until [until]. */
        private fun margins(from: Int, until: Int): String = "\u001b[${from + 1};${until}r"

        private fun monotonicClock(): () -> Long {
            val start = TimeSource.Monotonic.markNow()
            return { start.elapsedNow().inWholeMilliseconds }
        }
    }
}
