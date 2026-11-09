package tessera.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import tessera.core.export.toJson

class CoreTest {
    @Test
    fun widths() {
        assertEquals(5, "hello".displayWidth())
        assertEquals(4, "日本".displayWidth())
        assertEquals(1, "é".displayWidth())
        assertEquals("hel…", "hello".truncateToWidth(4))
    }

    @Test
    fun wideCharactersKeepBufferConsistent() {
        val b = Buffer(4, 1)
        val c = Canvas(b, Rect(0, 0, 4, 1))
        c.text(0, 0, "日本")
        assertEquals("日本", b.row(0))
        c.put(1, 0, "x")
        assertEquals(" x本", b.row(0))
    }

    @Test
    fun sgrResetsAndDownsamples() {
        assertEquals("\u001b[0;1;35m", Sgr.sequence(Style(fg = Color.Magenta, bold = true), ColorDepth.Ansi16))
        assertEquals("\u001b[0m", Sgr.sequence(Style(fg = Color.Red), ColorDepth.None))
        assertEquals("\u001b[0;91m", Sgr.sequence(Style(fg = Color.BrightRed), ColorDepth.TrueColor))
    }

    @Test
    fun jsonExport() {
        val b = Buffer(3, 1)
        Canvas(b, Rect(0, 0, 3, 1)).text(0, 0, "ab", Style(fg = Color.Red))
        assertEquals("""{"cols":3,"rows":1,"lines":["ab "],"runs":[[0,0,2,1,-1,0]],"cursor":null}""", b.toJson())
    }

    @Test
    fun toFixed() {
        assertEquals("3.14", 3.14159.toFixed(2))
        assertEquals("-0.5", (-0.5).toFixed(1))
        assertEquals("2", 1.5.toFixed(0))
    }

    @Test
    fun zeroWidthJoinerDoesNotSmuggleControlCharacters() {
        val g = "x\u200D\u001b[2J".graphemes()
        assertFalse(g.any { s -> s.any { it == '\u001b' } && s.length > 1 }, g.toString())
        val buf = Buffer(10, 1)
        Canvas(buf, Rect(0, 0, buf.width, buf.height)).text(0, 0, "x\u200D\u001b[2J")
        assertFalse((0 until 10).any { x -> buf.symbol(x, 0).any { it.code < 0x20 } })
        // Emoji ZWJ sequences still form one grapheme.
        assertEquals(1, "👩\u200D💻".graphemes().size)
    }

    @Test
    fun wrapKeepsIndentAndAddsNoEmptyLines() {
        assertEquals(listOf("  - item one"), "  - item one".wrapToWidth(20))
        assertEquals(listOf("Saved."), "Saved. ".wrapToWidth(6))
        assertEquals(listOf("中", "文"), "中文".wrapToWidth(1))
        assertEquals(listOf("a  b"), "a  b".wrapToWidth(10))
    }

    @Test
    fun hexRejectsSigns() {
        assertFailsWith<IllegalArgumentException> { Color.hex("+fffff") }
        assertEquals(Color.Rgb(255, 135, 0), Color.hex("#ff8700"))
    }
}
