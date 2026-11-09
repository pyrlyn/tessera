package tessera.widgets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.BorderStyle
import tessera.core.Glyphs
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Modifier
import tessera.ui.Theme
import tessera.ui.testing.UiTester

class SearchInputsTest {
    private val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)

    private fun UiTester.lines(): List<String> = text.lines()

    private val cities = listOf("Amsterdam", "Berlin", "Bern", "Lisbon", "Uberlingen")

    // ---- fuzzy match --------------------------------------------------------------------------------------

    @Test
    fun fuzzyRanksPrefixThenSubstringThenSubsequence() {
        val ranked = FuzzyMatch.filter("ber", cities + "Brest-Eure") { it }.map { it.first }
        assertEquals(listOf("Bern", "Berlin", "Uberlingen", "Brest-Eure"), ranked)
        assertEquals(listOf(0, 1, 2), FuzzyMatch.match("BER", "Berlin")?.positions)
        assertEquals(listOf(1, 2, 3), FuzzyMatch.match("ber", "Uberlingen")?.positions)
    }

    @Test
    fun fuzzySubsequencePrefersWordStarts() {
        assertEquals(listOf(0, 1, 5), FuzzyMatch.match("opf", "Open File")?.positions)
        assertEquals(listOf(0, 4), FuzzyMatch.match("gc", "git commit")?.positions)
        assertNull(FuzzyMatch.match("xyz", "Open File"))
        assertNull(FuzzyMatch.match("longer than text", "short"))
    }

    @Test
    fun fuzzyEmptyQueryMatchesEverythingInOrder() {
        val m = FuzzyMatch.match("  ", "anything")
        assertNotNull(m)
        assertEquals(0, m.score)
        assertEquals(emptyList(), m.positions)
        assertEquals(cities, FuzzyMatch.filter("", cities) { it }.map { it.first })
        assertEquals(emptyList(), FuzzyMatch.filter("a", emptyList<String>()) { it })
    }

    @Test
    fun fuzzyScoreClassesNeverOverlap() {
        val q = "abcdefghijkl"
        val farSubstring = FuzzyMatch.match(q, "x".repeat(600) + q)!!.score
        val bestSubsequence = FuzzyMatch.match(q, "a b c d e f g h i j k l")!!.score
        assertTrue(farSubstring > bestSubsequence, "$farSubstring > $bestSubsequence")
        val longPrefix = FuzzyMatch.match("ab", "ab" + "x".repeat(1000))!!.score
        val bestSubstring = FuzzyMatch.match("ab", "x ab")!!.score
        assertTrue(longPrefix > bestSubstring, "$longPrefix > $bestSubstring")
    }

    @Test
    fun fuzzyMatchesWideCharactersByGrapheme() {
        assertEquals(listOf(0, 1), FuzzyMatch.match("東京", "東京タワー")?.positions)
        assertEquals(listOf(1, 3), FuzzyMatch.match("京ワ", "東京タワー")?.positions)
    }

    // ---- autocomplete -------------------------------------------------------------------------------------

    @Test
    fun autocompleteFiltersWhileTypingAndAcceptsWithEnter() {
        val s = TextFieldState()
        var selected: String? = null
        var changes = 0
        val t = UiTester(30, 12, ascii) {
            column { autocomplete(s, cities, label = "City", onChange = { changes++ }, onSelect = { selected = it }) }
        }
        assertFalse("Berlin" in t.text, "the dropdown is closed until the user types")
        t.type("ber")
        val lines = t.lines()
        assertTrue(lines[1].startsWith("| bern"), lines[1])
        assertTrue(lines[4].startsWith("| Bern "), lines[4])
        assertTrue(lines[5].startsWith("| Berlin"), lines[5])
        assertTrue(lines[6].startsWith("| Uberlingen"), lines[6])
        assertFalse("Amsterdam" in t.text)
        t.press("down")
        t.press("enter")
        assertEquals("Berlin", s.text)
        assertEquals("Berlin", selected)
        assertEquals(4, changes)
        assertFalse("Uberlingen" in t.text, "accepting closes the dropdown")
        assertEquals(6, s.cursor)
    }

    @Test
    fun autocompleteKeepsFocusInTheFieldWhileOpen() {
        val s = TextFieldState()
        val t = UiTester(30, 12, ascii) { column { autocomplete(s, cities, modifier = Modifier.key("city")) } }
        assertEquals("city", t.focusedKey)
        t.type("b")
        assertTrue("Berlin" in t.text)
        assertEquals("city", t.focusedKey)
        t.type("e")
        assertEquals("be", s.text)
        assertEquals("city", t.focusedKey)
        assertTrue(t.runtime.hints.any { it.key == "Tab" && it.description == "complete" })
    }

    @Test
    fun autocompleteTabAcceptsAndEscClosesThenBubbles() {
        val s = TextFieldState()
        var escapes = 0
        var selected: String? = null
        val t = UiTester(30, 12, ascii) {
            column {
                onKey("esc") { escapes++ }
                autocomplete(s, cities, onSelect = { selected = it })
            }
        }
        t.type("li")
        assertTrue("Lisbon" in t.text)
        t.press("esc")
        assertFalse("Lisbon" in t.text.lines().drop(3).joinToString())
        assertEquals(0, escapes, "the first Esc only closes the dropdown")
        t.press("esc")
        assertEquals(1, escapes, "the second Esc goes to the parent")
        t.press("down")
        assertTrue("Lisbon" in t.text, "Down opens the dropdown again")
        t.press("tab")
        assertEquals("Lisbon", selected)
        assertEquals("Lisbon", s.text)
    }

    @Test
    fun autocompleteShowsGhostCompletionInDimStyle() {
        val s = TextFieldState()
        val t = UiTester(30, 12, Theme.Mono.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)) {
            column { column { autocomplete(s, listOf("Lisbon", "Berlin")) } }
        }
        t.type("lis")
        val buf = t.render()
        assertEquals("| lisbon", t.lines()[1].take(8))
        assertEquals(true, buf.style(5, 1).dim, "the completion is dim")
        assertFalse(buf.style(4, 1).dim == true, "typed text is not dim")
        t.press("right")
        assertEquals("Lisbon", s.text, "Right at the end accepts the completion")
    }

    @Test
    fun autocompleteHighlightsMatchedCharacters() {
        val s = TextFieldState()
        val t = UiTester(30, 12) { column { autocomplete(s, listOf("Lisbon", "Berlin")) } }
        t.type("bn")
        val buf = t.render()
        val row = t.lines().indexOfFirst { "Lisbon" in it }
        assertTrue(row > 2)
        val x = t.lines()[row].indexOf("Lisbon")
        assertEquals(Theme.Default.accentStrong.fg, buf.style(x + 3, row).fg, "the matched b is accented")
        assertFalse(buf.style(x + 1, row).bold == true && buf.style(x + 1, row).fg == Theme.Default.accentStrong.fg)
    }

    @Test
    fun autocompleteClickOnSuggestionAccepts() {
        val s = TextFieldState()
        var selected: String? = null
        val t = UiTester(30, 12, ascii) {
            column {
                autocomplete(s, cities, modifier = Modifier.key("f"), onSelect = { selected = it })
                text("below")
            }
        }
        t.type("b")
        t.click("Lisbon")
        assertEquals("Lisbon", selected)
        assertEquals("Lisbon", s.text)
        assertEquals("f", t.focusedKey, "the field keeps focus")
    }

    @Test
    fun autocompleteWheelAndHoverMoveTheHighlight() {
        val s = TextFieldState()
        val t = UiTester(30, 12, ascii) { column { autocomplete(s, cities) } }
        t.type("e")
        val first = t.find("Amsterdam")!!
        t.scroll(first.x, first.y, down = true)
        t.press("enter")
        val ranked = FuzzyMatch.filter("e", cities) { it }.map { it.first }
        assertEquals(ranked[1], s.text)
        s.text = ""
        t.type("b")
        val lisbon = t.find("Lisbon")!!
        t.moveMouse(lisbon.x, lisbon.y)
        t.press("enter")
        assertEquals("Lisbon", s.text)
    }

    @Test
    fun autocompleteClickOutsideCloses() {
        val s = TextFieldState()
        val t = UiTester(40, 12, ascii) {
            row {
                autocomplete(s, cities, modifier = Modifier.width(20))
                text("elsewhere")
            }
        }
        t.type("b")
        assertTrue("Berlin" in t.text)
        t.click("elsewhere")
        assertFalse("Berlin" in t.text)
    }

    @Test
    fun autocompleteWithoutMatchesSubmits() {
        val s = TextFieldState()
        var submitted: String? = null
        val t = UiTester(30, 12, ascii) { column { autocomplete(s, cities, onSubmit = { submitted = it }) } }
        t.type("zzz")
        assertEquals(3, t.lines().count { it.isNotBlank() }, "no dropdown without matches")
        t.press("down")
        t.press("enter")
        assertEquals("zzz", submitted)
        assertEquals("zzz", s.text)
    }

    @Test
    fun autocompleteWithEmptySuggestionsIsAPlainField() {
        val s = TextFieldState()
        val t = UiTester(30, 6, ascii) { autocomplete(s, emptyList()) }
        t.type("abc")
        t.press("down", "enter", "tab")
        assertEquals("abc", s.text)
        assertEquals(3, t.lines().count { it.isNotBlank() })
    }

    @Test
    fun autocompleteDisabledIgnoresInput() {
        val s = TextFieldState("x")
        val t = UiTester(30, 6, ascii) { autocomplete(s, cities, enabled = false) }
        assertNull(t.focusedKey)
        t.type("b")
        assertEquals("x", s.text)
        assertFalse("Berlin" in t.text)
    }

    @Test
    fun autocompleteProviderOverloadKeepsTheGivenOrder() {
        val s = TextFieldState()
        val queries = ArrayList<String>()
        val t = UiTester(30, 12, ascii) {
            column { autocomplete(s, suggestions = { q -> queries.add(q); listOf("$q-zeta", "$q-alpha") }) }
        }
        t.type("x")
        val lines = t.lines()
        assertTrue(lines[4].startsWith("| x-zeta"), lines[4])
        assertTrue(lines[5].startsWith("| x-alpha"), lines[5])
        assertTrue("x" in queries)
        t.press("down", "tab")
        assertEquals("x-alpha", s.text)
    }

    @Test
    fun compactAutocompleteLinesUpTheListWithTheText() {
        val s = TextFieldState()
        val t = UiTester(30, 10, ascii) { column { autocomplete(s, cities, label = "To", compact = true) } }
        t.type("lis")
        val lines = t.lines()
        assertTrue(lines[0].startsWith("To > lis"), lines[0])
        assertEquals(lines[0].indexOf("lis"), lines[2].indexOf("Lisbon"), "suggestions start under the text")
    }

    @Test
    fun autocompleteScrollsLongListsAndFitsNarrowScreens() {
        val many = (1..30).map { "item $it" }
        val s = TextFieldState()
        val t = UiTester(12, 10, ascii) { column { autocomplete(s, many, maxVisible = 4) } }
        t.type("i")
        assertEquals(4, t.lines().drop(3).count { it.startsWith("| item") })
        t.press("pagedown", "pagedown", "pagedown")
        assertTrue(t.lines().any { "item 10" in it }, t.text)
        val list = t.lines().drop(3).filter { it.isNotBlank() }
        assertEquals(6, list.size, t.text)
        list.forEach { assertTrue(it.startsWith("+") || it.startsWith("|"), it) }
        list.forEach { assertTrue(it.endsWith("+") || it.endsWith("|"), "the list's right border is on screen: $it") }
        val tinyState = TextFieldState()
        val tiny = UiTester(5, 4, ascii) { autocomplete(tinyState, many) }
        tiny.type("item")
        tiny.press("down", "enter")
        assertEquals("item", tinyState.text, "with no room for the list, Enter does not pick an invisible suggestion")
        assertFalse(tiny.text.contains("item 1"), tiny.text)
    }

    @Test
    fun autocompleteListNeverCoversTheField() {
        val s = TextFieldState()
        var node: AutocompleteNode? = null
        val t = UiTester(30, 8, ascii) { column { text("a"); text("b"); node = autocomplete(s, cities) } }
        t.type("e")
        val lines = t.lines()
        assertTrue(lines[3].startsWith("| e "), "the field stays visible: ${t.text}")
        assertTrue(lines[5].startsWith("+--"), lines[5])
        assertTrue(lines[6].startsWith("| " + FuzzyMatch.filter("e", cities) { it }.first().first), lines[6])
        assertTrue(lines[7].startsWith("+--"), lines[7])
        assertTrue(node!!.isDropdownShown)

        // More room above: the list opens above the field and shrinks to fit there.
        val up = TextFieldState()
        val u = UiTester(30, 10, ascii) { column { repeat(6) { text("x$it") }; autocomplete(up, cities) } }
        u.type("e")
        assertTrue(u.lines()[7].startsWith("| e "), u.text)
        assertTrue(u.lines()[0].startsWith("+--"), u.text)
        assertTrue(u.lines()[5].startsWith("+--"), u.text)

        // No room on either side: no list, and Enter goes to onSubmit.
        val none = TextFieldState()
        var submitted: String? = null
        val n = UiTester(30, 4, ascii) { column { text("a"); autocomplete(none, cities, onSubmit = { submitted = it }) } }
        n.type("e")
        assertTrue(n.lines()[2].startsWith("| e "), n.text)
        assertFalse("Bern" in n.text)
        assertTrue(n.runtime.hints.none { it.description == "complete" })
        n.press("enter")
        assertEquals("e", submitted)
    }

    @Test
    fun autocompleteAcceptIsOneUndoStep() {
        val s = TextFieldState()
        val t = UiTester(30, 12, ascii) { column { autocomplete(s, cities) } }
        t.type("ber")
        t.press("enter")
        assertEquals("Bern", s.text)
        t.press("ctrl+z")
        assertEquals("ber", s.text, "one undo brings back the typed text")
    }

    @Test
    fun autocompleteSkipsSuggestionsLongerThanMaxLength() {
        val s = TextFieldState(maxLength = 4)
        var selected: String? = null
        val t = UiTester(30, 12, ascii) { column { autocomplete(s, listOf("Amsterdam", "Ams"), onSelect = { selected = it }) } }
        t.type("am")
        assertFalse("Amsterdam" in t.text, t.text)
        t.press("enter")
        assertEquals("Ams", s.text)
        assertEquals("Ams", selected, "the callback gets what the field holds")
    }

    @Test
    fun autocompleteTakesThePlaceholderLikeTextField() {
        val s = TextFieldState()
        val t = UiTester(30, 4, ascii) { column { autocomplete(s, cities, "Search cities") } }
        assertTrue(t.lines()[1].startsWith("| Search cities"), t.lines()[1])
    }

    // ---- command palette ----------------------------------------------------------------------------------

    private val commands = listOf(
        Command("Open File", "^O", "File"),
        Command("Save", "^S", "File"),
        Command("Save As", group = "File", enabled = false),
        Command("Toggle Terminal", "^`", "View"),
        Command("Quit", "^Q"),
    )

    @Test
    fun commandPaletteListsCommandsWithKeysAndCount() {
        val t = UiTester(50, 16, ascii) {
            commandPalette(commands, onDismiss = {}, onRun = {}, title = "Commands", width = 40)
        }
        val lines = t.lines()
        val top = lines.indexOfFirst { "Commands" in it }
        assertTrue(top >= 0)
        assertTrue(lines[top + 1].contains("> Type a command..."), lines[top + 1])
        assertTrue(lines[top + 3].contains("File: Open File"), lines[top + 3])
        assertTrue(lines[top + 3].trimEnd().endsWith("^O |"), lines[top + 3])
        assertTrue(lines[top + 7].contains("Quit"), lines[top + 7])
        assertTrue(lines[top + 8].contains(" 5/5 "), lines[top + 8])
        assertTrue(t.runtime.hints.any { it.description == "run" })
    }

    @Test
    fun commandPaletteFiltersRunsAndDismisses() {
        val log = ArrayList<String>()
        var open = true
        val t = UiTester(50, 16, ascii) {
            if (open) {
                commandPalette(
                    commands,
                    onDismiss = { log.add("dismiss"); open = false },
                    onRun = { log.add("run ${it.label}") },
                )
            }
        }
        t.type("sv")
        val text = t.text
        assertTrue("File: Save" in text)
        assertFalse("Quit" in text)
        assertTrue(" 2/5 " in text, text)
        t.press("enter")
        assertEquals(listOf("dismiss", "run Save"), log)
        assertFalse("Save" in t.text)
    }

    @Test
    fun commandPaletteSkipsDisabledCommands() {
        val ran = ArrayList<String>()
        val t = UiTester(50, 16, ascii) { commandPalette(commands, onDismiss = {}, onRun = { ran.add(it.label) }) }
        t.press("down", "down")
        t.press("enter")
        assertEquals(listOf("Toggle Terminal"), ran, "Down skips the disabled Save As")
        val only = UiTester(50, 16, ascii) {
            commandPalette(listOf(Command("Off", enabled = false)), onDismiss = {}, onRun = { ran.add(it.label) })
        }
        only.press("down", "enter")
        assertEquals(listOf("Toggle Terminal"), ran)
    }

    @Test
    fun commandPaletteShowsNoMatches() {
        val t = UiTester(50, 16, ascii) { commandPalette(commands, onDismiss = {}, onRun = {}) }
        t.type("qqqq")
        assertTrue("No matches" in t.text)
        assertTrue(" 0/5 " in t.text)
        t.press("enter", "down", "pagedown")
        t.press("backspace", "backspace", "backspace")
        assertTrue("Quit" in t.text)
        val empty = UiTester(50, 16, ascii) { commandPalette(emptyList(), onDismiss = {}, onRun = {}) }
        assertTrue("No matches" in empty.text)
    }

    @Test
    fun commandPaletteMatchesGroupsAfterLabels() {
        val t = UiTester(50, 16, ascii) { commandPalette(commands, onDismiss = {}, onRun = {}) }
        t.type("view")
        assertTrue("View: Toggle Terminal" in t.text)
        assertTrue(" 1/5 " in t.text)
    }

    @Test
    fun commandPaletteEscRestoresFocus() {
        var open = false
        val t = UiTester(50, 16, ascii) {
            button("Open", modifier = Modifier.key("open")) { open = true }
            if (open) commandPalette(commands, onDismiss = { open = false }, onRun = {})
        }
        assertEquals("open", t.focusedKey)
        t.press("enter")
        assertTrue(open)
        assertTrue("Quit" in t.text)
        t.press("esc")
        assertFalse(open)
        assertEquals("open", t.focusedKey)
        t.press("enter")
        assertTrue(open)
        assertTrue("Type a command" in t.text, "the query starts empty on every opening")
    }

    @Test
    fun commandPaletteMouseRunsAndWheelMoves() {
        val ran = ArrayList<String>()
        val t = UiTester(50, 16, ascii) { commandPalette(commands, onDismiss = {}, onRun = { ran.add(it.label) }) }
        t.click("Quit")
        assertEquals(listOf("Quit"), ran)
        t.click("Save As")
        assertEquals(listOf("Quit"), ran, "a disabled command does not run")
        val p = t.find("Open File")!!
        t.scroll(p.x, p.y, down = false)
        t.scroll(p.x, p.y, down = false)
        t.press("enter")
        assertEquals(listOf("Quit", "Save"), ran)
    }

    @Test
    fun commandPaletteScrollsWithPageKeys() {
        val many = (1..40).map { Command("Command $it", keys = "F$it") }
        val ran = ArrayList<String>()
        val t = UiTester(40, 20, ascii) {
            commandPalette(many, onDismiss = {}, onRun = { ran.add(it.label) }, maxVisible = 5)
        }
        t.press("pagedown")
        t.press("enter")
        assertEquals(listOf("Command 5"), ran)
        t.press("pagedown", "pagedown", "pagedown", "pagedown", "pagedown", "pagedown", "pagedown", "pagedown", "pagedown", "pagedown", "pagedown")
        t.press("enter")
        assertEquals("Command 40", ran.last())
        assertTrue(t.lines().any { "Command 40" in it })
    }

    @Test
    fun commandPaletteFitsNarrowScreens() {
        val ran = ArrayList<String>()
        val t = UiTester(16, 6, ascii) {
            commandPalette(commands, onDismiss = {}, onRun = { ran.add(it.label) }, title = "A long palette title")
        }
        val lines = t.lines()
        assertTrue(lines.any { it.startsWith("+- A long...") }, t.text)
        val row = lines.first { "Open" in it }
        assertTrue(row.startsWith("| Open ..."), "the label is cut with an ellipsis: $row")
        assertTrue(row.endsWith("^O |"), row)
        t.type("open")
        t.press("enter")
        assertEquals(listOf("Open File"), ran)
        val unicode = UiTester(30, 8) { commandPalette(listOf(Command("東京タワー", "^T")), onDismiss = {}, onRun = {}) }
        unicode.type("東")
        assertTrue("東京タワー" in unicode.text)
    }

    @Test
    fun commandPaletteNeverHidesTheLabelBehindTheGroup() {
        val t = UiTester(14, 10, ascii) { commandPalette(listOf(Command("Open", "^O", "File")), {}, {}, width = 14) }
        val row = t.lines().first { "^O" in it }
        assertEquals("| Open    ^O |", row, "the group gives way to the label")
        val long = UiTester(20, 10, ascii) {
            commandPalette(listOf(Command("A very long command label", "^L", "File")), {}, {}, width = 20)
        }
        val longRow = long.lines().first { "^L" in it }
        assertTrue(longRow.startsWith("| File: A v..."), longRow)
    }

    @Test
    fun commandPaletteCentresOnTheModifierWidthAndReturnsItsNode() {
        var node: CommandPaletteNode? = null
        val t = UiTester(100, 20, ascii) {
            node = commandPalette(listOf(Command("Open"), Command("Close")), {}, {}, modifier = Modifier.width(80))
        }
        t.type("op")
        val top = t.lines().first { it.contains("+--") }
        assertEquals(10, top.indexOf('+'), top)
        assertEquals(89, top.lastIndexOf('+'), top)
        assertEquals(listOf("Open"), node!!.matches.map { it.label })
        assertEquals("op", node.state.query.text)
    }

    // ---- number field -------------------------------------------------------------------------------------

    @Test
    fun numberFieldStepsWithKeys() {
        var v = 5.0
        val t = UiTester(30, 3, ascii) { column { numberField(v, { v = it }, range = 0.0..20.0, label = "Qty", compact = true) } }
        assertEquals("Qty [- 5    +]", t.lines()[0].trimEnd())
        t.press("up")
        assertEquals(6.0, v)
        t.press("down", "down")
        assertEquals(4.0, v)
        t.type("+")
        assertEquals(5.0, v)
        t.type("-")
        assertEquals(4.0, v)
        t.press("pageup")
        assertEquals(14.0, v)
        t.press("pageup")
        assertEquals(20.0, v, "clamped to the range")
        t.press("home")
        assertEquals(0.0, v)
        t.press("down")
        assertEquals(0.0, v)
        t.press("end")
        assertEquals(20.0, v)
        assertTrue(t.runtime.hints.any { it.description == "step" })
    }

    @Test
    fun numberFieldRoundsToTheStepDecimals() {
        var v = 0.1
        val t = UiTester(30, 3, ascii) { numberField(v, { v = it }, range = 0.0..1.0, step = 0.1, compact = true) }
        t.press("up", "up")
        assertEquals(0.3, v)
        assertTrue("0.3" in t.lines()[0], t.lines()[0])
    }

    @Test
    fun numberFieldTypingCommitsOnEnterWithClamping() {
        var v = 5.0
        val t = UiTester(30, 3, ascii) { numberField(v, { v = it }, range = 0.0..100.0, compact = true) }
        t.type("42")
        assertEquals(5.0, v, "nothing changes before Enter")
        assertTrue("42" in t.lines()[0])
        t.press("enter")
        assertEquals(42.0, v)
        t.type("250")
        t.press("enter")
        assertEquals(100.0, v)
        t.press("backspace", "backspace")
        t.press("enter")
        assertEquals(1.0, v, "Backspace edits the current text")
    }

    @Test
    fun numberFieldShowsErrorsAndEscCancels() {
        var v = 5.0
        val t = UiTester(30, 5, ascii) { column { numberField(v, { v = it }, range = 0.0..100.0) } }
        t.type("1")
        t.type("x")
        val buf = t.render()
        assertEquals(Theme.Default.danger.fg, buf.style(0, 0).fg, "the frame turns red")
        t.press("enter")
        assertEquals(5.0, v, "Enter keeps invalid text")
        assertTrue("1x" in t.lines()[1])
        t.press("esc")
        assertEquals(5.0, v)
        assertEquals("| - 5    + |", t.lines()[1].trimEnd())
        t.type("7")
        t.press("up")
        assertEquals(8.0, v, "stepping while typing starts from the typed value")
    }

    @Test
    fun numberFieldEmptyTextIsRejected() {
        var v = 5.0
        val t = UiTester(30, 3, ascii) { numberField(v, { v = it }, decimals = 1, compact = true) }
        t.press("ctrl+u")
        t.press("enter")
        assertEquals(5.0, v)
        assertEquals(Theme.Default.danger.fg, t.render().style(0, 0).fg)
        t.type("3.5")
        t.press("enter")
        assertEquals(3.5, v)
    }

    @Test
    fun numberFieldCommitsWhenFocusLeaves() {
        var v = 1.0
        var other = 0.0
        val t = UiTester(40, 3, ascii) {
            row(gap = 1) {
                numberField(v, { v = it }, range = 0.0..10.0, compact = true, modifier = Modifier.key("a"))
                numberField(other, { other = it }, compact = true, modifier = Modifier.key("b"))
            }
        }
        t.type("7")
        t.press("tab")
        assertEquals("b", t.focusedKey)
        assertEquals(7.0, v)
        t.press("shift+tab")
        t.type("9")
        t.type("q")
        t.press("tab")
        assertEquals(7.0, v, "invalid text is dropped on blur")
        assertFalse("9q" in t.text)
    }

    @Test
    fun numberFieldMouseStepsAndWheel() {
        var v = 5.0
        val t = UiTester(30, 3, ascii) { numberField(v, { v = it }, range = 0.0..10.0, compact = true) }
        val line = t.lines()[0]
        t.click(line.indexOf('+'), 0)
        assertEquals(6.0, v)
        t.click(line.indexOf('-'), 0)
        t.click(line.indexOf('-'), 0)
        assertEquals(4.0, v)
        t.scroll(3, 0, down = false)
        assertEquals(5.0, v)
        t.scroll(3, 0, down = true)
        assertEquals(4.0, v)
        t.send(MouseEvent(MouseAction.Press, MouseButton.Right, line.indexOf('+'), 0))
        t.send(MouseEvent(MouseAction.Release, MouseButton.Right, line.indexOf('+'), 0))
        assertEquals(4.0, v, "a right click does not step")
    }

    @Test
    fun numberFieldBoxAndFormat() {
        val t = UiTester(30, 4, ascii) {
            column {
                numberField(1536.0, {}, range = 0.0..4096.0, step = 256.0, label = "Memory", format = { "${it.toInt()} MB" })
            }
        }
        val lines = t.lines()
        assertTrue(lines[0].startsWith("+- Memory -"), lines[0])
        assertEquals("| - 1536 MB  + |", lines[1].trimEnd())
    }

    @Test
    fun disabledNumberFieldIgnoresInput() {
        var v = 2.0
        val t = UiTester(30, 3, ascii) { numberField(v, { v = it }, compact = true, enabled = false) }
        assertNull(t.focusedKey)
        t.press("up")
        t.click(t.lines()[0].indexOf('+'), 0)
        assertEquals(2.0, v)
    }

    @Test
    fun numberFieldIgnoresLettersAndFitsNarrowWidths() {
        var v = 2.0
        var quit = 0
        val t = UiTester(6, 3, ascii) {
            onKey("q") { quit++ }
            numberField(v, { v = it }, label = "Long label", compact = true)
        }
        t.type("q")
        assertEquals(1, quit, "letters go to app bindings")
        assertEquals("[-2 +]", t.lines()[0], "too narrow for the label: it goes, the value stays")
        t.press("up")
        assertEquals(3.0, v)
        assertEquals("[-3 +]", t.lines()[0])
        t.click(4, 0)
        assertEquals(4.0, v, "the + is still clickable")
        val mid = UiTester(12, 3, ascii) { numberField(2.0, {}, label = "Long label", compact = true) }
        assertEquals("L... [- 2 +]", mid.lines()[0], "the label is cut first")
        val box = UiTester(10, 3, ascii) { numberField(7.0, {}, label = "Long label") }
        assertEquals("| - 7  + |", box.lines()[1])
    }

    @Test
    fun numberFieldTypesNegativeNumbersWhenTheRangeAllowsThem() {
        val changes = ArrayList<Double>()
        var v = 0.0
        var node: NumberFieldNode? = null
        val t = UiTester(30, 3, ascii) {
            node = numberField(v, { v = it; changes.add(it) }, range = -10.0..10.0, compact = true)
        }
        t.type("-")
        assertTrue(node!!.state.isEditing, "- starts typing a negative number")
        assertFalse(node.hasError, "a lone - is not an error while typing")
        t.type("5")
        assertTrue("-5" in t.lines()[0], t.lines()[0])
        t.press("enter")
        assertEquals(-5.0, v)
        assertEquals(listOf(-5.0), changes)
        t.press("down")
        assertEquals(-6.0, v, "Down still steps")
    }

    @Test
    fun numberFieldSignKeysStepWhileTyping() {
        var v = 5.0
        val t = UiTester(30, 3, ascii) { numberField(v, { v = it }, range = 0.0..100.0, compact = true) }
        t.type("12")
        t.type("+")
        assertEquals(13.0, v, "+ after digits steps from the typed value")
        t.type("20")
        t.type("-")
        assertEquals(19.0, v)
        t.type("4")
        t.type("=")
        assertEquals(5.0, v)
        var e = 0.0
        val sci = UiTester(30, 3, ascii) { numberField(e, { e = it }, decimals = 3, compact = true) }
        sci.type("1e-3")
        sci.press("enter")
        assertEquals(0.001, e, "a sign after the exponent is typed")
    }

    @Test
    fun numberFieldUnfinishedNumbersAreNotErrorsUntilRejected() {
        var v = 1.0
        var node: NumberFieldNode? = null
        val t = UiTester(30, 3, ascii) { node = numberField(v, { v = it }, decimals = 1, compact = true) }
        t.type(".")
        assertFalse(node!!.hasError, "'.' can still become .5")
        t.press("enter")
        assertTrue(node.hasError, "Enter rejects it")
        t.type("5")
        assertFalse(node.hasError)
        t.press("enter")
        assertEquals(0.5, v)
        t.type("1e")
        assertFalse(node.hasError)
        t.type("x")
        assertTrue(node.hasError)
        assertTrue(isPartialNumber("-"))
        assertTrue(isPartialNumber("1e-"))
        assertTrue(isPartialNumber("-."))
        assertFalse(isPartialNumber("1-"))
        assertFalse(isPartialNumber("e"))
    }

    @Test
    fun parseNumberAcceptsCommonForms() {
        assertEquals(1.5, parseNumber("1,5"))
        assertEquals(-2.0, parseNumber(" -2 "))
        assertEquals(0.5, parseNumber(".5"))
        assertEquals(1000.0, parseNumber("1e3"))
        assertNull(parseNumber("NaN"))
        assertNull(parseNumber("1.2.3"))
        assertNull(parseNumber(""))
    }
}
