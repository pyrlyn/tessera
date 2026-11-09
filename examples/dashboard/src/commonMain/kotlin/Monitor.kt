import kotlin.math.roundToInt
import tessera.core.Line
import tessera.core.Span
import tessera.core.Style
import tessera.core.line
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Alignment
import tessera.ui.BoxNode
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext
import tessera.widgets.Column
import tessera.widgets.ColumnWidth
import tessera.widgets.ProgressStyle
import tessera.widgets.gauge
import tessera.widgets.logView
import tessera.widgets.progressBar
import tessera.widgets.sparkline
import tessera.widgets.table

// The right column: a system monitor with three tabs (System, Ports, Logs) whose titles sit in the top
// border of the box, as in the design.

/** The Monitor's tabs, in the order they appear in its border. */
enum class MonitorTab { System, Ports, Logs }

private const val TAB_GAP = 2

/**
 * A custom widget: a [BoxNode] whose right title is a row of tab names that react to clicks. Subclassing a
 * node and overriding [onMouse] is all it takes; the box draws itself as usual.
 */
class TabbedBoxNode(
    title: Line,
    private val tabs: List<String>,
    selected: Int,
    theme: Theme,
    private val onSelect: (Int) -> Unit,
) : BoxNode(title = title, titleRight = tabsLine(tabs, selected, theme), border = theme.borderStyle) {
    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (event.action != MouseAction.Press || event.button != MouseButton.Left || event.y != bounds.y) return false
        // BoxNode draws the right title so that it ends three cells before the right edge.
        var x = bounds.right - 3 - (titleRight?.width ?: 0)
        for ((i, name) in tabs.withIndex()) {
            if (event.x in x until x + name.length) {
                onSelect(i)
                return true
            }
            x += name.length + TAB_GAP
        }
        return false
    }

    private companion object {
        fun tabsLine(tabs: List<String>, selected: Int, theme: Theme): Line = Line(
            tabs.flatMapIndexed { i, name ->
                val style = if (i == selected) theme.strong + Style.Underline else theme.muted
                if (i == 0) listOf(Span(name, style)) else listOf(Span(" ".repeat(TAB_GAP)), Span(name, style))
            },
        )
    }
}

fun Ui.monitor(app: AppState, modifier: Modifier) {
    val tabs = MonitorTab.entries
    val select = { i: Int -> app.monitorTab = tabs[i.mod(tabs.size)] }
    val current = app.monitorTab.ordinal
    // `add` puts any node into the tree; its block builds the children, as for the built-in containers.
    add(TabbedBoxNode(Line("Monitor"), tabs.map { it.name }, current, theme, select), modifier) {
        // `[` and `]` switch tabs while focus is inside the monitor.
        onKey("[") { select(current - 1) }
        onKey("]", "next tab") { select(current + 1) }
        when (app.monitorTab) {
            MonitorTab.System -> systemTab(app)
            MonitorTab.Ports -> portsTab(app)
            MonitorTab.Logs -> logView(app.data.opsLog, Modifier.key(Keys.OPS_LOG))
        }
    }
}

// ---- System tab ---------------------------------------------------------------------------------------------

private fun Ui.systemTab(app: AppState) {
    val data = app.data
    // A scroll area keeps everything reachable (wheel, PgUp/PgDn) on short terminals.
    scroll(app.monitorScroll) {
        cpuSection(data)
        blank()
        coresSection(data)
        blank()
        memorySection(data)
        blank()
        processesSection(app)
        networkSection(data)
        blank()
        heading("DISK", line { span("${data.diskUsed}", theme.strong); span(" / ${data.diskTotal} GB", theme.muted) })
        progressBar(data.diskUsed / data.diskTotal.toDouble(), showPercent = false, intent = Intent.Info, style = ProgressStyle.Thin)
        blank()
        heading("LOAD", Line(data.load.joinToString("  ") { fixed2(it) }))
        val m = data.uptimeMinutes
        heading("UPTIME", Line("${m / 1440}d ${m / 60 % 24}h ${m % 60}m"))
    }
}

private fun Ui.blank() {
    text("")
}

/** A section heading: muted bold label on the left, a value on the right. */
private fun Ui.heading(label: String, right: Line) {
    row(Modifier.height(1)) {
        text(label, theme.muted + theme.strong, wrap = false)
        spacer()
        text(right, wrap = false)
    }
}

/** CPU history as a 4-row column chart drawn by hand on a canvas: one bar every other cell, 32 levels. */
private fun Ui.cpuSection(data: Dashboard) {
    heading("CPU", line { span("${data.cpuHistory.last().roundToInt()}%", theme.strong); span(" ${theme.glyphs.dot} 8 cores", theme.muted) })
    val levels = theme.glyphs.verticalEighths
    val rows = 4
    draw(height = rows, modifier = Modifier.fillWidth()) { canvas, _ ->
        val shown = data.cpuHistory.takeLast(canvas.width / 2)
        for ((i, v) in shown.withIndex()) {
            val eighths = (v / 100 * rows * 8).roundToInt()
            for (k in 0 until rows) {
                val fill = (eighths - 8 * k).coerceIn(0, 8)
                // The upper half of the chart is drawn bold, so peaks stand out.
                if (fill > 0) canvas.put(1 + i * 2, rows - 1 - k, levels[fill], if (k >= rows / 2) theme.accent + theme.strong else theme.accent)
            }
        }
    }
    row(Modifier.height(1)) {
        text("60s", theme.muted)
        spacer()
        text("now", theme.muted)
    }
}

/** Per-core meters, two per row; a hot core turns yellow. */
private fun Ui.coresSection(data: Dashboard) {
    data.cores.chunked(2).forEachIndexed { r, pair ->
        row(Modifier.height(1), gap = 2) {
            pair.forEachIndexed { j, v ->
                gauge(
                    v.toDouble(),
                    label = "c${r * 2 + j}",
                    labelWidth = 2,
                    valueWidth = 3,
                    intent = if (v >= 80) Intent.Warning else Intent.Accent,
                    modifier = Modifier.fillWidth(),
                )
            }
        }
    }
}

/** Memory as one stacked bar (used, cache, swap) with a legend: a small custom drawing. */
private fun Ui.memorySection(data: Dashboard) {
    val g = theme.glyphs
    heading("MEMORY", line { span("${data.memoryUsed}", theme.strong); span(" / ${data.memoryTotal.roundToInt()} GB", theme.muted) })
    val parts = listOf(data.memoryUsed to theme.accent, data.memoryCache to theme.info, data.memorySwap to theme.danger)
    draw(modifier = Modifier.fillWidth()) { canvas, _ ->
        var x = 0
        for ((gb, style) in parts) {
            val cells = (gb / data.memoryTotal * canvas.width).roundToInt()
            canvas.hline(x, 0, cells, g.barFull, style)
            x += cells
        }
        canvas.hline(x, 0, canvas.width - x, g.barEmpty, theme.border)
    }
    text(line {
        span("${g.bullet} ", theme.accent); span("used ${data.memoryUsed}G  ")
        span("${g.bullet} ", theme.info); span("cache ${data.memoryCache}G  ")
        span("${g.bullet} ", theme.danger); span("swap ${data.memorySwap}G")
    }, wrap = false)
}

private val PROCESS_COLUMNS = listOf(
    Column("PID", ColumnWidth.Fixed(6)),
    Column("NAME", ColumnWidth.Fill()),
    Column("CPU", ColumnWidth.Fixed(6), Alignment.End),
    Column("MEM", ColumnWidth.Fixed(5), Alignment.End),
)

/**
 * The process table. Sorting is up to the caller: the rows are sorted here by the table state's column and
 * direction (click a header or press `s`). The cursor follows its process when live values reorder rows.
 * `x` asks to kill the process under the cursor.
 */
private fun Ui.processesSection(app: AppState) {
    val data = app.data
    val state = app.processes
    val col = state.sortColumn ?: 2
    heading("PROCESSES", line {
        span("sort: ", theme.muted)
        span("${PROCESS_COLUMNS[col].title.lowercase()} ${if (state.ascending) theme.glyphs.triangleUp else theme.glyphs.triangleDown}")
    })
    val byColumn: Comparator<Process> = when (col) {
        0 -> compareBy { it.pid }
        1 -> compareBy { it.name }
        2 -> compareBy { it.cpu(data.tick) }
        else -> compareBy { megabytes(it.memory) }
    }
    val sorted = data.processes.sortedWith(if (state.ascending) byColumn else byColumn.reversed())
    app.lastProcessOrder.getOrNull(state.selected)?.let { pid ->
        val i = sorted.indexOfFirst { it.pid == pid }
        if (i >= 0 && i != state.selected) state.selected = i
    }
    app.lastProcessOrder = sorted.map { it.pid }

    val rows = sorted.map { p ->
        listOf(
            Line(p.pid.toString(), theme.muted),
            Line(p.name),
            Line("${p.cpu(data.tick)}%"),
            Line(p.memory, theme.muted),
        )
    }
    column(Modifier.height(2 + rows.size.coerceAtLeast(1))) {
        // A binding with a description shows up in the key hints while the table has focus.
        onKey("x", "kill") { sorted.getOrNull(state.selected)?.let { app.killTarget = it } }
        table(
            state,
            PROCESS_COLUMNS,
            rows,
            Modifier.key(Keys.PROCESSES),
            onSort = { _, _ -> /* rows are re-sorted from the state on the next frame */ },
        )
    }
}

private fun megabytes(text: String): Double {
    val n = text.dropLast(1).toDoubleOrNull() ?: 0.0
    return if (text.endsWith("G")) n * 1024 else n
}

private fun Ui.networkSection(data: Dashboard) {
    val g = theme.glyphs
    heading("NETWORK", Line("en0", theme.muted))
    for ((arrow, values, intent) in listOf(Triple(g.arrowDown, data.netDown, Intent.Success), Triple(g.arrowUp, data.netUp, Intent.Info))) {
        row(Modifier.height(1)) {
            text("$arrow ", theme.intent(intent), wrap = false)
            text(rate(values.last()).padEnd(10), wrap = false)
            sparkline(values, min = 0.0, intent = intent)
        }
    }
}

private fun fixed2(v: Double): String {
    val s = round2(v).toString()
    val dot = s.indexOf('.')
    return if (dot < 0) "$s.00" else s.padEnd(dot + 3, '0')
}

// ---- Ports tab ----------------------------------------------------------------------------------------------

private fun Ui.portsTab(app: AppState) {
    val data = app.data
    val rows = data.ports.map { p ->
        val up = data.isListening(p)
        listOf(
            Line(p.port.toString(), theme.info),
            Line(p.name),
            Line(if (up) p.pid?.toString() ?: "" else "", theme.muted),
            if (up) Line("LISTEN", theme.success) else Line("closed", theme.muted),
        )
    }
    table(
        app.ports,
        listOf(
            Column("PORT", ColumnWidth.Fixed(5)),
            Column("SERVICE", ColumnWidth.Fill()),
            Column("PID", ColumnWidth.Fixed(5), Alignment.End),
            Column("STATE", ColumnWidth.Fixed(6)),
        ),
        rows,
        Modifier.key(Keys.PORTS),
    )
}
