package tessera.terminal

import tessera.core.ColorDepth
import tessera.core.Size

/** Which mouse actions the terminal reports. */
public enum class MouseMode {
    /** No mouse reporting: the terminal keeps its own text selection. */
    Off,

    /** Button presses, releases and the scroll wheel. */
    Buttons,

    /** [Buttons] plus movement while a button is held (dragging). */
    Drag,

    /** Every movement, even without a button (hover effects). */
    Motion,
}

/** How [Terminal.start] sets the terminal up. Everything is undone by [Terminal.stop]. */
public data class TerminalOptions(
    /** Draw on the alternate screen, leaving the shell's scrollback untouched. */
    public val alternateScreen: Boolean = true,
    public val mouse: MouseMode = MouseMode.Off,
    /** Deliver pasted text as one [PasteEvent]. */
    public val bracketedPaste: Boolean = true,
    /** Report focus changes as [FocusEvent]s. */
    public val focusEvents: Boolean = false,
    /**
     * Kitty keyboard protocol flags to push on start (`CSI > flags u`) and pop on stop (`CSI < u`), or 0 to
     * leave the keyboard alone. Combine the [KittyKeyboard] constants; terminals without the protocol ignore
     * both sequences. With [KittyKeyboard.DISAMBIGUATE_ESCAPE_CODES] `ctrl+enter`, `shift+enter` and
     * `alt+enter` arrive as different keys, and Escape arrives without the 30 ms wait.
     */
    public val kittyKeyboardFlags: Int = 0,
)

/**
 * The flags of the kitty keyboard protocol (https://sw.kovidgoyal.net/kitty/keyboard-protocol/), for
 * [TerminalOptions.kittyKeyboardFlags].
 */
public object KittyKeyboard {
    /** Keys that are ambiguous in the legacy encoding (Escape, modified Enter, Tab, Backspace) get `CSI u`. */
    public const val DISAMBIGUATE_ESCAPE_CODES: Int = 1

    /** Repeats and releases are reported too, as [KeyEventKind.Repeat] and [KeyEventKind.Release]. */
    public const val REPORT_EVENT_TYPES: Int = 2

    /** The shifted key is reported with the key, so `ctrl+shift+2` arrives as `ctrl+@`. */
    public const val REPORT_ALTERNATE_KEYS: Int = 4

    /** Every key, even plain text and unmodified Enter, arrives as an escape code. */
    public const val REPORT_ALL_KEYS_AS_ESCAPE_CODES: Int = 8

    /** The text a key produces is sent along; the decoder ignores it. */
    public const val REPORT_ASSOCIATED_TEXT: Int = 16
}

/**
 * The escape sequences that set a terminal up for [TerminalOptions] and undo it. Every [Terminal] writes the
 * same bytes, so a test against [HeadlessTerminal] sees what a real terminal gets.
 */
public object TerminalModes {
    /** What [Terminal.start] writes after entering raw mode. */
    public fun enter(options: TerminalOptions): String = buildString {
        if (options.alternateScreen) append("\u001b[?1049h")
        append("\u001b[?25l")
        if (options.bracketedPaste) append("\u001b[?2004h")
        mouseMode(options.mouse)?.let { append("\u001b[?${it}h\u001b[?1006h") }
        if (options.focusEvents) append("\u001b[?1004h")
        if (options.kittyKeyboardFlags != 0) append("\u001b[>${options.kittyKeyboardFlags}u")
    }

    /**
     * Undoes [enter] in reverse order. A real terminal also writes it from its exit hook and from a repeated
     * termination signal, so the keyboard flags are popped even when the app never reaches [Terminal.stop].
     */
    public fun leave(options: TerminalOptions): String = buildString {
        if (options.kittyKeyboardFlags != 0) append("\u001b[<u")
        if (options.focusEvents) append("\u001b[?1004l")
        mouseMode(options.mouse)?.let { append("\u001b[?1006l\u001b[?${it}l") }
        if (options.bracketedPaste) append("\u001b[?2004l")
        append("\u001b[0m\u001b[?25h")
        if (options.alternateScreen) append("\u001b[?1049l")
    }

    private fun mouseMode(mode: MouseMode): Int? = when (mode) {
        MouseMode.Off -> null
        MouseMode.Buttons -> 1000
        MouseMode.Drag -> 1002
        MouseMode.Motion -> 1003
    }
}

/** What the terminal can display. */
public data class Capabilities(
    public val colorDepth: ColorDepth,
    /** Whether box-drawing and other non-ASCII symbols can be used. */
    public val unicode: Boolean,
    /** Whether the terminal supports synchronized output (mode 2026); unknown terminals ignore it safely. */
    public val synchronizedOutput: Boolean = true,
    /**
     * Whether rows that a scroll command (SU, `CSI n S`) moves off the top of the screen go into the scrollback.
     * The Windows console and Windows Terminal drop them; there [InlineScreen] scrolls with line feeds instead.
     */
    public val scrollUpSavesLines: Boolean = true,
) {
    public companion object {
        /** Every feature, 24-bit color. */
        public val Full: Capabilities = Capabilities(ColorDepth.TrueColor, unicode = true)

        /** The safe baseline that works on any terminal: 16 colors and Unicode box drawing. */
        public val Standard: Capabilities = Capabilities(ColorDepth.Ansi16, unicode = true)

        /**
         * Detects capabilities from environment variables:
         *
         * - `NO_COLOR` (any value) → no colors; `TERM=dumb` → no colors and ASCII only
         * - `COLORTERM=truecolor|24bit` → 24-bit; `TERM=*-256color` → 256 colors; otherwise 16 colors
         * - `LC_ALL`/`LC_CTYPE`/`LANG` containing `UTF-8` → Unicode symbols, otherwise ASCII
         * - overrides: `TESSERA_COLOR=none|16|256|truecolor`, `TESSERA_UNICODE=0|1`
         */
        public fun fromEnvironment(env: (String) -> String? = ::getEnv): Capabilities {
            val term = env("TERM").orEmpty()
            val colorTerm = env("COLORTERM").orEmpty().lowercase()
            var depth = when {
                env("NO_COLOR")?.isNotEmpty() == true -> ColorDepth.None
                term == "dumb" -> ColorDepth.None
                colorTerm == "truecolor" || colorTerm == "24bit" -> ColorDepth.TrueColor
                term.endsWith("-direct") -> ColorDepth.TrueColor
                term.contains("256color") -> ColorDepth.Indexed256
                else -> ColorDepth.Ansi16
            }
            when (env("TESSERA_COLOR")?.lowercase()) {
                "none", "0", "mono" -> depth = ColorDepth.None
                "16", "ansi" -> depth = ColorDepth.Ansi16
                "256" -> depth = ColorDepth.Indexed256
                "truecolor", "24bit", "rgb" -> depth = ColorDepth.TrueColor
            }
            val locale = (env("LC_ALL")?.takeIf { it.isNotEmpty() }
                ?: env("LC_CTYPE")?.takeIf { it.isNotEmpty() }
                ?: env("LANG")).orEmpty().lowercase()
            var unicode = term != "dumb" && (locale.contains("utf-8") || locale.contains("utf8"))
            when (env("TESSERA_UNICODE")) {
                "0", "false", "no" -> unicode = false
                "1", "true", "yes" -> unicode = true
            }
            return Capabilities(depth, unicode)
        }
    }
}

/**
 * A terminal device. [systemTerminal] returns the process' controlling terminal; [HeadlessTerminal] is an
 * in-memory one for tests.
 */
public interface Terminal {
    public val capabilities: Capabilities

    /** Current size in cells. */
    public fun size(): Size

    /** Enters raw mode and applies [options]. */
    public fun start(options: TerminalOptions)

    /** Restores the terminal to the state before [start]. Safe to call more than once. */
    public fun stop()

    /** Queues output; nothing is sent until [flush]. */
    public fun write(text: String)

    public fun flush()

    /**
     * Waits up to [timeoutMillis] for input and returns the next event, or `null` on timeout.
     * `0` checks without waiting; a negative timeout waits indefinitely.
     */
    public fun poll(timeoutMillis: Int): Event?

    /** Suspends the process like Ctrl+Z in a shell. The terminal is restored before and re-entered after. */
    public fun suspendProcess()

    /** True once the process received SIGTERM, SIGHUP or SIGINT; the app should exit cleanly. */
    public val terminationRequested: Boolean
}
