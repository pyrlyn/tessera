package tessera.terminal

import tessera.core.Size

/**
 * An in-memory terminal for tests and scripted runs. Feed it events with [send]; read what the app wrote
 * from [output]. [start] and [stop] write the same mode sequences a real terminal gets ([TerminalModes]), so a
 * test can check that the keyboard flags were popped or that the mouse was never captured.
 */
public class HeadlessTerminal(
    width: Int = 80,
    height: Int = 24,
    override val capabilities: Capabilities = Capabilities.Full,
    /**
     * When the event queue is empty, [poll] reports termination so an app loop ends by itself. Without it,
     * a blocking `poll(-1)` on an empty queue still ends the run (no event could ever arrive), while polls
     * with a timeout return null so timers keep running.
     */
    public val quitWhenIdle: Boolean = true,
) : Terminal {
    private var size = Size(width, height)
    private val queue = ArrayDeque<Event>()
    private val pending = StringBuilder()
    private val written = StringBuilder()
    private var idle = false

    public var started: Boolean = false
        private set

    /** The options of the last [start]. */
    public var options: TerminalOptions = TerminalOptions()
        private set

    /** Everything flushed so far. */
    public val output: String get() = written.toString()

    public fun send(vararg events: Event) {
        queue.addAll(events)
        if (events.isNotEmpty()) idle = false
    }

    /** Changes the size and queues a [ResizeEvent]. */
    public fun resize(width: Int, height: Int) {
        size = Size(width, height)
        queue.addLast(ResizeEvent(width, height))
        idle = false
    }

    override fun size(): Size = size

    override fun start(options: TerminalOptions) {
        if (started) return
        started = true
        this.options = options
        written.append(TerminalModes.enter(options))
    }

    override fun stop() {
        if (!started) return
        started = false
        flush()
        written.append(TerminalModes.leave(options))
    }

    override fun write(text: String) {
        pending.append(text)
    }

    override fun flush() {
        written.append(pending)
        pending.clear()
    }

    override fun poll(timeoutMillis: Int): Event? {
        val e = queue.removeFirstOrNull()
        if (e == null && (quitWhenIdle || timeoutMillis < 0)) idle = true
        return e
    }

    override fun suspendProcess() {}

    override val terminationRequested: Boolean get() = idle
}
