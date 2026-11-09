import tessera.core.Line
import tessera.ui.Intent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Placement
import tessera.ui.Ui
import tessera.widgets.confirmDialog
import tessera.widgets.divider
import tessera.widgets.keyHints
import tessera.widgets.list
import tessera.widgets.textField

// The command palette (Ctrl+P, F1, F3 or `?`) doubles as the help screen: every action with its shortcut.

/** An entry of the palette. */
class Command(val label: String, val shortcut: String = "", val action: () -> Unit)

private fun Ui.commands(app: AppState): List<Command> {
    val data = app.data
    return buildList {
        add(Command("Focus prompt", "i") { requestFocus(Keys.PROMPT) })
        add(Command("Focus sessions") { requestFocus(Keys.SESSIONS) })
        add(Command("Focus workflows", "F5") { requestFocus(Keys.WORKFLOWS) })
        add(Command("Search history", "^R") { requestFocus(Keys.HISTORY) })
        add(Command("Focus processes") { app.monitorTab = MonitorTab.System; requestFocus(Keys.PROCESSES) })
        for ((i, s) in data.sessions.withIndex()) add(Command("Switch to ${s.name}", "M-${i + 1}") { selectSession(app, i) })
        add(Command("New session", "M-t") { newSession(app) })
        if (data.devRunning) {
            add(Command("Stop dev server", "^C") { data.stopDevServer() })
        } else {
            add(Command("Restart dev server") { data.startDevServer() })
        }
        for (w in data.workflows) add(Command("Run workflow ${w.name}") { data.runWorkflow(w) })
        for (q in AGENT_PROMPTS) add(Command("Ask agent: $q", if (q == AGENT_PROMPTS[0]) "F7" else "") { askAgent(app, q) })
        for (tab in MonitorTab.entries) add(Command("Monitor: ${tab.name}") { app.monitorTab = tab })
        add(Command("Clear scrollback") { data.run(app.session, "clear") })
        add(Command("Next panel (narrow terminals)", "F2") { app.panelShift++ })
        add(Command("Quit", "F10") { quit() })
    }
}

/**
 * A modal overlay with a filter field and a list. Focus stays in the text field; Up/Down are bound on the
 * surrounding box to move the list's cursor, Enter runs the highlighted command.
 */
fun Ui.palette(app: AppState) {
    if (!app.paletteOpen) return
    val filter = app.paletteFilter
    val cursor = app.paletteCursor
    val query = filter.text.trim()
    val matches = commands(app).filter { query.isEmpty() || it.label.contains(query, ignoreCase = true) }
    val close = {
        app.paletteOpen = false
        filter.text = ""
        cursor.selected = 0
    }
    val runSelected = { cmd: Command? ->
        close()
        cmd?.action?.invoke()
    }
    val width = minOf(64, screen.width - 2)
    val listHeight = matches.size.coerceIn(1, (screen.height - 9).coerceIn(1, 14))
    overlay(Placement.Center, onDismiss = close) {
        box(Line("Commands", theme.strong), Modifier.width(width), titleRight = Line("${matches.size}")) {
            onKey("up") { cursor.selected = (cursor.selected - 1).coerceAtLeast(0) }
            onKey("down") { cursor.selected = (cursor.selected + 1).coerceAtMost(matches.size - 1) }
            textField(
                filter,
                placeholder = "Type to filter${theme.glyphs.ellipsis}",
                compact = true,
                onChange = { cursor.selected = 0 },
                onSubmit = { runSelected(matches.getOrNull(cursor.selected)) },
            )
            divider()
            list(cursor, matches, Modifier.height(listHeight), emptyText = "No matching command", onActivate = { runSelected(it) }) { c, info ->
                spread(Line(c.label), Line(c.shortcut, theme.muted), info.width, theme.glyphs.ellipsis)
            }
            divider()
            keyHints(
                hints = listOf(
                    KeyHint("${theme.glyphs.arrowUp}${theme.glyphs.arrowDown}", "select"),
                    KeyHint(theme.glyphs.enter, "run"),
                    KeyHint("Esc", "close"),
                    KeyHint("Tab", "focus list"),
                ),
            )
        }
    }
}

/** Confirmation before "killing" a process (`x` in the process table). Cancel is the default button. */
fun Ui.killDialog(app: AppState) {
    val target = app.killTarget ?: return
    confirmDialog(
        title = "Kill process ${target.pid}?",
        message = "${target.name} will receive SIGTERM. Unsaved work in it may be lost.",
        confirmLabel = "Kill",
        intent = Intent.Danger,
        onConfirm = {
            app.data.killProcess(target)
            app.killTarget = null
            app.flushNotices()
        },
        onDismiss = { app.killTarget = null },
        width = minOf(50, screen.width - 2),
    )
}
