package tessera.terminal

import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import tessera.core.Size
import tessera.terminal.tty.tessera_tty_enter_raw
import tessera.terminal.tty.tessera_tty_install_signals
import tessera.terminal.tty.tessera_tty_is_terminal
import tessera.terminal.tty.tessera_tty_poll
import tessera.terminal.tty.tessera_tty_read
import tessera.terminal.tty.tessera_tty_restore
import tessera.terminal.tty.tessera_tty_restore_signals
import tessera.terminal.tty.tessera_tty_set_reset_sequence
import tessera.terminal.tty.tessera_tty_size
import tessera.terminal.tty.tessera_tty_suspend
import tessera.terminal.tty.tessera_tty_take_signals
import tessera.terminal.tty.tessera_tty_write_all

/**
 * The process' terminal on macOS and Linux: stdin/stdout in raw mode, xterm-compatible escape sequences for
 * the alternate screen, mouse (SGR reports), bracketed paste and focus events.
 *
 * Signals are turned into events: SIGWINCH becomes a [ResizeEvent]; SIGTERM, SIGHUP and SIGINT set
 * [terminationRequested]; SIGTSTP (`kill -TSTP`) suspends like [suspendProcess]; after SIGCONT the terminal is
 * set up again and a [ResizeEvent] asks for a repaint.
 *
 * The terminal is put back even when [stop] is never reached: on `exit()`/`exitProcess` an exit hook restores
 * it, and when the app stops polling (busy or hung) a termination signal repeated after a second restores it
 * and ends the process by that signal.
 *
 * ```
 * val terminal = PosixTerminal()
 * terminal.start(TerminalOptions(mouse = MouseMode.Buttons))
 * try {
 *     terminal.write("Hello")
 *     terminal.flush()
 *     terminal.poll(-1)
 * } finally {
 *     terminal.stop()
 * }
 * ```
 */
@OptIn(ExperimentalForeignApi::class)
public class PosixTerminal : Terminal {
    override val capabilities: Capabilities = Capabilities.fromEnvironment()

    private var decoder = InputDecoder()
    private val queue = ArrayDeque<Event>()
    private val output = StringBuilder()
    private val readBuffer = ByteArray(READ_SIZE)
    private var options = TerminalOptions()
    private var started = false
    private var modesActive = false
    private var terminate = false
    private var pendingSince: TimeMark = TimeSource.Monotonic.markNow()

    /** Signal bits taken from the C side but not handled yet. */
    private var deferredSignals = 0

    override val terminationRequested: Boolean get() = terminate

    override fun size(): Size {
        val packed = tessera_tty_size()
        return Size((packed ushr 16) and 0xFFFF, packed and 0xFFFF)
    }

    override fun start(options: TerminalOptions) {
        if (started) return
        check(tessera_tty_is_terminal() != 0) {
            "Tessera needs an interactive terminal: stdin and stdout must be a TTY " +
                "(run the program directly in a terminal, without piping or redirecting its input or output)."
        }
        check(tessera_tty_enter_raw(1) == 0) { "Cannot switch the terminal to raw mode." }
        this.options = options
        started = true
        decoder = InputDecoder()
        queue.clear()
        terminate = false
        val reset = leaveSequence(options).encodeToByteArray()
        reset.usePinned { tessera_tty_set_reset_sequence(it.addressOf(0), reset.size) }
        tessera_tty_install_signals()
        enterModes()
    }

    override fun stop() {
        if (!started) return
        started = false
        try {
            leaveModes()
        } finally {
            tessera_tty_restore()
            tessera_tty_restore_signals()
        }
    }

    override fun write(text: String) {
        output.append(text)
    }

    override fun flush() {
        if (output.isEmpty()) return
        val bytes = output.toString().encodeToByteArray()
        output.clear()
        val result = bytes.usePinned { tessera_tty_write_all(it.addressOf(0), bytes.size) }
        // The terminal is gone (EIO after a hangup): nothing more can be shown, so end the app.
        if (result != 0) terminate = true
    }

    override fun poll(timeoutMillis: Int): Event? {
        queue.removeFirstOrNull()?.let { return it }
        val start = TimeSource.Monotonic.markNow()
        while (true) {
            handleSignals()
            queue.removeFirstOrNull()?.let { return it }
            if (terminate) return null
            val elapsed = start.elapsedNow().inWholeMilliseconds
            var wait = if (timeoutMillis < 0) -1 else (timeoutMillis - elapsed).coerceAtLeast(0).toInt()
            if (decoder.hasPending) {
                val escLeft = (ESC_TIMEOUT_MS - pendingSince.elapsedNow().inWholeMilliseconds).coerceAtLeast(0).toInt()
                if (escLeft == 0) {
                    queue.addAll(decoder.flushTimeout())
                    continue
                }
                if (wait < 0 || escLeft < wait) wait = escLeft
            }
            when (val r = tessera_tty_poll(wait)) {
                1 -> readInput()
                0 -> if (timeoutMillis >= 0 && start.elapsedNow().inWholeMilliseconds >= timeoutMillis &&
                    !(decoder.hasPending && pendingSince.elapsedNow().inWholeMilliseconds >= ESC_TIMEOUT_MS)
                ) {
                    return null
                }
                -1 -> {} // a signal arrived: handled at the top of the loop
                else -> terminate = true // poll failed for good (-2): stdin is unusable
            }
        }
    }

    override fun suspendProcess() {
        if (!started) return
        leaveModes()
        tessera_tty_suspend()
        // We are running again; SIGCONT is already dealt with here, keep the other signals for poll().
        deferredSignals = deferredSignals or (tessera_tty_take_signals() and SIG_CONT.inv())
        enterModes()
        queue.addLast(ResizeEvent(size().width, size().height))
    }

    private fun readInput() {
        val n = readBuffer.usePinned { tessera_tty_read(it.addressOf(0), readBuffer.size) }
        when {
            n > 0 -> {
                queue.addAll(decoder.feed(readBuffer, n))
                if (decoder.hasPending) pendingSince = TimeSource.Monotonic.markNow()
            }
            n == 0 || n < -1 -> terminate = true // end of input: the terminal was closed
        }
    }

    private fun handleSignals() {
        val bits = deferredSignals or tessera_tty_take_signals()
        deferredSignals = 0
        if (bits == 0) return
        if (bits and (SIG_TERM or SIG_HUP or SIG_INT) != 0) terminate = true
        if (bits and SIG_TSTP != 0 && started && !terminate) {
            // `kill -TSTP` from outside (Ctrl+Z itself arrives as a key because ISIG is off).
            suspendProcess()
            return
        }
        if (bits and SIG_CONT != 0 && started) {
            // Stopped from outside (SIGSTOP, job control): the shell has reset the terminal meanwhile.
            tessera_tty_enter_raw(0)
            enterModes()
        }
        if (bits and (SIG_WINCH or SIG_CONT) != 0) {
            val s = size()
            queue.addLast(ResizeEvent(s.width, s.height))
        }
    }

    private fun enterModes() {
        val o = options
        if (o.alternateScreen) write("\u001b[?1049h")
        write("\u001b[?25l")
        if (o.bracketedPaste) write("\u001b[?2004h")
        mouseMode(o.mouse)?.let { write("\u001b[?${it}h\u001b[?1006h") }
        if (o.focusEvents) write("\u001b[?1004h")
        flush()
        modesActive = true
    }

    private fun leaveModes() {
        if (!modesActive) {
            flush()
            return
        }
        modesActive = false
        write(leaveSequence(options))
        flush()
    }

    /** Undoes [enterModes] in reverse order; also handed to the C exit hook. */
    private fun leaveSequence(o: TerminalOptions): String = buildString {
        if (o.focusEvents) append("\u001b[?1004l")
        mouseMode(o.mouse)?.let { append("\u001b[?1006l\u001b[?${it}l") }
        if (o.bracketedPaste) append("\u001b[?2004l")
        append("\u001b[0m\u001b[?25h")
        if (o.alternateScreen) append("\u001b[?1049l")
    }

    private fun mouseMode(mode: MouseMode): Int? = when (mode) {
        MouseMode.Off -> null
        MouseMode.Buttons -> 1000
        MouseMode.Drag -> 1002
        MouseMode.Motion -> 1003
    }

    private companion object {
        const val READ_SIZE = 4096
        const val ESC_TIMEOUT_MS = 30L
        const val SIG_WINCH = 1
        const val SIG_TERM = 2
        const val SIG_HUP = 4
        const val SIG_INT = 8
        const val SIG_CONT = 16
        const val SIG_TSTP = 32
    }
}
