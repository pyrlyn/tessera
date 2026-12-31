package tessera.terminal

import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import tessera.core.Size
import tessera.terminal.win.tessera_win_read
import tessera.terminal.win.tessera_win_size
import tessera.terminal.win.tessera_win_start
import tessera.terminal.win.tessera_win_stop
import tessera.terminal.win.tessera_win_stop_requested
import tessera.terminal.win.tessera_win_wait
import tessera.terminal.win.tessera_win_write

/**
 * The process' console on Windows 10 (1809) and later: Windows Terminal, the classic console window and
 * anything else that hosts a pseudoconsole. The console runs in raw virtual-terminal mode, so input and output
 * use the same escape sequences as [on macOS and Linux][Terminal].
 *
 * A change of the window size becomes a [ResizeEvent]. Ctrl+Break and closing the window, logging off or
 * shutting down set [terminationRequested]; Ctrl+C arrives as a key. Windows ends a process some five seconds
 * after its window was closed, whether the app has finished or not.
 *
 * The console is put back even when [stop] is never reached: on `exit()`/`exitProcess` an exit hook restores
 * it, and when the app stops polling (busy or hung) a Ctrl+Break repeated after a second restores it and ends
 * the process.
 *
 * Windows has no job control, so [suspendProcess] does nothing.
 */
@OptIn(ExperimentalForeignApi::class)
public class WindowsTerminal : Terminal {
    override val capabilities: Capabilities = windowsCapabilities().copy(scrollUpSavesLines = false)

    private var decoder = InputDecoder()
    private val queue = ArrayDeque<Event>()
    private val output = StringBuilder()
    private val readBuffer = ByteArray(READ_SIZE)
    private var options = TerminalOptions()
    private var started = false
    private var terminate = false
    private var pendingSince: TimeMark = TimeSource.Monotonic.markNow()

    /** The size the app knows about; [poll] reports any other as a [ResizeEvent]. */
    private var knownSize = Size(0, 0)

    override val terminationRequested: Boolean get() = terminate

    override fun size(): Size {
        val packed = tessera_win_size()
        return Size((packed ushr 16) and 0xFFFF, packed and 0xFFFF)
    }

    override fun start(options: TerminalOptions) {
        if (started) return
        val reset = TerminalModes.leave(options).toCharArray()
        val result = reset.usePinned { tessera_win_start(it.addressOf(0), reset.size) }
        check(result != UNAVAILABLE) {
            "Tessera needs an interactive console: stdin and stdout must both be a Windows console " +
                "(run the program directly in Windows Terminal, PowerShell or cmd, without piping or redirecting " +
                "its input or output; in an MSYS2 or Cygwin window start it with winpty)."
        }
        check(result == OK) { "Cannot switch the console to raw virtual-terminal mode (Windows 10 or later is needed)." }
        this.options = options
        started = true
        decoder = InputDecoder()
        queue.clear()
        terminate = false
        write(TerminalModes.enter(options))
        flush()
        knownSize = size()
    }

    override fun stop() {
        if (!started) return
        started = false
        try {
            write(TerminalModes.leave(options))
            flush()
        } finally {
            tessera_win_stop()
        }
    }

    override fun write(text: String) {
        output.append(text)
    }

    override fun flush() {
        if (output.isEmpty()) return
        val units = output.toString().toCharArray()
        output.clear()
        val result = units.usePinned { tessera_win_write(it.addressOf(0), units.size) }
        // The console is gone: nothing more can be shown, so end the app.
        if (result != 0) terminate = true
    }

    override fun poll(timeoutMillis: Int): Event? {
        queue.removeFirstOrNull()?.let { return it }
        val start = TimeSource.Monotonic.markNow()
        while (true) {
            if (tessera_win_stop_requested() != 0) terminate = true
            if (terminate) return null
            checkSize()
            queue.removeFirstOrNull()?.let { return it }
            var wait = -1L
            if (timeoutMillis >= 0) wait = (timeoutMillis - start.elapsedNow().inWholeMilliseconds).coerceAtLeast(0)
            if (decoder.hasPending) {
                val escLeft = ESC_TIMEOUT_MS - pendingSince.elapsedNow().inWholeMilliseconds
                if (escLeft <= 0) {
                    queue.addAll(decoder.flushTimeout())
                    continue
                }
                if (wait < 0 || escLeft < wait) wait = escLeft
            }
            // Outside the alternate screen a taller or shorter window does not change the screen buffer, and
            // the console sends no resize record for it.
            if (!options.alternateScreen && (wait < 0 || wait > SIZE_CHECK_MS)) wait = SIZE_CHECK_MS
            when (tessera_win_wait(wait.toInt())) {
                WAIT_INPUT -> readInput()
                WAIT_TIMEOUT -> if (pollDeadlineReached(
                        timeoutMillis,
                        start.elapsedNow().inWholeMilliseconds,
                        if (decoder.hasPending) pendingSince.elapsedNow().inWholeMilliseconds else null,
                        ESC_TIMEOUT_MS,
                    )
                ) {
                    return null
                }
                WAIT_STOP -> {} // handled at the top of the loop
                else -> terminate = true // the console input is unusable
            }
        }
    }

    /** Does nothing: Windows cannot stop a process and continue it from the shell. */
    override fun suspendProcess() {}

    private fun checkSize() {
        val size = size()
        if (size == knownSize) return
        knownSize = size
        queue.addLast(ResizeEvent(size.width, size.height))
    }

    private fun readInput() {
        val n = readBuffer.usePinned { tessera_win_read(it.addressOf(0), readBuffer.size) }
        when {
            n > 0 -> {
                queue.addAll(decoder.feed(readBuffer, n))
                if (decoder.hasPending) pendingSince = TimeSource.Monotonic.markNow()
            }
            n < 0 -> terminate = true // the console was closed
        }
    }

    private companion object {
        const val READ_SIZE = 4096
        const val ESC_TIMEOUT_MS = 30L
        const val SIZE_CHECK_MS = 250L

        // tessera_console_result
        const val OK = 0
        const val UNAVAILABLE = 1

        // tessera_win_wait_result
        const val WAIT_STOP = -1
        const val WAIT_TIMEOUT = 0
        const val WAIT_INPUT = 1
    }
}

/**
 * [Capabilities.fromEnvironment] with defaults for Windows, where `TERM`, `COLORTERM` and the locale variables
 * are normally not set: the console takes UTF-16 text whatever the locale says, and every console with
 * virtual-terminal output draws 24-bit color. `NO_COLOR`, `TERM`, `COLORTERM`, `TESSERA_COLOR` and
 * `TESSERA_UNICODE` keep their meaning.
 */
internal fun windowsCapabilities(env: (String) -> String? = ::getEnv): Capabilities =
    Capabilities.fromEnvironment { name ->
        when (name) {
            "LC_ALL" -> "UTF-8"
            "COLORTERM" -> env(name) ?: if (env("TERM").isNullOrEmpty()) "truecolor" else null
            else -> env(name)
        }
    }
