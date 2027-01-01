package tessera.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TerminalModesTest {
    @Test
    fun kittyFlagsArePushedOnStartAndPoppedOnStop() {
        val options = TerminalOptions(
            kittyKeyboardFlags = KittyKeyboard.DISAMBIGUATE_ESCAPE_CODES or KittyKeyboard.REPORT_EVENT_TYPES,
        )
        assertTrue(TerminalModes.enter(options).endsWith("\u001b[>3u"))
        // Popped first, so the shell gets its keyboard back before anything else is undone.
        assertTrue(TerminalModes.leave(options).startsWith("\u001b[<u"))
    }

    @Test
    fun noKittyBytesWithoutFlags() {
        val options = TerminalOptions()
        assertFalse(TerminalModes.enter(options).contains("u"))
        assertFalse(TerminalModes.leave(options).contains("<u"))
    }

    @Test
    fun inlineModeKeepsTheMainScreen() {
        val options = TerminalOptions(alternateScreen = false)
        assertFalse(TerminalModes.enter(options).contains("1049"))
        assertFalse(TerminalModes.leave(options).contains("1049"))
    }

    @Test
    fun headlessTerminalWritesTheModes() {
        val terminal = HeadlessTerminal()
        val options = TerminalOptions(mouse = MouseMode.Off, kittyKeyboardFlags = KittyKeyboard.DISAMBIGUATE_ESCAPE_CODES)
        terminal.start(options)
        terminal.write("x")
        terminal.stop()
        terminal.stop()
        assertEquals(TerminalModes.enter(options) + "x" + TerminalModes.leave(options), terminal.output)
        assertFalse(terminal.output.contains("?1000h"), "no mouse capture when it is off")
    }
}
