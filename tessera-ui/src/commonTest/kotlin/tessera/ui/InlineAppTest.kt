package tessera.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import tessera.terminal.HeadlessTerminal
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.KeyEventKind
import tessera.terminal.KittyKeyboard
import tessera.terminal.Terminal
import tessera.ui.testing.UiTester

class InlineAppTest {
    @Test
    fun inlineAppDrawsInARegionOfTheMainScreen() {
        val terminal = HeadlessTerminal(20, 6)
        var screen = tessera.core.Size.Zero
        runApp(config = AppConfig(terminal = terminal, inlineRows = 2)) {
            screen = this.screen
            text("hello")
        }
        assertEquals(tessera.core.Size(20, 2), screen)
        assertFalse(terminal.output.contains("\u001b[?1049h"), "no alternate screen")
        assertFalse(terminal.output.contains("\u001b[2J"), "the shell's lines stay on screen")
        // No cursor report from a headless terminal: the region is the bottom two rows.
        assertTrue(terminal.output.contains("\u001b[5;1H\u001b[0mhello"), terminal.output)
    }

    @Test
    fun kittyFlagsArePushedAndPopped() {
        val terminal = HeadlessTerminal(20, 6)
        runApp(config = AppConfig(terminal = terminal, kittyKeyboardFlags = KittyKeyboard.DISAMBIGUATE_ESCAPE_CODES)) {
            text("x")
        }
        assertTrue(terminal.output.contains("\u001b[>1u"))
        assertTrue(terminal.output.endsWith("\u001b[?1049l") && terminal.output.contains("\u001b[<u"))
    }

    @Test
    fun keyReleasesAreNotRouted() {
        var pressed = 0
        val t = UiTester(20, 2) {
            onKey("ctrl+enter") { pressed++ }
            text("x")
        }
        t.send(KeyEvent(KeyCode.Enter, ctrl = true))
        t.send(KeyEvent(KeyCode.Enter, ctrl = true, kind = KeyEventKind.Repeat))
        t.send(KeyEvent(KeyCode.Enter, ctrl = true, kind = KeyEventKind.Release))
        assertEquals(2, pressed)
    }

    @Test
    fun aReleasedSuspendKeyDoesNotSuspend() {
        val headless = HeadlessTerminal(20, 2)
        var suspended = 0
        val terminal = object : Terminal by headless {
            override fun suspendProcess() {
                suspended++
            }
        }
        val press = KeyEvent.char("z", ctrl = true)
        headless.send(press, press.copy(kind = KeyEventKind.Release))
        var undone = 0
        runApp(config = AppConfig(terminal = terminal)) {
            onKey("ctrl+z") { undone++ }
            text("x")
        }
        assertEquals(1, undone)
        assertEquals(0, suspended, "the UI took the press, so its release must not suspend the app")
    }
}
