package tessera.snapshot

import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Position
import tessera.core.Style
import tessera.core.charCount
import tessera.core.codePointAt
import tessera.core.codePointWidth
import tessera.core.graphemeWidth
import tessera.core.graphemes

// The .snap format, version 1. See docs/testing.md for the description users read.
//
//   tessera-snapshot 1
//   size 12x2
//   cursor 3,0
//
//   screen
//   |Name: Ada   |
//   | Save       |
//
//   styles
//   |aaaaa.......|
//   |bbbbbb......|
//
//   legend
//   a bold
//   b fg=black bg=magenta bold
//
// A `cells` section follows when a cell holds something its row can't show unambiguously, such as a lone
// combining mark; the row then has U+FFFD in that place.

private const val HEADER = "tessera-snapshot 1"
private const val HIDDEN = "hidden"
private const val EDGE = '|'
private const val PLAIN = '.'
private const val PLACEHOLDER = "\uFFFD"

private val ANSI_NAMES: List<String> = listOf("black", "red", "green", "yellow", "blue", "magenta", "cyan", "white")
    .let { names -> names + names.map { "bright-$it" } }

/** The letters that stand for styles, in the order they are given out. All are one cell wide. */
internal val STYLE_LETTERS: List<Char> by lazy {
    // After the ASCII letters and digits, any narrow left-to-right letter will do.
    ('a'..'z') + ('A'..'Z') + ('0'..'9') +
        (('\u00C0'..'\u058F') + ('\u1200'..'\u1FFF')).filter { it.isLetter() && codePointWidth(it.code) == 1 }
}

internal fun encodeSnapshot(snapshot: Snapshot, previousLetters: Map<Style, Char>): String {
    val letters = assignLetters(snapshot, previousLetters)
    val cells = ArrayList<String>()
    return buildString {
        append(HEADER).append('\n')
        append("size ").append(snapshot.width).append('x').append(snapshot.height).append('\n')
        append("cursor ").append(snapshot.cursor?.let { "${it.x},${it.y}" } ?: HIDDEN).append('\n')

        append("\nscreen\n")
        for (y in 0 until snapshot.height) append(EDGE).append(encodeRow(snapshot, y, cells)).append(EDGE).append('\n')

        append("\nstyles\n")
        for (y in 0 until snapshot.height) {
            append(EDGE)
            for (x in 0 until snapshot.width) append(letters[snapshot.style(x, y)] ?: PLAIN)
            append(EDGE).append('\n')
        }

        if (letters.isNotEmpty()) {
            append("\nlegend\n")
            for ((style, letter) in letters.entries.sortedBy { STYLE_LETTERS.indexOf(it.value) }) {
                append(letter).append(' ').append(style.describe()).append('\n')
            }
        }
        if (cells.isNotEmpty()) {
            append("\ncells\n")
            cells.forEach { append(it).append('\n') }
        }
    }
}

private fun assignLetters(snapshot: Snapshot, previous: Map<Style, Char>): Map<Style, Char> {
    val styles = LinkedHashSet<Style>()
    for (y in 0 until snapshot.height) for (x in 0 until snapshot.width) styles.add(snapshot.style(x, y))
    styles.remove(Style.Default)
    val kept = styles.mapNotNull { style -> previous[style]?.let { style to it } }.toMap()
    val taken = kept.values.toSet()
    val free = STYLE_LETTERS.asSequence().filter { it !in taken }.iterator()
    return styles.associateWith { style ->
        kept[style] ?: if (free.hasNext()) free.next() else throw IllegalArgumentException(
            "The screen uses ${styles.size} different styles; a snapshot can hold ${STYLE_LETTERS.size}",
        )
    }
}

/** Row [y] as text. Cells that reading the text back would not reproduce are added to [cells]. */
private fun encodeRow(snapshot: Snapshot, y: Int, cells: MutableList<String>): String = buildString {
    var previous = ""
    for (x in 0 until snapshot.width) {
        val symbol = snapshot.symbol(x, y)
        if (symbol == Buffer.CONTINUATION) continue
        if (readsBack(previous, symbol)) {
            append(symbol)
            previous = symbol
        } else {
            val wide = x + 1 < snapshot.width && snapshot.symbol(x + 1, y) == Buffer.CONTINUATION
            append(PLACEHOLDER)
            if (wide) append(' ')
            previous = if (wide) " " else PLACEHOLDER
            cells.add("$x,$y ${symbol.inCodePoints()}")
        }
    }
}

/** Whether [symbol], written after [previous], is read as one character that takes the same cells. */
private fun readsBack(previous: String, symbol: String): Boolean {
    if (symbol.length == 1 && symbol[0] in ' '..'~') return true
    return graphemeWidth(symbol) > 0 && (previous + symbol).graphemes() == listOf(previous, symbol).filter { it.isNotEmpty() }
}

private fun String.inCodePoints(): String = buildString {
    var i = 0
    while (i < this@inCodePoints.length) {
        val cp = codePointAt(this@inCodePoints, i)
        if (i > 0) append(' ')
        append("U+").append(cp.toString(16).uppercase().padStart(4, '0'))
        i += charCount(cp)
    }
}

/** The style in words, as in the legend: `fg=black bg=#ff8800 bold`. */
internal fun Style.describe(): String {
    val parts = ArrayList<String>()
    fg?.let { parts.add("fg=" + it.describe()) }
    bg?.let { parts.add("bg=" + it.describe()) }
    if (isBold) parts.add("bold")
    if (isDim) parts.add("dim")
    if (isItalic) parts.add("italic")
    if (isUnderline) parts.add("underline")
    if (isReverse) parts.add("reverse")
    if (isStrikethrough) parts.add("strikethrough")
    return if (parts.isEmpty()) "default" else parts.joinToString(" ")
}

private fun Color.describe(): String = when (this) {
    Color.Default -> "default"
    is Color.Ansi -> ANSI_NAMES[index]
    is Color.Indexed -> index.toString()
    is Color.Rgb -> toHex()
}

internal fun decodeSnapshot(text: String): Snapshot = SnapshotReader(text).read()

private class SnapshotReader(text: String) {
    // Git may check files out with CRLF line ends. Only '\n' separates lines, since a cell may hold U+2028.
    private val lines = text.split('\n').map { it.removeSuffix("\r") }
    private var next = 0

    fun read(): Snapshot {
        if (take("the header") != HEADER) fail("expected '$HEADER'")
        val (width, height) = numbers(field("size"), 'x')
        val cursorField = field("cursor")
        val cursor = if (cursorField == HIDDEN) null else numbers(cursorField, ',').let { (x, y) -> Position(x, y) }

        section("screen")
        val symbols = List(height) { row(width) { it.graphemes() } }
        section("styles")
        val letterRows = List(height) { row(width) { r -> r.map { it.toString() } } }
        val letterLines = next - height

        val legend = HashMap<Char, Style>()
        val cells = HashMap<Position, String>()
        while (true) {
            skipBlank()
            if (next >= lines.size) break
            when (take("a section")) {
                "legend" -> entries { line ->
                    if (line.length < 3 || line[1] != ' ') fail("expected a letter and a style")
                    if (legend.put(line[0], style(line.drop(2))) != null) fail("'${line[0]}' is in the legend twice")
                }
                "cells" -> entries { line ->
                    val (x, y) = numbers(line.substringBefore(' '), ',')
                    cells[Position(x, y)] = codePoints(line.substringAfter(' ', ""))
                }
                else -> fail("unknown section")
            }
        }

        val screen = Buffer(width, height)
        for (y in 0 until height) {
            var x = 0
            for (symbol in symbols[y]) {
                val letter = letterRows[y][x].single()
                val style = if (letter == PLAIN) Style.Default else legend[letter] ?: run {
                    next = letterLines + y + 1
                    fail("'$letter' is not in the legend")
                }
                screen.setCell(x, y, symbol, style)
                x += graphemeWidth(symbol)
            }
        }
        for ((p, symbol) in cells) {
            if (!screen.inBounds(p.x, p.y)) throw IllegalArgumentException("cell ${p.x},${p.y} is off the screen")
            screen.setCell(p.x, p.y, symbol, screen.style(p.x, p.y))
        }
        return Snapshot(screen, cursor).also { s ->
            s.letters = legend.entries.associate { (letter, style) -> style to letter }
        }
    }

    private fun fail(problem: String): Nothing {
        val line = lines.getOrNull(next - 1)?.let { ": $it" }.orEmpty()
        throw IllegalArgumentException("line $next: $problem$line")
    }

    private fun take(what: String): String {
        if (next >= lines.size) {
            next++
            fail("the file ends where $what should be")
        }
        return lines[next++]
    }

    private fun skipBlank() {
        while (next < lines.size && lines[next].isEmpty()) next++
    }

    private fun field(name: String): String {
        val line = take(name)
        if (!line.startsWith("$name ")) fail("expected '$name'")
        return line.substring(name.length + 1)
    }

    private fun section(name: String) {
        skipBlank()
        if (take("'$name'") != name) fail("expected '$name'")
    }

    private inline fun entries(read: (String) -> Unit) {
        while (next < lines.size && lines[next].isNotEmpty()) read(take("an entry"))
    }

    /** One `|…|` line, split into characters that fill exactly [width] cells. */
    private inline fun row(width: Int, split: (String) -> List<String>): List<String> {
        val line = take("a row")
        if (line.length < 2 || line.first() != EDGE || line.last() != EDGE) fail("expected a row between '$EDGE' marks")
        val symbols = split(line.substring(1, line.length - 1))
        val cells = symbols.sumOf { graphemeWidth(it) }
        if (cells != width) fail("the row has $cells cells instead of $width")
        return symbols
    }

    private fun numbers(text: String, separator: Char): Pair<Int, Int> {
        val parts = text.split(separator).map { it.toIntOrNull()?.takeIf { n -> n >= 0 } }
        val a = parts.getOrNull(0)
        val b = parts.getOrNull(1)
        if (parts.size != 2 || a == null || b == null) fail("expected two numbers separated by '$separator'")
        return a to b
    }

    private fun codePoints(text: String): String = buildString {
        for (part in text.split(' ')) {
            val cp = part.removePrefix("U+").toIntOrNull(16)?.takeIf { part.startsWith("U+") && it in 0..0x10FFFF }
                ?: fail("expected characters written as U+0041")
            if (cp < 0x10000) append(cp.toChar()) else {
                append((0xD800 + ((cp - 0x10000) shr 10)).toChar()).append((0xDC00 + ((cp - 0x10000) and 0x3FF)).toChar())
            }
        }
    }

    private fun style(text: String): Style = text.split(' ').fold(Style.Default) { style, part ->
        style + when {
            part.startsWith("fg=") -> Style(fg = color(part.substring(3)))
            part.startsWith("bg=") -> Style(bg = color(part.substring(3)))
            part == "bold" -> Style(bold = true)
            part == "dim" -> Style(dim = true)
            part == "italic" -> Style(italic = true)
            part == "underline" -> Style(underline = true)
            part == "reverse" -> Style(reverse = true)
            part == "strikethrough" -> Style(strikethrough = true)
            else -> fail("unknown style '$part'")
        }
    }

    private fun color(text: String): Color {
        val name = ANSI_NAMES.indexOf(text)
        if (name >= 0) return Color.Ansi(name)
        text.toIntOrNull()?.takeIf { it in 0..255 }?.let { return Color.Indexed(it) }
        if (text.length == 7 && text[0] == '#' && text.drop(1).all { it in '0'..'9' || it in 'a'..'f' }) return Color.hex(text)
        fail("unknown color '$text'")
    }
}
