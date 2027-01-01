package tessera.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.Buffer
import tessera.core.Line
import tessera.core.Position
import tessera.core.Rect

class InlineScreenTest {
    /** A headless terminal, the screen model its output drives, and a clock the test moves. */
    private class Rig(
        width: Int,
        height: Int,
        cursorRow: Int?,
        val rows: Int = 3,
        capabilities: Capabilities = Capabilities.Full,
    ) {
        val terminal = HeadlessTerminal(width, height, capabilities, quitWhenIdle = false)
        val model = ScreenModel(width, height, capabilities.scrollUpSavesLines)
        var now = 0L
        val screen = InlineScreen(terminal, { rows }, { now })
        private var seen = 0

        init {
            terminal.start(TerminalOptions(alternateScreen = false))
            cursorRow?.let { terminal.send(CursorPositionEvent(0, it)) }
            screen.start()
            sync()
        }

        /** Feeds what the terminal got since the last call to the model and returns it. */
        fun sync(): String {
            val out = terminal.output.substring(seen)
            seen = terminal.output.length
            model.feed(out)
            return out
        }

        fun frame(vararg text: String): Buffer {
            val buffer = Buffer(screen.size.width, screen.size.height)
            text.forEachIndexed { y, s -> for ((x, c) in s.withIndex()) buffer.setCell(x, y, c.toString(), tessera.core.Style.Default) }
            return buffer
        }

        fun draw(vararg text: String) {
            screen.draw(frame(*text))
            sync()
        }

        fun insert(vararg text: String) {
            screen.insertAbove(text.map { Line(it) })
            sync()
        }

        fun resize(width: Int, height: Int) {
            sync()
            terminal.resize(width, height)
            model.resize(width, height)
        }
    }

    @Test
    fun regionStartsOnTheCursorRow() {
        val rig = Rig(20, 10, cursorRow = 2)
        assertEquals(Rect(0, 2, 20, 3), rig.screen.area)
        assertTrue(rig.terminal.output.contains("\u001b[6n"), "the screen asks where the cursor is")
    }

    @Test
    fun regionThatDoesNotFitScrollsTheScreenUp() {
        val rig = Rig(20, 10, cursorRow = 8, rows = 4)
        assertEquals(6, rig.screen.area.y)
        assertEquals(2, rig.model.scrolls, "two line feeds made room")
    }

    @Test
    fun noReplyPutsTheRegionAtTheBottom() {
        val rig = Rig(20, 10, cursorRow = null)
        assertEquals(Rect(0, 7, 20, 3), rig.screen.area)
    }

    @Test
    fun rowsAreClampedToTheScreen() {
        val rig = Rig(20, 4, cursorRow = 0, rows = 15)
        assertEquals(Rect(0, 0, 20, 4), rig.screen.area)
    }

    @Test
    fun inputThatArrivesBeforeTheReplyIsKept() {
        val terminal = HeadlessTerminal(20, 10, quitWhenIdle = false)
        val screen = InlineScreen(terminal, 3)
        terminal.send(KeyEvent.char("a"), CursorPositionEvent(0, 0))
        screen.start()
        assertEquals(KeyEvent.char("a"), screen.poll(0))
        assertNull(screen.poll(0))
    }

    @Test
    fun drawWritesOnlyWhatChanged() {
        val rig = Rig(20, 10, cursorRow = 7)
        rig.draw("one", "two", "three")
        assertEquals(listOf("one", "two", "three"), rig.model.lines.subList(7, 10))
        val again = rig.screen.let { it.draw(rig.frame("one", "two", "three")); rig.sync() }
        assertFalse(again.contains("one") || again.contains("two"), again)
        rig.draw("one", "too", "three")
        assertEquals("too", rig.model.lines[8])
    }

    @Test
    fun lineAboveTheRegionMovesItDownWhileThereIsRoom() {
        val rig = Rig(20, 10, cursorRow = 2)
        rig.draw("live")
        rig.insert("first")
        assertEquals(3, rig.screen.area.y)
        assertEquals("first", rig.model.lines[2])
        assertEquals("live", rig.model.lines[3])
        assertTrue(rig.model.scrollback.isEmpty())
    }

    @Test
    fun eachInsertedBlockScrollsOnce() {
        val rig = Rig(20, 10, cursorRow = 7)
        rig.draw("live")
        val before = rig.model.scrolls
        rig.insert("a1", "a2")
        rig.insert("b1", "b2", "b3")
        rig.insert("c1")
        assertEquals(3, rig.model.scrolls - before, "at most one region scroll per inserted block")
        assertEquals("live", rig.model.lines[7], "the region is not repainted by an insert")
        assertEquals(listOf("a1", "a2", "b1", "b2", "b3", "c1", "live"), rig.model.transcript)
    }

    @Test
    fun linesScrollIntoTheScrollbackInOrder() {
        val rig = Rig(20, 5, cursorRow = 4, rows = 2)
        rig.draw("live")
        (1..8).forEach { rig.insert("line $it") }
        assertEquals((1..8).map { "line $it" } + "live", rig.model.transcript)
    }

    @Test
    fun linesReachTheScrollbackWhereScrollUpDropsThem() {
        val rig = Rig(20, 5, cursorRow = 4, rows = 2, Capabilities.Full.copy(scrollUpSavesLines = false))
        rig.draw("live", "cursor")
        (1..4).forEach { rig.insert("line $it") }
        rig.insert("a", "b", "c", "d", "e")
        val expected = (1..4).map { "line $it" } + listOf("a", "b", "c", "d", "e")
        assertEquals(expected + listOf("live", "cursor"), rig.model.transcript)
        assertEquals(listOf("live", "cursor"), rig.model.lines.takeLast(2), "the region stays where it is")
    }

    @Test
    fun aRegionThatFillsTheScreenStillPrintsAbove() {
        val rig = Rig(20, 3, cursorRow = 0, rows = 3)
        rig.draw("a", "b", "c")
        rig.insert("x", "y")
        assertEquals(listOf("x", "y"), rig.model.scrollback)
        rig.draw("a", "b", "c")
        assertEquals(listOf("a", "b", "c"), rig.model.lines)
    }

    @Test
    fun trailingBlanksAreNotWritten() {
        val rig = Rig(20, 10, cursorRow = 7)
        val out = rig.screen.let { it.insertAbove(listOf(Line("ab  "))); rig.sync() }
        assertTrue(out.contains("ab\u001b[0m") || out.contains("ab\u001b[?2026l") || out.endsWith("ab"), out)
        assertFalse(out.contains("ab "), out)
    }

    @Test
    fun linkedCellsAreWrappedInOsc8() {
        val rig = Rig(20, 10, cursorRow = 7)
        val buffer = rig.frame("see x.kt")
        rig.screen.insertAbove(buffer, Hyperlinks { x, _ -> if (x in 4..7) "file:///x.kt\u0007" else null })
        val out = rig.sync()
        assertTrue(out.contains("see \u001b]8;;file:///x.kt\u001b\\x.kt\u001b]8;;\u001b\\"), out)
    }

    @Test
    fun resizeSettlesBeforeTheRegionIsRebuilt() {
        val rig = Rig(30, 12, cursorRow = 11)
        rig.draw("live one", "live two", "live three")
        rig.insert("before")
        rig.resize(30, 10)
        assertNull(rig.screen.poll(0))
        rig.resize(30, 9)
        assertNull(rig.screen.poll(0))
        assertTrue(rig.screen.settling)
        rig.insert("during")
        rig.draw("stale", "stale", "stale")
        assertFalse(rig.model.transcript.contains("during"), "held back while the size settles")
        assertFalse(rig.model.transcript.contains("stale"), "nothing is drawn while the size settles")
        rig.now += InlineScreen.SETTLE_MS
        assertNull(rig.screen.poll(0))
        assertTrue(rig.sync().contains("\u001b[6n"), "a settled size asks where the cursor went")
        rig.terminal.send(CursorPositionEvent(rig.model.cursorX, rig.model.cursorY))
        assertEquals(ResizeEvent(30, 3), rig.screen.poll(0))
        assertNull(rig.screen.poll(0), "the resize is reported once")
        rig.sync()
        rig.draw("live one", "live two", "live three")
        rig.insert("after")
        val text = rig.model.transcript
        listOf("before", "during", "after", "live one").forEach { line ->
            assertEquals(1, text.count { it == line }, "$line appears once in $text")
        }
        assertEquals(listOf("before", "during", "after"), text.filter { !it.startsWith("live") })
    }

    @Test
    fun aSilentTerminalStillGetsTheRegionBack() {
        val rig = Rig(30, 12, cursorRow = 11)
        rig.draw("live")
        rig.resize(40, 12)
        rig.screen.poll(0)
        rig.now += InlineScreen.SETTLE_MS
        rig.screen.poll(0)
        rig.now += InlineScreen.CURSOR_QUERY_TIMEOUT_MS
        assertEquals(ResizeEvent(40, 3), rig.screen.poll(0))
        assertFalse(rig.screen.settling)
    }

    @Test
    fun stopClearsTheRegionAndLeavesTheCursorOnItsFirstRow() {
        val rig = Rig(20, 10, cursorRow = 7)
        rig.draw("live")
        rig.insert("kept")
        rig.screen.stop()
        rig.sync()
        assertEquals(listOf("kept"), rig.model.transcript)
        assertEquals(Position(0, rig.screen.area.y), Position(rig.model.cursorX, rig.model.cursorY))
    }
}
