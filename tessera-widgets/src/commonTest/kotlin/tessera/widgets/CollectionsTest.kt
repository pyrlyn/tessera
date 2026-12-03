package tessera.widgets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.BorderStyle
import tessera.core.Color
import tessera.core.Glyphs
import tessera.core.Line
import tessera.core.Style
import tessera.ui.Alignment
import tessera.ui.Modifier
import tessera.ui.Theme
import tessera.ui.testing.UiTester

class CollectionsTest {
    private fun items(n: Int): List<String> = (0 until n).map { "Item $it" }

    private fun UiTester.lines(): List<String> = text.lines()

    private val asciiMono = Theme.Mono.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)

    // ---- list -------------------------------------------------------------------------------------------

    @Test
    fun listKeyboardNavigation() {
        val state = ListState()
        val t = UiTester(20, 5) { list(state, items(20)) }
        t.press("down", "down", "j")
        assertEquals(3, state.selected)
        t.press("k")
        assertEquals(2, state.selected)
        t.press("end")
        assertEquals(19, state.selected)
        assertEquals(15, state.offset)
        assertTrue(t.lines()[4].contains("Item 19"), t.text)
        t.press("home")
        assertEquals(0, state.selected)
        assertEquals(0, state.offset)
        t.press("G")
        assertEquals(19, state.selected)
        t.press("g", "pgdn")
        assertEquals(4, state.selected)
        t.press("pgup", "up")
        assertEquals(0, state.selected)
    }

    @Test
    fun listSelectionBarWhenFocusedAndPointerWhenNot() {
        val state = ListState(selected = 1)
        val t = UiTester(20, 4) {
            column {
                list(state, listOf("a", "b", "c"), Modifier.height(3)) { item, _ -> Line(item, Style.fg(Color.Red)) }
                button("ok") {}
            }
        }
        val focused = t.render()
        assertEquals("  b", focused.row(1).trimEnd())
        // Full-row bar with an explicit foreground: the span's red is replaced.
        assertEquals(Theme.Default.selection.bg, focused.style(10, 1).bg)
        assertEquals(Theme.Default.selection.fg, focused.style(2, 1).fg)
        assertEquals(Color.Red, focused.style(2, 0).fg)
        t.press("tab")
        val blurred = t.render()
        assertEquals("▸ b", blurred.row(1).trimEnd())
        assertEquals(Theme.Default.selectionInactive.fg, blurred.style(2, 1).fg)
        assertNull(blurred.style(10, 1).bg)
    }

    @Test
    fun listMultiSelectAndActivate() {
        val state = ListState()
        var activated: String? = null
        val t = UiTester(20, 5) { list(state, listOf("a", "b", "c"), multiSelect = true, onActivate = { activated = it }) }
        t.press("space", "down", "down", "space")
        assertEquals(setOf(0, 2), state.checked)
        val lines = t.lines()
        assertEquals("  ● a", lines[0])
        assertEquals("  ○ b", lines[1])
        t.press("enter")
        assertEquals("c", activated)
        t.click(2, 1)
        assertEquals(setOf(0, 1, 2), state.checked)
    }

    @Test
    fun listWheelClickAndScrollbar() {
        val state = ListState()
        var activated: String? = null
        val t = UiTester(20, 5) { list(state, items(50), onActivate = { activated = it }) }
        t.scroll(3, 2, down = true)
        assertEquals(3, state.offset)
        assertEquals(0, state.selected)
        assertTrue(t.lines()[0].contains("Item 3"), t.text)
        t.click(5, 1)
        assertEquals(4, state.selected)
        assertNull(activated)
        t.click(5, 1)
        assertEquals("Item 4", activated)
        t.scroll(3, 2, down = false)
        assertEquals(0, state.offset)
        // Scrollbar: last column, thumb at the top.
        assertEquals("┃", t.render().symbol(19, 0))
        t.click(19, 4)
        assertEquals(45, state.offset)
    }

    @Test
    fun listEmptyStateAndCjkTruncation() {
        val t = UiTester(20, 3) { list(ListState(), emptyList<String>()) }
        assertEquals("  No items", t.lines()[0])
        val cjk = UiTester(10, 2) { list(ListState(), listOf("日本語のテキストです")) }
        assertEquals("  日本語…", cjk.lines()[0])
    }

    @Test
    fun listMonoAsciiTheme() {
        val state = ListState(selected = 2)
        val t = UiTester(20, 4, theme = asciiMono) {
            column {
                list(state, items(3), Modifier.height(3))
                button("ok") {}
            }
        }
        assertTrue(t.render().style(10, 2).isReverse)
        t.press("tab")
        assertEquals("> Item 2", t.lines()[2])
        assertTrue(t.render().style(2, 2).isUnderline)
    }

    @Test
    fun listOf10000ItemsBuildsOnlyVisibleRows() {
        var calls = 0
        val data = items(10_000)
        val state = ListState()
        val t = UiTester(30, 10) { list(state, data) { item, _ -> calls++; Line(item) } }
        calls = 0
        t.render()
        assertTrue(calls <= 10, "calls=$calls")
        t.press("end")
        assertTrue("Item 9999" in t.text)
        calls = 0
        repeat(200) {
            t.press("pgup")
            t.render()
        }
        assertTrue(calls <= 200 * 10, "calls=$calls")
        // A page is the viewport minus one row.
        assertEquals(9999 - 200 * 9, state.selected)
        assertTrue("Item 8199" in t.text)
    }

    // ---- table ------------------------------------------------------------------------------------------

    @Test
    fun tableStringRowOverloadMatchesLineRows() {
        // The string-row overload used to carry @JvmName("tableOfStrings"). That annotation
        // broke compileCommonMainKotlinMetadata (needed to publish), so it was removed.
        // This test keeps both overloads wired so a regression shows up in linuxX64Test.
        val cols = listOf(Column("Name"), Column("Role"))
        val stringRows = listOf(listOf("Ada", "Engineer"), listOf("Linus", "Maintainer"))
        val lineRows = stringRows.map { row -> row.map { Line(it) } }
        val fromStrings = UiTester(30, 5) { table(TableState(), cols, stringRows) }
        val fromLines = UiTester(30, 5) { table(TableState(), cols, lineRows) }
        assertEquals(fromLines.text, fromStrings.text)
        assertTrue("Ada" in fromStrings.text && "Engineer" in fromStrings.text)
    }

    @Test
    fun tableHeaderDividerAlignmentAndTruncation() {
        val state = TableState()
        val cols = listOf(Column("Name", ColumnWidth.Fixed(6)), Column("Size", ColumnWidth.Fixed(5), Alignment.End))
        val rows = listOf(listOf("alpha", "1"), listOf("verylongname", "22"))
        val t = UiTester(20, 5) { table(state, cols, rows) }
        val lines = t.lines()
        assertEquals("  Name     Size", lines[0])
        assertEquals("─".repeat(20), lines[1])
        assertEquals("  alpha       1", lines[2])
        assertEquals("  veryl…     22", lines[3])
        assertEquals(Theme.Default.selection.bg, t.render().style(0, 2).bg)
        t.press("down")
        assertEquals(1, state.selected)
        t.click(3, 2)
        assertEquals(0, state.selected)
    }

    @Test
    fun tableSortingByClickAndKeys() {
        val state = TableState()
        var sorted: Pair<Int, Boolean>? = null
        val cols = listOf(Column("Name"), Column("Size", align = Alignment.End))
        val rows = listOf(listOf("b", "2"), listOf("a", "1"))
        val t = UiTester(30, 6) { table(state, cols, rows, onSort = { c, asc -> sorted = c to asc }) }
        t.click("Size")
        assertEquals(1 to true, sorted)
        assertEquals(1, state.sortColumn)
        assertTrue(t.lines()[0].contains("Size ▴"), t.text)
        t.click("Size")
        assertEquals(1 to false, sorted)
        assertTrue(t.lines()[0].contains("Size ▾"), t.text)
        t.press("s")
        assertEquals(0 to true, sorted)
        t.press("S")
        assertEquals(0 to false, sorted)
        assertFalse(state.ascending)
    }

    @Test
    fun tableOf10000RowsReadsOnlyVisibleRows() {
        var gets = 0
        val big = object : AbstractList<List<Line>>() {
            override val size: Int get() = 10_000
            override fun get(index: Int): List<Line> {
                gets++
                return listOf(Line("row $index"), Line("$index"))
            }
        }
        val state = TableState()
        var activated = -1
        val cols = listOf(Column("Row", ColumnWidth.Fill()), Column("N", ColumnWidth.Fixed(6), Alignment.End))
        val t = UiTester(30, 12) { table(state, cols, big, onActivate = { activated = it }) }
        gets = 0
        t.render()
        assertTrue(gets <= 10, "gets=$gets")
        t.press("end")
        assertEquals(9999, state.selected)
        assertTrue("row 9999" in t.text)
        t.press("enter")
        assertEquals(9999, activated)
    }

    // ---- tree -------------------------------------------------------------------------------------------

    private val roots = listOf(
        TreeItem(
            "src",
            children = listOf(
                TreeItem("main", children = listOf(TreeItem("App.kt"), TreeItem("Util.kt"))),
                TreeItem("test", children = listOf(TreeItem("AppTest.kt"))),
            ),
        ),
        TreeItem("README.md"),
    )

    @Test
    fun treeDrawsGuides() {
        val state = TreeState(expanded = setOf("src", "main"))
        val t = UiTester(30, 8) { tree(state, roots) }
        val lines = t.lines()
        assertEquals("  ▾ src", lines[0])
        assertEquals("  ├─▾ main", lines[1])
        assertEquals("  │ ├── App.kt", lines[2])
        assertEquals("  │ └── Util.kt", lines[3])
        assertEquals("  └─▸ test", lines[4])
        assertEquals("    README.md", lines[5])

        val ascii = UiTester(30, 8, theme = asciiMono) { tree(TreeState(expanded = setOf("src", "main")), roots) }
        val al = ascii.lines()
        assertEquals("  +-v main", al[1])
        assertEquals("  | +-- App.kt", al[2])
        assertEquals("  +-> test", al[4])
    }

    @Test
    fun treeKeyboardExpandCollapseAndActivate() {
        val state = TreeState(expanded = setOf("src", "main"))
        var activated: String? = null
        val t = UiTester(30, 8) { tree(state, roots, onActivate = { activated = it.id }) }
        assertEquals("src", state.selectedId)
        t.press("down")
        assertEquals("main", state.selectedId)
        t.press("left")
        assertFalse(state.isExpanded("main"))
        t.press("left")
        assertEquals("src", state.selectedId)
        t.press("right")
        assertEquals("main", state.selectedId)
        t.press("right")
        assertTrue(state.isExpanded("main"))
        t.press("right")
        assertEquals("App.kt", state.selectedId)
        assertEquals(listOf("src", "main", "App.kt"), state.selectedPath)
        t.press("enter")
        assertEquals("App.kt", activated)
        // Collapsing an ancestor moves the selection to the deepest visible ancestor.
        state.collapse("src")
        t.render()
        assertEquals("src", state.selectedId)
        t.press("space")
        assertTrue(state.isExpanded("src"))
    }

    @Test
    fun treeClickOnTriangleToggles() {
        val state = TreeState(expanded = setOf("src", "main"))
        val t = UiTester(30, 8) { tree(state, roots) }
        t.click(4, 4)
        assertTrue(state.isExpanded("test"))
        assertEquals("test", state.selectedId)
        assertTrue(t.text.contains("AppTest.kt"))
        t.click(2, 0)
        assertFalse(state.isExpanded("src"))
        assertEquals(2, t.lines().count { it.isNotBlank() })
    }

    // ---- tabs -------------------------------------------------------------------------------------------

    @Test
    fun tabsKeyboardAndMouse() {
        var tab = 0
        val inner = ListState()
        val t = UiTester(30, 8) {
            tabs(listOf("Files", "Logs", "Help"), tab, onSelect = { tab = it }) { sel ->
                when (sel) {
                    0 -> list(inner, listOf("a", "b"))
                    1 -> text("log content")
                    else -> text("help content")
                }
            }
        }
        val lines = t.lines()
        assertEquals(" Files   Logs   Help", lines[0])
        assertEquals("━".repeat(7) + "─".repeat(23), lines[1])
        assertEquals("▸ a", lines[2])
        t.press("right")
        assertEquals(1, tab)
        assertTrue("log content" in t.text)
        t.press("left")
        assertEquals(0, tab)
        t.press("tab")
        assertTrue(t.focusedKey!!.contains("ListNode"), t.focusedKey)
        t.press("]")
        assertEquals(1, tab)
        assertTrue(t.focusedKey!!.contains("TabBarNode"), t.focusedKey)
        t.press("[")
        assertEquals(0, tab)
        t.press("ctrl+pgdn")
        assertEquals(1, tab)
        t.press("alt+3")
        assertEquals(2, tab)
        assertTrue("help content" in t.text)
        t.click("Logs")
        assertEquals(1, tab)
    }

    @Test
    fun tabsStateAndMonoTheme() {
        val state = TabsState()
        val t = UiTester(30, 4, theme = asciiMono) {
            tabs(state, listOf("One", "Two")) { sel -> text("content $sel") }
        }
        assertEquals("=".repeat(5) + "-".repeat(25), t.lines()[1])
        assertTrue(t.render().style(1, 0).isReverse)
        t.press("2")
        assertEquals(1, state.selected)
        assertTrue("content 1" in t.text)
    }

    // ---- log --------------------------------------------------------------------------------------------

    @Test
    fun logSticksToBottomAndCountsUnseenLines() {
        val log = LogState(maxLines = 100)
        val t = UiTester(30, 5) { logView(log) }
        repeat(10) { log.append(LogLevel.Info, "message $it") }
        var lines = t.lines()
        assertEquals("INF message 5", lines[0].trimEnd('│', '┃', ' '))
        assertEquals("INF message 9", lines[4].trimEnd('│', '┃', ' '))
        assertTrue(log.following)
        t.press("pgup")
        assertFalse(log.following)
        assertEquals(1, log.offset)
        log.append(LogLevel.Error, "boom")
        log.append("plain")
        lines = t.lines()
        assertEquals("INF message 1", lines[0].trimEnd('│', '┃', ' '))
        assertTrue(lines[4].contains("2 new lines ↓"), t.text)
        assertEquals(2, log.unseen)
        t.press("end")
        assertTrue(log.following)
        lines = t.lines()
        assertEquals("plain", lines[4].trimEnd('│', '┃', ' '))
        assertEquals("ERR boom", lines[3].trimEnd('│', '┃', ' '))
        assertEquals(Theme.Default.danger.fg, t.render().style(0, 3).fg)
    }

    @Test
    fun logWheelResumesFollowingAndIndicatorClick() {
        val log = LogState()
        val t = UiTester(30, 5) { logView(log) }
        repeat(20) { log.append("line $it") }
        t.render()
        assertEquals(15, log.offset)
        t.scroll(5, 2, down = false)
        assertFalse(log.following)
        assertEquals(12, log.offset)
        t.scroll(5, 2, down = true)
        assertTrue(log.following)
        t.scroll(5, 2, down = false)
        log.append("new")
        t.click("new line")
        assertTrue(log.following)
        assertEquals("new", t.lines()[4].trimEnd('│', '┃', ' '))
    }

    @Test
    fun logWrapsAndDropsOldLines() {
        val log = LogState(maxLines = 3)
        val t = UiTester(14, 6) { logView(log) }
        log.append(LogLevel.Warn, "alpha beta gamma delta")
        val lines = t.lines()
        assertEquals("WRN alpha", lines[0])
        assertEquals("    beta", lines[1])
        assertEquals("    gamma", lines[2])
        assertEquals("    delta", lines[3])
        repeat(5) { log.append("m$it") }
        assertEquals(3, log.size)
        assertEquals("m2", log.entries.first().line.plainText)
        assertEquals("No messages", UiTester(20, 2) { logView(LogState()) }.lines()[0])
    }

    // ---- edge cases -------------------------------------------------------------------------------------

    private fun UiTester.row(y: Int): String = lines()[y].trimEnd('│', '┃', ' ')

    @Test
    fun logWithoutWrapKeepsItsPlaceWhileOldLinesAreDropped() {
        for (wrap in listOf(true, false)) {
            val log = LogState(maxLines = 20)
            val t = UiTester(30, 5) { logView(log, wrap = wrap) }
            repeat(20) { log.append("line $it") }
            t.render()
            t.press("pgup")
            val top = t.row(0)
            assertEquals("line 11", top, "wrap=$wrap")
            repeat(5) { log.append("new $it") }
            assertEquals(top, t.row(0), "wrap=$wrap\n${t.text}")
            assertEquals(5, log.unseen)
        }
    }

    @Test
    fun treeKeepsTheSelectionVisibleWhenRowsAreInsertedAbove() {
        val base = (0 until 20).map { TreeItem("n$it") }
        var data = base
        val state = TreeState(selectedId = "n10")
        val t = UiTester(20, 5) { tree(state, data) }
        assertTrue("n10" in t.text, t.text)
        data = (0 until 10).map { TreeItem("x$it") } + base
        assertTrue("n10" in t.text, t.text)
        assertEquals("n10", state.selectedId)
    }

    @Test
    fun treeRevealsTheAncestorWhenACollapseHidesTheSelection() {
        val kids = (0 until 30).map { TreeItem("c$it", id = "c$it") }
        val roots = listOf(TreeItem("root", children = kids))
        val state = TreeState(expanded = setOf("root"), selectedId = "c29")
        val t = UiTester(20, 5) { tree(state, roots) }
        assertTrue("c29" in t.text, t.text)
        state.collapse("root")
        assertEquals("root", state.selectedId.let { t.render(); state.selectedId })
        assertTrue("root" in t.text, t.text)
    }

    @Test
    fun selectionBarIgnoresReversedSpans() {
        val t = UiTester(20, 3) { list(ListState(), listOf("a", "b")) { item, _ -> Line(item, Style(reverse = true)) } }
        val buf = t.render()
        assertFalse(buf.style(2, 0).isReverse)
        assertEquals(Theme.Default.selection.bg, buf.style(2, 0).bg)
        // Rows without the cursor keep their own styles.
        assertTrue(buf.style(2, 1).isReverse)
    }

    @Test
    fun tableWithHugeColumnsStaysUsable() {
        val cols = listOf(Column("A", ColumnWidth.Fixed(Int.MAX_VALUE)), Column("B", ColumnWidth.Fixed(Int.MAX_VALUE / 2)), Column("C"))
        val t = UiTester(20, 4) { table(TableState(), cols, listOf(listOf("x".repeat(200_000), "y", "z"))) }
        val lines = t.lines()
        assertTrue(lines[0].startsWith("  A"), t.text)
        assertTrue(lines[2].contains("x"), t.text)
        assertTrue(lines.all { it.length <= 20 })
    }

    @Test
    fun disabledCollectionsAreSkippedByFocusAndIgnoreInput() {
        val state = ListState()
        val table = TableState()
        val tree = TreeState()
        var activated = false
        val t = UiTester(30, 12) {
            column {
                list(state, items(5), Modifier.height(3), enabled = false, onActivate = { activated = true })
                table(table, listOf(Column("A")), listOf(listOf("a"), listOf("b")), Modifier.height(4), enabled = false)
                tree(tree, listOf(TreeItem("x"), TreeItem("y")), Modifier.height(2), enabled = false)
                button("ok") {}
            }
        }
        assertTrue(t.focusedKey!!.contains("ButtonNode"), t.focusedKey)
        t.press("tab")
        assertTrue(t.focusedKey!!.contains("ButtonNode"), t.focusedKey)
        t.click(5, 1)
        t.click(5, 1)
        t.scroll(5, 1)
        assertEquals(0, state.selected)
        assertEquals(0, state.offset)
        assertFalse(activated)
        // No cursor is drawn on a disabled list.
        assertFalse(t.lines()[0].startsWith("▸"), t.text)
        assertNull(t.render().style(10, 0).bg)
    }

    @Test
    fun treeWithoutBordersAndWithDoubleBordersKeepsColumns() {
        val roots = listOf(TreeItem("a", children = listOf(TreeItem("b"), TreeItem("c", children = listOf(TreeItem("d"))))))
        for (bs in listOf(BorderStyle.None, BorderStyle.Double, BorderStyle.Heavy, BorderStyle.Single)) {
            val t = UiTester(20, 5, Theme.Default.copy(borderStyle = bs)) { tree(TreeState(expanded = setOf("a", "c")), roots) }
            val lines = t.lines()
            assertEquals(6, lines[1].indexOf('b'), "$bs\n${t.text}")
            assertEquals(8, lines[3].indexOf('d'), "$bs\n${t.text}")
        }
    }

    @Test
    fun cjkCellsKeepTableColumnsAligned() {
        val cols = listOf(Column("Name", ColumnWidth.Fixed(5)), Column("N", ColumnWidth.Fixed(3), Alignment.End))
        val t = UiTester(20, 5) { table(TableState(), cols, listOf(listOf("日本語です", "1"), listOf("ab", "22"))) }
        val buf = t.render()
        // The second column starts at the same cell in every row.
        assertEquals("1", buf.symbol(11, 2))
        assertEquals("2", buf.symbol(11, 3))
        assertEquals("  日本…", t.lines()[2].substring(0, 5))
    }

    @Test
    fun tabsIgnoreKeysTheyDoNotOwn() {
        var tab = 0
        val t = UiTester(30, 6) {
            tabs(listOf("A", "B"), tab, onSelect = { tab = it }) { text("x") }
            button("ok") {}
        }
        t.press("ctrl+c")
        t.press("tab")
        assertTrue(t.focusedKey!!.contains("ButtonNode"), t.focusedKey)
        assertEquals(0, tab)
        t.press("]")
        assertEquals(0, tab)
    }

    // ---- robustness -------------------------------------------------------------------------------------

    @Test
    fun tinySizesDoNotCrash() {
        val roots = listOf(TreeItem("a", children = listOf(TreeItem("b"))))
        for (theme in listOf(Theme.Default, asciiMono)) {
            for (w in 0..4) for (h in 0..3) {
                val log = LogState().apply { append(LogLevel.Error, "日本語 wide text that wraps") }
                val t = UiTester(w, h, theme) {
                    column {
                        list(ListState(), items(5), Modifier.height(1))
                        table(TableState(), listOf(Column("A"), Column("B", ColumnWidth.Fill())), listOf(listOf("x", "日本")), Modifier.height(1))
                        tree(TreeState(setOf("a")), roots, Modifier.height(1))
                        tabs(listOf("One", "日本"), 0, {}) { logView(log) }
                    }
                }
                t.press("down", "end", "tab", "right", "pgup", "space", "enter")
                t.click(0, 0)
                t.scroll(0, 0)
                t.text
            }
        }
    }
}
