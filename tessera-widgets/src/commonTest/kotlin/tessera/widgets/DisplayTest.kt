package tessera.widgets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.BorderStyle
import tessera.core.Color
import tessera.core.Glyphs
import tessera.core.Line
import tessera.ui.Intent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.ScreenCorner
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.testing.UiTester

class DisplayTest {
    private val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)

    private fun UiTester.line(y: Int): String = text.lines()[y]

    // ---- progress ---------------------------------------------------------------------------------------

    @Test
    fun progressBarIsSmoothWithPercent() {
        val t = UiTester(20, 1) { progressBar(0.5) }
        assertEquals("███████▌░░░░░░░  50%", t.line(0))
    }

    @Test
    fun progressBarAsciiUsesHashAndDash() {
        val t = UiTester(20, 1, ascii) { progressBar(0.5) }
        assertEquals("########-------  50%", t.line(0))
    }

    @Test
    fun progressBarThinAndLabel() {
        val thin = UiTester(8, 1) { progressBar(0.25, showPercent = false, style = ProgressStyle.Thin) }
        assertEquals("━━──────", thin.line(0))
        val labelled = UiTester(20, 1) { progressBar(1.0, label = "Copy") }
        assertEquals("Copy ██████████ 100%", labelled.line(0))
    }

    @Test
    fun progressBarClampsOutOfRangeValues() {
        val t = UiTester(10, 2) {
            column {
                progressBar(-3.0, showPercent = false)
                progressBar(Double.NaN, showPercent = false)
            }
        }
        assertEquals(listOf("░░░░░░░░░░", "░░░░░░░░░░"), t.text.lines())
    }

    @Test
    fun indeterminateProgressMoves() {
        val t = UiTester(20, 1) { progressBar(null) }
        val first = t.line(0)
        assertEquals("█████░░░░░░░░░░░░░░░", first)
        assertFalse("%" in first)
        t.advance(80)
        assertEquals("░█████░░░░░░░░░░░░░░", t.line(0))
    }

    @Test
    fun gaugeShowsValueAndThresholdColor() {
        val t = UiTester(20, 1) { gauge(63.0, label = "CPU") }
        assertEquals("CPU  ━━━━━━────  63%", t.line(0))
        assertEquals(Color.Yellow, t.render().style(5, 0).fg)
        val low = UiTester(20, 1) { gauge(10.0, label = "CPU") }
        assertEquals(Color.Green, low.render().style(5, 0).fg)
        val high = UiTester(20, 1) { gauge(95.0, label = "CPU") }
        assertEquals(Color.Red, high.render().style(5, 0).fg)
        val fixed = UiTester(20, 1) { gauge(95.0, label = "CPU", intent = Intent.Info) }
        assertEquals(Color.Cyan, fixed.render().style(5, 0).fg)
    }

    @Test
    fun gaugeWithUnitAndAlignedLabels() {
        val t = UiTester(24, 2) {
            column {
                gauge(3.5, max = 16.0, label = "Mem", unit = "G", labelWidth = 5, valueWidth = 4)
                gauge(1.0, max = 16.0, label = "Swap", unit = "G", labelWidth = 5, valueWidth = 4)
            }
        }
        assertTrue(t.line(0).startsWith("Mem    ━"), t.line(0))
        assertTrue(t.line(0).endsWith("3.5G"), t.line(0))
        assertTrue(t.line(1).startsWith("Swap   ━"), t.line(1))
        assertTrue(t.line(1).endsWith("  1G"), t.line(1))
        assertEquals(t.line(0).lastIndexOf('─'), t.line(1).lastIndexOf('─'), "tracks share one width")
    }

    // ---- charts -----------------------------------------------------------------------------------------

    @Test
    fun sparklineRisesToTheRight() {
        val t = UiTester(9, 1) { sparkline((0..8).map { it.toDouble() }) }
        val row = t.line(0)
        assertEquals(9, row.length)
        assertEquals('▁', row.first())
        assertEquals('█', row.last())
    }

    @Test
    fun sparklineRightAlignsAndKeepsNewest() {
        val short = UiTester(6, 1) { sparkline(listOf(1.0, 2.0)) }
        assertEquals("    ▁█", short.line(0))
        val long = UiTester(3, 1) { sparkline(listOf(9.0, 9.0, 0.0, 1.0, 2.0)) }
        assertEquals("▁▅█", long.line(0))
        val flat = UiTester(3, 1) { sparkline(listOf(5.0, 5.0, 5.0)) }
        assertEquals("▅▅▅", flat.line(0))
        val empty = UiTester(5, 1) { sparkline(emptyList()) }
        assertEquals("", empty.line(0))
    }

    @Test
    fun horizontalBarChart() {
        val t = UiTester(20, 2) { barChart(listOf("a" to 10.0, "bb" to 5.0)) }
        assertEquals("a  ██████████████ 10", t.line(0))
        assertEquals("bb ███████ 5", t.line(1))
    }

    @Test
    fun verticalBarChart() {
        val t = UiTester(10, 6) {
            barChart(listOf("x" to 4.0, "y" to 8.0), horizontal = false, barWidth = 1, modifier = Modifier.height(6))
        }
        assertEquals(listOf("  8", "  █", "4 █", "█ █", "█ █", "x y"), t.text.lines())
    }

    // ---- spinner, badge ---------------------------------------------------------------------------------

    @Test
    fun spinnerAnimates() {
        val t = UiTester(20, 1) { spinner("Load") }
        assertEquals("⠋ Load", t.line(0))
        t.advance(80)
        assertEquals("⠙ Load", t.line(0))
        t.advance(800)
        assertEquals("⠙ Load", t.line(0))
    }

    @Test
    fun spinnerUsesAsciiFrames() {
        val t = UiTester(20, 1, ascii) { spinner("Load") }
        assertEquals("| Load", t.line(0))
        t.advance(80)
        assertEquals("/ Load", t.line(0))
    }

    @Test
    fun badgesFilledAndOutline() {
        val t = UiTester(20, 1) {
            row(gap = 1) {
                badge("NEW")
                badge("beta", variant = BadgeVariant.Outline, intent = Intent.Info)
            }
        }
        assertEquals(" NEW  [beta]", t.line(0))
        val buf = t.render()
        assertEquals(Color.Magenta, buf.style(1, 0).bg)
        assertEquals(Color.Black, buf.style(1, 0).fg)
        assertEquals(Color.Cyan, buf.style(6, 0).fg)
        val mono = UiTester(10, 1, Theme.Mono) { badge("NEW", Intent.Success) }
        assertTrue(mono.render().style(1, 0).isReverse)
    }

    // ---- key hints, status bar, divider -----------------------------------------------------------------

    @Test
    fun keyHintsShowFocusedHints() {
        val t = UiTester(40, 3) {
            column {
                button("OK") {}
                keyHints()
            }
            onKey("q", "quit") {}
        }
        assertEquals("↵ ok · q quit", t.line(1))
    }

    @Test
    fun keyHintsDropWhatDoesNotFit() {
        val hints = listOf(KeyHint("a", "alpha"), KeyHint("b", "beta"))
        assertEquals("a alpha", UiTester(10, 1) { keyHints(hints = hints) }.line(0))
        assertEquals("a a…", UiTester(4, 1) { keyHints(hints = hints) }.line(0))
        assertEquals("a alpha . b beta", UiTester(30, 1, ascii) { keyHints(hints = hints) }.line(0))
    }

    @Test
    fun statusBarAlignsBothSides() {
        val t = UiTester(20, 1) { statusBar("left", "right") }
        assertEquals(" left         right", t.line(0))
        assertTrue(t.render().style(19, 0).isReverse)
        val colored = UiTester(20, 1) { statusBar(Line("x", Theme.Default.accent), Line.Empty) }
        assertNull(colored.render().style(1, 0).fg)
        val plain = UiTester(20, 1) { statusBar("left", "right", style = StatusBarStyle.Plain) }
        assertFalse(plain.render().style(19, 0).isReverse)
        assertEquals(" left         right", plain.line(0))
    }

    @Test
    fun dividers() {
        assertEquals("── Opts ────────────", UiTester(20, 1) { divider("Opts") }.line(0))
        assertEquals("-- Opts ------------", UiTester(20, 1, ascii) { divider("Opts") }.line(0))
        val t = UiTester(10, 3) {
            row(modifier = Modifier.height(3)) {
                text("a")
                divider(vertical = true)
                text("b")
            }
        }
        assertEquals(listOf("a│b", " │", " │"), t.text.lines())
    }

    // ---- dialog -----------------------------------------------------------------------------------------

    @Test
    fun dialogButtonsAndDismiss() {
        var open = true
        var result = ""
        val t = UiTester(60, 15) {
            button("Main") {}
            if (open) {
                dialog(
                    "Settings",
                    onDismiss = { open = false; result = "dismissed" },
                    buttons = listOf(
                        DialogButton("Cancel") { result = "cancel"; open = false },
                        DialogButton("Save", Intent.Accent) { result = "save"; open = false },
                    ),
                ) {
                    text("Body text")
                }
            }
        }
        val screen = t.text
        assertTrue("Settings" in screen && "Body text" in screen && "[ Cancel ]" in screen && "Save" in screen, screen)
        assertTrue(t.focusedKey!!.endsWith("button0"), t.focusedKey)
        t.press("right")
        assertTrue(t.focusedKey!!.endsWith("button1"), t.focusedKey)
        t.press("right")
        assertTrue(t.focusedKey!!.endsWith("button0"), t.focusedKey)
        t.press("left", "enter")
        assertEquals("save", result)
        assertFalse("Settings" in t.text)

        open = true
        t.render()
        t.press("esc")
        assertEquals("dismissed", result)
        assertFalse(open)
    }

    @Test
    fun confirmDialogStartsOnCancel() {
        var open = true
        var confirmed = 0
        val t = UiTester(60, 12) {
            if (open) {
                confirmDialog(
                    "Delete?",
                    "This cannot be undone.",
                    onConfirm = { confirmed++; open = false },
                    onDismiss = { open = false },
                    confirmLabel = "Delete",
                    intent = Intent.Danger,
                )
            }
        }
        assertTrue("This cannot be undone." in t.text)
        t.press("tab", "enter")
        assertEquals(1, confirmed)
        assertFalse(open)
        open = true
        t.render()
        t.press("enter")
        assertEquals(1, confirmed)
        assertFalse(open)
    }

    // ---- toasts -----------------------------------------------------------------------------------------

    @Test
    fun toastsExpireOnTheUiClock() {
        val toasts = ToastState()
        val t = UiTester(50, 12) {
            text("main")
            toasts(toasts)
        }
        toasts.show("Saved", Intent.Success)
        val p = t.find("Saved")
        assertNotNull(p)
        assertEquals(42, p.x)
        assertEquals(9, p.y)
        assertTrue("✓ Saved" in t.text)
        t.advance(ToastState.DEFAULT_TOAST_MILLIS - 1)
        assertNotNull(t.find("Saved"))
        t.advance(1)
        assertNull(t.find("Saved"))
        assertTrue(toasts.isEmpty)
    }

    @Test
    fun toastsStackNewestNearCornerAndDismissOnClick() {
        val toasts = ToastState(maxVisible = 2)
        val t = UiTester(50, 14) { toasts(toasts) }
        toasts.show("first", durationMillis = 0)
        toasts.show("second", Intent.Danger, durationMillis = 0)
        toasts.show("third", durationMillis = 0)
        val first = t.find("first")
        val second = t.find("second")
        assertNotNull(first)
        assertNotNull(second)
        assertNull(t.find("third"))
        assertTrue(first.y < second.y)
        t.advance(60_000)
        assertNotNull(t.find("first"))
        t.click("first")
        assertNull(t.find("first"))
        assertNotNull(t.find("third"))

        val top = ToastState()
        top.show("hello", durationMillis = 0)
        val tt = UiTester(40, 10) { toasts(top, corner = ScreenCorner.TopLeft) }
        assertEquals(2, tt.find("hello")!!.y)
    }

    // ---- menus ------------------------------------------------------------------------------------------

    private fun Ui.fileMenu(state: MenuState, pick: (String) -> Unit) {
        column {
            button("File") { state.toggle() }
            menu(
                state,
                listOf(
                    MenuItem("New", "^N") { pick("new") },
                    MenuItem.separator(),
                    MenuItem("Open") { pick("open") },
                    MenuItem("Off", enabled = false) { pick("off") },
                    MenuItem("Quit") { pick("quit") },
                ),
            )
        }
    }

    @Test
    fun menuKeyboardNavigation() {
        val state = MenuState()
        var picked = ""
        val t = UiTester(30, 10) { fileMenu(state) { picked = it } }
        t.press("enter")
        assertTrue(state.isOpen)
        val screen = t.text
        assertTrue("New" in screen && "^N" in screen && "Quit" in screen, screen)
        assertEquals(2, t.find("New")!!.y)
        assertEquals(0, state.highlighted)
        t.press("down")
        assertEquals(2, state.highlighted)
        t.press("down")
        assertEquals(4, state.highlighted)
        t.press("down")
        assertEquals(0, state.highlighted)
        t.press("up", "enter")
        assertEquals("quit", picked)
        assertFalse(state.isOpen)
        assertFalse("Open" in t.text)
        assertTrue(t.focusedKey!!.contains("ButtonNode"), t.focusedKey)

        t.press("enter")
        t.press("esc")
        assertFalse(state.isOpen)
        t.press("enter")
        t.press("o")
        assertEquals("open", picked)
    }

    @Test
    fun menuMouseHoverAndClick() {
        val state = MenuState()
        var picked = ""
        val t = UiTester(30, 10) { fileMenu(state) { picked = it } }
        t.click("File")
        assertTrue(state.isOpen)
        val open = t.find("Open")!!
        t.moveMouse(open.x, open.y)
        assertEquals(2, state.highlighted)
        assertEquals(Color.Magenta, t.render().style(open.x, open.y).bg)
        val off = t.find("Off")!!
        t.click(off.x, off.y)
        assertTrue(state.isOpen)
        assertEquals("", picked)
        t.click("Open")
        assertEquals("open", picked)
        assertFalse(state.isOpen)

        t.click("File")
        assertTrue(state.isOpen)
        t.click(25, 9)
        assertFalse(state.isOpen)
    }

    @Test
    fun menuBarOpensAndSwitchesMenus() {
        var picked = ""
        val t = UiTester(40, 10) {
            column {
                menuBar(
                    listOf(
                        "File" to listOf(MenuItem("Open") { picked = "open" }, MenuItem("Quit") { picked = "quit" }),
                        "Edit" to listOf(MenuItem("Copy", "^C") { picked = "copy" }),
                    ),
                )
                button("Body") {}
            }
        }
        assertEquals(" File  Edit", t.line(0))
        t.press("f10")
        assertTrue("Open" in t.text)
        t.press("right")
        assertTrue("Copy" in t.text && "Open" !in t.text, t.text)
        assertEquals(6, t.find("Copy")!!.x - 2)
        t.press("enter")
        assertEquals("copy", picked)
        assertFalse("Copy" in t.text)

        t.press("alt+f")
        t.press("down", "enter")
        assertEquals("quit", picked)

        t.click("Edit")
        assertTrue("Copy" in t.text)
        t.press("esc")
        assertFalse("Copy" in t.text)
    }

    // ---- robustness -------------------------------------------------------------------------------------

    private fun Ui.everything(toasts: ToastState, menu: MenuState) {
        column {
            progressBar(0.4, label = "下载中")
            progressBar(null)
            gauge(50.0, label = "CPU")
            sparkline(listOf(1.0, Double.NaN, 3.0))
            barChart(listOf("一" to 1.0, "b" to -2.0))
            barChart(listOf("一二三" to 1.0), horizontal = false)
            barChart(emptyList())
            spinner("処理中")
            badge("新しい")
            badge("x", variant = BadgeVariant.Outline)
            keyHints()
            statusBar("左側", "右側")
            divider("区切り")
            divider(vertical = true)
            button("m") { menu.toggle() }
            menu(menu, listOf(MenuItem("項目", "^X"), MenuItem.separator()))
            menuBar(listOf("ファイル" to emptyList(), "B" to listOf(MenuItem("b"))))
            menuBar(emptyList())
        }
        toasts(toasts)
        confirmDialog("確認", "メッセージ", onConfirm = {}, onDismiss = {})
    }

    @Test
    fun tinySizesAndWideCharactersDoNotCrash() {
        val toasts = ToastState()
        toasts.show("長いメッセージ ".repeat(10), Intent.Warning)
        val menu = MenuState()
        menu.open()
        for (theme in listOf(Theme.Default, Theme.Mono, ascii)) {
            for (w in 0..3) for (h in 0..3) {
                val t = UiTester(w, h, theme) { everything(toasts, menu) }
                t.render()
                t.press("down", "tab", "right")
                t.advance(100)
            }
            val big = UiTester(60, 40, theme) { everything(toasts, menu) }
            big.render()
            big.advance(500)
        }
    }

    @Test
    fun wideCharactersKeepAlignment() {
        val t = UiTester(20, 1) { progressBar(1.0, label = "下载中") }
        assertEquals("下载中 ████████ 100%", t.line(0))
        val b = UiTester(12, 1) { badge("新しい") }
        assertEquals(" 新しい", b.line(0))
        val s = MenuState().apply { open() }
        val m = UiTester(30, 6) {
            text("x")
            menu(s, listOf(MenuItem("開く", "^O")))
        }
        assertTrue("│ 開く" in m.text, m.text)
    }

    // ---- review: edge cases -----------------------------------------------------------------------------

    @Test
    fun nonFiniteNumbersDoNotCrash() {
        val g = UiTester(20, 1) { gauge(Double.POSITIVE_INFINITY, max = Double.POSITIVE_INFINITY, label = "x") }
        assertTrue(g.line(0).startsWith("x  ─"), g.line(0))
        val s = UiTester(5, 1) { sparkline(listOf(1.0, 2.0), min = Double.NEGATIVE_INFINITY) }
        assertEquals("   ▁█", s.line(0))
        val s2 = UiTester(5, 1) { sparkline(listOf(1.0, 2.0), min = Double.NEGATIVE_INFINITY, max = Double.POSITIVE_INFINITY) }
        assertEquals("   ▁█", s2.line(0))
        // The node is public: a NaN given to it directly must not crash either.
        val p = UiTester(10, 1) { add(ProgressBarNode(Double.NaN, null, true, Intent.Accent, ProgressStyle.Smooth, 0)) }
        assertEquals("░░░░░   0%", p.line(0))
        val thin = UiTester(10, 1) { add(ProgressBarNode(Double.NaN, null, false, Intent.Accent, ProgressStyle.Thin, 0)) }
        assertEquals("──────────", thin.line(0))
        val big = UiTester(30, 1) { barChart(listOf("a" to 1e20)) }
        assertTrue(big.line(0).startsWith("a"), big.line(0))
    }

    @Test
    fun progressShowsHundredPercentOnlyWhenDone() {
        assertTrue(UiTester(20, 1) { progressBar(0.999) }.line(0).endsWith(" 99%"))
        assertTrue(UiTester(20, 1) { progressBar(1.0) }.line(0).endsWith("100%"))
    }

    @Test
    fun gaugeKeepsTheValueWhenNarrow() {
        val t = UiTester(10, 1) { gauge(63.0, label = "CPU") }
        assertTrue(t.line(0).endsWith("63%"), t.line(0))
        assertTrue(t.line(0).contains('━'), t.line(0))
    }

    @Test
    fun verticalBarValuesAreNotCutIntoOtherNumbers() {
        val t = UiTester(10, 6) {
            barChart(listOf("a" to 1000.0), horizontal = false, barWidth = 3, modifier = Modifier.height(6))
        }
        assertFalse(t.text.lines().any { it.trim() == "100" }, t.text)
        assertEquals("10…", t.text.lines()[0].trim(), t.text)
    }

    @Test
    fun longMenuScrollsToTheHighlightedItem() {
        val state = MenuState().apply { open() }
        var picked = ""
        val items = (1..12).map { n -> MenuItem("Item $n") { picked = "Item $n" } }
        val t = UiTester(30, 6) {
            text("x")
            menu(state, items)
        }
        // 6 rows: the menu gets 4 inner rows at most.
        assertTrue("Item 1" in t.text, t.text)
        t.press("end")
        assertEquals(11, state.highlighted)
        assertTrue("Item 12" in t.text, t.text)
        assertFalse("Item 1 " in t.text, t.text)
        t.click("Item 10")
        assertEquals("Item 10", picked)

        state.open()
        t.render()
        t.press("up")
        assertTrue("Item 12" in t.text, t.text)
        t.press("home")
        assertTrue("Item 1 " in t.text, t.text)
        // The wheel moves the highlight without wrapping.
        val p = t.find("Item 2")!!
        repeat(20) { t.scroll(p.x, p.y, down = true) }
        assertEquals(11, state.highlighted)
        assertTrue("Item 12" in t.text, t.text)
    }

    @Test
    fun menuBarMnemonicsAreUnique() {
        var picked = ""
        val t = UiTester(40, 10) {
            column {
                menuBar(
                    listOf(
                        "File" to listOf(MenuItem("Open") { picked = "open" }),
                        "Format" to listOf(MenuItem("Bold") { picked = "bold" }),
                    ),
                )
            }
        }
        t.press("alt+f")
        assertTrue("Open" in t.text, t.text)
        t.press("enter")
        assertEquals("open", picked)
        // Only the title that owns the shortcut has its letter underlined.
        val buf = t.render()
        assertTrue(buf.style(1, 0).isUnderline)
        assertFalse(buf.style(7, 0).isUnderline)
    }

    @Test
    fun menuPagesAndShowsScrollArrows() {
        val state = MenuState().apply { open() }
        val items = (1..12).map { MenuItem("Item $it") }
        val t = UiTester(30, 6, ascii) {
            text("x")
            menu(state, items)
        }
        val lines = t.text.lines()
        assertFalse('^' in lines[0], lines[0])
        assertTrue(lines[5].trimEnd().endsWith("v+"), lines[5])
        t.press("pagedown")
        assertEquals(3, state.highlighted)
        t.press("pagedown", "pagedown", "pagedown", "pagedown")
        assertEquals(11, state.highlighted)
        assertTrue(t.text.lines()[0].trimEnd().endsWith("^+"), t.text)
        t.press("pageup")
        assertEquals(8, state.highlighted)
    }

    @Test
    fun disabledMenuItemsDifferInMono() {
        val state = MenuState().apply { open() }
        val t = UiTester(30, 6, Theme.Mono) {
            text("x")
            menu(state, listOf(MenuItem("On"), MenuItem("Off", enabled = false)))
        }
        val off = t.find("Off")!!
        assertTrue(t.render().style(off.x, off.y).isDim)
    }

    @Test
    fun tinyToastKeepsItsBorder() {
        val toasts = ToastState().apply { show("hi", durationMillis = 0) }
        val t = UiTester(3, 3) { toasts(toasts) }
        assertEquals("╭─╮", t.line(0))
        assertEquals("│ │", t.line(1))
    }

    @Test
    fun monoThemeStaysReadable() {
        val t = UiTester(20, 1, Theme.Mono) { progressBar(0.5) }
        assertEquals("███████▌░░░░░░░  50%", t.line(0))
        val state = MenuState()
        val m = UiTester(30, 8, Theme.Mono) {
            button("File") { state.toggle() }
            menu(state, listOf(MenuItem("One"), MenuItem("Two")))
        }
        m.press("enter")
        val one = m.find("One")!!
        assertTrue(m.render().style(one.x, one.y).isReverse)
        assertFalse(m.render().style(one.x, one.y + 1).isReverse)
    }
}
