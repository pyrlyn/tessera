package tessera.terminal

/**
 * A small model of a terminal screen for tests: it interprets the output of a [HeadlessTerminal] (cursor moves,
 * erases, scrolling regions, line feeds) and keeps the lines that scroll off the top of the screen, the way
 * xterm does when the scrolling region starts at the first row. Every character takes one cell; colors, modes
 * and OSC strings are ignored. With [scrollUpSavesLines] off, SU drops the rows it scrolls off the screen, the way
 * the Windows console does; line feeds still save them.
 */
class ScreenModel(var width: Int, var height: Int, private val scrollUpSavesLines: Boolean = true) {
    val scrollback = ArrayList<String>()
    private var rows = ArrayList(List(height) { blank() })
    var cursorX = 0
        private set
    var cursorY = 0
        private set
    private var marginTop = 0
    private var marginBottom = height - 1

    /** How many times a scroll command (SU, SD) or a line feed at the bottom margin scrolled. */
    var scrolls = 0
        private set

    /** The screen, rows with trailing spaces trimmed. */
    val lines: List<String> get() = rows.map { it.concatToString().trimEnd() }

    /** The text of the scrollback then the screen, without empty rows. */
    val transcript: List<String> get() = (scrollback + lines).filter { it.isNotEmpty() }

    private fun blank() = CharArray(width) { ' ' }

    fun feed(text: String) {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            i = when {
                c == '\u001b' && i + 1 < text.length && text[i + 1] == '[' -> csi(text, i + 2)
                c == '\u001b' && i + 1 < text.length && text[i + 1] == ']' -> skipOsc(text, i + 2)
                c == '\r' -> { cursorX = 0; i + 1 }
                c == '\n' -> { lineFeed(); i + 1 }
                c < ' ' -> i + 1
                else -> { put(c); i + 1 }
            }
        }
    }

    /** Resizes without reflow; a shorter screen pushes rows above the cursor into the scrollback. */
    fun resize(newWidth: Int, newHeight: Int) {
        val pushed = (cursorY - (newHeight - 1)).coerceAtLeast(0)
        repeat(pushed) { scrollback += rows.removeAt(0).concatToString().trimEnd() }
        cursorY -= pushed
        width = newWidth
        val resized = rows.take(newHeight).map { row -> CharArray(newWidth) { x -> row.getOrElse(x) { ' ' } } }
        rows = ArrayList(resized + List(newHeight - resized.size) { blank() })
        height = newHeight
        cursorX = cursorX.coerceAtMost(newWidth - 1)
        marginTop = 0
        marginBottom = newHeight - 1
    }

    private fun put(c: Char) {
        if (cursorX >= width) return
        rows[cursorY][cursorX] = c
        cursorX++
    }

    private fun lineFeed() {
        if (cursorY == marginBottom) scrollUp(1) else if (cursorY < height - 1) cursorY++
    }

    private fun scrollUp(n: Int, save: Boolean = true) {
        scrolls++
        repeat(n) {
            val gone = rows.removeAt(marginTop)
            if (save && marginTop == 0) scrollback += gone.concatToString().trimEnd()
            rows.add(marginBottom, blank())
        }
    }

    private fun scrollDown(n: Int) {
        scrolls++
        repeat(n) {
            rows.removeAt(marginBottom)
            rows.add(marginTop, blank())
        }
    }

    private fun skipOsc(text: String, from: Int): Int {
        var i = from
        while (i < text.length) {
            if (text[i] == '\u0007') return i + 1
            if (text[i] == '\u001b' && i + 1 < text.length && text[i + 1] == '\\') return i + 2
            i++
        }
        return i
    }

    private fun csi(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i] in ' '..'?') i++
        val params = text.substring(from, i)
        if (i < text.length) command(params, text[i])
        return i + 1
    }

    private fun command(params: String, final: Char) {
        if (params.startsWith("?") || params.startsWith(">") || params.startsWith("<")) return
        val p = params.split(';').map { it.toIntOrNull() }
        fun arg(k: Int, default: Int) = p.getOrNull(k) ?: default
        when (final) {
            'H' -> {
                cursorY = (arg(0, 1) - 1).coerceIn(0, height - 1)
                cursorX = (arg(1, 1) - 1).coerceIn(0, width - 1)
            }
            'J' -> if (arg(0, 0) == 2) rows.forEach { it.fill(' ') } else eraseBelow()
            'K' -> if (arg(0, 0) == 2) rows[cursorY].fill(' ') else rows[cursorY].fill(' ', cursorX, width)
            'r' -> {
                marginTop = arg(0, 1) - 1
                marginBottom = arg(1, height) - 1
                cursorX = 0
                cursorY = 0
            }
            'S' -> scrollUp(arg(0, 1), scrollUpSavesLines)
            'T' -> scrollDown(arg(0, 1))
        }
    }

    private fun eraseBelow() {
        rows[cursorY].fill(' ', cursorX, width)
        for (y in cursorY + 1 until height) rows[y].fill(' ')
    }
}
