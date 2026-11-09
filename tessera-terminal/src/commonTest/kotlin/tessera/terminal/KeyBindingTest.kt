package tessera.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import tessera.core.ColorDepth

class KeyBindingTest {
    @Test
    fun parsesCommonForms() {
        assertTrue(KeyEvent.char("c", ctrl = true).matches("ctrl+c"))
        assertTrue(KeyEvent.char("c", ctrl = true).matches("^C"))
        assertTrue(KeyEvent.char("t", alt = true).matches("M-t"))
        assertTrue(KeyEvent.of(KeyCode.Tab, shift = true).matches("shift+tab"))
        assertTrue(KeyEvent.of(KeyCode.F5).matches("f5"))
        assertTrue(KeyEvent.char(" ").matches("space"))
        assertTrue(KeyEvent.char("+").matches("+"))
        assertTrue(KeyEvent.char("+", ctrl = true).matches("ctrl++"))
        assertFalse(KeyEvent.of(KeyCode.Tab).matches("shift+tab"))
        assertEquals("^S", KeyBinding.parse("ctrl+s").label())
    }

    @Test
    fun capabilitiesFromEnvironment() {
        val env = mapOf("TERM" to "xterm-256color", "LANG" to "en_US.UTF-8")
        assertEquals(Capabilities(ColorDepth.Indexed256, true), Capabilities.fromEnvironment { env[it] })
        assertEquals(ColorDepth.None, Capabilities.fromEnvironment { (env + ("NO_COLOR" to "1"))[it] }.colorDepth)
        assertFalse(Capabilities.fromEnvironment { if (it == "TERM") "xterm" else null }.unicode)
    }

    @Test
    fun rendererEmitsOnlyChanges() {
        val r = FrameRenderer(ColorDepth.Ansi16, synchronizedOutput = false)
        val b = tessera.core.Buffer(3, 1)
        b.setCell(0, 0, "a", tessera.core.Style.Default)
        r.render(b)
        b.setCell(2, 0, "z", tessera.core.Style.Default)
        val out = r.render(b)
        assertEquals("\u001b[1;3H\u001b[0mz\u001b[0m", out)
    }

    @Test
    fun unknownMultiCharacterKeysThrow() {
        for (bad in listOf("dn", "f0", "ctrl+ab")) {
            kotlin.test.assertFailsWith<IllegalArgumentException>(bad) { KeyBinding.parse(bad) }
        }
        assertEquals(KeyCode.Char, KeyBinding.parse("👍").code)
    }
}
