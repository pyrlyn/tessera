package tessera.ui.testing

import tessera.core.Buffer
import tessera.core.Position
import tessera.core.Size
import tessera.core.export.toPlainText
import tessera.core.graphemes
import tessera.terminal.Event
import tessera.terminal.KeyBinding
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.terminal.PasteEvent
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiRuntime

/**
 * Runs a UI without a terminal: send input, advance a virtual clock and inspect the screen.
 *
 * ```
 * val t = UiTester(40, 10) { var n by remember { mutableStateOf(0) }; button("+") { n++ }; text("n=$n") }
 * t.press("enter")
 * assertTrue("n=1" in t.text)
 * ```
 */
public class UiTester(
    width: Int = 80,
    height: Int = 24,
    theme: Theme = Theme.Default,
    content: Ui.() -> Unit,
) {
    private var size = Size(width, height)

    /** The virtual clock, in milliseconds. */
    public var now: Long = 0
        private set

    public val runtime: UiRuntime = UiRuntime(theme, { now }, content)

    init {
        runtime.update(size)
    }

    /** Builds and draws a frame. */
    public fun render(): Buffer {
        runtime.update(size)
        return runtime.render()
    }

    /** The current screen as plain text. */
    public val text: String get() = render().toPlainText()

    /** Where the terminal cursor is after the last render. */
    public val cursor: Position? get() = runtime.cursor

    public val focusedKey: String? get() = runtime.focusedKey

    public val quitRequested: Boolean get() = runtime.quitRequested

    /** Delivers [event] and rebuilds the UI. Returns true if something handled it. */
    public fun send(event: Event): Boolean {
        val handled = runtime.dispatch(event)
        runtime.update(size)
        return handled
    }

    /** Presses keys given as bindings: `press("tab", "ctrl+s", "enter")`. */
    public fun press(vararg keys: String) {
        for (k in keys) {
            val b = KeyBinding.parse(k)
            send(KeyEvent(b.code, b.char, b.ctrl, b.alt, b.shift))
        }
    }

    /** Types [text] one character at a time. */
    public fun type(text: String) {
        for (g in text.graphemes()) {
            if (g == "\n") send(KeyEvent(KeyCode.Enter)) else send(KeyEvent.char(g))
        }
    }

    public fun paste(text: String) {
        send(PasteEvent(text))
    }

    /** Presses and releases the left button at (x, y). */
    public fun click(x: Int, y: Int, button: MouseButton = MouseButton.Left) {
        send(MouseEvent(MouseAction.Press, button, x, y))
        send(MouseEvent(MouseAction.Release, button, x, y))
    }

    /** Clicks the first cell showing [text]. Fails if it is not on screen. */
    public fun click(text: String) {
        val p = render().find(text) ?: throw AssertionError("'$text' is not on screen:\n${this.text}")
        click(p.x, p.y)
    }

    public fun scroll(x: Int, y: Int, down: Boolean = true) {
        send(MouseEvent(if (down) MouseAction.ScrollDown else MouseAction.ScrollUp, MouseButton.None, x, y))
    }

    public fun moveMouse(x: Int, y: Int) {
        send(MouseEvent(MouseAction.Move, MouseButton.None, x, y))
    }

    /** Advances the clock by [millis], running timers as they come due. */
    public fun advance(millis: Long) {
        val end = now + millis
        while (true) {
            val wait = runtime.nextWakeup()
            if (wait == null || now + wait > end) break
            now += wait
            runtime.fireTimers()
            runtime.update(size)
            if (wait == 0L && runtime.nextWakeup() == 0L) break
        }
        now = end
        runtime.fireTimers()
        runtime.update(size)
    }

    public fun resize(width: Int, height: Int) {
        size = Size(width, height)
        runtime.update(size)
    }

    /** Position of the first cell showing [text], or null. */
    public fun find(text: String): Position? = render().find(text)
}
