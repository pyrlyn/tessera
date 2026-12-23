import tessera.terminal.MouseMode
import tessera.ui.Alignment
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.TextAlign
import tessera.ui.Ui
import tessera.ui.getValue
import tessera.ui.mutableStateOf
import tessera.ui.setValue
import tessera.ui.runApp
import tessera.widgets.ButtonVariant
import tessera.widgets.button

/** The smallest Tessera app: a counter with two buttons. */
fun main(args: Array<String>) = runApp(args, title = "hello", mouse = MouseMode.Buttons) { counter() }

/** The whole screen, separate from [main] so that the tests can show it too. */
fun Ui.counter() {
    var count by remember { mutableStateOf(0) }

    center {
        box("Hello, Tessera", modifier = Modifier.width(36), gap = 1) {
            text("You clicked $count times", theme.strong, align = TextAlign.Center)
            row(gap = 2, modifier = Modifier.wrapContent().alignSelf(Alignment.Center)) {
                button("+1", variant = ButtonVariant.Filled, intent = Intent.Accent) { count++ }
                button("Reset", enabled = count > 0) { count = 0 }
                button("Quit", variant = ButtonVariant.Ghost, intent = Intent.Danger) { quit() }
            }
            text("Tab moves focus · Enter presses · q quits", theme.muted, align = TextAlign.Center)
        }
    }
    onKey("q", "quit") { quit() }
}
