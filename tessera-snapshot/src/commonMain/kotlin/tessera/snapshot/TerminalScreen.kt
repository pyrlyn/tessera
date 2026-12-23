package tessera.snapshot

import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Position
import tessera.core.Style
import tessera.core.graphemeWidth
import tessera.core.graphemes

/**
 * The screen of a terminal: [feed] it the output of a program and take a [snapshot] of what is displayed.
 *
 * It understands what full-screen apps commonly write: text with wrapping and scrolling, cursor movement,
 * erasing, colors and attributes, the alternate screen and cursor visibility. Sequences that don't change the
 * picture (titles, mouse and paste modes, synchronized output, queries) are skipped. One that would change it
 * in a way this class can't show, such as a scroll region or blinking text, throws [IllegalArgumentException]:
 * a test should fail rather than pass on a wrong picture.
 *
 * As in a real terminal, `\n` only moves down. A pseudo-terminal turns a program's `\n` into `\r\n`; do the
 * same for output captured through a pipe.
 */
public class TerminalScreen(width: Int, height: Int) {
    init {
        require(width > 0 && height > 0) { "A terminal needs at least one cell, was ${width}x$height" }
    }

    private var screen = Buffer(width, height)
    private var x = 0
    private var y = 0
    private var style = Style.Default
    private var cursorVisible = true

    /** The last column was written: the next character goes to the next line, but the cursor hasn't moved. */
    private var wrapPending = false
    private var autoWrap = true

    private class SavedCursor(val x: Int, val y: Int, val style: Style, val wrapPending: Boolean)

    private var saved = SavedCursor(0, 0, Style.Default, false)
    private var mainScreen: Buffer? = null

    /** The start of a sequence whose end has not arrived yet. */
    private var incomplete = ""

    /** The cursor's cell, or null while it is hidden. */
    public val cursor: Position? get() = if (cursorVisible) Position(x, y) else null

    /** What the terminal shows now. */
    public fun snapshot(): Snapshot = Snapshot(screen, cursor)

    /** Processes [output]. A sequence may be split between two calls. */
    public fun feed(output: String) {
        val text = incomplete + output
        incomplete = ""
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val end = when {
                c == ESC -> escape(text, i)
                c < ' ' || c.code in 0x7F..0x9F -> {
                    control(c)
                    i + 1
                }
                else -> printRun(text, i)
            }
            if (end < 0) {
                incomplete = text.substring(i)
                return
            }
            i = end
        }
    }

    // Text

    private fun printRun(text: String, start: Int): Int {
        var end = start
        while (end < text.length && text[end] >= ' ' && text[end].code !in 0x7F..0x9F) end++
        // Half of a surrogate pair at the end of a chunk waits for the other half.
        if (end == text.length && text[end - 1].isHighSurrogate()) end--
        if (end == start) return -1
        for (g in text.substring(start, end).graphemes()) print(g)
        return end
    }

    private fun print(grapheme: String) {
        val cells = graphemeWidth(grapheme)
        if (cells == 0) return combine(grapheme)
        if (autoWrap && (wrapPending || x + cells > screen.width)) {
            x = 0
            lineFeed()
        }
        screen.setCell(x, y, grapheme, style)
        wrapPending = x + cells >= screen.width
        x = (x + cells).coerceAtMost(screen.width - 1)
    }

    /** A combining mark that arrives on its own joins the character before the cursor. */
    private fun combine(mark: String) {
        var column = if (wrapPending) x else x - 1
        if (column > 0 && screen.symbol(column, y) == Buffer.CONTINUATION) column--
        if (column >= 0) screen.setCell(column, y, screen.symbol(column, y) + mark, screen.style(column, y))
    }

    private fun control(c: Char) {
        when (c) {
            '\r' -> moveTo(0, y)
            '\n', '\u000B', '\u000C' -> lineFeed()
            '\b' -> moveTo(x - 1, y)
            '\t' -> moveTo((x / 8 + 1) * 8, y)
            '\u000E' -> unsupported("shift out (alternate character set)")
            else -> Unit
        }
    }

    private fun moveTo(column: Int, row: Int) {
        x = column.coerceIn(0, screen.width - 1)
        y = row.coerceIn(0, screen.height - 1)
        wrapPending = false
    }

    private fun lineFeed() {
        if (y == screen.height - 1) scroll(1)
        moveTo(x, y + 1)
    }

    /** Moves the picture up by [rows] lines (down when negative); the lines that come in are empty. */
    private fun scroll(rows: Int) {
        val old = screen
        screen = Buffer(old.width, old.height)
        for (row in 0 until old.height) {
            val from = row + rows
            if (from !in 0 until old.height) {
                erase(0, row, old.width)
                continue
            }
            for (column in 0 until old.width) {
                val symbol = old.symbol(column, from)
                if (symbol != Buffer.CONTINUATION) screen.setCell(column, row, symbol, old.style(column, from))
            }
        }
    }

    /** Blanks cells of a row up to [end], which is not included. Erased cells take the current background. */
    private fun erase(start: Int, row: Int, end: Int) {
        for (column in start until end) screen.setCell(column, row, " ", Style(bg = style.bg))
    }

    // Escape sequences. Each function returns the index after the sequence, or -1 when it is incomplete.

    private fun escape(text: String, start: Int): Int {
        val kind = text.getOrNull(start + 1) ?: return -1
        when (kind) {
            '[' -> return csi(text, start)
            ']', 'P', '_', '^', 'X' -> return controlString(text, start)
            '(', ')', '*', '+' -> {
                val charset = text.getOrNull(start + 2) ?: return -1
                if (charset != 'B') unsupported("ESC $kind $charset (character set)")
                return start + 3
            }
            '7' -> saveCursor()
            '8' -> restoreCursor()
            'D' -> lineFeed()
            'E' -> {
                x = 0
                lineFeed()
            }
            'M' -> if (y == 0) scroll(-1) else moveTo(x, y - 1)
            'c' -> reset()
            '=', '>', '\\' -> Unit
            else -> unsupported("ESC $kind")
        }
        return start + 2
    }

    /** Skips an OSC, DCS or similar string: `ESC ] … BEL` or `ESC ] … ESC \`. */
    private fun controlString(text: String, start: Int): Int {
        for (i in start + 2 until text.length) {
            if (text[i] == BEL) return i + 1
            if (text[i] == ESC) return if (i + 1 < text.length) i + 2 else -1
        }
        return -1
    }

    private fun csi(text: String, start: Int): Int {
        var end = start + 2
        while (end < text.length && text[end] !in '@'..'~') end++
        if (end == text.length) return -1
        val body = text.substring(start + 2, end)
        val final = text[end]
        val sequence = "CSI $body$final"
        when {
            body.startsWith('?') -> if (final == 'h' || final == 'l') {
                body.drop(1).split(';').forEach { privateMode(it, on = final == 'h', sequence) }
            }
            // Keyboard protocol negotiation and the cursor's shape.
            body.firstOrNull() in setOf('<', '=', '>') || (final == 'q' && body.endsWith(' ')) -> Unit
            final == 'm' -> selectGraphicRendition(body, sequence)
            else -> {
                val numbers = body.split(';').map { if (it.isEmpty()) 0 else it.toIntOrNull() ?: unsupported(sequence) }
                cursorAndErase(final, numbers, sequence)
            }
        }
        return end + 1
    }

    private fun cursorAndErase(final: Char, numbers: List<Int>, sequence: String) {
        val n = numbers[0].coerceAtLeast(1)
        when (final) {
            'A' -> moveTo(x, y - n)
            'B', 'e' -> moveTo(x, y + n)
            'C', 'a' -> moveTo(x + n, y)
            'D' -> moveTo(x - n, y)
            'E' -> moveTo(0, y + n)
            'F' -> moveTo(0, y - n)
            'G', '`' -> moveTo(n - 1, y)
            'd' -> moveTo(x, n - 1)
            'H', 'f' -> moveTo((numbers.getOrNull(1) ?: 1).coerceAtLeast(1) - 1, n - 1)
            'J' -> when (numbers[0]) {
                0 -> {
                    erase(x, y, screen.width)
                    for (row in y + 1 until screen.height) erase(0, row, screen.width)
                }
                1 -> {
                    for (row in 0 until y) erase(0, row, screen.width)
                    erase(0, y, x + 1)
                }
                2 -> for (row in 0 until screen.height) erase(0, row, screen.width)
                3 -> Unit // the scrollback, which is not on the screen
                else -> unsupported(sequence)
            }
            'K' -> when (numbers[0]) {
                0 -> erase(x, y, screen.width)
                1 -> erase(0, y, x + 1)
                2 -> erase(0, y, screen.width)
                else -> unsupported(sequence)
            }
            'X' -> erase(x, y, (x + n).coerceAtMost(screen.width))
            's' -> saveCursor()
            'u' -> restoreCursor()
            'c', 'n', 't' -> Unit // queries and window operations
            else -> unsupported(sequence)
        }
    }

    private fun privateMode(mode: String, on: Boolean, sequence: String) {
        when (mode) {
            "25" -> cursorVisible = on
            "7" -> autoWrap = on
            "47", "1047" -> alternateScreen(on)
            "1049" -> if (on) {
                if (mainScreen == null) saveCursor()
                alternateScreen(true)
            } else {
                val wasOn = mainScreen != null
                alternateScreen(false)
                if (wasOn) restoreCursor()
            }
            // Reversed screen and cursor positions relative to a scroll region.
            "5", "6" -> if (on) unsupported(sequence)
            else -> Unit
        }
    }

    private fun alternateScreen(on: Boolean) {
        val main = mainScreen
        if (on && main == null) {
            mainScreen = screen
            screen = Buffer(screen.width, screen.height)
        } else if (!on && main != null) {
            screen = main
            mainScreen = null
        }
    }

    private fun saveCursor() {
        saved = SavedCursor(x, y, style, wrapPending)
    }

    private fun restoreCursor() {
        moveTo(saved.x, saved.y)
        style = saved.style
        wrapPending = saved.wrapPending
    }

    private fun reset() {
        mainScreen = null
        screen = Buffer(screen.width, screen.height)
        style = Style.Default
        cursorVisible = true
        autoWrap = true
        moveTo(0, 0)
        saveCursor()
    }

    // Colors and attributes

    private fun selectGraphicRendition(body: String, sequence: String) {
        val parameters = body.split(';')
        var i = 0
        while (i < parameters.size) {
            // `38:5:208` keeps a color in one parameter, `38;5;208` spreads it over three.
            val parts = parameters[i++].split(':')
            val code = if (parts[0].isEmpty()) 0 else parts[0].toIntOrNull() ?: unsupported(sequence)
            if (parts.size > 1 && code != 4 && code != 38 && code != 48) unsupported(sequence)
            when (code) {
                0 -> style = Style.Default
                1 -> style = style.copy(bold = true)
                2 -> style = style.copy(dim = true)
                3 -> style = style.copy(italic = true)
                4 -> style = when (parts.getOrNull(1)) {
                    null, "1" -> style.copy(underline = true)
                    "0" -> style.copy(underline = null)
                    else -> unsupported(sequence) // double, curly, dotted and dashed lines
                }
                7 -> style = style.copy(reverse = true)
                9 -> style = style.copy(strikethrough = true)
                22 -> style = style.copy(bold = null, dim = null)
                23 -> style = style.copy(italic = null)
                24 -> style = style.copy(underline = null)
                25, 28 -> Unit // blinking and hidden text off
                27 -> style = style.copy(reverse = null)
                29 -> style = style.copy(strikethrough = null)
                in 30..37 -> style = style.copy(fg = Color.Ansi(code - 30))
                39 -> style = style.copy(fg = null)
                in 40..47 -> style = style.copy(bg = Color.Ansi(code - 40))
                49 -> style = style.copy(bg = null)
                in 90..97 -> style = style.copy(fg = Color.Ansi(code - 90 + 8))
                in 100..107 -> style = style.copy(bg = Color.Ansi(code - 100 + 8))
                38, 48 -> {
                    val color = if (parts.size > 1) {
                        // The colon form may name a color space before the components: `38:2::r:g:b`.
                        val values = parts.drop(1)
                        extendedColor(if (values[0] == "2" && values.size > 4) values.take(1) + values.drop(2) else values)
                    } else {
                        val length = when (parameters.getOrNull(i)) {
                            "5" -> 2
                            "2" -> 4
                            else -> unsupported(sequence)
                        }
                        extendedColor(parameters.drop(i).take(length)).also { i += length }
                    } ?: unsupported(sequence)
                    style = if (code == 38) style.copy(fg = color) else style.copy(bg = color)
                }
                else -> unsupported(sequence)
            }
        }
    }

    /** `5, index` or `2, r, g, b`; null when the values make no color. */
    private fun extendedColor(values: List<String>): Color? {
        val n = values.map { v -> (if (v.isEmpty()) 0 else v.toIntOrNull())?.takeIf { it in 0..255 } ?: return null }
        return when {
            n[0] == 5 && n.size == 2 -> Color.Indexed(n[1])
            n[0] == 2 && n.size >= 4 -> Color.Rgb(n[1], n[2], n[3])
            else -> null
        }
    }

    private fun unsupported(what: String): Nothing =
        throw IllegalArgumentException("TerminalScreen can't show this terminal sequence: $what")

    private companion object {
        const val ESC = '\u001b'
        const val BEL = '\u0007'
    }
}
