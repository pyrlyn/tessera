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
)

/** What the terminal can display. */
public data class Capabilities(
    public val colorDepth: ColorDepth,
    /** Whether box-drawing and other non-ASCII symbols can be used. */
    public val unicode: Boolean,
    /** Whether the terminal supports synchronized output (mode 2026); unknown terminals ignore it safely. */
    public val synchronizedOutput: Boolean = true,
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
