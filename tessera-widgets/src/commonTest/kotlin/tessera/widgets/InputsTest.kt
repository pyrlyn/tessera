package tessera.widgets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.BorderStyle
import tessera.core.Color
import tessera.core.Glyphs
import tessera.core.Position
import tessera.core.Style
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Modifier
import tessera.ui.ScrollState
import tessera.ui.Theme
import tessera.ui.testing.UiTester

class InputsTest {
    private val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)

    private fun UiTester.lines(): List<String> = text.lines()

    @Test
    fun disabledControlsUseTheDisabledRole() {
        // A theme where "disabled" differs from "muted" and "border", so each role is visible on its own.
        val theme = ascii.copy(disabled = Style.fg(Color.Red))
        val t = UiTester(30, 6, theme) {
            column {
                checkbox(true, "Locked", enabled = false) {}
                button("Deploy", variant = ButtonVariant.Outlined, enabled = false) {}
                textField(TextFieldState("ada"), label = "Email", enabled = false)
            }
        }
        val locked = assertNotNull(t.find("Locked"))
        assertEquals(Color.Red, t.render().style(locked.x, locked.y).fg)
        assertEquals(Color.Red, t.render().style(0, locked.y).fg, "checkbox bracket")
        val deploy = assertNotNull(t.find("Deploy"))
        assertEquals(Color.Red, t.render().style(deploy.x, deploy.y).fg)
        assertEquals(Color.Red, t.render().style(0, deploy.y).fg, "button bracket")
        val email = assertNotNull(t.find("Email"))
        assertEquals(Color.Red, t.render().style(email.x, email.y).fg)
        assertEquals(Color.Red, t.render().style(0, email.y).fg, "field frame")
    }

    // ---- checkbox -----------------------------------------------------------------------------------------

    @Test
    fun filledButtonMarksFocusAndUnderlinesOnHover() {
        val t = UiTester(10, 2) {
            column {
                button("Go", variant = ButtonVariant.Filled) {}
                button("No", variant = ButtonVariant.Filled) {}
            }
        }
        val first = t.lines()[0].trim()
        assertTrue(first.startsWith("›") && first.endsWith("‹") && "Go" in first, first)
        assertEquals("No", t.lines()[1].trim())
        val no = assertNotNull(t.find("No"))
        t.moveMouse(no.x, no.y)
        assertEquals(true, t.render().style(no.x, no.y).underline)
        assertEquals("No", t.lines()[1].trim()) // hover alone draws no focus marks
    }

    @Test
    fun filledButtonFocusMarksFollowTheGlyphs() {
        val t = UiTester(10, 1, ascii) { button("Go", variant = ButtonVariant.Filled) {} }
        val line = t.lines()[0].trim()
        assertTrue(line.startsWith(">") && line.endsWith("<") && "Go" in line, line)
    }

    @Test
    fun checkboxTogglesWithKeysAndClick() {
        var checked = false
        val t = UiTester(30, 3, ascii) { checkbox(checked, "Accept") { checked = it } }
        assertEquals("[ ] Accept", t.lines()[0].trimEnd())
        t.press("space")
        assertTrue(checked)
        assertEquals("[x] Accept", t.lines()[0].trimEnd())
        t.press("enter")
        assertFalse(checked)
        t.click("Accept")
        assertTrue(checked)
        assertTrue(t.runtime.hints.any { it.key == "Space" })
    }

    @Test
    fun checkboxUsesUnicodeCheck() {
        val t = UiTester(20, 1) { checkbox(true, "On") {} }
        assertEquals("[✓] On", t.lines()[0].trimEnd())
    }

    @Test
    fun disabledCheckboxIgnoresInput() {
        var checked = false
        val t = UiTester(20, 2, ascii) { checkbox(checked, "Locked", enabled = false) { checked = it } }
        assertNull(t.focusedKey)
        t.press("space")
        t.click("Locked")
        assertFalse(checked)
    }

    // ---- radio group --------------------------------------------------------------------------------------

    @Test
    fun radioGroupMovesSelectionWithArrowsAndClick() {
        var sel = 0
        val t = UiTester(20, 4, ascii) { radioGroup(listOf("Red", "Green", "Blue"), sel, onSelect = { sel = it }) }
        assertEquals(listOf("* Red", "o Green", "o Blue"), t.lines().take(3).map { it.trimEnd() })
        t.press("down")
        assertEquals(1, sel)
        t.press("up", "up")
        assertEquals(0, sel)
        t.press("end")
        assertEquals(2, sel)
        t.click("Green")
        assertEquals(1, sel)
        assertEquals("* Green", t.lines()[1].trimEnd())
    }

    @Test
    fun focusedRadioOptionStaysVisibleWithoutColours() {
        // Theme.Mono draws focus and selection both bold, so the focused option is underlined as well.
        val styleOf = { focused: Boolean ->
            val t = UiTester(20, 3, Theme.Mono) {
                column(if (focused) Modifier else Modifier.focusable(false)) { radioGroup(listOf("Red", "Green"), 0, onSelect = {}) }
            }
            val red = assertNotNull(t.find("Red"))
            t.render().style(red.x, red.y)
        }
        assertEquals(null, styleOf(false).underline)
        assertEquals(true, styleOf(true).underline)
        // With colours the accent tells them apart, and nothing is underlined.
        val t = UiTester(20, 3) { radioGroup(listOf("Red", "Green"), 0, onSelect = {}) }
        val red = assertNotNull(t.find("Red"))
        assertEquals(Style(fg = Color.Magenta, bold = true), t.render().style(red.x, red.y))
    }

    @Test
    fun horizontalRadioGroupUsesLeftRight() {
        var sel = -1
        val t = UiTester(30, 1, ascii) {
            radioGroup(listOf("A", "B", "C"), sel, horizontal = true, onSelect = { sel = it })
        }
        assertEquals("o A  o B  o C", t.lines()[0].trimEnd())
        t.press("right")
        assertEquals(0, sel)
        t.press("right", "right")
        assertEquals(2, sel)
        t.press("down")
        assertEquals(2, sel)
        t.click(5, 0)
        assertEquals(1, sel)
        assertEquals("o A  * B  o C", t.lines()[0].trimEnd())
    }

    // ---- switch -------------------------------------------------------------------------------------------

    @Test
    fun switchTogglesAndRendersInAscii() {
        var on = false
        val t = UiTester(20, 1, ascii) { switch(on, "Wi-Fi") { on = it } }
        assertEquals("o OFF Wi-Fi", t.lines()[0].trimEnd())
        t.press("space")
        assertTrue(on)
        assertEquals(" ON * Wi-Fi", t.lines()[0].trimEnd())
        t.press("left")
        assertFalse(on)
        t.press("right")
        assertTrue(on)
        t.click("Wi-Fi")
        assertFalse(on)
    }

    @Test
    fun switchIsVisibleWithoutColors() {
        val t = UiTester(20, 1, Theme.Mono) { switch(true, "Dark mode") {} }
        val buf = t.render()
        assertTrue(buf.style(1, 0).isReverse, "the ON pill must be reverse video in Mono")
        assertFalse(buf.style(7, 0).isReverse)
    }

    // ---- text field ---------------------------------------------------------------------------------------

    @Test
    fun textFieldEditingKeys() {
        val s = TextFieldState()
        var submitted: String? = null
        val t = UiTester(30, 5, ascii) { textField(s, placeholder = "Name", onSubmit = { submitted = it }) }
        val empty = t.lines()
        assertEquals("+" + "-".repeat(28) + "+", empty[0])
        assertEquals("| Name", empty[1].take(6))
        t.type("hello world")
        assertEquals("hello world", s.text)
        assertEquals(11, s.cursor)
        t.press("ctrl+w")
        assertEquals("hello ", s.text)
        t.press("ctrl+a")
        t.type("X")
        assertEquals("Xhello ", s.text)
        t.press("end", "backspace")
        assertEquals("Xhello", s.text)
        t.press("home", "delete")
        assertEquals("hello", s.text)
        t.press("alt+left")
        assertEquals(0, s.cursor)
        t.press("ctrl+right")
        assertEquals(5, s.cursor)
        t.press("left", "left", "ctrl+k")
        assertEquals("hel", s.text)
        t.press("ctrl+u")
        assertEquals("", s.text)
        t.press("ctrl+z")
        assertEquals("hel", s.text)
        t.press("enter")
        assertEquals("hel", submitted)
        assertTrue(t.runtime.hints.any { it.description == "submit" })
    }

    @Test
    fun textFieldPlacesTerminalCursor() {
        val s = TextFieldState("abc")
        val t = UiTester(20, 3, ascii) { textField(s) }
        t.render()
        assertEquals(Position(5, 1), t.cursor)
        t.press("left")
        t.render()
        assertEquals(Position(4, 1), t.cursor)
    }

    @Test
    fun textFieldScrollsHorizontally() {
        val s = TextFieldState()
        val t = UiTester(10, 3, ascii) { textField(s) }
        t.type("abcdefghij")
        assertEquals("| fghij  |", t.lines()[1])
        assertEquals(Position(7, 1), t.cursor)
        t.press("home")
        assertEquals("| abcdef |", t.lines()[1])
        assertEquals(Position(2, 1), t.cursor)
    }

    @Test
    fun textFieldEditsWideCharactersAsWholes() {
        val s = TextFieldState()
        val t = UiTester(20, 3, ascii) { textField(s) }
        t.type("日本語")
        assertEquals(3, s.length)
        t.render()
        assertEquals(Position(8, 1), t.cursor)
        t.press("backspace")
        assertEquals("日本", s.text)
        t.type("👍🏽")
        assertEquals(3, s.length)
        t.press("backspace")
        assertEquals("日本", s.text)
        t.press("left")
        t.render()
        assertEquals(Position(4, 1), t.cursor)
    }

    @Test
    fun textFieldPasteMaxLengthAndCounter() {
        val s = TextFieldState()
        val t = UiTester(30, 3, ascii) { textField(s) }
        t.paste("a\nb\r\nc\td")
        assertEquals("a b c d", s.text)

        val limited = TextFieldState(maxLength = 3)
        val t2 = UiTester(30, 3, ascii) { textField(limited, label = "Code") }
        t2.type("abcdef")
        assertEquals("abc", limited.text)
        val top = t2.lines()[0]
        assertTrue(top.startsWith("+- Code -"), top)
        assertTrue(" 3/3 " in top, top)
    }

    @Test
    fun clickPositionsTextFieldCursor() {
        val s = TextFieldState("hello")
        val t = UiTester(20, 3, ascii) { textField(s) }
        t.click(4, 1)
        assertEquals(2, s.cursor)
        t.click(18, 1)
        assertEquals(5, s.cursor)
    }

    @Test
    fun passwordFieldMasksText() {
        val s = TextFieldState("secret")
        val t = UiTester(20, 3, ascii) { textField(s, password = true) }
        val screen = t.text
        assertTrue("******" in screen, screen)
        assertFalse("secret" in screen)
    }

    @Test
    fun textFieldValidationShowsErrorAndBlocksSubmit() {
        val s = TextFieldState()
        var submitted: String? = null
        val t = UiTester(30, 6, ascii) {
            textField(s, validate = { if (it.length < 3) "Too short" else null }, onSubmit = { submitted = it })
        }
        assertFalse("Too short" in t.text, "no error before the user typed")
        t.type("ab")
        assertEquals("x Too short", t.lines()[3].trimEnd())
        t.press("enter")
        assertNull(submitted)
        t.type("c")
        assertFalse("Too short" in t.text)
        t.press("enter")
        assertEquals("abc", submitted)
    }

    @Test
    fun compactTextFieldUsesPrompt() {
        val s = TextFieldState()
        val t = UiTester(30, 2, ascii) { textField(s, placeholder = "Search", label = "Find", compact = true) }
        assertEquals("Find > Search", t.lines()[0].trimEnd())
        t.type("kotlin")
        assertEquals("Find > kotlin", t.lines()[0].trimEnd())
        assertEquals(Position(13, 0), t.cursor)
    }

    // ---- text area ----------------------------------------------------------------------------------------

    @Test
    fun textAreaNewlinesAndVerticalMoves() {
        val s = TextAreaState()
        val t = UiTester(20, 8, ascii) { column { textArea(s) } }
        t.type("ab\ncd")
        assertEquals("ab\ncd", s.text)
        val lines = t.lines()
        assertEquals("| ab", lines[1].take(4))
        assertEquals("| cd", lines[2].take(4))
        t.press("up")
        assertEquals(2, s.cursor)
        t.press("home", "down")
        assertEquals(3, s.cursor)
        t.press("ctrl+k")
        assertEquals("ab\n", s.text)
        t.press("backspace")
        assertEquals("ab", s.text)
    }

    @Test
    fun textAreaSoftWrapsAndMovesByVisualLine() {
        val s = TextAreaState()
        val t = UiTester(12, 8, ascii) { column { textArea(s) } }
        t.type("hello brave world")
        val lines = t.lines()
        assertEquals("| hello    |", lines[1])
        assertEquals("| brave    |", lines[2])
        assertEquals("| world    |", lines[3])
        assertTrue(lines[4].startsWith("+-"), "box has 3 text rows")
        t.press("up")
        assertEquals(11, s.cursor)
        t.press("up")
        assertEquals(5, s.cursor)
        t.press("up")
        assertEquals(0, s.cursor)
    }

    @Test
    fun textAreaScrollsToKeepCursorVisible() {
        val s = TextAreaState()
        val t = UiTester(20, 10, ascii) { column { textArea(s, maxLines = 3) } }
        t.type("l1\nl2\nl3\nl4\nl5\nl6")
        var screen = t.text
        assertTrue("l6" in screen && "l4" in screen, screen)
        assertFalse("l1" in screen, screen)
        assertEquals(Position(4, 3), t.cursor)
        t.press("ctrl+home")
        screen = t.text
        assertTrue("l1" in screen && !("l6" in screen), screen)
        t.scroll(5, 2, down = true)
        assertTrue("l2" in t.text && !("l1" in t.text))
        t.click(3, 1)
        assertEquals(4, s.cursor) // "l2" row, column 1
    }

    // ---- select -------------------------------------------------------------------------------------------

    @Test
    fun selectOpensPicksAndCloses() {
        val opts = listOf("Apple", "Banana", "Cherry")
        var sel = 0
        val t = UiTester(30, 12, ascii) {
            column { select(opts, sel, { sel = it }) }
        }
        val fieldKey = t.focusedKey
        assertNotNull(fieldKey)
        assertTrue(t.lines()[1].startsWith("| Apple"), t.text)
        assertFalse("Cherry" in t.text)
        t.press("enter")
        assertTrue("Banana" in t.text && "Cherry" in t.text, t.text)
        assertTrue(t.lines()[4].contains("x Apple"), "selected option is marked:\n${t.text}")
        t.press("down", "enter")
        assertEquals(1, sel)
        assertFalse("Cherry" in t.text)
        assertEquals(fieldKey, t.focusedKey)
        t.press("space", "esc")
        assertEquals(1, sel)
        assertFalse("Cherry" in t.text)
        assertEquals(fieldKey, t.focusedKey)
    }

    @Test
    fun selectTypeAheadAndArrowsWhileClosed() {
        val opts = listOf("Apple", "Banana", "Blueberry", "Cherry")
        var sel = 0
        val t = UiTester(30, 12, ascii) { column { select(opts, sel, { sel = it }) } }
        t.type("b")
        assertEquals(1, sel)
        t.type("b")
        assertEquals(2, sel)
        t.press("down")
        assertEquals(3, sel)
        t.press("down")
        assertEquals(3, sel)
        t.press("enter")
        t.type("a")
        t.press("enter")
        assertEquals(0, sel)
    }

    @Test
    fun selectWorksWithTheMouse() {
        val opts = listOf("Apple", "Banana", "Cherry")
        var sel = 2
        val t = UiTester(30, 12, ascii) { column { select(opts, sel, { sel = it }, label = "Fruit") } }
        assertTrue(t.lines()[0].startsWith("+- Fruit -"))
        t.click(3, 1)
        assertTrue("Banana" in t.text)
        t.click("Banana")
        assertEquals(1, sel)
        assertFalse("Apple" in t.text)
        t.click(3, 1)
        assertTrue("Apple" in t.text)
        t.click(28, 10)
        assertFalse("Apple" in t.text, "a click outside closes the list")
        assertEquals(1, sel)
    }

    // ---- slider -------------------------------------------------------------------------------------------

    @Test
    fun sliderKeys() {
        var v = 50.0
        val t = UiTester(30, 1, ascii) { slider(v, 0.0..100.0, step = 10.0, onChange = { v = it }) }
        t.press("right")
        assertEquals(60.0, v)
        t.press("home")
        assertEquals(0.0, v)
        t.press("end")
        assertEquals(100.0, v)
        t.press("pagedown")
        assertEquals(90.0, v)
        t.press("left")
        assertEquals(80.0, v)
    }

    @Test
    fun sliderRendersTrackInAscii() {
        val t0 = UiTester(30, 1, ascii) { slider(0.0, 0.0..100.0, onChange = {}) }
        assertEquals("*" + "-".repeat(25) + "   0", t0.lines()[0])
        val t1 = UiTester(30, 1, ascii) { slider(100.0, 0.0..100.0, label = "Vol", onChange = {}) }
        assertEquals("Vol " + "=".repeat(21) + "*" + " 100", t1.lines()[0])
        val t2 = UiTester(20, 1, ascii) { slider(0.25, 0.0..1.0, step = 0.05, onChange = {}) }
        assertTrue(t2.lines()[0].endsWith(" 0.25"), t2.lines()[0])
    }

    @Test
    fun sliderClickAndDrag() {
        var v = 0.0
        val t = UiTester(30, 1, ascii) { slider(v, 0.0..100.0, step = 10.0, onChange = { v = it }) }
        t.click(25, 0)
        assertEquals(100.0, v)
        t.click(13, 0)
        assertEquals(50.0, v)
        t.send(MouseEvent(MouseAction.Press, MouseButton.Left, 0, 0))
        assertEquals(0.0, v)
        t.send(MouseEvent(MouseAction.Drag, MouseButton.Left, 40, 0))
        assertEquals(100.0, v)
        t.send(MouseEvent(MouseAction.Release, MouseButton.Left, 40, 0))
        assertEquals(100.0, v)
    }

    // ---- robustness ---------------------------------------------------------------------------------------

    @Test
    fun tinySizesAndEmptyDataDoNotCrash() {
        val field = TextFieldState("日本語のテキスト")
        val area = TextAreaState("some text\nmore")
        for (w in 0..4) {
            for (theme in listOf(Theme.Default, Theme.Mono, ascii)) {
                val t = UiTester(w, 30, theme) {
                    column {
                    checkbox(true, "Label") {}
                    radioGroup(emptyList(), -1, onSelect = {})
                    radioGroup(listOf("x", "y"), 0, horizontal = true, onSelect = {})
                    switch(true, "S") {}
                    textField(field, label = "Label")
                    textField(field, compact = true, password = true)
                    textArea(area, modifier = Modifier.width(w))
                    select(emptyList(), -1, {})
                    select(listOf("a"), 0, {}, compact = true)
                    slider(5.0, 5.0..5.0, onChange = {})
                    }
                }
                t.render()
                t.press("enter", "down", "tab", "space", "left", "end")
                t.type("ab")
                t.click(0, 0)
                t.render()
            }
        }
    }

    // ---- review: edge cases -------------------------------------------------------------------------------

    @Test
    fun clickControlsActOnlyOnAFullLeftClick() {
        var checked = false
        var on = false
        val t = UiTester(20, 4, ascii) {
            column {
                checkbox(checked, "Box") { checked = it }
                switch(on, "Sw") { on = it }
                text("free")
            }
        }
        // A right click must not toggle.
        t.click(5, 0, MouseButton.Right)
        t.click(7, 1, MouseButton.Right)
        assertFalse(checked)
        assertFalse(on)
        // A press that started elsewhere and is released over the control must not toggle.
        t.send(MouseEvent(MouseAction.Press, MouseButton.Left, 1, 2))
        t.send(MouseEvent(MouseAction.Release, MouseButton.Left, 5, 0))
        t.send(MouseEvent(MouseAction.Press, MouseButton.Left, 1, 2))
        t.send(MouseEvent(MouseAction.Release, MouseButton.Left, 7, 1))
        assertFalse(checked)
        assertFalse(on)
        // A press on the control released outside cancels.
        t.send(MouseEvent(MouseAction.Press, MouseButton.Left, 5, 0))
        t.send(MouseEvent(MouseAction.Release, MouseButton.Left, 15, 3))
        assertFalse(checked)
        t.click(5, 0)
        assertTrue(checked)
    }

    @Test
    fun buttonIgnoresRightClick() {
        var clicks = 0
        val t = UiTester(20, 2, ascii) { button("Go") { clicks++ } }
        t.click(2, 0, MouseButton.Right)
        assertEquals(0, clicks)
        t.click(2, 0)
        assertEquals(1, clicks)
    }

    @Test
    fun clickThatDismissesAModalDoesNotClickWhatIsUnderIt() {
        var clicks = 0
        var open = true
        val t = UiTester(30, 7, ascii) {
            button("Delete") { clicks++ }
            if (open) overlay(onDismiss = { open = false }) { text("dialog") }
        }
        t.click(3, 0)
        assertFalse(open)
        assertEquals(0, clicks)
        t.click(3, 0)
        assertEquals(1, clicks)
    }

    @Test
    fun sliderStepsFromAnOffsetMinimum() {
        var v = 0.5
        val t = UiTester(30, 1, ascii) { slider(v, 0.5..10.5, step = 1.0, onChange = { v = it }) }
        t.press("right")
        assertEquals(1.5, v)
        t.press("right")
        assertEquals(2.5, v)
        t.press("end")
        assertEquals(10.5, v)
    }

    @Test
    fun sliderIgnoresDragThatStartedElsewhere() {
        var v = 0.0
        val t = UiTester(30, 3, ascii) {
            column {
                text("header")
                slider(v, 0.0..100.0, step = 10.0, onChange = { v = it })
            }
        }
        t.send(MouseEvent(MouseAction.Press, MouseButton.Left, 1, 0))
        t.send(MouseEvent(MouseAction.Drag, MouseButton.Left, 20, 1))
        t.send(MouseEvent(MouseAction.Release, MouseButton.Left, 20, 1))
        assertEquals(0.0, v)
    }

    @Test
    fun textFieldIgnoresDragThatStartedElsewhere() {
        val s = TextFieldState("hello")
        val t = UiTester(20, 5, ascii) {
            column {
                text("header")
                textField(s)
            }
        }
        t.send(MouseEvent(MouseAction.Press, MouseButton.Left, 1, 0))
        t.send(MouseEvent(MouseAction.Drag, MouseButton.Left, 3, 2))
        t.send(MouseEvent(MouseAction.Release, MouseButton.Left, 3, 2))
        assertEquals(5, s.cursor)
    }

    @Test
    fun selectMenuIgnoresRightButtonRelease() {
        val opts = listOf("Apple", "Banana", "Cherry")
        var sel = 0
        val t = UiTester(30, 12, ascii) { column { select(opts, sel, { sel = it }) } }
        t.press("enter")
        val p = t.find("Banana")
        assertNotNull(p)
        t.send(MouseEvent(MouseAction.Press, MouseButton.Right, p.x, p.y))
        t.send(MouseEvent(MouseAction.Release, MouseButton.Right, p.x, p.y))
        assertEquals(0, sel)
        assertTrue("Cherry" in t.text, "the list stays open")
    }

    @Test
    fun selectTreatsOutOfRangeSelectionAsNone() {
        val opts = listOf("Apple", "Banana", "Cherry")
        var sel = 7
        val t = UiTester(30, 12, ascii) { column { select(opts, sel, { sel = it }) } }
        t.press("up")
        assertEquals(0, sel)
    }

    @Test
    fun compactSelectMenuOpensUnderTheBrackets() {
        val opts = listOf("Apple", "Banana")
        val t = UiTester(40, 12, ascii) { column { select(opts, 0, {}, label = "Fruit", compact = true) } }
        t.press("enter")
        val lines = t.lines()
        assertTrue(lines[0].startsWith("Fruit [ Apple"), lines[0])
        assertTrue(lines[1].startsWith("      +-"), "menu is aligned with the field, not the label:\n${t.text}")
    }

    @Test
    fun textAreaWrappedLineDoesNotStartWithSpace() {
        val s = TextAreaState()
        // width 8: border + padding (3) and a gutter (1) leave 4 text cells.
        val t = UiTester(8, 8, ascii) { column { textArea(s) } }
        t.type("abcd efgh")
        val lines = t.lines()
        assertEquals("| abcd |", lines[1])
        assertEquals("| efgh |", lines[2])
        t.press("ctrl+home", "down")
        assertEquals(5, s.cursor)
    }

    @Test
    fun cursorIsHiddenWhenFieldIsScrolledOutOfView() {
        val s = TextFieldState("abc")
        val scroll = ScrollState()
        val t = UiTester(20, 4, ascii) {
            scroll(scroll, Modifier.height(4)) {
                textField(s)
                for (i in 0 until 10) text("row $i")
            }
        }
        t.render()
        assertNotNull(t.cursor)
        t.scroll(2, 1, down = true)
        t.scroll(2, 1, down = true)
        t.render()
        assertFalse("abc" in t.text, t.text)
        assertNull(t.cursor, "the cursor must not show over other content")
    }

    @Test
    fun clearingAFieldResetsTouched() {
        val s = TextFieldState()
        val t = UiTester(30, 6, ascii) {
            textField(s, validate = { if (it.isEmpty()) "Required" else null }, onSubmit = { s.clear() })
        }
        t.type("abc")
        t.press("enter")
        assertEquals("", s.text)
        assertFalse("Required" in t.text, t.text)
    }

    @Test
    fun negativeMaxLengthIsRejected() {
        assertFailsWith<IllegalArgumentException> { TextFieldState(maxLength = -1) }
    }

    @Test
    fun labelsAreCutWithEllipsis() {
        val t = UiTester(10, 3, ascii) {
            column {
                checkbox(false, "A very long label") {}
                switch(false, "Long label") {}
            }
        }
        assertEquals("[ ] A v...", t.lines()[0])
        assertEquals("o OFF L...", t.lines()[1])
    }
}
