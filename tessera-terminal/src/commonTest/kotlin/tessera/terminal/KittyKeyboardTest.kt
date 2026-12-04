package tessera.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KittyKeyboardTest {
    private fun decode(s: String): List<Event> = InputDecoder().feed(s.encodeToByteArray())

    private fun decodeAll(s: String): List<Event> {
        val d = InputDecoder()
        return d.feed(s.encodeToByteArray()) + d.flushTimeout()
    }

    private fun key(code: KeyCode, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false) =
        KeyEvent.of(code, ctrl = ctrl, alt = alt, shift = shift)

    // --- CSI u keys ---

    @Test
    fun modifiedEnterKeysAreDistinct() {
        assertEquals(listOf(key(KeyCode.Enter, ctrl = true)), decode("\u001b[13;5u"))
        assertEquals(listOf(key(KeyCode.Enter, shift = true)), decode("\u001b[13;2u"))
        assertEquals(listOf(key(KeyCode.Enter, alt = true)), decode("\u001b[13;3u"))
        assertEquals(listOf(key(KeyCode.Enter)), decode("\u001b[13u"))
        assertTrue((decode("\u001b[13;5u").single() as KeyEvent).matches("ctrl+enter"))
        assertTrue((decode("\u001b[13;2u").single() as KeyEvent).matches("shift+enter"))
    }

    @Test
    fun escapeTabAndBackspace() {
        // Escape needs no timeout under the protocol: the whole key is one sequence.
        assertEquals(listOf(key(KeyCode.Escape)), decode("\u001b[27u"))
        assertEquals(listOf(key(KeyCode.Tab, shift = true)), decode("\u001b[9;2u"))
        assertEquals(listOf(key(KeyCode.Backspace, ctrl = true)), decode("\u001b[127;5u"))
    }

    @Test
    fun characterKeysWithModifiers() {
        assertEquals(listOf(KeyEvent.char("c", ctrl = true)), decode("\u001b[99;5u"))
        assertEquals(listOf(KeyEvent.char("i", ctrl = true)), decode("\u001b[105;5u"))
        assertEquals(listOf(KeyEvent.char("x", alt = true)), decode("\u001b[120;3u"))
        // Meta counts as Alt, as it does in the legacy encoding.
        assertEquals(listOf(KeyEvent.char("x", alt = true)), decode("\u001b[120;33u"))
        assertEquals(listOf(KeyEvent.char(" ", ctrl = true)), decode("\u001b[32;5u"))
    }

    @Test
    fun shiftGoesIntoTheCharacter() {
        assertEquals(listOf(KeyEvent.char("A", ctrl = true)), decode("\u001b[97;6u"))
        // With alternate keys reported, the shifted key is used as is.
        assertEquals(listOf(KeyEvent.char("@", ctrl = true)), decode("\u001b[50:64;6u"))
        assertTrue((decode("\u001b[97;6u").single() as KeyEvent).matches("ctrl+shift+a"))
    }

    @Test
    fun lockModifiersAreIgnored() {
        // Caps Lock (64) and Num Lock (128) do not change which key it is.
        assertEquals(listOf(KeyEvent.char("c", ctrl = true)), decode("\u001b[99;69u"))
        assertEquals(listOf(key(KeyCode.Enter, ctrl = true)), decode("\u001b[13;133u"))
    }

    @Test
    fun keysTesseraCannotExpressAreDropped() {
        // Super+c and Hyper+c, F13, a lone left Shift, a media key: none is a plain key.
        assertEquals(listOf(KeyEvent.char("a")), decode("\u001b[99;9u\u001b[99;17u\u001b[57376u\u001b[57441u\u001b[57428ua"))
    }

    @Test
    fun keypadKeys() {
        assertEquals(listOf(KeyEvent.char("7")), decode("\u001b[57406u"))
        assertEquals(listOf(KeyEvent.char("+")), decode("\u001b[57413u"))
        assertEquals(listOf(key(KeyCode.Enter)), decode("\u001b[57414u"))
        assertEquals(listOf(key(KeyCode.Up, ctrl = true)), decode("\u001b[57419;5u"))
    }

    @Test
    fun malformedCsiUIsDropped() {
        assertEquals(listOf(KeyEvent.char("z")), decode("\u001b[u\u001b[;5uz"))
        assertEquals(listOf(KeyEvent.char("z")), decode("\u001b[55296uz"))
    }

    // --- event types ---

    @Test
    fun eventTypesOfCsiUKeys() {
        assertEquals(
            listOf(
                KeyEvent(KeyCode.Enter, ctrl = true),
                KeyEvent(KeyCode.Enter, ctrl = true, kind = KeyEventKind.Repeat),
                KeyEvent(KeyCode.Enter, ctrl = true, kind = KeyEventKind.Release),
            ),
            decode("\u001b[13;5:1u\u001b[13;5:2u\u001b[13;5:3u"),
        )
        assertEquals(listOf(KeyEvent(KeyCode.Char, "a", kind = KeyEventKind.Release)), decode("\u001b[97;1:3u"))
    }

    @Test
    fun eventTypesOfLegacyKeySequences() {
        assertEquals(listOf(KeyEvent(KeyCode.Up, kind = KeyEventKind.Release)), decode("\u001b[1;1:3A"))
        assertEquals(listOf(KeyEvent(KeyCode.Delete, shift = true, kind = KeyEventKind.Repeat)), decode("\u001b[3;2:2~"))
        assertEquals(listOf(KeyEvent(KeyCode.F1, kind = KeyEventKind.Release)), decode("\u001b[1;1:3P"))
    }

    // --- replies to queries ---

    @Test
    fun cursorPositionReport() {
        assertEquals(listOf(CursorPositionEvent(0, 0)), decode("\u001b[1;1R"))
        assertEquals(listOf(CursorPositionEvent(4, 22)), decode("\u001b[23;5R"))
        // Row 1 at a column a modifier could name is F3 with that modifier.
        assertEquals(listOf(key(KeyCode.F3, ctrl = true)), decode("\u001b[1;5R"))
    }

    @Test
    fun privateCsiRepliesArriveWhole() {
        assertEquals(
            listOf(
                TerminalReplyEvent("\u001b[?1u"),
                TerminalReplyEvent("\u001b[?62;22c"),
                TerminalReplyEvent("\u001b[?2026;2\$y"),
                KeyEvent.char("b"),
            ),
            decode("\u001b[?1u\u001b[?62;22c\u001b[?2026;2\$yb"),
        )
    }

    @Test
    fun oscRepliesArriveWhole() {
        assertEquals(
            listOf(TerminalReplyEvent("\u001b]22;default\u001b\\"), TerminalReplyEvent("\u001b]11;rgb:0/0/0\u0007")),
            decode("\u001b]22;default\u001b\\\u001b]11;rgb:0/0/0\u0007"),
        )
    }

    @Test
    fun oscSplitAcrossReadsWaits() {
        val d = InputDecoder()
        assertEquals(emptyList<Event>(), d.feed("\u001b]22;poi".encodeToByteArray()))
        assertTrue(d.hasPending)
        assertEquals(listOf<Event>(TerminalReplyEvent("\u001b]22;pointer\u001b\\")), d.feed("nter\u001b\\".encodeToByteArray()))
    }

    @Test
    fun altBracketIsStillAKey() {
        assertEquals(listOf(KeyEvent.char("]", alt = true)), decodeAll("\u001b]"))
        // A control byte cannot be inside an OSC string, so this was Alt+] and Enter.
        assertEquals(listOf(KeyEvent.char("]", alt = true), key(KeyCode.Enter)), decode("\u001b]\r"))
        // Text after Alt+] that never ends as an OSC string is typed after the timeout.
        assertEquals(
            listOf(KeyEvent.char("]", alt = true), KeyEvent.char("a"), KeyEvent.char("b")),
            decodeAll("\u001b]ab"),
        )
    }
}
