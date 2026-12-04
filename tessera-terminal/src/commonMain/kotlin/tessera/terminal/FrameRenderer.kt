package tessera.terminal

import tessera.core.Buffer
import tessera.core.ColorDepth
import tessera.core.Position
import tessera.core.Sgr
import tessera.core.Style

/**
 * The link target of each cell, for OSC 8 hyperlinks. Cells cannot carry escape sequences, so a program that
 * links text tells the renderer where the links are; `null` means no link. Targets are written without their
 * control characters.
 */
public fun interface Hyperlinks {
    public fun at(x: Int, y: Int): String?
}

/**
 * Turns frames into terminal output. Each [render] compares the new frame with the previous one and emits
 * only the cells that changed, using absolute cursor moves and complete SGR sequences, so the result is
 * correct no matter what the terminal did in between.
 *
 * With [clearScreen] (the default) a full repaint starts by clearing the screen. [InlineScreen] turns it off:
 * its frame covers only a region of the screen, and a full repaint writes every cell of that region anyway.
 */
public class FrameRenderer(
    private val depth: ColorDepth,
    private val synchronizedOutput: Boolean = true,
    private val clearScreen: Boolean = true,
) {
    private var previous: Buffer? = null
    private var previousLinks: Array<String?> = emptyArray()
    private var previousOrigin = 0
    private var cursorVisible: Boolean? = null

    /** Forgets the previous frame, so the next [render] repaints everything (after a resize or resume). */
    public fun invalidate() {
        previous = null
        cursorVisible = null
    }

    /**
     * Returns the output that turns the previous frame into [frame] and places the cursor. [originRow] is the
     * screen row the frame's first row is drawn at (0 for a full-screen frame); [links] marks OSC 8 hyperlinks.
     */
    public fun render(
        frame: Buffer,
        cursor: Position? = null,
        originRow: Int = 0,
        links: Hyperlinks? = null,
    ): String {
        val prev = previous?.takeIf { it.width == frame.width && it.height == frame.height && previousOrigin == originRow }
        val linkAt = Array(frame.width * frame.height) { i -> links?.at(i % frame.width, i / frame.width) }
        val out = StringBuilder()
        if (synchronizedOutput) out.append("\u001b[?2026h")
        if (prev == null && clearScreen) out.append("\u001b[0m\u001b[2J")
        var style: Style? = null
        var link: String? = null
        var cx = -1
        var cy = -1
        for (y in 0 until frame.height) {
            for (x in 0 until frame.width) {
                val sym = frame.symbol(x, y)
                if (sym == Buffer.CONTINUATION) continue
                val wide = x + 1 < frame.width && frame.symbol(x + 1, y) == Buffer.CONTINUATION
                if (prev != null && !differs(prev, frame, linkAt, x, y) &&
                    !(wide && differs(prev, frame, linkAt, x + 1, y))
                ) {
                    continue
                }
                if (cx != x || cy != y) {
                    out.append("\u001b[").append(originRow + y + 1).append(';').append(x + 1).append('H')
                }
                val st = frame.style(x, y)
                if (st != style) {
                    out.append(Sgr.sequence(st, depth))
                    style = st
                }
                val target = linkAt[y * frame.width + x]
                if (target != link) {
                    out.append(osc8(target))
                    link = target
                }
                out.append(sym)
                cx = x + if (wide) 2 else 1
                cy = y
                // Some terminals wrap after the last column; force an explicit move next time.
                if (cx >= frame.width) cx = -1
            }
        }
        if (link != null) out.append(osc8(null))
        if (style != null) out.append(Sgr.RESET)
        if (cursor != null && cursor.x in 0 until frame.width && cursor.y in 0 until frame.height) {
            out.append("\u001b[").append(originRow + cursor.y + 1).append(';').append(cursor.x + 1).append('H')
            if (cursorVisible != true) out.append("\u001b[?25h")
            cursorVisible = true
        } else if (cursorVisible != false) {
            out.append("\u001b[?25l")
            cursorVisible = false
        }
        if (synchronizedOutput) out.append("\u001b[?2026l")
        previous = frame.copyOf()
        previousLinks = linkAt
        previousOrigin = originRow
        return out.toString()
    }

    private fun differs(a: Buffer, b: Buffer, links: Array<String?>, x: Int, y: Int): Boolean {
        val i = y * b.width + x
        return a.symbol(x, y) != b.symbol(x, y) || a.style(x, y) != b.style(x, y) ||
            previousLinks.getOrNull(i) != links[i]
    }

    public companion object {
        /**
         * The OSC 8 sequence that starts a link to [target], or ends the current one when [target] is null.
         * Control characters are dropped from the target: one left in would end the sequence early and turn
         * the rest into terminal input.
         */
        public fun osc8(target: String?): String {
            val clean = target?.filterNot { it.code < 0x20 || it.code in 0x7f..0x9f }.orEmpty()
            return "\u001b]8;;$clean\u001b\\"
        }
    }
}
