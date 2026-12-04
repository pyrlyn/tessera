package tessera.widgets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.BorderStyle
import tessera.core.Glyphs
import tessera.ui.Modifier
import tessera.ui.ScrollState
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.testing.UiTester

class PickerAndDiffTest {
    private val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)

    private fun UiTester.line(y: Int): String = text.lines()[y]

    private val indent1 = Modifier.padding(top = 0, right = 0, bottom = 0, left = 1)
    private val indent2 = Modifier.padding(top = 0, right = 0, bottom = 0, left = 2)

    // ---- keyChoices -------------------------------------------------------------------------------------

    private val approval = listOf(KeyChoice("y", "yes"), KeyChoice("s", "session"), KeyChoice("n", "no"), KeyChoice("e", "edit"))

    @Test
    fun keyChoicesWriteTheirKeys() {
        val t = UiTester(40, 2) {
            column {
                keyChoices(approval, indent1) {}
                keyChoices(listOf(KeyChoice("1", "staging"), KeyChoice("2", "production")), indent1, KeyChoiceStyle.Numbered) {}
            }
        }
        assertEquals(" [y]es  [s]ession  [n]o  [e]dit\n 1) staging  2) production", t.text)
        assertEquals("[enter] run", KeyChoiceStyle.Mnemonic.format(KeyChoice("enter", "run")))
    }

    @Test
    fun keyChoicesPickByKeyArrowsOrClick() {
        var chosen = ""
        val t = UiTester(40, 1) { keyChoices(approval) { chosen = it.key } }
        t.press("s")
        assertEquals("s", chosen)
        t.press("right", "right", "enter")
        assertEquals("n", chosen)
        assertEquals(Theme.Default.selection, t.render().style(19, 0))
        t.press("end", "enter")
        assertEquals("e", chosen)
        t.click("[y]es")
        assertEquals("y", chosen)
        t.press("x")
        assertEquals("y", chosen)
    }

    @Test
    fun keyChoicesWorkInsideADialog() {
        var chosen = ""
        var open = true
        val t = UiTester(60, 12) {
            text("under")
            if (open) {
                dialog("approve bash git push --force?", onDismiss = { open = false }) {
                    keyChoices(approval) { chosen = it.key; open = false }
                }
            }
        }
        assertTrue("[y]es  [s]ession  [n]o  [e]dit" in t.text, t.text)
        t.press("n")
        assertEquals("n", chosen)
        assertFalse("[y]es" in t.text)
    }

    @Test
    fun keyChoicesDisabledAndNarrow() {
        var chosen = ""
        val t = UiTester(40, 1) { keyChoices(approval, enabled = false) { chosen = it.key } }
        t.press("y")
        assertEquals("", chosen)
        assertEquals(Theme.Default.muted, t.render().style(0, 0))
        assertEquals("[y]es  [s]e…", UiTester(12, 1) { keyChoices(approval) {} }.text)
        assertEquals("[y]es  [s...", UiTester(12, 1, ascii) { keyChoices(approval) {} }.text)
    }

    // ---- picker -----------------------------------------------------------------------------------------

    /** A picker with something else focused, as when it follows a text field. */
    private fun pickerScreen(width: Int, height: Int, theme: Theme = Theme.Default, build: Ui.() -> Unit) =
        UiTester(width, height + 1, theme) {
            column {
                build()
                button("x") {}
            }
        }.also { it.click("x") }

    private fun UiTester.top(n: Int): List<String> = text.lines().take(n)

    @Test
    fun pickerShowsTitleAndPointer() {
        val items = listOf(PickerItem("src/loop.rs"), PickerItem("tests/loop.rs"))
        val t = pickerScreen(40, 3) { picker(items, remember { ListState() }, indent1, title = "@loop") }
        assertEquals(listOf(" @loop", " ▸ src/loop.rs", "   tests/loop.rs"), t.top(3))
        assertEquals(Theme.Default.title, t.render().style(1, 0))
    }

    @Test
    fun pickerNestsChildrenAndAlignsMeta() {
        val items = listOf(
            PickerItem(
                "auth work", "/tmp/work", "3h",
                listOf(PickerItem("auth: try b", children = listOf(PickerItem("deep")))),
            ),
            PickerItem("docs", meta = "9d"),
        )
        val t = pickerScreen(30, 4) { picker(items, remember { ListState() }) }
        assertEquals(
            listOf(
                "▸ auth work · /tmp/work     3h",
                "  └ auth: try b",
                "    └ deep",
                "  docs                      9d",
            ),
            t.top(4),
        )
        assertEquals(Theme.Default.muted.fg, t.render().style(28, 3).fg)
        val a = pickerScreen(30, 4, ascii) { picker(items, remember { ListState() }) }
        assertEquals(listOf("> auth work . /tmp/work     3h", "  + auth: try b", "    + deep"), a.top(3))
    }

    @Test
    fun pickerCutsTheLabelBeforeTheMeta() {
        val t = pickerScreen(20, 1) { picker(listOf(PickerItem("a-very-long-label-name", meta = "9d")), remember { ListState() }) }
        assertEquals("▸ a-very-long-la… 9d", t.line(0))
    }

    @Test
    fun pickerFiltersAtEveryDepth() {
        val items = listOf(
            PickerItem("auth work", children = listOf(PickerItem("auth: try b"))),
            PickerItem("docs"),
        )
        val t = pickerScreen(30, 2) { picker(items, remember { ListState() }, title = "try", query = "try") }
        assertEquals(listOf("try", "▸ auth: try b"), t.top(2))
        val r = t.render()
        assertNotEquals(r.style(3, 1), r.style(10, 1))
        val none = pickerScreen(30, 2) { picker(items, remember { ListState() }, query = "zzz") }
        assertTrue("No matches" in none.line(0), none.text)
        assertEquals(listOf("auth: try b"), PickerNode.rows(items, "try").map { it.item.label })
        assertEquals(listOf(0, 1, 0), PickerNode.rows(items, "").map { it.depth })
    }

    @Test
    fun pickerScrollsAndChooses() {
        var chosen = ""
        val items = (1..6).map { PickerItem("item $it") }
        val t = UiTester(20, 4) { picker(items, remember { ListState() }, title = "pick", maxVisible = 3) { chosen = it.label } }
        assertEquals(4, t.text.lines().count { it.isNotEmpty() })
        t.press("down", "down", "down", "enter")
        assertEquals("item 4", chosen)
        assertTrue("item 4" in t.text && "item 1" !in t.text, t.text)
    }

    // ---- diffBlock --------------------------------------------------------------------------------------

    private val meta = listOf(DiffLine(DiffKind.Meta, "--- a/src/loop.rs"), DiffLine(DiffKind.Meta, "+++ b/src/loop.rs"))

    @Test
    fun diffBlockStacked() {
        val rows = meta + listOf(
            DiffLine(DiffKind.Hunk, "@@ -10,5 +10,5 @@"),
            DiffLine(DiffKind.Context, "fn step(&mut self) {"),
            DiffLine(DiffKind.Removed, "    let total = price * count;"),
            DiffLine(DiffKind.Removed, "    self.log(total);"),
            DiffLine(DiffKind.Added, "    let total = price * quantity + tax;"),
            DiffLine(DiffKind.Context, "    self.emit(total);"),
            DiffLine(DiffKind.Added, "    self.ledger.record(total);"),
            DiffLine(DiffKind.Context, "}"),
        )
        val t = UiTester(80, 11) { diffBlock("src/loop.rs", rows, indent2, added = 2, removed = 2) }
        val expected = """
              ± src/loop.rs  +2 −2
              --- a/src/loop.rs
              +++ b/src/loop.rs
              @@ -10,5 +10,5 @@
               fn step(&mut self) {
              -    let total = price * count;
              -    self.log(total);
              +    let total = price * quantity + tax;
                   self.emit(total);
              +    self.ledger.record(total);
               }
        """.trimIndent().lines().joinToString("\n") { "  $it" }
        assertEquals(expected, t.text)
        val r = t.render()
        assertEquals(true, r.style(2, 0).bold)
        assertEquals(Theme.Default.muted, r.style(2, 1))
        assertEquals(Theme.Default.info, r.style(2, 3))
        assertEquals(Theme.Default.danger, r.style(2, 5))
        assertEquals(Theme.Default.success, r.style(2, 7))
    }

    private val paired = meta + listOf(
        DiffLine(DiffKind.Hunk, "@@ -10,5 +10,5 @@"),
        DiffPair(DiffLine(DiffKind.Context, "fn step(&mut self) {", 10, 10), DiffLine(DiffKind.Context, "fn step(&mut self) {", 10, 10)),
        DiffPair(
            DiffLine(DiffKind.Removed, "    let total = price * count;", oldNumber = 11),
            DiffLine(DiffKind.Added, "    let total = price * quantity + tax;", newNumber = 11),
        ),
        DiffPair(DiffLine(DiffKind.Removed, "    self.log(total);", oldNumber = 12), null),
        DiffPair(DiffLine(DiffKind.Context, "    self.emit(total);", 13, 12), DiffLine(DiffKind.Context, "    self.emit(total);", 13, 12)),
        DiffPair(null, DiffLine(DiffKind.Added, "    self.ledger.record(total);", newNumber = 13)),
        DiffPair(DiffLine(DiffKind.Context, "}", 14, 14), DiffLine(DiffKind.Context, "}", 14, 14)),
    )

    @Test
    fun diffBlockSideBySide() {
        val t = UiTester(140, 10) { diffBlock("src/loop.rs", paired, indent2, added = 2, removed = 2, layout = DiffLayout.SideBySide) }
        fun row(left: String, right: String) = left.padEnd(70) + "│" + right
        val expected = listOf(
            "  ± src/loop.rs  +2 −2",
            "  --- a/src/loop.rs",
            "  +++ b/src/loop.rs",
            "  @@ -10,5 +10,5 @@",
            row("  10  fn step(&mut self) {", "10  fn step(&mut self) {"),
            row("  11 -    let total = price * count;", "11 +    let total = price * quantity + tax;"),
            row("  12 -    self.log(total);", ""),
            row("  13      self.emit(total);", "12      self.emit(total);"),
            row("", "13 +    self.ledger.record(total);"),
            row("  14  }", "14  }"),
        )
        assertEquals(expected, t.text.lines())
        assertEquals(Theme.Default.border, t.render().style(70, 4))
        assertEquals(Theme.Default.muted, t.render().style(2, 4))
    }

    @Test
    fun diffBlockSideBySideNarrowAndAscii() {
        val rows = listOf(DiffPair(DiffLine(DiffKind.Removed, "abcdefghijkl", oldNumber = 1), DiffLine(DiffKind.Added, "abcdefghijkl", newNumber = 1)))
        val t = UiTester(21, 2) { diffBlock("a.rs", rows, layout = DiffLayout.SideBySide) }
        assertEquals(listOf("± a.rs", "1 -abcdef…│1 +abcdef…"), t.text.lines())
        val a = UiTester(25, 2, ascii) { diffBlock("a.rs", rows, added = 1, removed = 1, layout = DiffLayout.SideBySide) }
        assertEquals(listOf("* a.rs  +1 -1", "1 -abcdef...|1 +abcdef..."), a.text.lines())
    }

    @Test
    fun diffBlockLineNumbersStacked() {
        val rows = listOf(
            DiffLine(DiffKind.Context, "a", 1, 1),
            DiffPair(DiffLine(DiffKind.Removed, "b", oldNumber = 2), DiffLine(DiffKind.Added, "c", newNumber = 2)),
        )
        val t = UiTester(20, 4) { diffBlock("f", rows, lineNumbers = true) }
        assertEquals(listOf("± f", "1 1  a", "2   -b", "  2 +c"), t.text.lines())
    }

    @Test
    fun diffBlockEmphasizesChangedWords() {
        val rows = listOf(
            DiffLine(DiffKind.Hunk, "@@ -1 +1 @@"),
            DiffLine(DiffKind.Removed, listOf(DiffSegment("let total = price * "), DiffSegment("count;", emphasized = true))),
            DiffLine(DiffKind.Added, listOf(DiffSegment("let total = price * "), DiffSegment("quantity + tax;", emphasized = true))),
        )
        val t = UiTester(40, 4) { diffBlock("src/loop.rs", rows, indent2, added = 1, removed = 1) }
        assertEquals(
            listOf("  ± src/loop.rs  +1 −1", "  @@ -1 +1 @@", "  -let total = price * count;", "  +let total = price * quantity + tax;"),
            t.text.lines(),
        )
        val r = t.render()
        assertEquals(true, r.style(23, 2).reverse)
        assertEquals(true, r.style(3, 2).dim)
        assertNull(r.style(2, 2).reverse)
        assertEquals(Theme.Default.success.fg, r.style(23, 3).fg)
    }

    @Test
    fun diffBlockCollapses() {
        var open = false
        val rows = listOf(DiffLine(DiffKind.Added, "x"))
        val t = UiTester(20, 2) { diffBlock("f", rows, added = 1, expanded = open, onToggle = { open = it }) }
        assertEquals("± f  +1", t.text.trimEnd())
        t.press("enter")
        assertEquals("± f  +1\n+x", t.text)
        t.click("± f")
        assertEquals("± f  +1", t.text.trimEnd())
        val fixed = UiTester(20, 2) { diffBlock("f", rows, expanded = false) }
        assertNull(fixed.focusedKey)
    }

    @Test
    fun diffBlockScrollsInsideAScrollArea() {
        val rows = (1..10).map { DiffLine(DiffKind.Added, "line $it") }
        val t = UiTester(20, 3) {
            scroll(remember { ScrollState() }, Modifier.height(3), scrollbar = false) { diffBlock("f", rows) }
        }
        assertEquals("± f", t.line(0))
        t.scroll(1, 1)
        assertFalse(t.text.startsWith("± f"), t.text)
        assertTrue("+line" in t.text, t.text)
    }

    @Test
    fun diffBlockWithoutColorsKeepsTheText() {
        val build: Ui.() -> Unit = { diffBlock("src/loop.rs", paired, added = 2, removed = 2, layout = DiffLayout.SideBySide) }
        assertEquals(UiTester(100, 10, content = build).text, UiTester(100, 10, Theme.Mono, build).text)
    }

    @Test
    fun docsExamplesRenderAsDocumented() {
        val items = listOf(
            PickerItem("auth work", "/tmp/work", "3h", listOf(PickerItem("auth: try b", "/tmp/work", "2h"))),
            PickerItem("docs", "/tmp/work", "9d"),
        )
        val p = pickerScreen(40, 4) { picker(items, remember { ListState() }, title = "resume:") }
        assertEquals(
            listOf(
                "resume:",
                "▸ auth work · /tmp/work".padEnd(38) + "3h",
                "  └ auth: try b · /tmp/work".padEnd(38) + "2h",
                "  docs · /tmp/work".padEnd(38) + "9d",
            ),
            p.top(4),
        )
        val rows = listOf(
            DiffLine(DiffKind.Hunk, "@@ -10,3 +10,3 @@"),
            DiffPair(DiffLine(DiffKind.Context, "fn step() {", 10, 10), DiffLine(DiffKind.Context, "fn step() {", 10, 10)),
            DiffPair(DiffLine(DiffKind.Removed, "    count;", oldNumber = 11), DiffLine(DiffKind.Added, "    quantity;", newNumber = 11)),
            DiffPair(null, DiffLine(DiffKind.Added, "    tax;", newNumber = 12)),
        )
        val d = UiTester(47, 5) { diffBlock("src/loop.rs", rows, added = 2, removed = 1, layout = DiffLayout.SideBySide) }
        assertEquals(
            listOf(
                "± src/loop.rs  +2 −1",
                "@@ -10,3 +10,3 @@",
                "10  fn step() {".padEnd(23) + "│10  fn step() {",
                "11 -    count;".padEnd(23) + "│11 +    quantity;",
                "".padEnd(23) + "│12 +    tax;",
            ),
            d.text.lines(),
        )
    }
}
