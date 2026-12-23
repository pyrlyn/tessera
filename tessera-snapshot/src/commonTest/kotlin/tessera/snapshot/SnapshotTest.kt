package tessera.snapshot

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import tessera.core.Buffer
import tessera.core.Canvas
import tessera.core.Color
import tessera.core.Position
import tessera.core.Rect
import tessera.core.Style
import tessera.core.codePointWidth

/** A buffer with [lines] drawn from its top-left corner. */
internal fun screen(width: Int, height: Int, vararg lines: Pair<String, Style>): Buffer {
    val buffer = Buffer(width, height)
    val canvas = Canvas(buffer, Rect(0, 0, width, height))
    lines.forEachIndexed { y, (text, style) -> canvas.text(0, y, text, style) }
    return buffer
}

private fun one(symbol: String, style: Style): Snapshot = Buffer(1, 1).apply { setCell(0, 0, symbol, style) }.snapshot()

class SnapshotTest {
    private val button = Style(fg = Color.Black, bg = Color.Magenta, bold = true)

    @Test
    fun theFileShowsTheScreenItsStylesAndTheCursor() {
        val snapshot = screen(12, 2, "Name: Ada" to Style.Default, " Save " to button).snapshot(Position(9, 0))
        assertEquals(
            """
            tessera-snapshot 1
            size 12x2
            cursor 9,0

            screen
            |Name: Ada   |
            | Save       |

            styles
            |............|
            |abbbba......|

            legend
            a bg=magenta
            b fg=black bg=magenta bold

            """.trimIndent(),
            snapshot.encode(),
        )
        assertEquals(snapshot, Snapshot.decode(snapshot.encode()))
    }

    @Test
    fun everyColorAndAttributeSurvivesTheFile() {
        val colors = listOf(null) + (0..15).map { Color.Ansi(it) } + (0..255).map { Color.Indexed(it) } +
            listOf(Color.Rgb(0, 0, 0), Color.Rgb(255, 136, 0), Color.Rgb(1, 2, 3))
        val attributes = (0 until 64).map { bits ->
            Style(
                bold = bits and 1 != 0, dim = bits and 2 != 0, italic = bits and 4 != 0,
                underline = bits and 8 != 0, reverse = bits and 16 != 0, strikethrough = bits and 32 != 0,
            )
        }
        val styles = colors.map { Style(fg = it) } + colors.map { Style(bg = it) } + attributes
        val buffer = Buffer(styles.size, 1)
        styles.forEachIndexed { x, style -> buffer.setCell(x, 0, "x", style) }
        val snapshot = buffer.snapshot()
        val read = Snapshot.decode(snapshot.encode())
        assertEquals(snapshot, read)
        styles.forEachIndexed { x, style -> assertEquals(style.asDisplayed("x"), read.toBuffer().style(x, 0)) }
    }

    @Test
    fun wideCharactersKeepTheirColumns() {
        val snapshot = screen(8, 2, "日本 ok" to Style.Bold, "👩‍💻 🇺🇦 e\u0301" to Style.Default).snapshot()
        val text = snapshot.encode()
        assertTrue("|日本 ok |" in text, text)
        assertTrue("|aaaa.aa.|" in text, text)
        val read = Snapshot.decode(text)
        assertEquals(snapshot, read)
        assertEquals(Buffer.CONTINUATION, read.toBuffer().symbol(1, 0))
        assertEquals("e\u0301", read.toBuffer().symbol(6, 1))
    }

    @Test
    fun cellsThatWouldRunTogetherAreWrittenOut() {
        val buffer = Buffer(8, 1)
        buffer.setCell(0, 0, "\u0301", Style.Default) // a combining mark with nothing to combine with
        buffer.setCell(1, 0, "🇺", Style.Default) // two halves of a flag in cells of their own
        buffer.setCell(2, 0, "🇦", Style.Bold)
        buffer.setCell(3, 0, "ab", Style.Default) // two characters in one cell
        buffer.setCell(4, 0, "\uFFFD", Style.Default) // the placeholder itself is an ordinary character
        buffer.setCell(5, 0, "|", Style.Default)
        val snapshot = buffer.snapshot()
        val text = snapshot.encode()
        assertTrue("cells\n0,0 U+0301\n2,0 U+1F1E6\n3,0 U+0061 U+0062\n" in text, text)
        assertEquals(snapshot, Snapshot.decode(text))
    }

    @Test
    fun differencesNobodySeesDoNotCount() {
        assertEquals(one("x", Style.Default), one("x", Style(fg = Color.Default, bg = Color.Default, bold = false)))
        assertEquals(one(" ", Style.Default), one(" ", Style(fg = Color.Red, bold = true, italic = true)))
        assertNotEquals(one("x", Style.Default), one("x", Style(fg = Color.Red)))
        assertNotEquals(one(" ", Style.Default), one(" ", Style(bg = Color.Red)))
        assertNotEquals(one(" ", Style.Default), one(" ", Style.Underline))
        assertNotEquals(one(" ", Style.Reverse), one(" ", Style(fg = Color.Red, reverse = true)))
        val blank = Buffer(2, 1)
        assertEquals(blank.snapshot(), blank.snapshot(cursor = Position(2, 0)))
        assertNotEquals(blank.snapshot(), blank.snapshot(cursor = Position(1, 0)))
    }

    @Test
    fun aSnapshotDoesNotFollowTheBufferItWasTakenFrom() {
        val buffer = screen(3, 1, "abc" to Style.Default)
        val snapshot = buffer.snapshot()
        buffer.setCell(0, 0, "z", Style.Default)
        assertEquals("a", snapshot.toBuffer().symbol(0, 0))
    }

    @Test
    fun anUpdateKeepsTheLettersOfStylesThatStay() {
        val red = Style(fg = Color.Red)
        val green = Style(fg = Color.Green)
        val before = Snapshot.decode(screen(3, 2, "one" to red, "two" to green).snapshot().encode())
        val after = screen(3, 2, "new" to Style.Bold, "two" to green).snapshot()
        assertTrue("|aaa|\n|bbb|" in after.encode(before), after.encode(before))
        val inserted = screen(3, 3, "new" to Style.Bold, "one" to red, "two" to green).snapshot().encode(before)
        assertTrue("|ccc|\n|aaa|\n|bbb|" in inserted, inserted)
        assertTrue("a fg=red\nb fg=green\nc bold\n" in inserted, inserted)
    }

    @Test
    fun thereAreLettersForThousandsOfStyles() {
        assertEquals(STYLE_LETTERS.size, STYLE_LETTERS.toSet().size)
        assertTrue(STYLE_LETTERS.size > 2_000, "${STYLE_LETTERS.size}")
        assertTrue(STYLE_LETTERS.all { codePointWidth(it.code) == 1 })
        val gradient = Buffer(100, 20)
        for (y in 0 until 20) for (x in 0 until 100) gradient.setCell(x, y, "█", Style(fg = Color.Rgb(x, y, 0)))
        assertEquals(gradient.snapshot(), Snapshot.decode(gradient.snapshot().encode()))
    }

    @Test
    fun windowsLineEndsAreFine() {
        val snapshot = screen(4, 1, "ok" to Style.Bold).snapshot()
        assertEquals(snapshot, Snapshot.decode(snapshot.encode().replace("\n", "\r\n")))
    }

    @Test
    fun aBrokenFileNamesTheLine() {
        val good = screen(4, 1, "ok" to Style.Bold).snapshot().encode()
        fun problem(text: String): String =
            assertFailsWith<IllegalArgumentException> { Snapshot.decode(text) }.message.orEmpty()

        assertEquals("line 1: expected 'tessera-snapshot 1': tessera-snapshot 2", problem(good.replace("snapshot 1", "snapshot 2")))
        assertEquals("line 6: the row has 3 cells instead of 4: |ok |", problem(good.replace("|ok  |", "|ok |")))
        assertEquals("line 9: 'z' is not in the legend: |zz..|", problem(good.replace("|aa..|", "|zz..|")))
        assertEquals("line 12: unknown style 'blod': a blod", problem(good.replace("a bold", "a blod")))
        assertTrue("the file ends" in problem(good.substringBefore("styles")))
        assertTrue("the file ends" in problem("tessera-snapshot 1"))
    }

    @Test
    fun emptyScreens() {
        for (buffer in listOf(Buffer(0, 0), Buffer(0, 2), Buffer(2, 0))) {
            assertEquals(buffer.snapshot(), Snapshot.decode(buffer.snapshot().encode()))
        }
    }
}
