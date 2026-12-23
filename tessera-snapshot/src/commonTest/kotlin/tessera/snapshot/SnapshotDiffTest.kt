package tessera.snapshot

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Position
import tessera.core.Style

class SnapshotDiffTest {
    @Test
    fun equalScreensHaveNoDiff() {
        val a = screen(5, 1, "hello" to Style.Bold)
        val diff = a.snapshot().diff(a.copyOf().snapshot())
        assertTrue(diff.isEmpty)
        assertEquals(emptyList(), diff.changedCells)
        assertEquals("no differences", diff.report())
    }

    @Test
    fun changedTextIsMarked() {
        val before = screen(12, 2, "same" to Style.Default, "Hello, Ada" to Style.Default).snapshot()
        val after = screen(12, 2, "same" to Style.Default, "Hello, Bob" to Style.Default).snapshot()
        val diff = before.diff(after)
        assertEquals(listOf(7, 8, 9).map { Position(it, 1) }, diff.changedCells)
        assertEquals(
            """
            cells: 3 of 24 differ

            row 1
              - |Hello, Ada  |
              + |Hello, Bob  |
                        ^^^
            """.trimIndent(),
            diff.report(),
        )
    }

    @Test
    fun changedStyleIsDescribed() {
        val before = screen(6, 1, " Save " to Style(fg = Color.Black, bg = Color.Magenta)).snapshot(Position(1, 0))
        val after = screen(6, 1, " Save " to Style(fg = Color.Black, bg = Color.Indexed(208), bold = true)).snapshot()
        assertEquals(
            """
            cursor: 1,0 -> hidden
            cells: 6 of 6 differ

            row 0
                | Save |
                x 0: bg=magenta -> bg=208
                x 1..4: fg=black bg=magenta -> fg=black bg=208 bold
                x 5: bg=magenta -> bg=208
            """.trimIndent(),
            before.diff(after).report(),
        )
    }

    @Test
    fun removedTextDoesNotAlsoReportItsColor() {
        val before = screen(3, 1, "abc" to Style(fg = Color.Red)).snapshot()
        val after = screen(3, 1, "a" to Style(fg = Color.Red)).snapshot()
        assertFalse("->" in before.diff(after).report())
    }

    @Test
    fun marksLineUpUnderWideCharacters() {
        val before = screen(6, 1, "日本ab" to Style.Default).snapshot()
        val after = screen(6, 1, "日本ax" to Style.Default).snapshot()
        assertTrue(before.diff(after).report().endsWith("  + |日本ax|\n     " + " ".repeat(5) + "^"))
    }

    @Test
    fun screensOfDifferentSizes() {
        val before = screen(3, 1, "abc" to Style.Default).snapshot()
        val after = screen(4, 2, "abc" to Style.Default, "de" to Style.Default).snapshot()
        val diff = before.diff(after)
        assertFalse(diff.isEmpty)
        assertEquals(5, diff.changedCells.size)
        assertEquals("size: 3x1 -> 4x2", diff.report().lines().first())
        assertTrue("row 1\n  + |de  |" in diff.report(), diff.report())
    }

    @Test
    fun longReportsAreCut() {
        val diff = Buffer(1, 30).snapshot().diff(screen(1, 30, *Array(30) { "x" to Style.Default }).snapshot())
        assertTrue(diff.report().endsWith("… and 10 more rows"))
        assertFalse("more rows" in diff.report(maxRows = 30))
    }

    @Test
    fun thePictureHasBothScreensAndTheChanges() {
        val before = screen(10, 1, "Hello Ada" to Style.Default).snapshot(Position(0, 0))
        val after = screen(10, 1, "Hello Bob" to Style.Default).snapshot(Position(0, 0))
        val picture = before.diff(after).toBuffer()
        assertEquals("expected     actual       changes   ", picture.row(0))
        assertEquals("Hello Ada    Hello Bob    Hello Bob ", picture.row(1))
        assertTrue(picture.style(0, 1).isReverse, "cursor")
        assertEquals(Color.Red, picture.style(26 + 6, 1).bg)
        assertEquals(null, picture.style(26 + 5, 1).bg)
        assertTrue(before.diff(after).toSvg("hello").startsWith("<svg"))
    }

    @Test
    fun wideScreensAreStacked() {
        val picture = screen(80, 2, "日本" to Style.Default).snapshot().diff(Buffer(80, 2).snapshot()).toBuffer()
        assertEquals(80, picture.width)
        assertEquals(listOf("expected", "actual", "changes"), listOf(0, 4, 8).map { picture.row(it).trim() })
        assertEquals("日本", picture.row(1).trim())
    }
}
