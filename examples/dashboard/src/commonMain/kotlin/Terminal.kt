import tessera.core.Line
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.line
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Placement
import tessera.ui.Ui
import tessera.widgets.KeyHintsNode
import tessera.widgets.logView
import tessera.widgets.textField

// The middle column: the active session's scrollback (one bordered block per command), the context chips and
// the prompt with its completion popup.

fun Ui.terminal(app: AppState, modifier: Modifier) {
    val session = app.session
    column(modifier) {
        row(Modifier.height(1)) {
            text(line {
                span(session.parentDir)
                span(session.dirName, theme.strong)
                span(" ${theme.glyphs.dot} ${session.kind}", theme.muted)
            }, wrap = false)
            spacer()
            val n = session.blocks.size
            text(" $n block${if (n == 1) "" else "s"}", theme.muted, wrap = false)
        }
        // A scroll area that sticks to the bottom, like a terminal: new blocks push old ones up.
        scroll(app.scrollOf(session), Modifier.fillHeight().padding(top = 1, right = 0, bottom = 0, left = 0), gap = 1) {
            for (b in session.blocks) {
                if (b.isDevServer) devServerBlock(app) else commandBlock(b)
            }
            if (session.blocks.isEmpty()) text("New session. Type a command below.", theme.muted)
        }
        contextChips(app)
        prompt(app)
    }
}

/** A finished command: status icon and command in the title, timing at the right, output inside. */
private fun Ui.commandBlock(b: Block) {
    val g = theme.glyphs
    val title = line {
        when {
            b.command.startsWith("#") -> span("${g.diamond} ", theme.accentStrong)
            b.status == BlockStatus.Failed -> span("${g.cross} ", theme.danger + theme.strong)
            else -> span("${g.check} ", theme.success + theme.strong)
        }
        span(b.command, theme.strong)
    }
    box(title, titleRight = b.meta(theme), highlightFocus = false) {
        text(b.body(theme), wrap = false)
    }
}

/**
 * The running dev server: a live [logView] fed by the simulation. The accent border marks a running
 * command; focusing the log (Tab or a click) brightens it.
 */
private fun Ui.devServerBlock(app: AppState) {
    val data = app.data
    val g = theme.glyphs
    val focused = isFocused(Keys.DEV_LOG)
    val running = data.devRunning
    val title = line {
        if (running) span("${g.bullet} ", theme.accentStrong) else span("${g.bulletEmpty} ", theme.muted)
        span("pnpm dev", theme.strong)
        span(if (running) "  running" else "  stopped", if (running) theme.accentStrong else theme.muted)
    }
    val footer = line {
        if (running) {
            span("^C", theme.strong); span(" stop   ")
        } else {
            span("pnpm dev", theme.strong); span(" or "); span("r", theme.strong); span(" restart   ")
        }
        span("F7", theme.strong); span(" explain 404")
    }
    val border = when {
        focused -> theme.accentStrong
        running -> theme.accent
        else -> theme.border
    }
    box(
        title,
        titleRight = Line(duration(data.devUptime), if (running) theme.accent else theme.muted),
        footer = footer,
        borderStyle = border,
    ) {
        // While the log has focus, `r` restarts a stopped server (the prompt would take the key).
        if (!running) onKey("r", "restart") { data.startDevServer() }
        text(line {
            span("VITE", theme.accentStrong)
            span(" v6.0.3", theme.strong)
            span("  ready in ")
            span("312 ms", theme.strong)
        }, wrap = false)
        text(line {
            span(g.arrowRight, theme.success)
            span("  Local:   ", theme.strong)
            span("http://localhost:5173/", theme.info + Style.Underline)
        }, wrap = false)
        logView(data.devLog, Modifier.height(4).key(Keys.DEV_LOG), wrap = false)
    }
}

/** One row of facts about the shell: directory, git branch and toolchain (in a checkout) and the last exit code. */
private fun Ui.contextChips(app: AppState) {
    val g = theme.glyphs
    val session = app.session
    val git = session.git
    val last = app.data.lastRun
    // The key lets the completion popup anchor itself to this row.
    row(Modifier.height(1).key(CHIPS).padding(horizontal = 1), gap = 2) {
        text(session.dirName, wrap = false)
        if (git != null) {
            text(line {
                span(git.branch, theme.accent)
                if (git.ahead > 0) span(" ${g.arrowUp}${git.ahead}", theme.success)
                if (git.dirty > 0) span(" ${g.bullet}${git.dirty}", theme.warning)
            }, wrap = false)
            text("node 22.11", theme.muted, wrap = false)
            text("pnpm 9.14", theme.muted, wrap = false)
        }
        spacer()
        text(line {
            span("exit ", theme.muted)
            span(last.exitCode.toString(), (if (last.exitCode == 0) theme.success else theme.danger) + theme.strong)
            span(" ${g.dot} ${last.duration}", theme.muted)
        }, wrap = false)
    }
}

// ---- prompt -----------------------------------------------------------------------------------------------

/** Completions for the prompt text: same first two words, exact prefix matches first. */
private fun completionsFor(text: String): List<Suggestion> {
    val words = text.trimStart().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val key = words.take(2).joinToString(" ")
    return SUGGESTIONS.filter { it.text.startsWith(key) && it.text != text }
        .sortedByDescending { it.text.startsWith(text) }
}

/**
 * The prompt: a compact [textField] in a bordered box. Under the text field a custom-drawn "ghost" shows
 * the rest of the highlighted completion; the field draws its own text over it.
 */
private fun Ui.prompt(app: AppState) {
    val state = app.prompt
    val candidates = completionsFor(state.text)
    // Completions are offered until Esc or a pick dismisses them; the popup shows while the prompt has focus.
    val offering = !app.completionDismissed && candidates.isNotEmpty()
    val popupOpen = offering && isFocused(Keys.PROMPT)
    if (app.completion >= candidates.size) app.completion = 0
    val chosen = candidates.getOrNull(app.completion)
    val ghost = if (popupOpen && chosen != null && chosen.text.startsWith(state.text)) chosen.text.removePrefix(state.text) else ""

    box(modifier = Modifier.height(3)) {
        // These bindings apply while focus is in the prompt; the text field gets keys first and passes on
        // the ones it does not use (Up, Down, Tab, Esc).
        if (offering) {
            onKey("up") { app.completion = (app.completion - 1).mod(candidates.size) }
            onKey("down") { app.completion = (app.completion + 1).mod(candidates.size) }
            onKey("tab", "accept") { accept(app, candidates[app.completion].text) }
            onKey("esc", "dismiss") { app.completionDismissed = true }
        } else {
            onKey("up", "history") { recallHistory(app, +1) }
            onKey("down") { recallHistory(app, -1) }
            onKey("esc", "normal mode") { requestFocus(app.lastPanel) }
        }
        row {
            stack(Modifier.fillWidth()) {
                val prefix = theme.glyphs.prompt.displayWidth() + 1
                draw(modifier = Modifier.fillWidth()) { canvas, _ ->
                    val x = prefix + state.text.displayWidth()
                    if (ghost.isNotEmpty() && x + ghost.displayWidth() < canvas.width) canvas.text(x, 0, ghost, theme.muted)
                }
                textField(
                    state,
                    placeholder = "Type a command, or # to ask the agent",
                    compact = true,
                    modifier = Modifier.key(Keys.PROMPT),
                    onChange = {
                        app.completionDismissed = false
                        app.completion = 0
                        app.historyRecall = -1
                    },
                    onSubmit = { submit(app, it) },
                )
            }
            val g = theme.glyphs
            text(line {
                if (popupOpen) {
                    span("Tab", theme.strong); span(" accept  ", theme.muted)
                }
                span(g.enter, theme.strong); span(" run", theme.muted)
            }, wrap = false)
        }
    }
    if (popupOpen) completionPopup(app, candidates)
}

private fun Ui.accept(app: AppState, text: String) {
    app.prompt.text = text
    app.completionDismissed = true
}

private fun Ui.submit(app: AppState, text: String) {
    if (text.isBlank()) return
    app.data.run(app.session, text)
    app.prompt.text = ""
    app.historyRecall = -1
    app.scrollOf(app.session).scrollToBottom()
}

/** Up/Down walk through the history, newest first, as in a shell. */
private fun recallHistory(app: AppState, delta: Int) {
    val history = app.data.history
    if (history.isEmpty()) return
    val i = (app.historyRecall + delta).coerceIn(-1, history.size - 1)
    app.historyRecall = i
    app.prompt.text = if (i < 0) "" else history[i].command
    app.completionDismissed = true
}

private const val CHIPS = "chips"

/**
 * The completion list: a non-modal overlay anchored to the context chips (it flips above them when there
 * is no room below), so it floats over the scrollback while focus stays in the prompt. A click on a row
 * accepts it; a click elsewhere dismisses it. Its key hints sit in the bottom border.
 */
private fun Ui.completionPopup(app: AppState, candidates: List<Suggestion>) {
    val g = theme.glyphs
    val width = minOf(72, screen.width - 4)
    val hints = listOf(
        KeyHint("${g.arrowUp}${g.arrowDown}", "select"),
        KeyHint("Tab", "accept"),
        KeyHint("Esc", "dismiss"),
        KeyHint("^R", "history"),
    )
    overlay(Placement.Anchored(CHIPS, offsetX = 2), modal = false, onDismiss = { app.completionDismissed = true }) {
        box(
            Line("complete", theme.strong),
            Modifier.width(width),
            titleRight = Line("${app.completion + 1}/${candidates.size}"),
            // The footer is drawn within the border, which leaves width - 7 cells for it.
            footer = KeyHintsNode.hintsLine(hints, theme, width - 7),
            borderStyle = theme.text,
        ) {
            for ((i, c) in candidates.withIndex()) {
                val selected = i == app.completion
                row(Modifier.onClick { accept(app, c.text) }) {
                    text(line {
                        val markStyle = if (selected) theme.accentStrong else theme.muted
                        span(if (c.fromAgent) "${g.diamond} " else "${g.prompt} ", if (c.fromAgent) theme.accentStrong else markStyle)
                        span(c.text, if (selected) theme.strong else theme.text)
                    }, wrap = false)
                    spacer()
                    val source = if (c.fromAgent) "ai ${g.dot} ${c.source}" else c.source
                    text(" $source", if (c.fromAgent) theme.accent else theme.muted, wrap = false)
                }
            }
        }
    }
}
