package tessera.test

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Position
import tessera.core.Style
import tessera.snapshot.Snapshot
import tessera.ui.getValue
import tessera.ui.mutableStateOf
import tessera.ui.setValue

class TerminalTesterTest {
    @Test
    fun realTranscriptMatchesTheExistingSnapshotModel() {
        val tester = TerminalTester(8, 2)
        tester.feed("\u001b[2J\u001b[")
        tester.feed("1;1H\u001b[31mOK\u001b[0m")
        val expected = Buffer(8, 2).apply {
            setCell(0, 0, "O", Style(fg = Color.Ansi(1)))
            setCell(1, 0, "K", Style(fg = Color.Ansi(1)))
        }
        assertEquals(Snapshot(expected, Position(2, 0)), tester.snapshot())
    }

    @Test
    fun strictUtf8AndUnsupportedScreenOperationsFail() {
        val tester = TerminalTester(8, 2)
        assertFailsWith<Exception> { tester.feedUtf8(byteArrayOf(0xc3.toByte())) }
        assertFailsWith<IllegalArgumentException> { tester.feed("\u001b[1;2r") }
    }

    @Test
    fun headlessReusesTheUiRuntime() {
        val tester = testUi(20, 4) {
            var n by remember { mutableStateOf(0) }
            onKey("enter", "increment") { n++ }
            text("count=$n")
        }
        tester.press("enter")
        tester.resize(24, 6)
        tester.advance(100)
        assertTrue("count=1" in tester.text)
        assertEquals(100L, tester.now)
        assertEquals(24, tester.render().width)
    }
}
