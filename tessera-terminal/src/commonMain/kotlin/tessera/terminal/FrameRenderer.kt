package tessera.terminal

import tessera.core.Buffer
import tessera.core.ColorDepth
import tessera.core.Position
import tessera.core.Sgr
import tessera.core.Style

/**
 * Turns frames into terminal output. Each [render] compares the new frame with the previous one and emits
 * only the cells that changed, using absolute cursor moves and complete SGR sequences, so the result is
 * correct no matter what the terminal did in between.
 */
public class FrameRenderer(
    private val depth: ColorDepth,
    private val synchronizedOutput: Boolean = true,
) {
    private var previous: Buffer? = null
    private var cursorVisible: Boolean? = null

    /** Forgets the previous frame, so the next [render] repaints everything (after a resize or resume). */
    public fun invalidate() {
        previous = null
        cursorVisible = null
    }

    /** Returns the output that turns the previous frame into [frame] and places the cursor. */
    public fun render(frame: Buffer, cursor: Position? = null): String {
        val prev = previous?.takeIf { it.width == frame.width && it.height == frame.height }
        val out = StringBuilder()
        if (synchronizedOutput) out.append("\u001b[?2026h")
        if (prev == null) out.append("\u001b[0m\u001b[2J")
        var style: Style? = null
        var cx = -1
        var cy = -1
        for (y in 0 until frame.height) {
            for (x in 0 until frame.width) {
                val sym = frame.symbol(x, y)
                if (sym == Buffer.CONTINUATION) continue
                val wide = x + 1 < frame.width && frame.symbol(x + 1, y) == Buffer.CONTINUATION
                if (prev != null && !differs(prev, frame, x, y) && !(wide && differs(prev, frame, x + 1, y))) continue
                if (cx != x || cy != y) {
                    out.append("\u001b[").append(y + 1).append(';').append(x + 1).append('H')
                }
                val st = frame.style(x, y)
                if (st != style) {
                    out.append(Sgr.sequence(st, depth))
                    style = st
                }
                out.append(sym)
                cx = x + if (wide) 2 else 1
                cy = y
                // Some terminals wrap after the last column; force an explicit move next time.
                if (cx >= frame.width) cx = -1
            }
        }
        if (style != null) out.append(Sgr.RESET)
        if (cursor != null && cursor.x in 0 until frame.width && cursor.y in 0 until frame.height) {
            out.append("\u001b[").append(cursor.y + 1).append(';').append(cursor.x + 1).append('H')
            if (cursorVisible != true) out.append("\u001b[?25h")
            cursorVisible = true
        } else if (cursorVisible != false) {
            out.append("\u001b[?25l")
            cursorVisible = false
        }
        if (synchronizedOutput) out.append("\u001b[?2026l")
        previous = frame.copyOf()
        return out.toString()
    }

    private fun differs(a: Buffer, b: Buffer, x: Int, y: Int): Boolean =
        a.symbol(x, y) != b.symbol(x, y) || a.style(x, y) != b.style(x, y)
}
