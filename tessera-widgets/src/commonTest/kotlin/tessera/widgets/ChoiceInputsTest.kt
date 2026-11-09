package tessera.widgets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.BorderStyle
import tessera.core.Glyphs
import tessera.core.Position
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Theme
import tessera.ui.testing.UiTester

class ChoiceInputsTest {
    private val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)
    private val monoAscii = Theme.Mono.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)

    private fun UiTester.lines(): List<String> = text.lines()

    // ---- multiSelect --------------------------------------------------------------------------------------

    private val fruits = listOf("Apple", "Banana", "Cherry")

    @Test
    fun multiSelectShowsSelectionOrPlaceholder() {
        var sel = setOf(2, 0)
        val t = UiTester(30, 12, ascii) { column { multiSelect(fruits, sel, { sel = it }) } }
        assertEquals("| Apple, Cherry v |", t.lines()[1].trimEnd())
        sel = emptySet()
        assertTrue(t.lines()[1].startsWith("| Select..."), t.text)
        val p = UiTester(30, 4, ascii) { column { multiSelect(fruits, emptySet(), {}, placeholder = "Pick fruit") } }
        assertTrue(p.lines()[1].startsWith("| Pick fruit"), p.text)
    }

    @Test
    fun summaryIsCutWithEllipsisAndCount() {
        val labels = listOf("Apple", "Banana", "Cherry")
        assertEquals("Apple, Banana, Cherry", summarizeLabels(labels, 21, Glyphs.Ascii))
        assertEquals("Apple, Ban... +2", summarizeLabels(labels, 16, Glyphs.Ascii))
        assertEquals("Apple, Banan… +2", summarizeLabels(labels, 16, Glyphs.Unicode))
        assertEquals("Apple, Banana… +1", summarizeLabels(labels, 17, Glyphs.Unicode))
        assertEquals("+3", summarizeLabels(labels, 4, Glyphs.Ascii))
        assertEquals("", summarizeLabels(labels, 0, Glyphs.Ascii))
        assertEquals("", summarizeLabels(emptyList(), 10, Glyphs.Ascii))
        val t = UiTester(16, 4, ascii) { column { multiSelect(fruits, setOf(0, 1, 2), {}) } }
        val row = t.lines()[1]
        assertTrue(row.startsWith("| Appl... +3 v"), row)
        assertEquals(16, row.length)
    }

    @Test
    fun multiSelectDropdownTogglesWithSpaceAndSelectsAll() {
        var sel = setOf(2)
        val t = UiTester(30, 12, ascii) { column { multiSelect(fruits, sel, { sel = it }) } }
        val fieldKey = t.focusedKey
        assertNotNull(fieldKey)
        t.press("enter")
        val lines = t.lines()
        assertTrue(lines[4].contains("[ ] Apple"), t.text)
        assertTrue(lines[5].contains("[ ] Banana"), t.text)
        assertTrue(lines[6].contains("[x] Cherry"), t.text)
        // The highlight starts on the first selected option.
        t.press("space")
        assertEquals(emptySet(), sel)
        t.press("up", "up", "space")
        assertEquals(setOf(0), sel)
        t.press("down", "space")
        assertEquals(setOf(0, 1), sel)
        t.type("a")
        assertEquals(setOf(0, 1, 2), sel)
        t.type("a")
        assertEquals(emptySet(), sel)
        t.press("enter")
        assertFalse("Cherry" in t.text, "enter closes")
        assertEquals(fieldKey, t.focusedKey)
        t.press("space")
        assertTrue("Cherry" in t.text, "space opens")
        t.press("esc")
        assertFalse("Cherry" in t.text, "esc closes")
        assertEquals(fieldKey, t.focusedKey)
        t.press("alt+down")
        assertTrue("Cherry" in t.text, "alt+down opens")
        t.press("tab")
        assertFalse("Cherry" in t.text, "tab closes")
    }

    @Test
    fun multiSelectWorksWithTheMouse() {
        var sel = setOf<Int>()
        val t = UiTester(30, 12, ascii) { column { multiSelect(fruits, sel, { sel = it }, label = "Fruit") } }
        assertTrue(t.lines()[0].startsWith("+- Fruit -"), t.text)
        t.click(3, 1)
        assertTrue("Banana" in t.text)
        t.click("Banana")
        assertEquals(setOf(1), sel)
        assertTrue("Cherry" in t.text, "a click toggles and keeps the list open")
        t.click("Apple")
        assertEquals(setOf(0, 1), sel)
        assertTrue(t.lines()[1].startsWith("| Apple, Banana"), t.text)
        // A right click does not toggle.
        val p = t.find("Cherry")
        assertNotNull(p)
        t.send(MouseEvent(MouseAction.Press, MouseButton.Right, p.x, p.y))
        t.send(MouseEvent(MouseAction.Release, MouseButton.Right, p.x, p.y))
        assertEquals(setOf(0, 1), sel)
        // Hover moves the highlight; the wheel too.
        t.moveMouse(p.x, p.y)
        t.press("space")
        assertEquals(setOf(0, 1, 2), sel)
        t.scroll(p.x, p.y, down = false)
        t.press("space")
        assertEquals(setOf(0, 2), sel)
        t.click(28, 10)
        assertFalse("Banana" in t.text, "a click outside closes:\n${t.text}")
    }

    @Test
    fun multiSelectScrollsLongLists() {
        val opts = (1..20).map { "Item $it" }
        var sel = setOf(15)
        val t = UiTester(30, 20, ascii) { column { multiSelect(opts, sel, { sel = it }, maxVisible = 5) } }
        t.press("enter")
        assertTrue("[x] Item 16" in t.text, t.text)
        assertFalse("Item 1 " in t.text)
        t.press("home")
        assertTrue("[ ] Item 1 " in t.text, t.text)
        t.press("end", "space")
        assertEquals(setOf(15, 19), sel)
    }

    @Test
    fun compactMultiSelectAndBadInput() {
        var sel = setOf(1, 7, -1)
        val t = UiTester(40, 10, ascii) {
            column { multiSelect(fruits, sel, { sel = it }, label = "Fruit", compact = true) }
        }
        assertTrue(t.lines()[0].startsWith("Fruit [ Banana"), t.lines()[0])
        t.press("enter")
        assertTrue(t.lines()[1].startsWith("      +-"), "menu is aligned with the brackets:\n${t.text}")
        t.press("space")
        assertEquals(emptySet(), sel, "out-of-range indices are dropped")
    }

    @Test
    fun multiSelectEmptyAndDisabled() {
        var changes = 0
        val t = UiTester(30, 10, ascii) {
            column {
                multiSelect(emptyList(), emptySet(), { changes++ }, placeholder = "Nothing")
                multiSelect(fruits, setOf(0), { changes++ }, enabled = false)
            }
        }
        t.press("enter", "space")
        assertFalse("[ ]" in t.text, "an empty multi-select does not open:\n${t.text}")
        t.click(3, 4)
        assertFalse("Banana" in t.text, "a disabled multi-select does not open")
        assertEquals(0, changes)
    }

    // ---- segmented ----------------------------------------------------------------------------------------

    private val ranges = listOf("Day", "Week", "Month")

    @Test
    fun segmentedRendersOneBar() {
        val t = UiTester(30, 1, ascii) { segmented(ranges, 1, {}) }
        assertEquals(" Day | Week | Month", t.lines()[0].trimEnd())
        val u = UiTester(30, 1) { segmented(ranges, 1, {}) }
        assertEquals(" Day │ Week │ Month", u.lines()[0].trimEnd())
    }

    @Test
    fun segmentedKeysAndClicks() {
        var sel = 1
        val t = UiTester(30, 1, ascii) { segmented(ranges, sel, { sel = it }) }
        assertTrue(t.runtime.hints.any { it.description == "choose" })
        t.press("right")
        assertEquals(2, sel)
        t.press("right")
        assertEquals(2, sel, "no wrap past the end")
        t.press("home")
        assertEquals(0, sel)
        t.press("left")
        assertEquals(0, sel)
        t.press("end")
        assertEquals(2, sel)
        t.type("2")
        assertEquals(1, sel)
        t.type("9")
        assertEquals(1, sel)
        t.click("Month")
        assertEquals(2, sel)
        t.click(5, 0) // the separator
        assertEquals(2, sel)
        t.click(1, 0)
        assertEquals(0, sel)
    }

    @Test
    fun segmentedSelectionIsVisibleWithoutColors() {
        val t = UiTester(30, 1, monoAscii) { segmented(ranges, 1, {}) }
        val buf = t.render()
        for (x in 6..11) assertTrue(buf.style(x, 0).isReverse, "selected segment cell $x")
        assertFalse(buf.style(2, 0).isReverse)
        assertFalse(buf.style(14, 0).isReverse)
    }

    @Test
    fun segmentedEdgeCases() {
        var sel = 7
        val t = UiTester(30, 2, ascii) {
            column {
                segmented(ranges, sel, { sel = it })
                segmented(emptyList(), 0, { sel = 100 })
                segmented(ranges, 0, { sel = 200 }, enabled = false)
            }
        }
        assertEquals(" Day | Week | Month", t.lines()[0].trimEnd(), "out-of-range selection shows none")
        t.press("right")
        assertEquals(0, sel)
        t.press("tab")
        assertEquals(0, sel)
        t.click(1, 1)
        assertEquals(0, sel, "disabled segmented ignores clicks")
        // Narrow: short labels keep their size, the others share the rest and are cut.
        val n = UiTester(17, 1) { segmented(ranges, 0, {}) }
        assertEquals(" Day │ We… │ Mo…", n.lines()[0].trimEnd())
        var narrowSel = 0
        val m = UiTester(17, 1) { segmented(ranges, narrowSel, { narrowSel = it }) }
        m.click(13, 0)
        assertEquals(2, narrowSel)
    }

    // ---- tagInput -----------------------------------------------------------------------------------------

    @Test
    fun tagInputAddsTagsWithEnterAndComma() {
        var tags = listOf<String>()
        val t = UiTester(40, 8, ascii) { column { tagInput(tags, { tags = it }, placeholder = "Add tag") } }
        assertTrue(t.lines()[1].startsWith("| Add tag"), t.text)
        assertTrue(t.runtime.hints.any { it.description == "add" })
        t.type("kotlin")
        t.press("enter")
        assertEquals(listOf("kotlin"), tags)
        t.type("  rust  ,")
        assertEquals(listOf("kotlin", "rust"), tags)
        assertTrue(t.lines()[1].startsWith("| [kotlin x] [rust x]"), t.text)
        // Duplicates and empty text are dropped.
        t.type("kotlin,")
        t.type(" ,")
        t.press("enter")
        assertEquals(listOf("kotlin", "rust"), tags)
        t.render()
        assertEquals(Position(22, 1), t.cursor)
    }

    @Test
    fun tagInputBackspaceAndChipSelection() {
        var tags = listOf("a", "b", "c")
        val state = TagInputState()
        val t = UiTester(40, 8, ascii) { column { tagInput(tags, { tags = it }, state = state) } }
        t.press("backspace")
        assertEquals(2, state.selectedTag)
        assertEquals(3, tags.size, "the first backspace only selects")
        t.render()
        assertNull(t.cursor, "no text cursor while a chip is selected")
        t.press("backspace")
        assertEquals(listOf("a", "b"), tags)
        assertEquals(-1, state.selectedTag)
        t.press("left")
        assertEquals(1, state.selectedTag)
        t.press("left", "left")
        assertEquals(0, state.selectedTag)
        t.press("right", "right")
        assertEquals(-1, state.selectedTag, "right past the last chip returns to the text")
        t.press("left", "left", "delete")
        assertEquals(listOf("b"), tags)
        assertEquals(0, state.selectedTag)
        t.press("esc")
        assertEquals(-1, state.selectedTag)
        t.press("left")
        t.type("x")
        assertEquals(-1, state.selectedTag, "typing returns to the text")
        assertEquals("x", state.input.text)
        t.press("left")
        assertEquals(-1, state.selectedTag)
        assertEquals(0, state.input.cursor)
        t.press("left")
        assertEquals(0, state.selectedTag, "left at the start of the text selects the last chip")
    }

    @Test
    fun tagInputWrapsChipsAndGrows() {
        val t = UiTester(20, 10, ascii) { column { tagInput(listOf("alpha", "beta", "gamma"), {}) } }
        val lines = t.lines()
        assertTrue(lines[1].startsWith("| [alpha x]"), t.text)
        assertTrue(lines[2].startsWith("| [beta x]"), t.text)
        assertTrue(lines[3].startsWith("| [gamma x]"), t.text)
        assertEquals("|                  |", lines[4])
        assertTrue(lines[5].startsWith("+-"), t.text)
        assertEquals(Position(2, 4), t.cursor)
    }

    @Test
    fun tagInputMouse() {
        var tags = listOf("alpha", "beta")
        val state = TagInputState()
        val t = UiTester(40, 6, ascii) { column { tagInput(tags, { tags = it }, state = state) } }
        t.click(4, 1)
        assertEquals(0, state.selectedTag)
        // `[alpha x]` starts at x = 2; its x is at 2 + 7.
        t.click(9, 1)
        assertEquals(listOf("beta"), tags)
        assertEquals(-1, state.selectedTag)
        t.click(30, 1)
        assertEquals(-1, state.selectedTag)
        t.click(2, 1, MouseButton.Right)
        assertEquals(-1, state.selectedTag)
    }

    @Test
    fun tagInputValidationAndPaste() {
        var tags = listOf<String>()
        val state = TagInputState()
        val t = UiTester(40, 8, ascii) {
            column {
                tagInput(tags, { tags = it }, state = state, validate = { if (it.all(Char::isLetter)) null else "Letters only" })
            }
        }
        t.type("abc1")
        t.press("enter")
        assertEquals(emptyList(), tags)
        assertEquals("abc1", state.input.text)
        assertEquals("x Letters only", t.lines()[3].trimEnd())
        t.press("backspace")
        assertFalse("Letters only" in t.text)
        t.press("enter")
        assertEquals(listOf("abc"), tags)
        t.paste("one, two\nthree")
        assertEquals(listOf("abc", "one", "two"), tags)
        assertEquals("three", state.input.text)
        t.press("ctrl+u")
        t.paste("ok, 4x,")
        assertEquals(listOf("abc", "one", "two", "ok"), tags)
        assertEquals("4x", state.input.text, "rejected parts stay in the text")
        assertNotNull(state.error)
    }

    @Test
    fun tagInputCompletesFromSuggestions() {
        var tags = listOf<String>()
        val state = TagInputState()
        val t = UiTester(40, 8, ascii) {
            column { tagInput(tags, { tags = it }, state = state, suggestions = listOf("Kotlin", "kotlinx", "rust")) }
        }
        t.type("ko")
        assertTrue(t.lines()[1].startsWith("| kotlin"), "the rest is shown after the cursor:\n${t.text}")
        assertTrue(t.runtime.hints.any { it.description == "complete" })
        t.press("tab")
        assertEquals("Kotlin", state.input.text)
        t.press("enter")
        assertEquals(listOf("Kotlin"), tags)
        t.type("ko")
        t.press("right")
        assertEquals("kotlinx", state.input.text, "tags already added are not suggested")
        t.press("ctrl+u")
        t.type("zz")
        assertNull(t.render().find("rust"))
        assertFalse(t.runtime.hints.any { it.description == "complete" })
    }

    @Test
    fun compactDisabledAndWideTagInput() {
        val c = UiTester(40, 3, ascii) { column { tagInput(listOf("kotlin"), {}, label = "Tags", compact = true) } }
        assertEquals("Tags > [kotlin x]", c.lines()[0].trimEnd())
        var tags = listOf("x")
        val d = UiTester(40, 6, ascii) { column { tagInput(tags, { tags = it }, enabled = false) } }
        assertNull(d.focusedKey)
        d.type("abc")
        d.press("enter", "backspace", "backspace")
        assertEquals(listOf("x"), tags)
        val w = UiTester(40, 6) { column { tagInput(listOf("日本"), {}) } }
        assertTrue(" 日本 ✗ " in w.text, w.text)
        w.type("語")
        w.render()
        assertEquals(Position(13, 1), w.cursor)
        val n = UiTester(10, 8, ascii) { column { tagInput(listOf("verylongtagname"), {}) } }
        assertTrue(n.lines()[1].startsWith("| [ve x]"), n.text)
    }

    // ---- date -----------------------------------------------------------------------------------------------

    @Test
    fun dateCalendarMath() {
        assertTrue(Date.isLeapYear(2000))
        assertFalse(Date.isLeapYear(1900))
        assertTrue(Date.isLeapYear(2024))
        assertFalse(Date.isLeapYear(2026))
        assertEquals(29, Date.daysInMonth(2024, 2))
        assertEquals(28, Date.daysInMonth(2026, 2))
        assertEquals(30, Date.daysInMonth(2026, 11))
        assertEquals(31, Date.daysInMonth(2026, 12))
        assertEquals(DayOfWeek.Monday, Date(2026, 11, 9).dayOfWeek)
        assertEquals(DayOfWeek.Thursday, Date(1970, 1, 1).dayOfWeek)
        assertEquals(DayOfWeek.Saturday, Date(2000, 1, 1).dayOfWeek)
        assertEquals(DayOfWeek.Thursday, Date(2024, 2, 29).dayOfWeek)
        assertEquals(DayOfWeek.Monday, Date(1, 1, 1).dayOfWeek)
        assertEquals(0L, Date(1970, 1, 1).toEpochDay())
        assertEquals(10957L, Date(2000, 1, 1).toEpochDay())
        assertEquals(Date(1969, 12, 31), Date.fromEpochDay(-1))
        assertEquals(DayOfWeek.Sunday, DayOfWeek.Monday + 6)
        assertEquals(DayOfWeek.Sunday, DayOfWeek.Monday + -1)
        assertEquals("Mo", DayOfWeek.Monday.shortName)
    }

    @Test
    fun dateEpochRoundTripMatchesSakamoto() {
        var e = -800_000L
        while (e <= 800_000L) {
            val d = Date.fromEpochDay(e)
            assertEquals(e, d.toEpochDay(), "round trip of $d")
            assertEquals(DayOfWeek.entries[(e + 3).mod(7L).toInt()], d.dayOfWeek, "weekday of $d")
            assertEquals(d.plusDays(1), Date.fromEpochDay(e + 1))
            e += 997
        }
    }

    @Test
    fun dateArithmeticAndValidation() {
        assertEquals(Date(2027, 1, 1), Date(2026, 12, 31).plusDays(1))
        assertEquals(Date(2024, 2, 29), Date(2024, 3, 1).plusDays(-1))
        assertEquals(Date(2024, 2, 29), Date(2024, 1, 31).plusMonths(1))
        assertEquals(Date(2025, 2, 28), Date(2025, 1, 31).plusMonths(1))
        assertEquals(Date(2025, 12, 15), Date(2026, 1, 15).plusMonths(-1))
        assertEquals(Date(2024, 12, 15), Date(2026, 1, 15).plusMonths(-13))
        assertEquals(Date(2025, 2, 28), Date(2024, 2, 29).plusYears(1))
        assertEquals(Date(2026, 11, 1), Date(2026, 11, 9).firstOfMonth)
        assertEquals(Date(2026, 11, 30), Date(2026, 11, 9).lastOfMonth)
        assertFailsWith<IllegalArgumentException> { Date(2026, 2, 29) }
        assertFailsWith<IllegalArgumentException> { Date(2026, 13, 1) }
        assertFailsWith<IllegalArgumentException> { Date(2026, 0, 1) }
        assertFailsWith<IllegalArgumentException> { Date(2026, 1, 0) }
        assertEquals("2026-11-09", Date(2026, 11, 9).toString())
        assertEquals("0099-01-02", Date(99, 1, 2).toString())
        assertTrue(Date(2026, 11, 9) < Date(2026, 11, 10))
        assertTrue(Date(2025, 12, 31) < Date(2026, 1, 1))
        assertEquals(listOf(Date(2025, 1, 1), Date(2026, 1, 1)), listOf(Date(2026, 1, 1), Date(2025, 1, 1)).sorted())
    }

    // ---- datePicker -----------------------------------------------------------------------------------------

    @Test
    fun datePickerRendersMonth() {
        val t = UiTester(30, 10, ascii) { datePicker(Date(2026, 11, 9), {}) }
        val lines = t.lines().map { it.trimEnd() }
        assertEquals("<  November 2026   >", lines[0])
        assertEquals("Mo Tu We Th Fr Sa Su", lines[1])
        assertEquals("                   1", lines[2])
        assertEquals(" 2  3  4  5  6  7  8", lines[3])
        assertEquals(" 9 10 11 12 13 14 15", lines[4])
        assertEquals("30", lines[7].trim())
        val s = UiTester(30, 10) { datePicker(Date(2026, 11, 9), {}, firstDayOfWeek = DayOfWeek.Sunday) }
        val sl = s.lines().map { it.trimEnd() }
        assertEquals("←  November 2026   →", sl[0])
        assertEquals("Su Mo Tu We Th Fr Sa", sl[1])
        assertEquals(" 1  2  3  4  5  6  7", sl[2])
    }

    @Test
    fun datePickerKeys() {
        var date = Date(2026, 11, 9)
        var submitted: Date? = null
        val today = Date(2026, 11, 11)
        val t = UiTester(30, 10, ascii) {
            datePicker(date, { date = it }, today = today, onSubmit = { submitted = it })
        }
        t.press("right")
        assertEquals(Date(2026, 11, 10), date)
        t.press("down")
        assertEquals(Date(2026, 11, 17), date)
        t.press("up", "left")
        assertEquals(Date(2026, 11, 9), date)
        t.press("pagedown")
        assertEquals(Date(2026, 12, 9), date)
        assertEquals("<  December 2026   >", t.lines()[0].trimEnd())
        t.press("pageup", "end")
        assertEquals(Date(2026, 11, 30), date)
        t.press("home", "left")
        assertEquals(Date(2026, 10, 31), date)
        t.press("pagedown")
        assertEquals(Date(2026, 11, 30), date, "the day is clamped to the month")
        t.press("shift+pagedown")
        assertEquals(Date(2027, 11, 30), date)
        t.type("t")
        assertEquals(today, date)
        t.press("enter")
        assertEquals(today, submitted)
        assertTrue(t.runtime.hints.any { it.description == "today" })
    }

    @Test
    fun datePickerMouse() {
        var date = Date(2026, 11, 9)
        val t = UiTester(30, 10, ascii) { datePicker(date, { date = it }) }
        t.click(19, 4)
        assertEquals(Date(2026, 11, 15), date)
        t.click(2, 4) // the gap between columns
        assertEquals(Date(2026, 11, 15), date)
        t.click(1, 2) // an empty cell before the 1st
        assertEquals(Date(2026, 11, 15), date)
        t.click(0, 0)
        assertEquals(Date(2026, 10, 15), date)
        t.click(19, 0)
        assertEquals(Date(2026, 11, 15), date)
        t.scroll(5, 4, down = true)
        assertEquals(Date(2026, 12, 15), date)
        t.scroll(5, 4, down = false)
        assertEquals(Date(2026, 11, 15), date)
    }

    @Test
    fun datePickerStylesWithoutColors() {
        val t = UiTester(30, 10, monoAscii) { datePicker(Date(2026, 11, 9), {}, today = Date(2026, 11, 11)) }
        val buf = t.render()
        assertTrue(buf.style(1, 4).isReverse, "the selected day is reverse video")
        assertFalse(buf.style(4, 4).isReverse)
        // Mono's inactive selection is an underline, so today is bold instead of underlined.
        assertTrue(buf.style(7, 4).isBold && !buf.style(7, 4).isUnderline, "today is bold")
        assertFalse(buf.style(10, 4).isBold)
    }

    @Test
    fun disabledDatePickerIgnoresInput() {
        var date = Date(2026, 11, 9)
        val t = UiTester(30, 10, ascii) { datePicker(date, { date = it }, enabled = false) }
        assertNull(t.focusedKey)
        t.press("right", "pagedown")
        t.click(19, 4)
        t.scroll(5, 4)
        assertEquals(Date(2026, 11, 9), date)
    }

    // ---- robustness -----------------------------------------------------------------------------------------

    @Test
    fun tinySizesDoNotCrash() {
        // Each control gets its own tester so that it, not a sibling, receives every key, paste and mouse event.
        // The values are held like an app would, so the stateless controls really move.
        for (variant in 0..5) {
            for (w in 0..6) {
                for (theme in listOf(Theme.Default, Theme.Mono, ascii)) {
                    var multi = setOf(0, 1)
                    var tags = listOf("kotlin", "日本")
                    var range = 1
                    var date = Date(2024, 2, 29)
                    val t = UiTester(w, 30, theme) {
                        column {
                            when (variant) {
                                0 -> multiSelect(fruits, multi, { multi = it })
                                1 -> multiSelect(listOf("a"), multi, { multi = it }, label = "L", compact = true)
                                2 -> segmented(ranges, range, { range = it })
                                3 -> tagInput(tags, { tags = it }, label = "Tags", suggestions = listOf("kx"))
                                4 -> tagInput(tags, { tags = it }, compact = true, placeholder = "add")
                                else -> datePicker(date, { date = it }, today = Date(2024, 2, 1), onSubmit = {})
                            }
                        }
                    }
                    val name = listOf(
                        "MultiSelectNode", "MultiSelectNode", "SegmentedNode", "TagInputNode", "TagInputNode",
                        "DatePickerNode",
                    )[variant]
                    t.render()
                    val seen = mutableSetOf<String>()
                    fun note() {
                        t.focusedKey?.let { seen += it.substringAfterLast('/').substringAfter(':') }
                    }
                    note()
                    val keys = listOf(
                        "enter", "down", "space", "a", "left", "right", "home", "end", "pageup", "pagedown",
                        "shift+pagedown", "backspace", "backspace", "delete", "esc", "tab",
                    )
                    for (k in keys) {
                        t.press(k)
                        note()
                    }
                    t.type("ab,")
                    t.paste("c,d\ne")
                    note()
                    t.press("left", "left", "delete", "esc")
                    note()
                    for (y in 0..8) for (x in listOf(0, w / 2, w - 1).map { it.coerceAtLeast(0) }) {
                        t.click(x, y)
                        note()
                        t.scroll(x, y)
                    }
                    t.render()
                    if (w > 0) assertTrue(name in seen, "$name never had focus at width $w: $seen")
                }
            }
        }
    }

    // ---- review regressions -------------------------------------------------------------------------------

    @Test
    fun datePickerTodayMarkDiffersFromUnfocusedSelectionInMono() {
        // Nov 2026: week of the 9th is row 5 (segmented row, header, weekdays, first week). 9 at x 0..1, 11 at 6..7.
        val t = UiTester(30, 12, monoAscii) {
            column {
                segmented(listOf("A", "B"), 0, {})
                datePicker(Date(2026, 11, 9), {}, today = Date(2026, 11, 11))
            }
        }
        var buf = t.render()
        assertTrue(t.focusedKey!!.endsWith("SegmentedNode"), "${t.focusedKey}")
        val selected = buf.style(1, 5)
        val today = buf.style(7, 5)
        assertTrue(selected.isUnderline, "the unfocused selection is Mono's inactive selection")
        assertFalse(today.isUnderline, "today must not look like the unfocused selection")
        assertTrue(today.isBold)
        assertTrue(selected != today)
        assertEquals(buf.style(4, 5), buf.style(10, 5), "plain days look alike")
        assertTrue(today != buf.style(10, 5), "today stands out from plain days")
        // Focused: the selection is reverse video, today stays bold.
        t.press("tab")
        buf = t.render()
        assertTrue(buf.style(1, 5).isReverse)
        assertTrue(buf.style(7, 5).isBold && !buf.style(7, 5).isReverse)
        // With colors, today keeps its underline.
        val c = UiTester(30, 12, ascii) {
            column {
                segmented(listOf("A", "B"), 0, {})
                datePicker(Date(2026, 11, 9), {}, today = Date(2026, 11, 11))
            }
        }
        val cb = c.render()
        assertTrue(cb.style(7, 5).isUnderline)
        assertFalse(cb.style(1, 5).isUnderline)
    }

    @Test
    fun segmentedHoverBoldsOnlyTheSegmentUnderThePointer() {
        // " Day | Week | Month ": Day 0..4, Week 6..11, Month 13..19.
        val t = UiTester(30, 3, ascii) { column { segmented(ranges, 0, {}) } }
        t.moveMouse(1, 0) // over the selected "Day"
        var buf = t.render()
        assertFalse(buf.style(7, 0).isBold, "Week is not hovered")
        assertFalse(buf.style(14, 0).isBold, "Month is not hovered")
        t.moveMouse(8, 0) // over "Week"
        buf = t.render()
        assertTrue(buf.style(7, 0).isBold, "Week is hovered")
        assertFalse(buf.style(14, 0).isBold)
        t.moveMouse(12, 0) // the separator belongs to no segment
        buf = t.render()
        assertFalse(buf.style(7, 0).isBold)
        assertFalse(buf.style(14, 0).isBold)
        t.moveMouse(15, 0)
        assertTrue(t.render().style(14, 0).isBold)
        t.moveMouse(25, 2) // off the control
        buf = t.render()
        assertFalse(buf.style(14, 0).isBold)
        assertFalse(buf.style(7, 0).isBold)
    }

    @Test
    fun multiSelectDropdownHintsIncludeEscClose() {
        val t = UiTester(30, 12) { column { multiSelect(listOf("Apple"), emptySet(), {}) } }
        t.press("enter")
        val hints = t.runtime.hints
        assertTrue(hints.any { it.key == "Esc" && it.description == "close" }, "$hints")
        t.press("esc")
        assertFalse(t.runtime.hints.any { it.description == "close" })
    }

    @Test
    fun tagInputTagsHintOnlyWhereLeftReachesTheChips() {
        val state = TagInputState()
        val t = UiTester(40, 8) { column { tagInput(listOf("a"), {}, state = state) } }
        t.render()
        assertTrue(t.runtime.hints.any { it.description == "tags" }, "empty entry: Left selects a chip")
        t.type("abc")
        assertFalse(t.runtime.hints.any { it.description == "tags" }, "${t.runtime.hints}")
        t.press("left")
        assertEquals(-1, state.selectedTag)
        t.press("home")
        assertTrue(t.runtime.hints.any { it.description == "tags" }, "cursor at the start: Left selects a chip")
        t.press("left")
        assertEquals(0, state.selectedTag)
    }
}
