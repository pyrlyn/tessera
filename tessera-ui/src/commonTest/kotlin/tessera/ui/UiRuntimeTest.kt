package tessera.ui

import kotlin.test.Test
import tessera.core.export.toPlainText
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import tessera.ui.testing.UiTester

class UiRuntimeTest {
    private class Focusable : Node() {
        override val focusable: Boolean get() = true
        override fun measureContent(available: tessera.core.Size, ctx: UiContext) = tessera.core.Size(1, 1)
    }

    @Test
    fun contentSeesNewFocusInTheSameUpdate() {
        val t = UiTester(20, 3) {
            add(Focusable(), Modifier.key("a"))
            add(Focusable(), Modifier.key("b"))
            text("focus=$focusedKey")
        }
        assertTrue("focus=a" in t.text, t.text)
        t.press("tab")
        assertEquals("b", t.focusedKey)
        // The frame built by that one update (no extra rebuild) already shows the new focus.
        val frame = t.runtime.render().toPlainText()
        assertTrue("focus=b" in frame, frame)
    }

    @Test
    fun rowSharesFreeSpaceByWeight() {
        val t = UiTester(30, 3) {
            row {
                box(modifier = Modifier.fillWidth(1).key("a"))
                box(modifier = Modifier.fillWidth(2).key("b"))
            }
        }
        t.render()
        val nodes = t.runtime.root.descendants().associateBy { it.key }
        assertEquals(10, nodes.getValue("a").bounds.width)
        assertEquals(20, nodes.getValue("b").bounds.width)
    }

    @Test
    fun rowIsAsTallAsWrappedTextInFillChildren() {
        val t = UiTester(20, 6) {
            column {
                row(Modifier.key("row")) {
                    column(Modifier.fillWidth()) { text("one two three four") }
                    column(Modifier.fillWidth()) { text("x") }
                }
                text("below")
            }
        }
        t.render()
        // Each column is 10 cells wide, so the first one wraps to two lines and the row must be 2 tall.
        assertEquals(2, t.runtime.root.descendants().first { it.key == "row" }.bounds.height)
        assertEquals(listOf("one two   x", "three four", "below"), t.text.lines().take(3).map { it.trimEnd() })
    }

    @Test
    fun boxDrawsTitleAndBorder() {
        val t = UiTester(20, 3) { box("Files") { text("x") } }
        val lines = t.text.lines()
        assertTrue(lines[0].startsWith("╭─ Files ─"), lines[0])
        assertEquals("│ x                │", lines[1])
        assertTrue(lines[2].startsWith("╰"))
    }

    @Test
    fun rememberKeepsStateAndBindingsRun() {
        val t = UiTester(20, 2) {
            var n by remember { mutableStateOf(0) }
            text("n=$n")
            onKey("+") { n++ }
        }
        t.press("+", "+")
        assertTrue(t.text.startsWith("n=2"))
    }

    @Test
    fun textWrapsAtWords() {
        val t = UiTester(10, 3) { text("hello brave new world") }
        assertEquals(listOf("hello", "brave new", "world"), t.text.lines())
    }

    @Test
    fun timersFireOnVirtualClock() {
        val t = UiTester(20, 1) {
            var ticks by remember { mutableStateOf(0) }
            every(100) { ticks++ }
            text("ticks=$ticks")
        }
        t.advance(350)
        assertTrue(t.text.startsWith("ticks=3"), t.text)
    }

    @Test
    fun modalOverlayTakesFocusAndRestoresIt() {
        var open = false
        val t = UiTester(40, 10) {
            column {
                add(FocusProbe(), Modifier.key("one"))
                add(FocusProbe(), Modifier.key("two"))
            }
            if (open) overlay(onDismiss = { open = false }) {
                add(FocusProbe(), Modifier.key("dialog"))
            }
        }
        t.press("tab")
        assertEquals("two", t.focusedKey)
        open = true
        t.render()
        assertEquals("dialog", t.focusedKey)
        t.press("tab")
        assertEquals("dialog", t.focusedKey)
        t.press("esc")
        assertEquals("two", t.focusedKey)
    }

    @Test
    fun scrollRevealsFocusedNode() {
        val state = ScrollState()
        val t = UiTester(20, 5) {
            scroll(state) { repeat(20) { add(FocusProbe(), Modifier.key("p$it")) } }
        }
        repeat(9) { t.press("tab") }
        assertEquals("p9", t.focusedKey)
        assertTrue(state.offset in 5..9, "offset=${state.offset}")
        assertNotNull(t.find("p9"))
    }

    private class FocusProbe : Node() {
        override val focusable: Boolean get() = true
        override fun measureContent(available: tessera.core.Size, ctx: UiContext) = tessera.core.Size(available.width, 1)
        override fun render(canvas: tessera.core.Canvas, ctx: UiContext) {
            canvas.text(0, 0, key + if (isFocused) "*" else "")
        }
    }
}
