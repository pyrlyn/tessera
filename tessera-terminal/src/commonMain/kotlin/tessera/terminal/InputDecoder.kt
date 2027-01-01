package tessera.terminal

/**
 * Turns the raw bytes a terminal sends into [Event]s. The decoder is incremental: bytes may arrive in any
 * chunks (a UTF-8 character, an escape sequence or a paste may be split across reads) and incomplete input
 * is kept until the rest arrives.
 *
 * Understood input: UTF-8 text (invalid bytes become U+FFFD), control keys (`ctrl+a`…`ctrl+z`, Enter, Tab,
 * Backspace, Escape), Alt as an ESC prefix, xterm cursor/editing/function keys with modifiers (CSI and SS3
 * forms), `shift+tab`, SGR mouse reports (and the legacy X10 `ESC [ M b x y` form of terminals without SGR
 * support), bracketed paste and focus reports. Keys of the kitty keyboard protocol (`CSI code ; mods u`, and the
 * event type after a colon in any key sequence) arrive as ordinary [KeyEvent]s with their [KeyEventKind]. Cursor
 * position reports become [CursorPositionEvent]; other replies to queries (CSI with a private marker, OSC
 * strings) become [TerminalReplyEvent]. Unknown, malformed or overlong sequences are dropped as a whole
 * without losing the input that follows them.
 *
 * A lone ESC is ambiguous (the Escape key, or the start of a sequence), so it stays pending: when
 * [hasPending] is still true some 30 ms after the last byte arrived, call [flushTimeout].
 *
 * ```
 * val decoder = InputDecoder()
 * val events = decoder.feed(bytes, count)
 * if (decoder.hasPending && quietFor30ms) events += decoder.flushTimeout()
 * ```
 */
public class InputDecoder {
    private var buf = ByteArray(256)
    private var len = 0
    private var inPaste = false
    private var paste = ByteArray(0)
    private var pasteLen = 0
    private var out = ArrayList<Event>()

    /** True while the rest of an overlong (runaway) CSI/SS3 sequence is being skipped up to its final byte. */
    private var discarding = false

    /** The event produced by the last [step], or null when the step dropped its bytes. */
    private var ev: Event? = null

    /**
     * True when bytes are waiting for more input that may never come (a lone ESC, an unfinished sequence or
     * UTF-8 character, the cut-off tail of an overlong sequence). Text inside an unfinished bracketed paste
     * does not count: it waits for the paste end.
     */
    public val hasPending: Boolean get() = !inPaste && (len > 0 || discarding)

    /** Decodes the first [length] bytes of [bytes] (together with any pending input) into events. */
    public fun feed(bytes: ByteArray, length: Int = bytes.size): List<Event> {
        require(length in 0..bytes.size) { "length $length out of range 0..${bytes.size}" }
        ensureCapacity(len + length)
        bytes.copyInto(buf, len, 0, length)
        len += length
        return parse(final = false)
    }

    /**
     * Resolves pending input after a quiet period: a lone ESC becomes the Escape key, ESC + `[` or `O` become
     * `alt+[` / `alt+O`, an unfinished UTF-8 character becomes U+FFFD and an unfinished sequence is dropped.
     */
    public fun flushTimeout(): List<Event> = parse(final = true)

    private fun ensureCapacity(n: Int) {
        if (n > buf.size) buf = buf.copyOf(maxOf(n, buf.size * 2))
    }

    private fun byte(i: Int): Int = buf[i].toInt() and 0xFF

    private fun parse(final: Boolean): List<Event> {
        val events = ArrayList<Event>()
        out = events
        var i = 0
        while (i < len) {
            if (inPaste) {
                i = consumePaste(i)
                if (inPaste) break
                continue
            }
            if (discarding) {
                i = skipDiscarded(i)
                continue
            }
            ev = null
            val n = step(i, final)
            if (n == 0) break
            ev?.let(events::add)
            i += n
        }
        if (i > 0) {
            buf.copyInto(buf, 0, i, len)
            len -= i
        }
        // After a quiet period the tail of a runaway sequence is not coming any more: don't eat the next key.
        if (final) discarding = false
        if (len == 0 && buf.size > 4096) buf = ByteArray(256)
        return events
    }

    /** Skips parameter/intermediate bytes of a runaway sequence and its final byte; returns where to go on. */
    private fun skipDiscarded(i: Int): Int {
        var k = i
        while (k < len && byte(k) in 0x20..0x3F) k++
        if (k < len) {
            discarding = false
            if (byte(k) in 0x40..0x7E) k++ // the final byte ends the sequence; anything else is decoded normally
        }
        return k
    }

    /** Drops a runaway sequence whose parameters end at [j]: up to its final byte, or the rest of it later. */
    private fun dropRunaway(i: Int, j: Int): Int {
        if (j < len) return if (byte(j) in 0x40..0x7E) j + 1 - i else j - i
        discarding = true
        return j - i
    }

    /** Decodes one key/sequence at [i]. Returns the bytes consumed (0 = incomplete) and sets [ev]. */
    private fun step(i: Int, final: Boolean): Int =
        if (byte(i) == ESC) escape(i, final) else plain(i, final, alt = false)

    private fun escape(i: Int, final: Boolean): Int {
        if (i + 1 >= len) {
            if (!final) return 0
            ev = KeyEvent.of(KeyCode.Escape)
            return 1
        }
        return when (byte(i + 1)) {
            '['.code -> csi(i, final)
            'O'.code -> ss3(i, final)
            ']'.code -> osc(i, final)
            ESC -> {
                // ESC ESC [ … : some terminals send Alt+<key> as ESC + the key's sequence.
                if (i + 2 < len && (byte(i + 2) == '['.code || byte(i + 2) == 'O'.code)) {
                    val n = escape(i + 1, final)
                    if (n == 0) return 0
                    ev = (ev as? KeyEvent)?.copy(alt = true) ?: ev
                    n + 1
                } else if (i + 2 >= len && !final) {
                    0
                } else {
                    ev = KeyEvent.of(KeyCode.Escape)
                    1
                }
            }
            else -> {
                val n = plain(i + 1, final, alt = true)
                if (n == 0) 0 else n + 1
            }
        }
    }

    /** A control byte, ASCII or UTF-8 character at [i]. */
    private fun plain(i: Int, final: Boolean, alt: Boolean): Int {
        val b = byte(i)
        if (b < 0x80) {
            ev = when (b) {
                0x0d, 0x0a -> KeyEvent.of(KeyCode.Enter, alt = alt)
                0x09 -> KeyEvent.of(KeyCode.Tab, alt = alt)
                0x7f, 0x08 -> KeyEvent.of(KeyCode.Backspace, alt = alt)
                0x00 -> KeyEvent.char(" ", ctrl = true, alt = alt)
                in 0x01..0x1a -> KeyEvent.char(('a'.code + b - 1).toChar().toString(), ctrl = true, alt = alt)
                0x1b -> KeyEvent.of(KeyCode.Escape, alt = alt)
                0x1c -> KeyEvent.char("\\", ctrl = true, alt = alt)
                0x1d -> KeyEvent.char("]", ctrl = true, alt = alt)
                0x1e -> KeyEvent.char("^", ctrl = true, alt = alt)
                0x1f -> KeyEvent.char("_", ctrl = true, alt = alt)
                else -> KeyEvent.char(b.toChar().toString(), alt = alt)
            }
            return 1
        }
        val need = when (b) {
            in 0xC2..0xDF -> 1
            in 0xE0..0xEF -> 2
            in 0xF0..0xF4 -> 3
            else -> -1
        }
        if (need < 0) {
            ev = KeyEvent.char(REPLACEMENT, alt = alt)
            return 1
        }
        var cp = b and (0x3F shr need)
        for (k in 1..need) {
            if (i + k >= len) {
                if (!final) return 0
                ev = KeyEvent.char(REPLACEMENT, alt = alt)
                return k
            }
            val c = byte(i + k)
            val lo = if (k == 1 && b == 0xE0) 0xA0 else if (k == 1 && b == 0xF0) 0x90 else 0x80
            val hi = if (k == 1 && b == 0xED) 0x9F else if (k == 1 && b == 0xF4) 0x8F else 0xBF
            if (c !in lo..hi) {
                // The offending byte starts the next character.
                ev = KeyEvent.char(REPLACEMENT, alt = alt)
                return k
            }
            cp = (cp shl 6) or (c and 0x3F)
        }
        ev = KeyEvent.char(codePointToString(cp), alt = alt)
        return need + 1
    }

    /** `ESC [ params intermediates final`. */
    private fun csi(i: Int, final: Boolean): Int {
        var j = i + 2
        while (j < len && byte(j) in 0x30..0x3F) j++
        val paramsEnd = j
        while (j < len && byte(j) in 0x20..0x2F) j++
        if (j - i > MAX_SEQUENCE) return dropRunaway(i, j)
        if (j >= len) {
            if (!final) return 0
            if (len - i == 2) {
                ev = KeyEvent.char("[", alt = true)
                return 2
            }
            return len - i
        }
        val f = byte(j)
        if (f !in 0x40..0x7E) {
            if (j == i + 2) {
                // ESC [ followed by a control byte or non-ASCII: it was Alt+[.
                ev = KeyEvent.char("[", alt = true)
                return 2
            }
            return j - i // malformed: drop, the offending byte is decoded next
        }
        if (j == i + 2 && f == 'M'.code) return x10Mouse(i, final)
        val params = buf.decodeToString(i + 2, paramsEnd)
        // A reply to a query starts with a private marker; it may carry intermediates (`CSI ? 2026 ; 2 $ y`).
        ev = if (params.isNotEmpty() && params[0] in "=>?") {
            TerminalReplyEvent(buf.decodeToString(i, j + 1))
        } else {
            csiEvent(params, paramsEnd < j, f.toChar())
        }
        return j + 1 - i
    }

    private fun csiEvent(params: String, hasIntermediates: Boolean, f: Char): Event? {
        if (hasIntermediates) return null
        if (params.startsWith("<")) return if (f == 'M' || f == 'm') sgrMouse(params.substring(1), f == 'm') else null
        val p = parseParams(params) ?: return null
        val event = csiKey(params, p, f) ?: return null
        val kind = eventKind(params)
        return if (event is KeyEvent && kind != KeyEventKind.Press) event.copy(kind = kind) else event
    }

    private fun csiKey(params: String, p: List<Int>, f: Char): Event? {
        val mods = p.getOrNull(1) ?: 1
        return when (f) {
            'A' -> key(KeyCode.Up, mods)
            'B' -> key(KeyCode.Down, mods)
            'C' -> key(KeyCode.Right, mods)
            'D' -> key(KeyCode.Left, mods)
            'H' -> key(KeyCode.Home, mods)
            'F' -> key(KeyCode.End, mods)
            'P' -> key(KeyCode.F1, mods)
            'Q' -> key(KeyCode.F2, mods)
            // CSI row;col R is a cursor position report; F3 with modifiers is always CSI 1;m R.
            'R' -> when {
                p.isEmpty() -> key(KeyCode.F3, mods)
                p.size == 2 && p[0] == 1 && p[1] in 2..MAX_LEGACY_MODIFIERS -> key(KeyCode.F3, mods)
                p.size == 2 -> CursorPositionEvent(p[1] - 1, p[0] - 1)
                else -> null
            }
            'S' -> key(KeyCode.F4, mods)
            'Z' -> KeyEvent.of(KeyCode.Tab, shift = true)
            'I' -> if (params.isEmpty()) FocusEvent(true) else null
            'O' -> if (params.isEmpty()) FocusEvent(false) else null
            '~' -> tildeKey(p.getOrNull(0) ?: return null, mods)
            'u' -> kittyKey(params)
            else -> null
        }
    }

    /**
     * `CSI code[:shifted[:base]] ; mods[:type] ; text u` of the kitty keyboard protocol. Keys tessera has no
     * code for (F13 and up, media keys, lone modifiers) and keys held with Super or Hyper, which a [KeyEvent]
     * cannot express, are dropped rather than mistaken for plain keys.
     */
    private fun kittyKey(params: String): Event? {
        val fields = params.split(';')
        val codes = fields[0].split(':')
        val code = codes[0].toIntOrNull() ?: return null
        val modsField = fields.getOrNull(1)?.substringBefore(':').orEmpty().ifEmpty { "1" }
        val mods = (modsField.toIntOrNull() ?: return null) - 1
        if (mods < 0 ||mods and (KITTY_SUPER or KITTY_HYPER) != 0) return null
        val ctrl = mods and KITTY_CTRL != 0
        val alt = mods and (KITTY_ALT or KITTY_META) != 0
        val shift = mods and KITTY_SHIFT != 0
        kittySpecial[code]?.let { return KeyEvent.of(it, ctrl = ctrl, alt = alt, shift = shift) }
        val keypad = kittyKeypadText[code]
        val cp = when {
            keypad != null -> keypad.code
            code in PRIVATE_USE -> return null
            code < 0x20 || code in 0xD800..0xDFFF || code > 0x10FFFF -> return null
            else -> code
        }
        val shifted = codes.getOrNull(1)?.toIntOrNull()?.takeIf { it >= 0x20 && it <= 0x10FFFF && it !in 0xD800..0xDFFF }
        // A printable key carries Shift in its character, as in the legacy encoding.
        val text = when {
            shift && shifted != null -> codePointToString(shifted)
            shift -> codePointToString(cp).uppercase()
            else -> codePointToString(cp)
        }
        return KeyEvent.char(text, ctrl = ctrl, alt = alt)
    }

    /** `ESC ] … BEL` or `ESC ] … ESC \`: a reply to a query such as OSC 22 or OSC 11. */
    private fun osc(i: Int, final: Boolean): Int {
        var j = i + 2
        while (j < len && j - i <= MAX_OSC) {
            val b = byte(j)
            when {
                b == BEL -> {
                    ev = TerminalReplyEvent(buf.decodeToString(i, j + 1))
                    return j + 1 - i
                }
                b == ESC && j + 1 >= len -> break
                b == ESC && byte(j + 1) == '\\'.code -> {
                    ev = TerminalReplyEvent(buf.decodeToString(i, j + 2))
                    return j + 2 - i
                }
                // A control byte cannot be part of an OSC string: it was Alt+] and the keys after it.
                b < 0x20 || b == 0x7f -> return altBracket()
            }
            j++
        }
        if (j - i > MAX_OSC) return altBracket()
        return if (final) altBracket() else 0
    }

    private fun altBracket(): Int {
        ev = KeyEvent.char("]", alt = true)
        return 2
    }

    private fun tildeKey(n: Int, mods: Int): Event? {
        val code = when (n) {
            1, 7 -> KeyCode.Home
            2 -> KeyCode.Insert
            3 -> KeyCode.Delete
            4, 8 -> KeyCode.End
            5 -> KeyCode.PageUp
            6 -> KeyCode.PageDown
            11 -> KeyCode.F1
            12 -> KeyCode.F2
            13 -> KeyCode.F3
            14 -> KeyCode.F4
            15 -> KeyCode.F5
            17 -> KeyCode.F6
            18 -> KeyCode.F7
            19 -> KeyCode.F8
            20 -> KeyCode.F9
            21 -> KeyCode.F10
            23 -> KeyCode.F11
            24 -> KeyCode.F12
            200 -> {
                inPaste = true
                pasteLen = 0
                return null
            }
            else -> return null
        }
        return key(code, mods)
    }

    /** `ESC O x`, optionally with a modifier parameter (`ESC O 5 A`, `ESC O 1;2 P`). */
    private fun ss3(i: Int, final: Boolean): Int {
        var j = i + 2
        while (j < len && (byte(j) in '0'.code..'9'.code || byte(j) == ';'.code)) j++
        if (j - i > MAX_SEQUENCE) return dropRunaway(i, j)
        if (j >= len) {
            if (!final) return 0
            if (len - i == 2) {
                ev = KeyEvent.char("O", alt = true)
                return 2
            }
            return len - i
        }
        val f = byte(j)
        if (f !in 0x40..0x7E) {
            if (j == i + 2) {
                // ESC O followed by a control byte: it was Alt+O.
                ev = KeyEvent.char("O", alt = true)
                return 2
            }
            return j - i
        }
        val p = parseParams(buf.decodeToString(i + 2, j)) ?: return j + 1 - i
        val mods = p.lastOrNull() ?: 1
        ev = when (f.toChar()) {
            'A' -> key(KeyCode.Up, mods)
            'B' -> key(KeyCode.Down, mods)
            'C' -> key(KeyCode.Right, mods)
            'D' -> key(KeyCode.Left, mods)
            'H' -> key(KeyCode.Home, mods)
            'F' -> key(KeyCode.End, mods)
            'P' -> key(KeyCode.F1, mods)
            'Q' -> key(KeyCode.F2, mods)
            'R' -> key(KeyCode.F3, mods)
            'S' -> key(KeyCode.F4, mods)
            'M' -> key(KeyCode.Enter, mods)
            else -> null
        }
        return j + 1 - i
    }

    /** `CSI < b ; x ; y M|m` with 1-based coordinates. */
    private fun sgrMouse(params: String, release: Boolean): Event? {
        val p = parseParams(params) ?: return null
        if (p.size != 3) return null
        return mouse(p[0], p[1] - 1, p[2] - 1, release)
    }

    /**
     * Legacy `CSI M b x y` report (each value a single byte offset by 32, coordinates 1-based), sent by
     * terminals that don't support SGR mode 1006. A release does not say which button was released.
     */
    private fun x10Mouse(i: Int, final: Boolean): Int {
        if (i + 6 > len) return if (final) len - i else 0
        ev = mouse(byte(i + 3) - 32, byte(i + 4) - 33, byte(i + 5) - 33, release = false)
        return 6
    }

    /** A mouse report with xterm button bits [b] at zero-based cell ([px], [py]). */
    private fun mouse(b: Int, px: Int, py: Int, release: Boolean): Event? {
        if (b < 0) return null
        val x = px.coerceAtLeast(0)
        val y = py.coerceAtLeast(0)
        if (b and 128 != 0) return null // extra buttons 8-11
        val shift = b and 4 != 0
        val alt = b and 8 != 0
        val ctrl = b and 16 != 0
        val low = b and 3
        if (b and 64 != 0) {
            if (release) return null
            val action = when (low) {
                0 -> MouseAction.ScrollUp
                1 -> MouseAction.ScrollDown
                2 -> MouseAction.ScrollLeft
                else -> MouseAction.ScrollRight
            }
            return MouseEvent(action, MouseButton.None, x, y, ctrl, alt, shift)
        }
        val button = when (low) {
            0 -> MouseButton.Left
            1 -> MouseButton.Middle
            2 -> MouseButton.Right
            else -> MouseButton.None
        }
        val action = when {
            b and 32 != 0 -> if (button == MouseButton.None) MouseAction.Move else MouseAction.Drag
            release || button == MouseButton.None -> MouseAction.Release
            else -> MouseAction.Press
        }
        return MouseEvent(action, button, x, y, ctrl, alt, shift)
    }

    /** Collects paste text up to `ESC [ 201 ~`; returns the index to continue from. */
    private fun consumePaste(i: Int): Int {
        var k = i
        while (k < len) {
            if (byte(k) == ESC) {
                var m = 0
                while (m < PASTE_END.size && k + m < len && buf[k + m] == PASTE_END[m]) m++
                if (m == PASTE_END.size) {
                    appendPaste(i, k)
                    finishPaste()
                    return k + m
                }
                if (k + m == len) {
                    // Possibly the start of the end marker: keep it for the next read.
                    appendPaste(i, k)
                    return k
                }
            }
            k++
        }
        appendPaste(i, len)
        return len
    }

    private fun appendPaste(from: Int, to: Int) {
        val n = to - from
        if (n <= 0) return
        if (pasteLen + n > paste.size) paste = paste.copyOf(maxOf(pasteLen + n, paste.size * 2, 256))
        buf.copyInto(paste, pasteLen, from, to)
        pasteLen += n
    }

    private fun finishPaste() {
        val text = paste.decodeToString(0, pasteLen).replace("\r\n", "\n").replace('\r', '\n')
        inPaste = false
        pasteLen = 0
        if (paste.size > 65536) paste = ByteArray(0)
        out.add(PasteEvent(text))
    }

    private companion object {
        const val ESC = 0x1b
        const val BEL = 0x07
        const val MAX_SEQUENCE = 64
        const val MAX_OSC = 4096
        const val MAX_LEGACY_MODIFIERS = 16
        const val KITTY_SHIFT = 1
        const val KITTY_ALT = 2
        const val KITTY_CTRL = 4
        const val KITTY_SUPER = 8
        const val KITTY_HYPER = 16
        const val KITTY_META = 32

        /** Where the kitty protocol puts the functional keys that have no Unicode code point. */
        val PRIVATE_USE = 57344..63743

        val kittySpecial: Map<Int, KeyCode> = mapOf(
            9 to KeyCode.Tab, 13 to KeyCode.Enter, 27 to KeyCode.Escape, 127 to KeyCode.Backspace,
            8 to KeyCode.Backspace, 57414 to KeyCode.Enter, 57417 to KeyCode.Left, 57418 to KeyCode.Right,
            57419 to KeyCode.Up, 57420 to KeyCode.Down, 57421 to KeyCode.PageUp, 57422 to KeyCode.PageDown,
            57423 to KeyCode.Home, 57424 to KeyCode.End, 57425 to KeyCode.Insert, 57426 to KeyCode.Delete,
        )

        /** The keypad keys that type a character. */
        val kittyKeypadText: Map<Int, Char> = ('0'..'9').mapIndexed { n, c -> 57399 + n to c }.toMap() + mapOf(
            57409 to '.', 57410 to '/', 57411 to '*', 57412 to '-', 57413 to '+', 57415 to '=', 57416 to ',',
        )

        /** The event type after the modifiers (`1;5:3`): 1 press, 2 repeat, 3 release. */
        fun eventKind(params: String): KeyEventKind =
            when (params.split(';').getOrNull(1)?.substringAfter(':', "")) {
                "2" -> KeyEventKind.Repeat
                "3" -> KeyEventKind.Release
                else -> KeyEventKind.Press
            }
        const val REPLACEMENT = "�"
        val PASTE_END = byteArrayOf(0x1b, '['.code.toByte(), '2'.code.toByte(), '0'.code.toByte(), '1'.code.toByte(), '~'.code.toByte())

        /** Splits `1;5` into numbers; empty parts are 1 (the default), sub-parameters after `:` are ignored. */
        fun parseParams(s: String): List<Int>? {
            if (s.isEmpty()) return emptyList()
            val parts = s.split(';')
            val result = ArrayList<Int>(parts.size)
            for (part in parts) {
                val main = part.substringBefore(':')
                if (main.isEmpty()) {
                    result.add(1)
                    continue
                }
                if (main.length > 9 || main.any { it !in '0'..'9' }) return null
                result.add(main.toInt())
            }
            return result
        }

        /** A special key with an xterm modifier parameter (1 + shift·1 + alt·2 + ctrl·4, meta·8 counts as alt). */
        fun key(code: KeyCode, mods: Int): KeyEvent {
            val m = (mods - 1).coerceAtLeast(0)
            return KeyEvent.of(code, ctrl = m and 4 != 0, alt = m and 10 != 0, shift = m and 1 != 0)
        }

        fun codePointToString(cp: Int): String =
            if (cp < 0x10000) {
                cp.toChar().toString()
            } else {
                val v = cp - 0x10000
                charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
            }
    }
}
