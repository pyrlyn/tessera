package tessera.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InputDecoderTest {
    private fun bytes(s: String): ByteArray = s.encodeToByteArray()

    private fun decode(s: String): List<Event> = InputDecoder().feed(bytes(s))

    private fun decodeAll(s: String): List<Event> {
        val d = InputDecoder()
        return d.feed(bytes(s)) + d.flushTimeout()
    }

    /** Feeds [input] one byte at a time. */
    private fun decodeBytewise(input: ByteArray): List<Event> {
        val d = InputDecoder()
        val out = ArrayList<Event>()
        for (b in input) out += d.feed(byteArrayOf(b))
        return out
    }

    private fun ch(c: String, ctrl: Boolean = false, alt: Boolean = false) = KeyEvent.char(c, ctrl = ctrl, alt = alt)

    private fun key(code: KeyCode, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false) =
        KeyEvent.of(code, ctrl = ctrl, alt = alt, shift = shift)

    // --- plain text and control keys ---

    @Test
    fun printableAscii() {
        assertEquals(listOf(ch("a"), ch("B"), ch(" "), ch("~"), ch("1")), decode("aB ~1"))
    }

    @Test
    fun enterTabBackspace() {
        assertEquals(
            listOf(
                key(KeyCode.Enter), key(KeyCode.Enter), key(KeyCode.Tab),
                key(KeyCode.Backspace), key(KeyCode.Backspace),
            ),
            decode("\r\n\t\u007f\b"),
        )
    }

    @Test
    fun controlLetters() {
        assertEquals(listOf(ch("a", ctrl = true), ch("c", ctrl = true), ch("z", ctrl = true)), decode("\u0001\u0003\u001a"))
        assertEquals(listOf(ch(" ", ctrl = true)), decode("\u0000"))
        assertTrue(decode("\u0003").single().let { it is KeyEvent && it.matches("ctrl+c") })
        assertEquals(listOf(ch("\\", ctrl = true), ch("]", ctrl = true)), decode("\u001c\u001d"))
    }

    // --- UTF-8 ---

    @Test
    fun utf8Characters() {
        assertEquals(listOf(ch("é"), ch("中"), ch("😀")), decode("é中😀"))
    }

    @Test
    fun utf8SplitAcrossReads() {
        val all = bytes("é中😀x")
        assertEquals(listOf(ch("é"), ch("中"), ch("😀"), ch("x")), decodeBytewise(all))
        val d = InputDecoder()
        assertEquals(emptyList<Event>(), d.feed(all.copyOfRange(0, 1)))
        assertTrue(d.hasPending)
        assertEquals(listOf(ch("é")), d.feed(all.copyOfRange(1, 2)))
        assertFalse(d.hasPending)
    }

    @Test
    fun invalidUtf8BecomesReplacement() {
        val d = InputDecoder()
        // stray continuation byte, invalid lead byte, truncated sequence followed by ASCII, overlong lead
        val input = byteArrayOf(0x80.toByte(), 0xFF.toByte(), 0xE4.toByte(), 0xB8.toByte(), 'a'.code.toByte(), 0xC0.toByte(), 'b'.code.toByte())
        assertEquals(
            listOf(ch("�"), ch("�"), ch("�"), ch("a"), ch("�"), ch("b")),
            d.feed(input),
        )
        // surrogate code points (ED A0..) are invalid in UTF-8
        assertEquals(ch("�"), d.feed(byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0x80.toByte())).first())
    }

    @Test
    fun truncatedUtf8IsFlushedOnTimeout() {
        val d = InputDecoder()
        assertEquals(emptyList<Event>(), d.feed(byteArrayOf(0xE4.toByte(), 0xB8.toByte())))
        assertTrue(d.hasPending)
        assertEquals(listOf(ch("�")), d.flushTimeout())
        assertFalse(d.hasPending)
    }

    // --- Escape and Alt ---

    @Test
    fun loneEscapeWaitsForTimeout() {
        val d = InputDecoder()
        assertEquals(emptyList<Event>(), d.feed(bytes("\u001b")))
        assertTrue(d.hasPending)
        assertEquals(listOf(key(KeyCode.Escape)), d.flushTimeout())
        assertFalse(d.hasPending)
        assertEquals(emptyList<Event>(), d.flushTimeout())
    }

    @Test
    fun altPrefix() {
        assertEquals(listOf(ch("x", alt = true)), decode("\u001bx"))
        assertEquals(listOf(ch("é", alt = true)), decode("\u001bé"))
        assertEquals(listOf(key(KeyCode.Backspace, alt = true)), decode("\u001b\u007f"))
        assertEquals(listOf(key(KeyCode.Enter, alt = true)), decode("\u001b\r"))
        assertEquals(listOf(ch("a", ctrl = true, alt = true)), decode("\u001b\u0001"))
    }

    @Test
    fun escapeFollowedByEscape() {
        assertEquals(listOf(key(KeyCode.Escape), key(KeyCode.Escape)), decodeAll("\u001b\u001b"))
        assertEquals(listOf(key(KeyCode.Escape), ch("a", alt = true)), decode("\u001b\u001ba"))
        // Alt+Up as sent by some terminals: ESC + the Up sequence
        assertEquals(listOf(key(KeyCode.Up, alt = true)), decode("\u001b\u001b[A"))
    }

    @Test
    fun escBracketAndEscOAloneBecomeAltOnTimeout() {
        assertEquals(listOf(ch("[", alt = true)), decodeAll("\u001b["))
        assertEquals(listOf(ch("O", alt = true)), decodeAll("\u001bO"))
    }

    // --- cursor and editing keys ---

    @Test
    fun csiCursorKeys() {
        assertEquals(
            listOf(
                key(KeyCode.Up), key(KeyCode.Down), key(KeyCode.Right), key(KeyCode.Left),
                key(KeyCode.Home), key(KeyCode.End),
            ),
            decode("\u001b[A\u001b[B\u001b[C\u001b[D\u001b[H\u001b[F"),
        )
    }

    @Test
    fun csiModifiers() {
        assertEquals(listOf(key(KeyCode.Up, ctrl = true)), decode("\u001b[1;5A"))
        assertEquals(listOf(key(KeyCode.Left, shift = true)), decode("\u001b[1;2D"))
        assertEquals(listOf(key(KeyCode.Right, alt = true)), decode("\u001b[1;3C"))
        assertEquals(listOf(key(KeyCode.Down, ctrl = true, alt = true, shift = true)), decode("\u001b[1;8B"))
        assertEquals(listOf(key(KeyCode.Home, ctrl = true, shift = true)), decode("\u001b[1;6H"))
        assertTrue((decode("\u001b[1;5A").single() as KeyEvent).matches("ctrl+up"))
    }

    @Test
    fun ss3Keys() {
        assertEquals(
            listOf(
                key(KeyCode.F1), key(KeyCode.F2), key(KeyCode.F3), key(KeyCode.F4),
                key(KeyCode.Up), key(KeyCode.Down), key(KeyCode.Right), key(KeyCode.Left),
                key(KeyCode.Home), key(KeyCode.End),
            ),
            decode("\u001bOP\u001bOQ\u001bOR\u001bOS\u001bOA\u001bOB\u001bOC\u001bOD\u001bOH\u001bOF"),
        )
        assertEquals(listOf(key(KeyCode.Up, ctrl = true)), decode("\u001bO5A"))
    }

    @Test
    fun tildeKeys() {
        val expected = mapOf(
            "1" to KeyCode.Home, "7" to KeyCode.Home, "2" to KeyCode.Insert, "3" to KeyCode.Delete,
            "4" to KeyCode.End, "8" to KeyCode.End, "5" to KeyCode.PageUp, "6" to KeyCode.PageDown,
            "11" to KeyCode.F1, "12" to KeyCode.F2, "13" to KeyCode.F3, "14" to KeyCode.F4, "15" to KeyCode.F5,
            "17" to KeyCode.F6, "18" to KeyCode.F7, "19" to KeyCode.F8, "20" to KeyCode.F9, "21" to KeyCode.F10,
            "23" to KeyCode.F11, "24" to KeyCode.F12,
        )
        for ((n, code) in expected) {
            assertEquals(listOf(key(code)), decode("\u001b[$n~"), "CSI $n ~")
        }
        assertEquals(listOf(key(KeyCode.Delete, ctrl = true)), decode("\u001b[3;5~"))
        assertEquals(listOf(key(KeyCode.PageDown, shift = true)), decode("\u001b[6;2~"))
        assertEquals(listOf(key(KeyCode.F5, alt = true)), decode("\u001b[15;3~"))
    }

    @Test
    fun functionKeysWithModifiersInCsiForm() {
        assertEquals(listOf(key(KeyCode.F1, shift = true)), decode("\u001b[1;2P"))
        assertEquals(listOf(key(KeyCode.F3, ctrl = true)), decode("\u001b[1;5R"))
        assertEquals(listOf(key(KeyCode.F4)), decode("\u001b[S"))
        // A cursor position report is not F3.
        assertEquals(listOf(ch("x")), decode("\u001b[12;40Rx"))
    }

    @Test
    fun shiftTab() {
        val e = decode("\u001b[Z").single() as KeyEvent
        assertEquals(key(KeyCode.Tab, shift = true), e)
        assertTrue(e.matches("shift+tab"))
    }

    @Test
    fun sequencesSplitAcrossReads() {
        val input = bytes("\u001b[1;5A\u001b[3~\u001bOP\u001b[<0;10;5Mz")
        assertEquals(
            listOf(
                key(KeyCode.Up, ctrl = true), key(KeyCode.Delete), key(KeyCode.F1),
                MouseEvent(MouseAction.Press, MouseButton.Left, 9, 4), ch("z"),
            ),
            decodeBytewise(input),
        )
    }

    // --- mouse ---

    @Test
    fun sgrMousePressRelease() {
        assertEquals(
            listOf(
                MouseEvent(MouseAction.Press, MouseButton.Left, 0, 0),
                MouseEvent(MouseAction.Release, MouseButton.Left, 0, 0),
                MouseEvent(MouseAction.Press, MouseButton.Middle, 4, 2),
                MouseEvent(MouseAction.Press, MouseButton.Right, 119, 39),
            ),
            decode("\u001b[<0;1;1M\u001b[<0;1;1m\u001b[<1;5;3M\u001b[<2;120;40M"),
        )
    }

    @Test
    fun sgrMouseModifiersDragMoveAndWheel() {
        assertEquals(
            listOf(MouseEvent(MouseAction.Press, MouseButton.Left, 2, 3, ctrl = true, alt = true, shift = true)),
            decode("\u001b[<28;3;4M"),
        )
        assertEquals(listOf(MouseEvent(MouseAction.Drag, MouseButton.Left, 5, 6)), decode("\u001b[<32;6;7M"))
        assertEquals(listOf(MouseEvent(MouseAction.Move, MouseButton.None, 5, 6)), decode("\u001b[<35;6;7M"))
        assertEquals(
            listOf(
                MouseEvent(MouseAction.ScrollUp, MouseButton.None, 0, 0),
                MouseEvent(MouseAction.ScrollDown, MouseButton.None, 0, 0),
                MouseEvent(MouseAction.ScrollLeft, MouseButton.None, 0, 0),
                MouseEvent(MouseAction.ScrollRight, MouseButton.None, 0, 0),
                MouseEvent(MouseAction.ScrollDown, MouseButton.None, 1, 1, ctrl = true),
            ),
            decode("\u001b[<64;1;1M\u001b[<65;1;1M\u001b[<66;1;1M\u001b[<67;1;1M\u001b[<81;2;2M"),
        )
    }

    @Test
    fun legacyX10Mouse() {
        fun x10(b: Int, x: Int, y: Int): String = "\u001b[M" + (b + 32).toChar() + (x + 33).toChar() + (y + 33).toChar()
        assertEquals(
            listOf(
                MouseEvent(MouseAction.Press, MouseButton.Left, 0, 0),
                MouseEvent(MouseAction.Release, MouseButton.None, 0, 0),
                MouseEvent(MouseAction.Press, MouseButton.Right, 9, 4, ctrl = true),
                MouseEvent(MouseAction.Drag, MouseButton.Left, 10, 4),
                MouseEvent(MouseAction.ScrollDown, MouseButton.None, 3, 2),
                ch("q"),
            ),
            decode(x10(0, 0, 0) + x10(3, 0, 0) + x10(2 + 16, 9, 4) + x10(32, 10, 4) + x10(65, 3, 2) + "q"),
        )
        // Coordinates beyond column 94 arrive as raw bytes >= 0x80, not as UTF-8.
        val far = byteArrayOf(0x1b, '['.code.toByte(), 'M'.code.toByte(), 32, (200 + 33).toByte(), (50 + 33).toByte())
        assertEquals(listOf(MouseEvent(MouseAction.Press, MouseButton.Left, 200, 50)), decodeBytewise(far))
        // Split across reads, and cut off for good.
        assertEquals(listOf(MouseEvent(MouseAction.Press, MouseButton.Left, 1, 2)), decodeBytewise(bytes(x10(0, 1, 2))))
        val d = InputDecoder()
        assertEquals(emptyList<Event>(), d.feed(bytes("\u001b[M !")))
        assertTrue(d.hasPending)
        assertEquals(emptyList<Event>(), d.flushTimeout())
        assertEquals(listOf(ch("a")), d.feed(bytes("a")))
    }

    @Test
    fun malformedMouseIsDropped() {
        assertEquals(listOf(ch("a")), decode("\u001b[<0;1Ma"))
        assertEquals(listOf(ch("b")), decode("\u001b[<0;=1;1Mb"))
    }

    // --- paste and focus ---

    @Test
    fun bracketedPaste() {
        assertEquals(
            listOf(ch("a"), PasteEvent("hello\nworld\n\u001b[A 中"), ch("b")),
            decode("a\u001b[200~hello\r\nworld\r\u001b[A 中\u001b[201~b"),
        )
    }

    @Test
    fun bracketedPasteSplitAcrossReads() {
        val input = bytes("\u001b[200~ab中c\u001b[201~x")
        assertEquals(listOf(PasteEvent("ab中c"), ch("x")), decodeBytewise(input))
        val d = InputDecoder()
        assertEquals(emptyList<Event>(), d.feed(bytes("\u001b[200~one \u001b[20")))
        assertFalse(d.hasPending, "an unfinished paste does not wait for the ESC timeout")
        assertEquals(emptyList<Event>(), d.flushTimeout())
        // What looked like the start of the end marker turns out to be pasted text.
        assertEquals(listOf(PasteEvent("one \u001b[200two")), d.feed(bytes("0two\u001b[201~")))
    }

    @Test
    fun pasteEndMarkerSplitEverywhere() {
        val text = "x".repeat(10)
        val all = bytes("\u001b[200~$text\u001b[201~")
        for (cut in 1 until all.size) {
            val d = InputDecoder()
            val events = d.feed(all.copyOfRange(0, cut)) + d.feed(all.copyOfRange(cut, all.size))
            assertEquals(listOf(PasteEvent(text)), events, "cut at $cut")
        }
    }

    @Test
    fun largePaste() {
        val text = "line of pasted text ✓\n".repeat(20_000)
        val all = bytes("\u001b[200~$text\u001b[201~")
        val d = InputDecoder()
        val events = ArrayList<Event>()
        var i = 0
        while (i < all.size) {
            val n = minOf(4096, all.size - i)
            events += d.feed(all.copyOfRange(i, i + n))
            i += n
        }
        assertEquals(listOf<Event>(PasteEvent(text)), events)
    }

    @Test
    fun focusEvents() {
        assertEquals(listOf(FocusEvent(true), FocusEvent(false)), decode("\u001b[I\u001b[O"))
    }

    // --- robustness ---

    @Test
    fun unknownSequencesAreDroppedWithoutLosingInput() {
        assertEquals(listOf(ch("a")), decode("\u001b[99~a"))
        assertEquals(listOf(ch("b")), decode("\u001b[?1;2cb"))
        assertEquals(listOf(ch("c")), decode("\u001b[1 qc"))
        assertEquals(listOf(ch("d")), decode("\u001bOzd"))
        // a control byte inside a sequence aborts it; the byte itself is still decoded
        assertEquals(listOf(key(KeyCode.Enter), ch("e")), decode("\u001b[12\re"))
        // an ESC inside a sequence starts the next one
        assertEquals(listOf(key(KeyCode.Up)), decode("\u001b[1;\u001b[A"))
    }

    @Test
    fun runawaySequenceIsDropped() {
        val input = "\u001b[" + "1;".repeat(100) + "Ax"
        // The whole sequence goes, including its final byte: nothing of it is typed as text.
        assertEquals(listOf(ch("x")), decodeAll(input))
        assertEquals(listOf(ch("x")), decodeBytewise(bytes(input)))
        assertEquals(listOf(ch("y")), decodeBytewise(bytes("\u001bO" + "1;".repeat(100) + "Py")))
        // A control byte ends the skipped part and is decoded.
        assertEquals(listOf(key(KeyCode.Enter), ch("z")), decodeBytewise(bytes("\u001b[" + "1;".repeat(100) + "\rz")))
    }

    @Test
    fun cutOffRunawaySequenceDoesNotEatTheNextKey() {
        val d = InputDecoder()
        assertEquals(emptyList<Event>(), d.feed(bytes("\u001b[" + "9;".repeat(100))))
        assertTrue(d.hasPending, "the rest of the sequence is still expected")
        assertEquals(emptyList<Event>(), d.flushTimeout())
        assertFalse(d.hasPending)
        assertEquals(listOf(ch("a")), d.feed(bytes("a")))
    }

    @Test
    fun escBracketFollowedByControlByteIsAltBracket() {
        assertEquals(listOf(ch("[", alt = true), key(KeyCode.Enter)), decode("\u001b[\r"))
        assertEquals(listOf(ch("[", alt = true), ch("é")), decode("\u001b[é"))
    }

    @Test
    fun unfinishedSequenceIsDroppedOnTimeout() {
        val d = InputDecoder()
        assertEquals(emptyList<Event>(), d.feed(bytes("\u001b[1;5")))
        assertTrue(d.hasPending)
        assertEquals(emptyList<Event>(), d.flushTimeout())
        assertFalse(d.hasPending)
        assertEquals(listOf(ch("q")), d.feed(bytes("q")))
    }

    @Test
    fun feedRespectsLength() {
        val d = InputDecoder()
        val buf = ByteArray(16)
        "abc".encodeToByteArray().copyInto(buf)
        assertEquals(listOf(ch("a"), ch("b")), d.feed(buf, 2))
        assertEquals(emptyList<Event>(), d.feed(buf, 0))
    }
}
