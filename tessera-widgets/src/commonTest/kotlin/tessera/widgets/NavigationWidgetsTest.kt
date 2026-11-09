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
import tessera.ui.Modifier
import tessera.ui.Theme
import tessera.ui.testing.UiTester

class NavigationWidgetsTest {
    private val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)

    private fun UiTester.lines(): List<String> = text.lines()

    private fun UiTester.row(y: Int = 0): String = lines()[y].trimEnd()

    // ---- breadcrumbs --------------------------------------------------------------------------------------

    private val path = listOf("Home", "Projects", "Tessera", "src", "main")

    @Test
    fun breadcrumbsRenderWithThemeSeparator() {
        val t = UiTester(40, 1) { breadcrumbs(listOf("Home", "Projects", "Tessera"), onSelect = {}) }
        assertEquals("Home › Projects › Tessera", t.row())
        val a = UiTester(40, 1, ascii) { breadcrumbs(listOf("Home", "Projects", "Tessera"), onSelect = {}) }
        assertEquals("Home > Projects > Tessera", a.row())
        val custom = UiTester(40, 1, ascii) { breadcrumbs(listOf("a", "b"), onSelect = {}, separator = "/") }
        assertEquals("a / b", custom.row())
    }

    @Test
    fun breadcrumbsStyleCurrentAndOthers() {
        val t = UiTester(40, 1) { breadcrumbs(listOf("Home", "Projects", "Tessera"), onSelect = {}) }
        val buf = t.render()
        // Focused by default: the cursor starts on the parent of the current crumb.
        assertEquals(Color.Magenta, buf.style(0, 0).fg)
        assertEquals(Color.Magenta, buf.style(7, 0).bg, "the cursor crumb uses the selection style")
        assertTrue(buf.style(18, 0).isBold, "the current crumb is strong")
        assertNull(buf.style(18, 0).bg)
        assertEquals(Color.BrightBlack, buf.style(5, 0).fg, "separators are muted")
    }

    @Test
    fun breadcrumbsKeysMoveCursorAndActivate() {
        var picked = -1
        val t = UiTester(40, 1, ascii) { breadcrumbs(listOf("Home", "Projects", "Tessera"), onSelect = { picked = it }) }
        assertNotNull(t.focusedKey)
        t.press("enter")
        assertEquals(1, picked)
        t.press("left", "space")
        assertEquals(0, picked)
        t.press("left", "enter")
        assertEquals(0, picked, "the cursor stops at the first crumb")
        t.press("right", "right", "right", "enter")
        assertEquals(1, picked, "the current crumb is never under the cursor")
        t.press("home", "enter")
        assertEquals(0, picked)
        t.press("end", "enter")
        assertEquals(1, picked)
        assertTrue(t.runtime.hints.any { it.description == "open" })
    }

    @Test
    fun breadcrumbsClickActivatesAllButCurrent() {
        var picked = -1
        val t = UiTester(40, 1, ascii) { breadcrumbs(listOf("Home", "Projects", "Tessera"), onSelect = { picked = it }) }
        t.click("Home")
        assertEquals(0, picked)
        picked = -1
        t.click("Tessera")
        assertEquals(-1, picked)
        t.click(5, 0) // the separator
        assertEquals(-1, picked)
        t.click("Projects")
        assertEquals(1, picked)
    }

    @Test
    fun breadcrumbsCollapseTheMiddleWhenNarrow() {
        val t = UiTester(23, 1, ascii) { breadcrumbs(path, onSelect = {}) }
        assertEquals("Home > ... > src > main", t.row())
        t.resize(33, 1)
        assertEquals("Home > ... > src > main", t.row())
        t.resize(38, 1)
        assertEquals("Home > Projects > Tessera > src > main", t.row())
        t.resize(17, 1)
        assertEquals("Home > ... > main", t.row())
        t.resize(10, 1)
        assertEquals("... > main", t.row())
        t.resize(6, 1)
        assertEquals("main", t.row())
    }

    @Test
    fun breadcrumbsKeepTheCursorCrumbVisibleOrMarkTheEllipsis() {
        var picked = -1
        val t = UiTester(33, 1, ascii) { breadcrumbs(path, onSelect = { picked = it }) }
        t.press("left")
        assertEquals("Home > ... > Tessera > src > main", t.row())
        t.resize(23, 1)
        assertEquals("Home > ... > src > main", t.row())
        assertEquals(Color.Magenta, t.render().style(7, 0).bg, "the ellipsis hides the cursor crumb")
        t.press("enter")
        assertEquals(2, picked)
    }

    @Test
    fun breadcrumbsDisabledAndDegenerateLists() {
        var picked = -1
        val t = UiTester(30, 1, ascii) { breadcrumbs(listOf("Home", "Docs"), onSelect = { picked = it }, enabled = false) }
        assertNull(t.focusedKey)
        t.press("enter")
        t.click("Home")
        assertEquals(-1, picked)
        assertEquals(Color.BrightBlack, t.render().style(0, 0).fg)

        val one = UiTester(30, 1, ascii) { breadcrumbs(listOf("Home"), onSelect = {}) }
        assertNull(one.focusedKey)
        assertEquals("Home", one.row())

        val none = UiTester(30, 1, ascii) { breadcrumbs(emptyList(), onSelect = {}) }
        assertEquals("", none.row())
    }

    @Test
    fun breadcrumbsHandleWideCharacters() {
        var picked = -1
        val t = UiTester(30, 1, ascii) { breadcrumbs(listOf("家", "文書", "報告書"), onSelect = { picked = it }) }
        assertEquals("家 > 文書 > 報告書", t.row())
        t.click(5, 0)
        assertEquals(1, picked)
    }

    @Test
    fun breadcrumbsUnderlineTheHoveredCrumb() {
        val t = UiTester(40, 1, ascii) { breadcrumbs(listOf("Home", "Projects", "Tessera"), onSelect = {}) }
        assertFalse(t.render().style(1, 0).isUnderline)
        t.moveMouse(1, 0)
        assertTrue(t.render().style(1, 0).isUnderline)
        assertFalse(t.render().style(19, 0).isUnderline, "the current crumb is not a link")
    }

    @Test
    fun breadcrumbsClickTheCrumbDrawnUnderThePointer() {
        // Focusing the trail on the press brings the cursor crumb back into view and moves the others;
        // the click still goes to the crumb that was under the pointer.
        var picked = -1
        val t = UiTester(33, 5, ascii) {
            column {
                breadcrumbs(path, onSelect = { picked = it })
                button("Other") {}
            }
        }
        t.press("left", "tab")
        assertEquals("Home > ... > src > main", t.row())
        t.click(13, 0)
        assertEquals(3, picked)
        assertEquals("Home > ... > src > main", t.row())
        assertEquals(Color.Magenta, t.render().style(13, 0).bg, "the cursor follows the click")
    }

    @Test
    fun breadcrumbsTooNarrowForTheCursorIgnoreKeys() {
        var picked = -1
        val t = UiTester(6, 1, ascii) { breadcrumbs(path, onSelect = { picked = it }) }
        assertEquals("main", t.row())
        t.press("left", "enter")
        assertEquals(-1, picked, "the cursor is not on screen, so Enter does nothing")
        t.resize(8, 1)
        assertEquals("... main", t.row(), "the ellipsis stays, without the separator, while a label fits")
        assertEquals(Color.Magenta, t.render().style(0, 0).bg)
        t.press("enter")
        assertEquals(3, picked)
        val u = UiTester(6, 1) { breadcrumbs(path, onSelect = {}) }
        assertEquals("… main", u.row())
        u.resize(4, 1)
        assertEquals("… m…", u.row())
        u.resize(3, 1)
        assertEquals("ma…", u.row())
    }

    @Test
    fun breadcrumbsResetTheCursorForANewTrail() {
        var p = path
        var picked = -1
        val t = UiTester(60, 1, ascii) { breadcrumbs(p, onSelect = { picked = it; p = p.take(it + 1) }) }
        t.press("left", "left", "enter")
        assertEquals(1, picked)
        assertEquals("Home > Projects", t.row())
        p = listOf("Home", "Projects", "Tessera", "src")
        assertEquals("Home > Projects > Tessera > src", t.row())
        t.press("enter")
        assertEquals(2, picked, "the cursor starts again at the parent of the current crumb")
    }

    @Test
    fun breadcrumbsLinksDifferFromTheCurrentCrumbInMono() {
        val t = UiTester(40, 1, Theme.Mono.copy(glyphs = Glyphs.Ascii)) {
            breadcrumbs(listOf("Home", "Projects", "Tessera"), onSelect = {})
        }
        val buf = t.render()
        assertTrue(buf.style(0, 0).isUnderline, "a crumb that leads back is underlined")
        assertTrue(buf.style(7, 0).isReverse, "the cursor crumb")
        assertFalse(buf.style(18, 0).isUnderline, "the current crumb is not")
        assertTrue(buf.style(18, 0).isBold)
        val c = UiTester(40, 1, ascii) { breadcrumbs(listOf("Home", "Projects", "Tessera"), onSelect = {}) }
        assertFalse(c.render().style(0, 0).isUnderline, "with colors the accent alone marks a link")
    }

    // ---- pagination ---------------------------------------------------------------------------------------

    @Test
    fun paginationRendersAllPagesWhenTheyFit() {
        val t = UiTester(30, 1, ascii) { pagination(0, 5, onPage = {}) }
        assertEquals("< 1 2 3 4 5 >", t.row())
        val buf = t.render()
        assertEquals(Color.Magenta, buf.style(2, 0).bg, "the current page is selected")
        assertEquals(Color.Magenta, buf.style(1, 0).bg, "the highlight takes in the space before")
        assertEquals(Color.Magenta, buf.style(3, 0).bg, "and after")
        assertEquals(Color.BrightBlack, buf.style(0, 0).fg, "previous is muted on the first page")
        assertTrue(buf.style(12, 0).fg != Color.BrightBlack, "next is live")
        val u = UiTester(30, 1) { pagination(0, 3, onPage = {}) }
        assertEquals("← 1 2 3 →", u.row())
    }

    @Test
    fun paginationWindowsLongRanges() {
        var page = 5
        val t = UiTester(40, 1, ascii) { pagination(page, 20, onPage = { page = it }) }
        assertEquals("< 1 ... 5 6 7 ... 20 >", t.row())
        page = 0
        assertEquals("< 1 2 3 4 5 ... 20 >", t.row())
        page = 19
        assertEquals("< 1 ... 16 17 18 19 20 >", t.row())
        page = 3
        assertEquals("< 1 2 3 4 5 ... 20 >", t.row())
        page = 4
        assertEquals("< 1 ... 4 5 6 ... 20 >", t.row())
        val wide = UiTester(40, 1, ascii) { pagination(5, 20, onPage = {}, maxButtons = 9) }
        assertEquals("< 1 ... 4 5 6 7 8 ... 20 >", wide.row())
    }

    @Test
    fun paginationKeys() {
        var page = 0
        var calls = 0
        val t = UiTester(40, 1, ascii) { pagination(page, 20, onPage = { page = it; calls++ }) }
        t.press("left")
        assertEquals(0, calls, "no previous page")
        t.press("right")
        assertEquals(1, page)
        t.press("end")
        assertEquals(19, page)
        t.press("right")
        assertEquals(19, page)
        assertEquals(2, calls)
        t.press("home")
        assertEquals(0, page)
        assertTrue(t.runtime.hints.any { it.description == "page" })
    }

    @Test
    fun paginationClicks() {
        var page = 0
        val t = UiTester(40, 1, ascii) { pagination(page, 20, onPage = { page = it }) }
        t.click("20")
        assertEquals(19, page)
        assertEquals("< 1 ... 16 17 18 19 20 >", t.row())
        t.click(0, 0)
        assertEquals(18, page)
        t.click("...")
        assertEquals(18, page, "an ellipsis is not a button")
        val next = t.row().lastIndexOf('>')
        t.click(next, 0)
        assertEquals(19, page)
    }

    @Test
    fun paginationShrinksWhenNarrow() {
        val t = UiTester(13, 1, ascii) { pagination(5, 20, onPage = {}) }
        assertEquals("< 5 6 7 8 >", t.row())
        t.resize(5, 1)
        assertEquals("< 6 >", t.row())
        t.resize(3, 1)
        assertEquals("6", t.row())
    }

    @Test
    fun paginationEdgeCounts() {
        val none = UiTester(20, 1, ascii) { pagination(0, 0, onPage = {}) }
        assertEquals("< >", none.row())
        assertNull(none.focusedKey)
        val one = UiTester(20, 1, ascii) { pagination(0, 1, onPage = {}) }
        assertEquals("< 1 >", one.row())
        assertNull(one.focusedKey)
        var page = 99
        val clamped = UiTester(20, 1, ascii) { pagination(page, 3, onPage = { page = it }) }
        assertEquals(Color.Magenta, clamped.render().style(6, 0).bg, "an out-of-range page clamps to the last")
        clamped.press("left")
        assertEquals(1, page)
    }

    @Test
    fun paginationDisabledAndMono() {
        var page = 2
        val t = UiTester(20, 1, ascii) { pagination(page, 5, onPage = { page = it }, enabled = false) }
        assertNull(t.focusedKey)
        t.press("right")
        t.click("4")
        assertEquals(2, page)
        val m = UiTester(20, 1, Theme.Mono.copy(glyphs = Glyphs.Ascii)) { pagination(1, 3, onPage = {}) }
        assertTrue(m.render().style(4, 0).isReverse)
        assertFalse(m.render().style(6, 0).isReverse)
    }

    @Test
    fun paginationShowsFocusWithoutArrows() {
        val focused = UiTester(3, 1, ascii) { pagination(5, 20, onPage = {}) }
        assertEquals("6", focused.row())
        assertNotNull(focused.focusedKey)
        assertTrue(focused.render().style(0, 0).isUnderline, "the current page carries the focus")
        val other = UiTester(3, 2, ascii) {
            column {
                link("x") {}
                pagination(5, 20, onPage = {})
            }
        }
        assertEquals("6", other.row(1))
        assertFalse(other.render().style(0, 1).isUnderline)
        assertEquals(Color.Magenta, other.render().style(0, 1).bg, "still the selected page")
        val wide = UiTester(13, 1, ascii) { pagination(5, 20, onPage = {}) }
        assertFalse(wide.render().style(4, 0).isUnderline, "with arrows, they show the focus")
    }

    // ---- collapsible --------------------------------------------------------------------------------------

    @Test
    fun collapsibleTogglesWithKeysAndClick() {
        var open = false
        val t = UiTester(30, 4, ascii) {
            collapsible("Advanced", open, onToggle = { open = it }) { text("Verbose") }
        }
        assertEquals("> Advanced", t.row(0))
        assertEquals("", t.row(1))
        t.press("enter")
        assertTrue(open)
        assertEquals("v Advanced", t.row(0))
        assertEquals("  Verbose", t.row(1))
        t.press("right")
        assertTrue(open)
        t.press("left")
        assertFalse(open)
        t.press("left")
        assertFalse(open)
        t.press("right")
        assertTrue(open)
        t.press("space")
        assertFalse(open)
        t.click("Advanced")
        assertTrue(open)
        assertTrue(t.runtime.hints.any { it.description == "collapse" })
    }

    @Test
    fun collapsibleContentIsFocusableWhenExpanded() {
        var checked = false
        val t = UiTester(30, 4, ascii) {
            collapsible("Options", true, onToggle = {}) { checkbox(checked, "Debug") { checked = it } }
        }
        assertEquals("  [ ] Debug", t.row(1))
        t.press("tab", "space")
        assertTrue(checked)
    }

    @Test
    fun collapsibleUnicodeNarrowAndDisabled() {
        val u = UiTester(20, 2) { collapsible("Title", false, onToggle = {}) { text("x") } }
        assertEquals("▸ Title", u.row())
        val narrow = UiTester(6, 2, ascii) { collapsible("Advanced", false, onToggle = {}) {} }
        assertEquals("> A...", narrow.row())
        var toggled = false
        val d = UiTester(20, 2, ascii) { collapsible("Locked", true, onToggle = { toggled = true }, enabled = false) { text("body") } }
        assertNull(d.focusedKey)
        d.click("Locked")
        d.press("enter")
        assertFalse(toggled)
        assertEquals("  body", d.row(1))
    }

    @Test
    fun collapsibleFocusIsVisibleInMono() {
        val t = UiTester(20, 2, Theme.Mono) { collapsible("Title", false, onToggle = {}) {} }
        assertTrue(t.render().style(2, 0).isReverse)
    }

    // ---- stepper ------------------------------------------------------------------------------------------

    private val steps = listOf("Plan", "Build", "Deploy")

    @Test
    fun stepperRendersStates() {
        val t = UiTester(40, 1) { stepper(steps, current = 1) }
        assertEquals("✓ Plan ─── ● Build ─── ○ Deploy", t.row())
        assertNull(t.focusedKey)
        val buf = t.render()
        assertEquals(Color.Green, buf.style(0, 0).fg)
        assertEquals(Color.Magenta, buf.style(11, 0).fg)
        assertTrue(buf.style(11, 0).isBold)
        assertEquals(Color.BrightBlack, buf.style(23, 0).fg)
        val a = UiTester(40, 1, ascii) { stepper(steps, current = 1) }
        assertEquals("v Plan --- * Build --- o Deploy", a.row())
    }

    @Test
    fun stepperShowsErrorsAndEnds() {
        val t = UiTester(40, 1, ascii) { stepper(steps, current = 1, errorAt = 1) }
        assertEquals("v Plan --- x Build --- o Deploy", t.row())
        assertEquals(Color.Red, t.render().style(11, 0).fg)
        val done = UiTester(40, 1, ascii) { stepper(steps, current = 3) }
        assertEquals("v Plan --- v Build --- v Deploy", done.row())
        val none = UiTester(40, 1, ascii) { stepper(steps, current = -1) }
        assertEquals("o Plan --- o Build --- o Deploy", none.row())
        val empty = UiTester(40, 1, ascii) { stepper(emptyList(), current = 0) }
        assertEquals("", empty.row())
    }

    @Test
    fun stepperShrinksWhenNarrow() {
        val t = UiTester(27, 1, ascii) { stepper(steps, current = 1) }
        assertEquals("v Plan - * Build - o Deploy", t.row())
        t.resize(15, 1)
        assertEquals("v - * Build - o", t.row())
        t.resize(14, 1)
        assertEquals("v - * B... - o", t.row())
        t.resize(13, 1)
        assertEquals("v - * - o", t.row(), "a label cut down to the ellipsis is dropped")
        t.resize(9, 1)
        assertEquals("v - * - o", t.row())
        t.resize(5, 1)
        assertEquals("v * o", t.row())
    }

    @Test
    fun stepperKeepsACharacterOfACutWideLabel() {
        val wide = listOf("計画", "構築する", "配備")
        val t = UiTester(12, 1) { stepper(wide, current = 1) }
        assertEquals("✓ ─ ● ─ ○", t.row(), "two cells hold only the ellipsis, so the label goes")
        t.resize(13, 1)
        assertEquals("✓ ─ ● 構… ─ ○", t.row())
    }

    @Test
    fun stepperVerticalStaysInsideItsHeight() {
        val t = UiTester(10, 5, ascii) {
            column {
                stepper(listOf("A", "B", "C"), current = 1, vertical = true,
                    modifier = Modifier.height(3).padding(top = 0, right = 0, bottom = 1, left = 0))
                text("after")
            }
        }
        assertEquals(listOf("v A", "|", "", "after"), t.lines().take(4).map { it.trimEnd() })
    }

    @Test
    fun stepperVertical() {
        val t = UiTester(20, 6, ascii) { stepper(steps, current = 2, errorAt = 2, vertical = true) }
        assertEquals(listOf("v Plan", "|", "v Build", "|", "x Deploy", ""), t.lines().take(6).map { it.trimEnd() })
    }

    // ---- link ---------------------------------------------------------------------------------------------

    @Test
    fun linkActivatesWithEnterAndClick() {
        var clicks = 0
        val t = UiTester(20, 1, ascii) { link("Docs") { clicks++ } }
        assertEquals("Docs", t.row())
        assertNotNull(t.focusedKey)
        t.press("enter")
        assertEquals(1, clicks)
        t.press("space")
        assertEquals(2, clicks, "Space follows a link too, like a button")
        t.click("Docs")
        assertEquals(3, clicks)
        assertTrue(t.runtime.hints.any { it.description == "open" })
    }

    @Test
    fun linkStyles() {
        val t = UiTester(20, 2, ascii) {
            column {
                link("First") {}
                link("Second") {}
            }
        }
        val buf = t.render()
        assertTrue(buf.style(0, 0).isUnderline)
        assertEquals(Color.Magenta, buf.style(0, 0).bg, "focused link uses the selection")
        assertEquals(Color.Magenta, buf.style(0, 1).fg)
        assertTrue(buf.style(0, 1).isUnderline)
        assertFalse(buf.style(0, 1).isBold)
        t.moveMouse(1, 1)
        assertTrue(t.render().style(0, 1).isBold, "hover uses the strong accent")
        val mono = UiTester(20, 1, Theme.Mono) { link("Docs") {} }
        assertTrue(mono.render().style(0, 0).isReverse)
    }

    @Test
    fun disabledLinkAndTruncation() {
        var clicks = 0
        val t = UiTester(20, 1, ascii) { link("Docs", enabled = false) { clicks++ } }
        assertNull(t.focusedKey)
        t.press("enter")
        t.click("Docs")
        assertEquals(0, clicks)
        assertFalse(t.render().style(0, 0).isUnderline)
        val n = UiTester(5, 1) { link("Documentation") {} }
        assertEquals("Docu…", n.row())
    }

    // ---- kbd ----------------------------------------------------------------------------------------------

    @Test
    fun kbdDrawsAKeyCap() {
        val t = UiTester(20, 1) { kbd("Ctrl+S") }
        assertEquals(" Ctrl+S", t.row())
        val buf = t.render()
        assertTrue(buf.style(0, 0).isReverse)
        assertTrue(buf.style(7, 0).isReverse)
        assertFalse(buf.style(8, 0).isReverse)
        assertNull(t.focusedKey)
        val n = UiTester(5, 1) { kbd("Ctrl+S") }
        assertEquals(" Ct…", n.row())
    }
}
