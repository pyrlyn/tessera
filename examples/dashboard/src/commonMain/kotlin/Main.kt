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
import tessera.widgets.TableState
import tessera.widgets.TextFieldState
import tessera.widgets.ToastState
import tessera.widgets.badge
import tessera.widgets.keyHints
import tessera.widgets.toasts

/**
 * An ops dashboard laid out like a terminal workspace: sessions and tools on the left, the scrollback of the
 * active session with a prompt in the middle, a system monitor on the right.
 *
 * Try: Tab / Shift+Tab move between panels (or click them), Ctrl+P, F1 or `?` opens the command palette,
 * Enter runs the prompt, Esc leaves it (NORMAL mode) and `i` returns to it. Ctrl+C stops the dev server
 * (and quits once it is stopped); `q` in NORMAL mode, F10 or Ctrl+Q quit. The data animates once a second.
 *
 * Headless: `dashboard.kexe --snapshot=out.svg --size=158x42 --wait=5000`
 */
fun main(args: Array<String>) = runApp(
    args,
    AppConfig(
        title = "orbit · dev",
        // Drag: clicks, the wheel and dragging scrollbars.
        mouse = MouseMode.Drag,
        // Quit keys end the app before the UI sees them. Ctrl+C is left to the UI here: like in a shell, it
        // stops the running dev server first (see `globalKeys`).
        quitKeys = listOf("ctrl+q"),
    ),
) {
    // `remember` keeps state between frames: the UI function runs again after every event and timer.
    val app = remember { AppState(Dashboard(theme)) }
    remember { requestFocus(Keys.PROMPT); true } // the prompt has focus at start, as in a shell

    // One simulation step per second; finished workflows and kills come back as toasts.
    every(1000) {
        app.data.tick()
        app.flushNotices()
    }
    app.rememberFocus(focusedKey)

    column {
        topBar(app)
        body(app, Modifier.fillHeight())
        bottomBar()
    }

    globalKeys(app)
    palette(app)
    killDialog(app)
    // Bottom-right, inside the Monitor column: margin 2 keeps clear of its border and the bottom bar.
    toasts(app.toasts, width = MONITOR_WIDTH - 4, margin = 2)
}

/** Focus keys of the focusable panels, so code can move focus with `requestFocus`. */
object Keys {
    const val SESSIONS = "sessions"
    const val WORKFLOWS = "workflows"
    const val HISTORY = "history"
    const val DEV_LOG = "devlog"
    const val PROMPT = "prompt"
    const val PROCESSES = "processes"
    const val PORTS = "ports"
    const val OPS_LOG = "opslog"
}

private val PANEL_KEYS = setOf(Keys.SESSIONS, Keys.WORKFLOWS, Keys.HISTORY, Keys.DEV_LOG, Keys.PROCESSES, Keys.PORTS, Keys.OPS_LOG)

/** Which columns are shown; narrow terminals show fewer and F2 swaps the hidden ones in. */
enum class Panel { Sidebar, Terminal, Monitor }

/** UI state: widget states and view options, next to the [Dashboard] data. */
class AppState(val data: Dashboard) {
    val sessions = ListState()
    val workflows = ListState()
    val history = ListState()
    val processes = TableState(sortColumn = 2, ascending = false)
    val ports = TableState()
    val prompt = TextFieldState("git commit -m \"feat(billing): ")
    val toasts = ToastState()

    var completion = 0
    var completionDismissed = false
    var historyRecall = -1
    var monitorTab = MonitorTab.System
    var paletteOpen = false
    val paletteFilter = TextFieldState()
    val paletteCursor = ListState()
    var killTarget: Process? = null
    var lastProcessOrder: List<Int> = emptyList()

    /** Rotates through the panels that do not fit next to each other (F2). */
    var panelShift = 0

    /** The panel that had focus before the prompt, for Esc. */
    var lastPanel: String = Keys.SESSIONS

    val sidebarScroll = ScrollState()
    val monitorScroll = ScrollState()
    private val scrolls = HashMap<Session, ScrollState>()

    val session: Session get() = data.sessions[sessions.selected.coerceIn(0, data.sessions.size - 1)]

    /** Each session keeps its own scroll position; new output scrolls into view. */
    fun scrollOf(s: Session): ScrollState = scrolls.getOrPut(s) { ScrollState(stickToBottom = true) }

    fun rememberFocus(key: String?) {
        if (key in PANEL_KEYS) lastPanel = key!!
    }

    fun flushNotices() {
        for ((message, intent) in data.notices) toasts.show(message, intent)
        data.notices.clear()
    }

    fun panels(width: Int): List<Panel> = when {
        width >= 140 -> listOf(Panel.Sidebar, Panel.Terminal, Panel.Monitor)
        width >= 104 -> listOf(if (panelShift % 2 == 0) Panel.Terminal else Panel.Sidebar, Panel.Monitor)
        else -> listOf(listOf(Panel.Terminal, Panel.Monitor, Panel.Sidebar)[panelShift % 3])
    }
}

// ---- layout -----------------------------------------------------------------------------------------------

/**
 * The columns. With all three, the side columns have fixed widths and the terminal takes the rest
 * (`fillWidth`); with fewer, the Monitor keeps its width and the other panel fills the row.
 */
private fun Ui.body(app: AppState, modifier: Modifier) {
    val panels = app.panels(screen.width)
    val single = panels.size == 1
    row(modifier, gap = 1) {
        for (p in panels) {
            when (p) {
                Panel.Sidebar -> sidebar(app, if (panels.size == 3) Modifier.width(SIDEBAR_WIDTH) else Modifier.fillWidth())
                Panel.Terminal -> terminal(app, Modifier.fillWidth().fillHeight())
                Panel.Monitor -> monitor(app, if (single) Modifier.fill() else Modifier.width(MONITOR_WIDTH).fillHeight())
            }
        }
    }
}

/** Below this width the bars leave out their less important parts. */
private const val WIDE = 120

const val SIDEBAR_WIDTH = 28
const val MONITOR_WIDTH = 44

/** Top bar: app badge, one clickable tab per session, shortcuts and the clock. */
private fun Ui.topBar(app: AppState) {
    val g = theme.glyphs
    row(Modifier.height(1)) {
        badge("${g.diamond} dev", Intent.Accent)
        text(" ")
        for ((i, s) in app.data.sessions.withIndex()) {
            val active = s == app.session
            val tab = line {
                span(" ${i + 1} ", if (active) theme.accent + theme.strong else theme.muted)
                span(s.name + " ", if (active) theme.strong else theme.text)
                s.dot?.let { span(g.bullet + " ", theme.intent(it)) }
            }
            text(tab, wrap = false, modifier = Modifier.onClick { selectSession(app, i) })
        }
        text(" + ", theme.muted, wrap = false, modifier = Modifier.onClick { newSession(app) })
        spacer()
        val right = line {
            if (screen.width >= WIDE) {
                span("F3", theme.strong); span(" search   ", theme.muted)
                span("M-t", theme.strong); span(" new tab   ", theme.muted)
                span(theme.borderStyle.vertical, theme.muted)
            }
            span(" " + clock(app.data.clockSeconds, withSeconds = false) + " ")
        }
        text(right, wrap = false)
    }
}

/**
 * Bottom bar: the input mode, the key hints of whatever has focus and connection details. Without a
 * `hints` list, `keyHints()` shows the descriptions of the bindings of the focused widget and its
 * containers, up to the top level, so it always matches what the keys do right now.
 */
private fun Ui.bottomBar() {
    val insert = focusedKey == Keys.PROMPT
    row(Modifier.height(1), gap = 2) {
        badge(if (insert) "INSERT" else "NORMAL", if (insert) Intent.Success else Intent.Accent)
        keyHints(Modifier.fillWidth())
        val right = line {
            span(theme.glyphs.bullet + " ", theme.success)
            span("connected ")
            if (screen.width >= WIDE) span("  zsh 5.9   utf-8   ${screen.width}x${screen.height} ", theme.muted)
        }
        text(right, wrap = false)
    }
}

// ---- keys -------------------------------------------------------------------------------------------------

/**
 * Bindings made at the top level work wherever focus is (except in modal overlays). A focused text field
 * gets printable keys first, so `?`, `i` and `q` only act outside the prompt; their hints (the
 * description) are only given there, too.
 */
private fun Ui.globalKeys(app: AppState) {
    val data = app.data
    val normalMode = focusedKey != Keys.PROMPT
    onKey("ctrl+p") { app.paletteOpen = true }
    onKey("f1", "help") { app.paletteOpen = true }
    onKey("f3") { app.paletteOpen = true }
    onKey("?") { app.paletteOpen = true }
    onKey("i", if (normalMode) "insert" else null) { requestFocus(Keys.PROMPT) }
    onKey("q", if (normalMode) "quit" else null) { quit() }
    onKey("f10", if (normalMode) null else "quit") { quit() }
    onKey("ctrl+c") { if (data.devRunning) data.stopDevServer() else quit() }
    onKey("f5") { requestFocus(Keys.WORKFLOWS) }
    onKey("ctrl+r") { requestFocus(Keys.HISTORY) }
    onKey("f7") { askAgent(app, AGENT_PROMPTS[0]) }
    onKey("alt+t") { newSession(app) }
    if (app.panels(screen.width).size < 3) onKey("f2", "next panel") { app.panelShift++ }
    for (i in 0 until minOf(9, data.sessions.size)) onKey("alt+${i + 1}") { selectSession(app, i) }
}

fun selectSession(app: AppState, index: Int) {
    app.sessions.selected = index
}

fun Ui.newSession(app: AppState) {
    val n = app.data.sessions.size + 1
    app.data.sessions.add(Session("scratch-$n", "zsh", null, "~", mutableListOf()))
    selectSession(app, app.data.sessions.size - 1)
    requestFocus(Keys.PROMPT)
}

/** Sends a `#` question to the agent in the orbit-api session, where the context is. */
fun Ui.askAgent(app: AppState, question: String) {
    selectSession(app, 0)
    app.completionDismissed = true // keep the popup from covering the answer
    app.data.run(app.data.sessions[0], "# $question")
    app.scrollOf(app.data.sessions[0]).scrollToBottom()
}

/** `left` and right-aligned `right` in [width] cells; `left` is cut when space is short. */
fun spread(left: Line, right: Line, width: Int, ellipsis: String): Line {
    val room = (width - right.width - 1).coerceAtLeast(0)
    val l = when {
        left.width <= room -> left
        // Plain text: cut at a character and drop the space before the ellipsis ("compose up…").
        left.spans.size == 1 && room > ellipsis.length -> Line(left.plainText.take(room - ellipsis.length).trimEnd() + ellipsis, left.spans[0].style)
        else -> left.truncate(room, ellipsis)
    }
    val pad = (width - l.width - right.width).coerceAtLeast(1)
    return l + Line(" ".repeat(pad)) + right
}
