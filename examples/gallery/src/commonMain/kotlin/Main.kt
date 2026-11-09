import tessera.core.Line
import tessera.core.line
import tessera.terminal.MouseMode
import tessera.ui.AppConfig
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.ScrollState
import tessera.ui.Ui
import tessera.ui.runApp
import tessera.widgets.ListState
import tessera.widgets.LogLevel
import tessera.widgets.LogState
import tessera.widgets.MenuBarState
import tessera.widgets.MenuItem
import tessera.widgets.MenuState
import tessera.widgets.TableState
import tessera.widgets.TextAreaState
import tessera.widgets.TextFieldState
import tessera.widgets.ToastState
import tessera.widgets.TreeState
import tessera.widgets.keyHints
import tessera.widgets.menuBar
import tessera.widgets.statusBar
import tessera.widgets.tabs
import tessera.widgets.toasts

/**
 * A tour of every widget in `tessera-widgets`, one tab per topic.
 *
 * Try it headless: `gallery.kexe --snapshot=out.svg --size=120x36 --key=3 --wait=3000`
 */
fun main(args: Array<String>) = runApp(args, AppConfig(title = "Tessera gallery", mouse = MouseMode.Motion)) {
    // Tab contents are rebuilt (and their `remember`s dropped) when you switch tabs, so all state that
    // must survive a switch lives in one object remembered at the top.
    val s = remember { GalleryState() }

    // One clock drives every "live" value. Deriving data from a counter instead of randomness keeps
    // snapshots (`--wait=…`) reproducible.
    every(TICK_MILLIS) { s.onTick() }

    column {
        // The menu bar's F10 and Alt+letter bindings belong to the container that builds it, so it sits
        // directly in the root column: then they work wherever focus is.
        appMenu(s)
        tabs(TAB_TITLES, s.tab, onSelect = { s.tab = it }, modifier = Modifier.fillHeight()) { tab ->
            page(s.scrolls[tab]) {
                when (tab) {
                    0 -> inputsTab(s)
                    1 -> collectionsTab(s)
                    2 -> chartsTab(s)
                    3 -> overlaysTab(s)
                    else -> themeTab()
                }
            }
        }
        // keyHints() shows what the focused widget (and its containers) understand.
        keyHints(Modifier.padding(horizontal = 1))
        statusBar(
            left = line {
                span(" ${TAB_TITLES[s.tab]} ", theme.strong)
                span(" ${s.status}")
            },
            right = Line("1-5 tabs ${theme.glyphs.dot} Tab focus ${theme.glyphs.dot} F10 menu "),
        )
    }

    // Overlays used from several places are built at the top level.
    if (s.aboutOpen) aboutDialog(s)
    // Toasts float above everything; call this once, anywhere in the tree.
    toasts(s.toasts)

    // Top-level bindings work wherever focus is (text fields get first pick of plain keys).
    for (i in TAB_TITLES.indices) {
        onKey("${i + 1}") { s.tab = i }
        onKey("alt+${i + 1}") { s.tab = i }
    }
    onKey("q", "quit") { quit() }
}

val TAB_TITLES = listOf("Inputs", "Lists & Tables", "Charts & Progress", "Overlays", "Theme")

const val TICK_MILLIS = 500L

/** The menu bar: click a title, press F10, or Alt + the underlined letter. */
fun Ui.appMenu(s: GalleryState) {
    menuBar(
        listOf(
            "File" to listOf(
                MenuItem("New window", "Ctrl+N", enabled = false),
                MenuItem("Show a toast") { s.toast("Hello from the File menu", Intent.Info) },
                MenuItem.separator(),
                MenuItem("Quit", "q") { quit() },
            ),
            "View" to TAB_TITLES.mapIndexed { i, title -> MenuItem(title, "${i + 1}") { s.tab = i } },
            "Help" to listOf(
                MenuItem("About Tessera...") { s.aboutOpen = true },
            ),
        ),
        // Out of the Tab order: Tab cycles through the page, the mouse and F10 reach the bar.
        modifier = Modifier.focusable(false),
        state = s.menuBar,
    )
}

/** Everything the gallery remembers between frames and tab switches. */
class GalleryState {
    var tab = 0
    var tick = 0L
    var status = "Welcome! Click around or press Tab."
    val scrolls = List(TAB_TITLES.size) { ScrollState() }
    val menuBar = MenuBarState()

    // Inputs
    val name = TextFieldState("Ada Lovelace")
    val email = TextFieldState("ada@analytical.engine")
    val password = TextFieldState("difference")
    val search = TextFieldState()
    val notes = TextAreaState("Gallery ready for review.\nChecked with --ascii and --mono.")
    var releaseNotes = true
    var telemetry = false
    var wifi = true
    var bluetooth = false
    var shipping = 1
    var size = 2
    var region = 0
    var language = 0
    var volume = 65.0
    var brightness = 0.8
    var temperature = 21.5
    var deploys = 0

    // Lists & tables
    val services = ListState(selected = 2).apply { setChecked(0, true); setChecked(3, true) }
    val processes = TableState(selected = 0, sortColumn = 2, ascending = false)
    val files = TreeState(expanded = setOf("root", "widgets", "widgets/src"), selectedId = "widgets/src/Tabs.kt")
    val log = LogState(maxLines = 200).apply { repeat(LOG_PREFILL) { appendLogLine(this, it) } }
    var logCount = LOG_PREFILL

    // Overlays
    var aboutOpen = false
    var confirmOpen = false
    val actions = MenuState()
    val toasts = ToastState()
    val events = LogState(maxLines = 100).apply { append(LogLevel.Debug, "Try the buttons: what happens shows up here.") }
    var branch: String? = "feature/gallery"
    var baseBranch = 0

    /** Shows [message] in the status bar and in the event log of the Overlays tab. */
    fun record(message: String, level: LogLevel = LogLevel.Info) {
        status = message
        events.append(level, message)
    }

    /** Shows a toast notification and records it. */
    fun toast(message: String, intent: Intent, durationMillis: Long = ToastState.DEFAULT_TOAST_MILLIS) {
        toasts.show(message, intent, durationMillis)
        val level = when (intent) {
            Intent.Success -> LogLevel.Ok
            Intent.Warning -> LogLevel.Warn
            Intent.Danger -> LogLevel.Error
            else -> LogLevel.Info
        }
        record("Toast: $message", level)
    }

    fun onTick() {
        tick++
        // A new log line every other tick.
        if (tick % 2 == 0L) appendLogLine(log, logCount++)
    }
}
