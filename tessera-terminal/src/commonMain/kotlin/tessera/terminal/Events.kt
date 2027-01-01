package tessera.terminal

import tessera.core.graphemes

/** Something that happened in the terminal: a key press, a mouse action, a paste, a resize. */
public sealed interface Event

/** Keys that are not plain characters, plus [Char] for everything printable. */
public enum class KeyCode {
    Char, Enter, Tab, Backspace, Escape,
    Up, Down, Left, Right,
    Home, End, PageUp, PageDown, Insert, Delete,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,
}

/**
 * Whether a key went down, auto-repeated or came up. Terminals report repeats and releases only when the
 * kitty keyboard protocol's [KittyKeyboard.REPORT_EVENT_TYPES] flag is on; otherwise every key is a [Press].
 */
public enum class KeyEventKind { Press, Repeat, Release }

/**
 * A key press. For [KeyCode.Char], [char] holds the character (one code point, already decoded from UTF-8;
 * a typed emoji with a modifier or a combining accent arrives as several presses).
 * Ctrl+letter arrives as `char = 'c', ctrl = true`. Shift on a printable character is already applied to
 * [char] (`'A'`), so [shift] is set only for special keys (`shift+tab`, `shift+up`, and `shift+enter` under
 * the kitty keyboard protocol). [kind] tells a release from a press when the terminal reports it; a binding
 * still [matches] a release, so handlers that act on keys ignore [KeyEventKind.Release] (the UI runtime does).
 */
public data class KeyEvent(
    public val code: KeyCode,
    public val char: String = "",
    public val ctrl: Boolean = false,
    public val alt: Boolean = false,
    public val shift: Boolean = false,
    public val kind: KeyEventKind = KeyEventKind.Press,
) : Event {
    /** True for a printable character typed without ctrl or alt. */
    public val isPrintable: Boolean get() = code == KeyCode.Char && !ctrl && !alt && char.isNotEmpty()

    /** Matches a binding such as `"ctrl+c"`, `"enter"`, `"shift+tab"`, `"q"` or `"?"`. See [KeyBinding]. */
    public fun matches(spec: String): Boolean = KeyBinding.parse(spec).matches(this)

    override fun toString(): String = KeyBinding.of(this).toString()

    public companion object {
        public fun char(c: String, ctrl: Boolean = false, alt: Boolean = false): KeyEvent =
            KeyEvent(KeyCode.Char, c, ctrl = ctrl, alt = alt)

        public fun of(code: KeyCode, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false): KeyEvent =
            KeyEvent(code, ctrl = ctrl, alt = alt, shift = shift)
    }
}

public enum class MouseButton { Left, Middle, Right, None }

public enum class MouseAction { Press, Release, Drag, Move, ScrollUp, ScrollDown, ScrollLeft, ScrollRight }

/** A mouse action at cell (x, y), zero-based. Only delivered when mouse reporting is enabled. */
public data class MouseEvent(
    public val action: MouseAction,
    public val button: MouseButton,
    public val x: Int,
    public val y: Int,
    public val ctrl: Boolean = false,
    public val alt: Boolean = false,
    public val shift: Boolean = false,
) : Event {
    public val isScroll: Boolean
        get() = action == MouseAction.ScrollUp || action == MouseAction.ScrollDown ||
            action == MouseAction.ScrollLeft || action == MouseAction.ScrollRight
}

/** Text pasted with bracketed paste: arrives in one piece instead of as key presses. */
public data class PasteEvent(public val text: String) : Event

/** The terminal window changed size. */
public data class ResizeEvent(public val width: Int, public val height: Int) : Event

/** The terminal window gained or lost focus (when the terminal reports it). */
public data class FocusEvent(public val focused: Boolean) : Event

/**
 * The terminal's answer to a cursor position request (`CSI 6n`): the cursor's cell, zero-based. A report for
 * row 1 at columns 2-16 reads exactly like F3 with a modifier (`CSI 1;5R`) and arrives as that key instead.
 */
public data class CursorPositionEvent(public val x: Int, public val y: Int) : Event

/**
 * Any other answer the terminal sent to a query: a CSI sequence with a private marker (`CSI ? 1 u` for the
 * kitty keyboard flags, `CSI ? 62 ; 22 c` for the device attributes), an OSC string (`OSC 22 ; … ST`) or a
 * DCS string. [sequence] is the whole sequence as received, ESC included, so a program that sent the query
 * can parse the reply; everyone else ignores it.
 */
public data class TerminalReplyEvent(public val sequence: String) : Event

/**
 * A parsed key binding. Accepted forms (case-insensitive for names):
 *
 * - modifiers joined with `+` or `-`: `ctrl+s`, `alt+enter`, `shift+tab`, `ctrl+shift+up`, `C-x`, `M-t`
 * - caret notation: `^C`
 * - names: `enter`/`return`, `tab`, `backspace`, `esc`/`escape`, `space`, `up`, `down`, `left`, `right`,
 *   `home`, `end`, `pgup`/`pageup`, `pgdn`/`pagedown`, `insert`/`ins`, `delete`/`del`, `f1`…`f12`
 * - any single character: `q`, `?`, `/`, `+`
 */
public data class KeyBinding(
    public val code: KeyCode,
    public val char: String = "",
    public val ctrl: Boolean = false,
    public val alt: Boolean = false,
    public val shift: Boolean = false,
) {
    public fun matches(e: KeyEvent): Boolean {
        if (e.code != code || e.ctrl != ctrl || e.alt != alt) return false
        if (code == KeyCode.Char) {
            return if (ctrl) e.char.equals(char, ignoreCase = true) else e.char == char
        }
        return e.shift == shift
    }

    /** A short human-readable label: `^C`, `⇧Tab`, `Enter`, `q`. Used by key-hint widgets. */
    public fun label(): String {
        val base = when (code) {
            KeyCode.Char -> if (char == " ") "Space" else char
            KeyCode.Enter -> "Enter"
            KeyCode.Tab -> "Tab"
            KeyCode.Backspace -> "Bksp"
            KeyCode.Escape -> "Esc"
            KeyCode.Up -> "↑"
            KeyCode.Down -> "↓"
            KeyCode.Left -> "←"
            KeyCode.Right -> "→"
            KeyCode.PageUp -> "PgUp"
            KeyCode.PageDown -> "PgDn"
            KeyCode.Delete -> "Del"
            KeyCode.Insert -> "Ins"
            else -> code.name
        }
        return buildString {
            if (ctrl) append(if (code == KeyCode.Char && char.length == 1) "^" else "Ctrl+")
            if (alt) append("Alt+")
            if (shift) append("Shift+")
            append(if (ctrl && code == KeyCode.Char) base.uppercase() else base)
        }
    }

    override fun toString(): String = buildString {
        if (ctrl) append("ctrl+")
        if (alt) append("alt+")
        if (shift) append("shift+")
        append(if (code == KeyCode.Char) (if (char == " ") "space" else char) else code.name.lowercase())
    }

    public companion object {
        private val names: Map<String, KeyCode> = mapOf(
            "enter" to KeyCode.Enter, "return" to KeyCode.Enter, "ret" to KeyCode.Enter,
            "tab" to KeyCode.Tab, "backspace" to KeyCode.Backspace, "bksp" to KeyCode.Backspace,
            "esc" to KeyCode.Escape, "escape" to KeyCode.Escape,
            "up" to KeyCode.Up, "down" to KeyCode.Down, "left" to KeyCode.Left, "right" to KeyCode.Right,
            "home" to KeyCode.Home, "end" to KeyCode.End,
            "pgup" to KeyCode.PageUp, "pageup" to KeyCode.PageUp,
            "pgdn" to KeyCode.PageDown, "pagedown" to KeyCode.PageDown,
            "insert" to KeyCode.Insert, "ins" to KeyCode.Insert,
            "delete" to KeyCode.Delete, "del" to KeyCode.Delete,
        ) + (1..12).associate { "f$it" to KeyCode.valueOf("F$it") }

        private val cache = HashMap<String, KeyBinding>()

        public fun parse(spec: String): KeyBinding = cache.getOrPut(spec) { doParse(spec) }

        private fun doParse(spec: String): KeyBinding {
            require(spec.isNotEmpty()) { "Empty key binding" }
            if (spec.length == 1) return KeyBinding(KeyCode.Char, spec)
            if (spec.length == 2 && spec[0] == '^') return KeyBinding(KeyCode.Char, spec[1].lowercase(), ctrl = true)
            var ctrl = false
            var alt = false
            var shift = false
            // Split on + or -, but keep a trailing "+"/"-" as the key itself ("ctrl++").
            val parts = ArrayList<String>()
            var i = 0
            val sb = StringBuilder()
            while (i < spec.length) {
                val c = spec[i]
                if ((c == '+' || c == '-') && sb.isNotEmpty() && i < spec.length - 1) {
                    parts.add(sb.toString())
                    sb.clear()
                } else {
                    sb.append(c)
                }
                i++
            }
            parts.add(sb.toString())
            val key = parts.last()
            for (m in parts.dropLast(1)) {
                when (m.lowercase()) {
                    "ctrl", "control", "c" -> ctrl = true
                    "alt", "meta", "option", "opt", "m" -> alt = true
                    "shift", "s" -> shift = true
                    else -> throw IllegalArgumentException("Unknown modifier '$m' in key binding '$spec'")
                }
            }
            val lower = key.lowercase()
            if (lower == "space") return KeyBinding(KeyCode.Char, " ", ctrl, alt)
            names[lower]?.let { return KeyBinding(it, "", ctrl, alt, shift) }
            // Anything that isn't a key name must be a single character ("dn" or "f0" are typos, not keys).
            require(key.isNotEmpty() && key.graphemes().size == 1) { "Unknown key '$key' in key binding '$spec'" }
            val ch = if (shift && key.length == 1) key.uppercase() else if (ctrl) key.lowercase() else key
            return KeyBinding(KeyCode.Char, ch, ctrl, alt)
        }

        public fun of(e: KeyEvent): KeyBinding = KeyBinding(e.code, e.char, e.ctrl, e.alt, e.shift)
    }
}
