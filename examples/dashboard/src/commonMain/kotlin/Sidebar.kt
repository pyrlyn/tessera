import tessera.core.Line
import tessera.core.line
import tessera.ui.Modifier
import tessera.ui.Ui
import tessera.widgets.list

// The left column: a stack of small bordered panels. Three of them are lists (focusable with Tab, clickable,
// Enter acts on the cursor row); the others are plain text with click handlers.

/** The sidebar. It scrolls (and shows a scrollbar) when the terminal is too short for all panels. */
fun Ui.sidebar(app: AppState, modifier: Modifier) {
    scroll(app.sidebarScroll, modifier) {
        sessionsPanel(app)
        workflowsPanel(app)
        historyPanel(app)
        portsPanel(app)
        jobsPanel(app)
        agentPanel(app)
    }
}

private const val HISTORY_ROWS = 5

/** A sidebar panel: bold title, muted hint (a count or a shortcut) at the right of the border. */
private fun Ui.panel(title: String, hint: String?, content: Ui.() -> Unit) {
    box(Line(title), titleRight = hint?.let { Line(it) }, content = content)
}

// List items are single lines. To put a part at the right end, `spread` pads to `info.width`: the cells
// left for the item after the list's pointer column and its scrollbar.

private fun Ui.sessionsPanel(app: AppState) {
    val sessions = app.data.sessions
    panel("Sessions", sessions.size.toString()) {
        // Moving the cursor switches the session shown in the middle column.
        list(app.sessions, sessions, Modifier.height(sessions.size).key(Keys.SESSIONS)) { s, info ->
            val name = Line(s.name, if (info.isSelected) theme.strong else theme.text)
            val kind = line {
                s.dot?.let { span(theme.glyphs.bullet + " ", theme.intent(it)) }
                span(s.kind, theme.muted)
            }
            spread(name, kind, info.width, theme.glyphs.ellipsis)
        }
    }
}

private fun Ui.workflowsPanel(app: AppState) {
    val data = app.data
    panel("Workflows", "F5") {
        list(
            app.workflows,
            data.workflows,
            Modifier.height(data.workflows.size).key(Keys.WORKFLOWS),
            onActivate = { data.runWorkflow(it) },
        ) { w, info ->
            val g = theme.glyphs
            val status = when (w.state) {
                RunState.Ok -> line { span(g.check + " ", theme.success); span(age(data.age(w)), theme.muted) }
                RunState.Failed -> line { span(g.cross + " ", theme.danger); span(age(data.age(w)), theme.muted) }
                RunState.Never -> Line("never", theme.muted)
                RunState.Running -> line {
                    // A dot that blinks with the simulation tick: a cheap "busy" indicator.
                    span(if (data.tick % 2 == 0L) g.bullet else g.bulletEmpty, theme.accent)
                    span(" running", theme.accent)
                }
            }
            spread(Line(w.name), status, info.width, g.ellipsis)
        }
    }
}

private fun Ui.historyPanel(app: AppState) {
    val data = app.data
    panel("History", "^R") {
        list(
            app.history,
            data.history,
            Modifier.height(HISTORY_ROWS).key(Keys.HISTORY),
            onActivate = { recall(app, it.command) },
        ) { h, info ->
            spread(Line(h.command), Line(age(data.clockSeconds - h.at), theme.muted), info.width, theme.glyphs.ellipsis)
        }
    }
}

/** Puts [command] into the prompt and focuses it. */
fun Ui.recall(app: AppState, command: String) {
    app.prompt.text = command
    app.completionDismissed = true
    requestFocus(Keys.PROMPT)
}

/** A plain (not focusable) sidebar row: [left], and [right] at the right end. A click runs [onClick]. */
private fun Ui.sideRow(left: Line, right: Line, onClick: (() -> Unit)? = null) {
    val modifier = Modifier.height(1)
    row(if (onClick != null) modifier.onClick(onClick) else modifier) {
        text(left, wrap = false)
        spacer()
        text(right, wrap = false)
    }
}

private fun Ui.portsPanel(app: AppState) {
    val data = app.data
    panel("Ports", null) {
        for ((i, p) in data.ports.withIndex()) {
            val up = data.isListening(p)
            val left = line { span("${p.port}  ", theme.info); span(p.name) }
            val dot = if (up) Line(theme.glyphs.bullet, theme.success) else Line(theme.glyphs.bulletEmpty, theme.muted)
            // A click opens the port in the Monitor's Ports tab.
            sideRow(left, dot) {
                app.monitorTab = MonitorTab.Ports
                app.ports.selected = i
                requestFocus(Keys.PORTS)
            }
        }
    }
}

private fun Ui.jobsPanel(app: AppState) {
    val data = app.data
    val g = theme.glyphs
    panel("Jobs", null) {
        val dev = if (data.devRunning) {
            line { span(g.bullet + " ", theme.accent); span(duration(data.devUptime), theme.muted) }
        } else {
            line { span(g.bulletEmpty + " ", theme.muted); span("stopped", theme.muted) }
        }
        val jobs = listOf(
            Triple("%1", "pnpm dev", dev),
            Triple("%2", "docker logs", line { span(g.bullet + " ", theme.accent); span(duration(data.dockerLogsUptime), theme.muted) }),
            Triple("%3", "tsc --watch", line { span(g.bulletEmpty + " ", theme.muted); span("idle", theme.muted) }),
        )
        for ((id, name, state) in jobs) {
            val left = line { span("$id ", theme.muted); span(name) }
            // The dev server job jumps to its live log.
            val onClick = if (id == "%1") ({ selectSession(app, 0); requestFocus(Keys.DEV_LOG) }) else null
            sideRow(left, state, onClick)
        }
    }
}

/** The agent panel: an accent border marks it as special. Its suggestions are clickable. */
private fun Ui.agentPanel(app: AppState) {
    val g = theme.glyphs
    box(
        Line("${g.diamond} Agent", theme.accentStrong),
        titleRight = Line("F7"),
        borderStyle = theme.accent,
    ) {
        text(line { span(g.bullet + " ", theme.success); span("ready", theme.strong) })
        text(line { span("Start a line with "); span("#", theme.accentStrong) })
        text("to ask in plain words.")
        text("")
        for (q in AGENT_PROMPTS) {
            text(line { span("# ", theme.accent); span(q, theme.muted) }, wrap = false, modifier = Modifier.onClick {
                recall(app, "# $q")
            })
        }
    }
}
