import tessera.core.BorderStyle
import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Glyphs
import tessera.core.export.toPlainText
import tessera.ui.Theme
import tessera.ui.testing.UiTester
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The kit's "Keyboard · Terminal" page: six screens in 60, 80 and 140 column viewports. */
class FlowTest {
    private fun flow(width: Int, theme: Theme = Theme.Default, termWidth: Int = width): Pair<UiTester, FlowState> {
        val state = FlowState(width = width)
        return UiTester(termWidth, FLOW_HEIGHT, theme) { keyboardFlow(state) } to state
    }

    private fun UiTester.lines() = render().toPlainText().lines()

    private fun UiTester.at(text: String) = assertNotNull(find(text), "'$text' not on screen:\n${this.text}")

    @Test
    fun servicesScreenCentresTheTableInEveryWidth() {
        for (w in FLOW_WIDTHS) {
            val (t, state) = flow(w)
            assertEquals(FlowScreen.Services, state.screen)
            val left = (w - SERVICE_TABLE_WIDTH) / 2
            val header = t.at("Service")
            assertEquals(2, header.y, "header row at $w")
            assertEquals(left + 2, header.x, "table centred at $w")
            assertEquals("─".repeat(SERVICE_TABLE_WIDTH), t.lines()[3].substring(left, left + SERVICE_TABLE_WIDTH))
            // Nothing is focused: the first row shows the inactive marker.
            assertEquals(left, t.at("▸ api-gateway").x)
            assertTrue("CPU ▴" in t.lines()[2], "sorted by CPU at $w")
            val hints = t.lines()[FLOW_HEIGHT - 1]
            for (h in listOf("Select", "Menu", "Commands", "Size")) assertTrue(h in hints, "'$h' in the hints at $w: $hints")
        }
    }

    @Test
    fun arrowsSelectAndEscapeGoesBack() {
        for (w in FLOW_WIDTHS) {
            val (t, state) = flow(w)
            t.press("down")
            assertEquals(FlowScreen.Selection, state.screen)
            assertNull(t.find("▸"), "the focused table draws a highlight, not the marker")
            val row = t.at("api-gateway")
            assertEquals(Color.Magenta, t.render().style(row.x, row.y).bg, "cursor row highlighted at $w")
            t.press("down")
            val next = t.at("billing")
            assertEquals(Color.Magenta, t.render().style(next.x, next.y).bg, "arrows move the cursor at $w")
            assertTrue("Back" in t.lines()[FLOW_HEIGHT - 1])
            t.press("esc")
            assertEquals(FlowScreen.Services, state.screen)
        }
    }

    @Test
    fun menuOpensCentredBelowTheHeaderAndClosesWithEscape() {
        for (w in FLOW_WIDTHS) {
            val (t, state) = flow(w)
            t.press("m")
            assertEquals(FlowScreen.Menu, state.screen)
            assertNull(t.find("api-gateway"), "the menu screen hides the table")
            val lines = t.lines()
            val top = lines.indexOfFirst { "╭" in it }
            assertEquals(2, top, "menu top row at $w:\n${t.text}")
            val left = lines[top].indexOf('╭')
            val right = lines[top].lastIndexOf('╮')
            assertEquals((w - (right - left + 1)) / 2, left, "menu centred at $w:\n${t.text}")
            for (item in listOf("New file", "Open…", "Save", "Export", "Quit")) t.at(item)
            assertTrue(lines.any { "├" in it }, "separator")
            val first = t.at("New file")
            assertEquals(Color.Magenta, t.render().style(first.x, first.y).bg, "first item highlighted")
            t.press("esc")
            assertEquals(FlowScreen.Services, state.screen)
            t.at("api-gateway")
        }
    }

    @Test
    fun paletteFiltersAndShowsNoMatches() {
        for (w in FLOW_WIDTHS) {
            val (t, state) = flow(w)
            t.press("p")
            assertEquals(FlowScreen.Commands, state.screen)
            assertEquals(2, t.at("Commands").y, "palette top at $w")
            t.at("Type a command...")
            t.at("6/6")
            val top = t.lines()[2]
            assertEquals((w - 56) / 2, top.indexOf('╭'), "palette centred at $w")
            for (cmd in listOf("Save", "Open recent", "Toggle sidebar", "Search in files", "Settings")) t.at(cmd)

            t.type("sav")
            t.at("2/6")
            t.at("Save as…")
            assertNull(t.find("Settings"))

            repeat(3) { t.press("backspace") }
            t.at("6/6")

            t.type("zzz")
            t.at("No matches")
            t.at("0/6")

            t.press("esc")
            assertEquals(FlowScreen.Services, state.screen)
        }
    }

    @Test
    fun numberKeysPickTheViewportWidth() {
        val (t, state) = flow(80, termWidth = 140)
        for ((key, w) in listOf("1" to 60, "3" to 140, "2" to 80)) {
            t.press(key)
            assertEquals(w, state.width)
            // The key hints start at the viewport's left edge; the viewport is centred.
            val hints = t.lines()[FLOW_HEIGHT - 1]
            assertEquals((140 - w) / 2, hints.indexOfFirst { !it.isWhitespace() }, "viewport $w")
        }
    }

    @Test
    fun aViewportWiderThanTheTerminalShrinksToIt() {
        val (t, _) = flow(140, termWidth = 60)
        assertEquals((60 - SERVICE_TABLE_WIDTH) / 2 + 2, t.at("Service").x)
        assertTrue("Size" in t.lines()[FLOW_HEIGHT - 1])
    }

    @Test
    fun monoAndAsciiThemesKeepEveryScreen() {
        val themes = listOf(Theme.Mono, Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii))
        for (theme in themes) for (w in FLOW_WIDTHS) {
            val (t, _) = flow(w, theme)
            // render() reuses its buffer, so keep a copy of each screen.
            val screens = ArrayList<Buffer>()
            fun shot() { screens += t.render().copyOf() }
            shot()
            t.press("down"); shot()
            t.press("esc", "m"); shot()
            t.press("esc", "p"); shot()
            t.type("sav"); shot()
            repeat(3) { t.press("backspace") }; t.type("zzz"); shot()
            assertEquals(6, screens.map { it.toPlainText() }.toSet().size, "six distinct screens at $w")
            for (b in screens) for (y in 0 until b.height) for (x in 0 until b.width) {
                val st = b.style(x, y)
                if (theme == Theme.Mono) {
                    assertTrue(st.fg in listOf(null, Color.Default) && st.bg in listOf(null, Color.Default), "colour under Theme.Mono at $x,$y")
                } else {
                    val s = b.symbol(x, y)
                    assertTrue(s.all { it.code < 0x7f || it == '…' || it == '⇧' || it == '↑' || it == '↓' }, "'$s' under Glyphs.Ascii")
                }
            }
        }
    }
}
