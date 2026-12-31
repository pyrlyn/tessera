package tessera.ui

import kotlin.time.TimeSource
import tessera.core.export.SvgOptions
import tessera.core.export.toAnsi
import tessera.core.export.toJson
import tessera.core.export.toPlainText
import tessera.core.export.toSvg
import tessera.terminal.Capabilities
import tessera.terminal.InlineScreen
import tessera.terminal.KeyBinding
import tessera.terminal.KeyEvent
import tessera.terminal.KeyEventKind
import tessera.terminal.MouseMode
import tessera.terminal.ResizeEvent
import tessera.terminal.Terminal
import tessera.terminal.TerminalOptions
import tessera.terminal.systemTerminal
import tessera.terminal.writeTextFile
import tessera.ui.testing.UiTester

/** Settings of [runApp]. */
public data class AppConfig(
    /** Window title (set with an OSC sequence; terminals that don't support it ignore it). */
    public val title: String = "",
    /** Mouse reporting. Off by default, so the terminal's own text selection keeps working. */
    public val mouse: MouseMode = MouseMode.Off,
    /** Base theme; adapted to the terminal (no colors with `NO_COLOR`, ASCII without UTF-8). */
    public val theme: Theme = Theme.Default,
    public val alternateScreen: Boolean = true,
    /**
     * Run inline instead of on the alternate screen: the UI gets a live region of this many rows at the bottom
     * of the terminal (see [tessera.terminal.InlineScreen]), and what the shell printed before stays above
     * it. Null for a full-screen app. [UiContext.screen] is the region's size.
     */
    public val inlineRows: Int? = null,
    /** Kitty keyboard protocol flags to push while the app runs ([tessera.terminal.KittyKeyboard]); 0 for none. */
    public val kittyKeyboardFlags: Int = 0,
    /** Keys that end the app before the UI sees them. */
    public val quitKeys: List<String> = listOf("ctrl+c"),
    /**
     * Key that suspends the app to the shell (`fg` resumes), or null. The UI sees it first: when the focused
     * widget or a binding handles it (a text field undoes with Ctrl+Z), the app is not suspended.
     */
    public val suspendKey: String? = "ctrl+z",
    /** The terminal to run in; defaults to the process' terminal. */
    public val terminal: Terminal? = null,
)

/**
 * Runs a full-screen terminal app until [UiContext.quit] is called or a quit key is pressed. [content]
 * describes the UI and runs again after every input event and timer.
 *
 * Passing the program [args] enables headless snapshots, handy for docs and tests:
 *
 * ```
 * app --snapshot=screen.svg --size=100x30 --key=tab,tab --type=hello --wait=500 --click=10,4
 * ```
 *
 * The format follows the extension: `.svg` (picture), `.txt` (plain text), `.ans` (ANSI text) or `.json`.
 * Input options are applied in the order given.
 */
public fun runApp(args: Array<String> = emptyArray(), config: AppConfig = AppConfig(), content: Ui.() -> Unit) {
    if (args.any { it.startsWith("--snapshot=") }) {
        runSnapshot(args, config, content)
        return
    }
    val terminal = config.terminal ?: systemTerminal()
    App(terminal, config, content).run()
}

/** Shorthand for `runApp(args, AppConfig(title = title, mouse = …))`. */
public fun runApp(
    args: Array<String>,
    title: String,
    mouse: MouseMode = MouseMode.Off,
    content: Ui.() -> Unit,
): Unit = runApp(args, AppConfig(title = title, mouse = mouse), content)

private class App(val terminal: Terminal, val config: AppConfig, content: Ui.() -> Unit) {
    private val caps = terminal.capabilities
    private val start = TimeSource.Monotonic.markNow()
    private val runtime = UiRuntime(
        Theme.forCapabilities(caps, config.theme),
        { start.elapsedNow().inWholeMilliseconds },
        content,
    )
    private val renderer = tessera.terminal.FrameRenderer(caps.colorDepth, caps.synchronizedOutput)
    private val inline = config.inlineRows?.let { InlineScreen(terminal, it) }
    private val quitKeys = config.quitKeys.map { KeyBinding.parse(it) }
    private val suspendKey = config.suspendKey?.let { KeyBinding.parse(it) }

    fun run() {
        terminal.start(
            TerminalOptions(
                alternateScreen = config.alternateScreen && inline == null,
                mouse = config.mouse,
                kittyKeyboardFlags = config.kittyKeyboardFlags,
            ),
        )
        try {
            inline?.start()
            if (config.title.isNotEmpty()) {
                terminal.write("\u001b[22;0t\u001b]2;${config.title.filter { it >= ' ' }}\u0007")
            }
            loop()
        } finally {
            if (config.title.isNotEmpty()) terminal.write("\u001b[23;0t")
            inline?.stop()
            terminal.flush()
            terminal.stop()
        }
    }

    private fun loop() {
        var dirty = true
        while (true) {
            if (dirty) {
                runtime.update(screenSize())
                runtime.render()
                if (inline != null) {
                    inline.draw(runtime.buffer, runtime.cursor)
                } else {
                    terminal.write(renderer.render(runtime.buffer, runtime.cursor))
                }
                terminal.flush()
                dirty = false
            }
            if (runtime.quitRequested || terminal.terminationRequested) return
            val wait = runtime.nextWakeup()?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: -1
            var event = poll(wait)
            var handled = 0
            while (event != null) {
                handle(event)
                dirty = true
                if (runtime.quitRequested || terminal.terminationRequested) return
                // Rebuild so the next event in this batch sees the updated UI.
                runtime.update(screenSize())
                if (++handled >= 256) break
                event = poll(0)
            }
            if (runtime.fireTimers()) dirty = true
        }
    }

    private fun screenSize() = inline?.size ?: terminal.size()

    private fun poll(timeoutMillis: Int) = if (inline != null) inline.poll(timeoutMillis) else terminal.poll(timeoutMillis)

    private fun handle(event: tessera.terminal.Event) {
        when {
            event is ResizeEvent -> renderer.invalidate()
            // Only the press of a quit or suspend key counts; the UI does not take releases either.
            event is KeyEvent && event.kind == KeyEventKind.Release -> {}
            event is KeyEvent && quitKeys.any { it.matches(event) } -> runtime.quit()
            // The suspend key goes to the UI first, so a text field can use Ctrl+Z for undo.
            event is KeyEvent && suspendKey?.matches(event) == true -> if (!runtime.dispatch(event)) {
                terminal.suspendProcess()
                renderer.invalidate()
            }
            else -> runtime.dispatch(event)
        }
    }
}

private fun runSnapshot(args: Array<String>, config: AppConfig, content: Ui.() -> Unit) {
    var width = 100
    var height = 30
    args.firstOrNull { it.startsWith("--size=") }?.let { s ->
        val (w, h) = s.removePrefix("--size=").split('x', 'X').map { it.trim().toInt() }
        width = w
        height = h
    }
    val unicode = args.none { it == "--ascii" }
    val mono = args.any { it == "--mono" }
    val caps = Capabilities(if (mono) tessera.core.ColorDepth.None else tessera.core.ColorDepth.TrueColor, unicode)
    val tester = UiTester(width, height, Theme.forCapabilities(caps, config.theme), content)
    var path = ""
    for (a in args) {
        val v = a.substringAfter('=', "")
        when {
            a.startsWith("--snapshot=") -> path = v
            a.startsWith("--key=") -> v.split(',').filter { it.isNotEmpty() }.forEach { tester.press(it) }
            a.startsWith("--type=") -> tester.type(v)
            a.startsWith("--paste=") -> tester.paste(v)
            a.startsWith("--wait=") -> tester.advance(v.toLong())
            a.startsWith("--click=") -> {
                val (x, y) = v.split(',').map { it.trim().toInt() }
                tester.click(x, y)
            }
            a.startsWith("--click-text=") -> tester.click(v)
            a.startsWith("--hover=") -> {
                val (x, y) = v.split(',').map { it.trim().toInt() }
                tester.moveMouse(x, y)
            }
        }
    }
    val buffer = tester.render()
    if (mono) {
        // Like a NO_COLOR terminal: explicit colors in the app's own styles are dropped as well.
        for (y in 0 until buffer.height) for (x in 0 until buffer.width) {
            val st = buffer.style(x, y)
            if (st.fg != null || st.bg != null) buffer.setStyle(x, y, st.copy(fg = null, bg = null))
        }
    }
    val out = when {
        path.endsWith(".svg") -> buffer.toSvg(SvgOptions(title = config.title, cursor = tester.cursor))
        path.endsWith(".json") -> buffer.toJson(tester.cursor)
        path.endsWith(".ans") -> buffer.toAnsi(if (mono) tessera.core.ColorDepth.None else tessera.core.ColorDepth.TrueColor)
        else -> buffer.toPlainText() + "\n"
    }
    writeTextFile(path, out)
}
