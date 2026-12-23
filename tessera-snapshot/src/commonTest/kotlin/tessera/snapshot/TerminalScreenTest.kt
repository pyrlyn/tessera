package tessera.snapshot

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.Buffer
import tessera.core.Color
import tessera.core.ColorDepth
import tessera.core.Position
import tessera.core.Style
import tessera.terminal.Capabilities
import tessera.terminal.FrameRenderer
import tessera.terminal.HeadlessTerminal
import tessera.terminal.KeyEvent
import tessera.ui.AppConfig
import tessera.ui.getValue
import tessera.ui.mutableStateOf
import tessera.ui.runApp
import tessera.ui.setValue
import tessera.ui.testing.UiTester

private const val E = "\u001b"

class TerminalScreenTest {
    private fun shown(width: Int, height: Int, vararg output: String): TerminalScreen =
        TerminalScreen(width, height).apply { output.forEach { feed(it) } }

    private fun TerminalScreen.lines(): List<String> = snapshot().toBuffer().toString().lines()

    private fun TerminalScreen.styleAt(x: Int, y: Int): Style = snapshot().toBuffer().style(x, y)

    @Test
    fun textWrapsAndScrolls() {
        assertEquals(listOf("abcd", "ef  "), shown(4, 2, "abcdef").lines())
        assertEquals(listOf("two ", "thre"), shown(4, 2, "one\r\ntwo\r\nthre").lines())
        // Filling the last column does not scroll until another character comes.
        val full = shown(4, 1, "abcd")
        assertEquals(listOf("abcd"), full.lines())
        assertEquals(Position(3, 0), full.cursor)
        assertEquals(listOf("abcd", "日  "), shown(4, 2, "abcd日").lines())
        assertEquals(listOf("abc ", "日  "), shown(4, 2, "abc日").lines())
        assertEquals(listOf("abcz"), shown(4, 1, "$E[?7labcdefz").lines())
    }

    @Test
    fun cursorMovesAndErasing() {
        assertEquals(listOf("  x ", " y  "), shown(4, 2, "$E[1;3Hx$E[2;2Hy").lines())
        assertEquals(listOf("abX "), shown(4, 1, "abcd\r$E[2CX$E[K").lines())
        assertEquals(listOf("a   ", "    "), shown(4, 2, "abcd\r\nefgh$E[1;2H$E[J").lines())
        assertEquals(listOf("    ", "  gh"), shown(4, 2, "abcd\r\nefgh$E[2;2H$E[1J").lines())
        assertEquals(listOf("a  d"), shown(4, 1, "abcd$E[2G$E[2X").lines())
        assertEquals(listOf("a       b"), shown(9, 1, "a\tb").lines())
        assertEquals(listOf("Xb"), shown(2, 1, "ab$E[99D${E}7$E[2C${E}8X").lines())
        assertEquals(listOf("    ", "abcd"), shown(4, 2, "abcd\r${E}M").lines())
    }

    @Test
    fun erasedCellsTakeTheBackground() {
        val t = shown(3, 1, "$E[44m$E[2J")
        assertEquals(Style(bg = Color.Blue), t.styleAt(2, 0))
    }

    @Test
    fun colorsAndAttributes() {
        fun style(codes: String) = shown(1, 1, "$E[${codes}mx").styleAt(0, 0)
        assertEquals(Style(fg = Color.Red, bg = Color.BrightBlue, bold = true), style("1;31;104"))
        assertEquals(Style(fg = Color.Indexed(208), bg = Color.Rgb(1, 2, 3)), style("38;5;208;48;2;1;2;3"))
        assertEquals(Style(fg = Color.Indexed(208), bg = Color.Rgb(1, 2, 3)), style("38:5:208;48:2::1:2:3"))
        assertEquals(Style(fg = Color.Rgb(1, 2, 3), underline = true), style("38:2:1:2:3;4:1"))
        assertEquals(Style(dim = true, italic = true, reverse = true, strikethrough = true), style("2;3;7;9"))
        assertEquals(Style.Default, style("1;2;3;4;7;9;31;41;22;23;24;27;29;39;49"))
        assertEquals(Style.Default, style("1;31;"))
    }

    @Test
    fun theAlternateScreenLeavesTheMainOneAlone() {
        val t = shown(5, 1, "main$E[?1049h$E[Happ")
        assertEquals(listOf("app  "), t.lines())
        t.feed("$E[?1049l!")
        assertEquals(listOf("main!"), t.lines())
    }

    @Test
    fun cursorVisibility() {
        val t = shown(3, 1, "a$E[?25l")
        assertNull(t.cursor)
        t.feed("$E[?25h")
        assertEquals(Position(1, 0), t.cursor)
    }

    @Test
    fun sequencesWithoutAPictureAreSkipped() {
        val quiet = "$E]2;a title\u0007$E]8;;https://example.com$E\\$E[?2026h$E[?1002;1006h$E[?2004h$E[>1u$E[2 q$E[6n$E[22;0t$E(B$E=\u0007"
        assertEquals(listOf("ok "), shown(3, 1, quiet + "ok").lines())
    }

    @Test
    fun sequencesItCannotShowFail() {
        for (s in listOf("$E[2;5r", "$E[5m", "$E[4:3m", "$E[3L", "$E(0", "$E[4h", "$E[38;5;999m", "$E[38;7m", "$E[?6h")) {
            val e = assertFailsWith<IllegalArgumentException>(s.drop(1)) { shown(4, 4, s) }
            assertTrue(s.drop(2).trimEnd('m') in e.message.orEmpty(), e.message)
        }
    }

    @Test
    fun outputCanArriveInAnyPieces() {
        val output = "$E]2;t$E\\$E[1;31mdé日👩‍💻$E[0m$E[2;1He\u0301$E[?25l"
        val whole = shown(12, 2, output).snapshot()
        // A joined emoji cut in half is two characters to a real terminal as well, so cut around it.
        val emoji = output.indexOf("👩")..output.indexOf("$E[0m")
        for (cut in output.indices) if (cut == emoji.first || cut !in emoji) {
            assertEquals(whole, shown(12, 2, output.take(cut), output.drop(cut)).snapshot(), "cut at $cut")
        }
    }

    @Test
    fun framesLookTheSameInATerminal() {
        val t = UiTester(30, 6) {
            var on by remember { mutableStateOf(false) }
            box("日本 frame", gap = 1) {
                text(if (on) "on ✓ 👩‍💻" else "off", Style(fg = Color.Rgb(10, 20, 30), bg = Color.Indexed(99), italic = true))
            }
            onKey("x", "toggle") { on = !on }
        }
        val renderer = FrameRenderer(ColorDepth.TrueColor)
        val terminal = TerminalScreen(30, 6)
        repeat(3) {
            terminal.feed(renderer.render(t.render(), t.cursor))
            assertEquals(t.snapshot(), terminal.snapshot())
            t.press("x")
        }
    }

    @Test
    fun aWholeAppInAHeadlessTerminal() {
        val terminal = HeadlessTerminal(20, 3, Capabilities.Standard)
        terminal.send(KeyEvent.char("+"), KeyEvent.char("+"))
        terminal.resize(16, 2)
        runApp(config = AppConfig(title = "counter", terminal = terminal)) {
            var count by remember { mutableStateOf(0) }
            text("count=$count", Style(fg = Color.Rgb(255, 0, 0)))
            onKey("+", "add") { count++ }
        }
        val expected = Buffer(16, 2)
        "count=2".forEachIndexed { x, c -> expected.setCell(x, 0, c.toString(), Style(fg = Color.BrightRed)) }
        assertEquals(expected.snapshot(), terminal.snapshot())
    }
}
