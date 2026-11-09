import tessera.core.Line
import tessera.core.Span
import tessera.core.line
import tessera.ui.Alignment
import tessera.ui.Modifier
import tessera.ui.Ui
import tessera.widgets.Column
import tessera.widgets.ColumnWidth
import tessera.widgets.TreeItem
import tessera.widgets.list
import tessera.widgets.logView
import tessera.widgets.table
import tessera.widgets.tree

/**
 * Tab 2: list, table, tree and log view. They fill the space they get, scroll by themselves and only draw
 * the visible rows; their cursor and scroll position live in a hoisted state object.
 */
fun Ui.collectionsTab(s: GalleryState) {
    panels {
        section { serviceList(s) }
        section(weight = 2) { processTable(s) }
    }
    panels {
        section { fileTree(s) }
        section(weight = 2) { serverLog(s) }
    }
}

private const val TOP_HEIGHT = 14
private const val BOTTOM_HEIGHT = 15

private fun Ui.serviceList(s: GalleryState) {
    val checked = s.services.checked.size
    box("List", modifier = grow(Modifier.height(TOP_HEIGHT)), titleRight = "$checked of ${SERVICES.size} watched") {
        // multiSelect: Space checks items; the state remembers which ones.
        list(
            s.services,
            SERVICES,
            multiSelect = true,
            onActivate = { s.record("Opened ${it.name}") },
        ) { service, _ ->
            line {
                span(theme.glyphs.bullet, theme.intent(service.health))
                span(" ${service.name.padEnd(17)}")
                span(service.port, theme.muted)
            }
        }
    }
}

private fun Ui.processTable(s: GalleryState) {
    val state = s.processes
    // The table only shows the sort arrow; the caller sorts the rows.
    val sorted = PROCESSES.sortedWith(processOrder(state.sortColumn ?: 0)).let { if (state.ascending) it else it.reversed() }
    box("Table", modifier = grow(Modifier.height(TOP_HEIGHT)), titleRight = "click a header or press s to sort") {
        table(
            state,
            columns = listOf(
                Column("PID", ColumnWidth.Fixed(5), Alignment.End),
                Column("Command", ColumnWidth.Fill()),
                Column("CPU %", ColumnWidth.Fixed(7), Alignment.End),
                Column("Mem", ColumnWidth.Fixed(6), Alignment.End),
                Column("User", ColumnWidth.Fixed(8)),
            ),
            rows = sorted.map { p ->
                listOf(
                    Line(p.pid.toString(), theme.muted),
                    Line(p.command),
                    Line(p.cpu.toString(), if (p.cpu >= 20) theme.warning else theme.text),
                    Line(formatMem(p.memMb)),
                    Line(p.user, theme.muted),
                )
            },
            onSort = { _, _ -> /* rows are re-sorted on the next frame */ },
            onActivate = { row -> s.record("Selected PID ${sorted[row].pid} (${sorted[row].command})") },
        )
    }
}

private fun processOrder(column: Int): Comparator<Process> = when (column) {
    0 -> compareBy { it.pid }
    1 -> compareBy { it.command.lowercase() }
    2 -> compareBy { it.cpu }
    3 -> compareBy { it.memMb }
    else -> compareBy({ it.user }, { it.pid })
}

private fun Ui.fileTree(s: GalleryState) {
    box("Tree", modifier = grow(Modifier.height(BOTTOM_HEIGHT)), footer = s.files.selectedId ?: "") {
        tree(s.files, projectFiles(), onActivate = { s.record("Opened ${it.id}") })
    }
}

/** Folders in the accent color, files plain. Tree labels are styled [Line]s. */
private fun Ui.projectFiles(): List<TreeItem> {
    fun dir(name: String, id: String, vararg children: TreeItem) =
        TreeItem(Line(listOf(Span("$name/", theme.accent))), id, children.toList())
    fun file(path: String) = TreeItem(path.substringAfterLast('/'), path)
    return listOf(
        dir(
            "tessera", "root",
            dir("tessera-core", "core", file("core/src/Buffer.kt"), file("core/src/Glyphs.kt")),
            dir("tessera-ui", "ui", file("ui/src/Layout.kt"), file("ui/src/Theme.kt"), file("ui/src/Ui.kt")),
            dir(
                "tessera-widgets", "widgets",
                dir("src", "widgets/src", file("widgets/src/Table.kt"), file("widgets/src/Tabs.kt"), file("widgets/src/Tree.kt")),
                file("widgets/build.gradle.kts"),
            ),
            dir("examples", "examples", file("examples/gallery"), file("examples/hello")),
            file("settings.gradle.kts"),
            file("README.md"),
        ),
    )
}

private fun Ui.serverLog(s: GalleryState) {
    val log = s.log
    // The log follows new lines while it is scrolled to the bottom; scroll up to pause it.
    val right = if (log.following) "live" else "${log.unseen} new below"
    box("Log view", modifier = grow(Modifier.height(BOTTOM_HEIGHT)), titleRight = right) {
        logView(log)
    }
}
