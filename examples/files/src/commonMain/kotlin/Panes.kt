import tessera.core.Insets
import tessera.core.Line
import tessera.core.Span
import tessera.core.displayWidth
import tessera.ui.Alignment
import tessera.ui.Modifier
import tessera.ui.Ui
import tessera.widgets.Column
import tessera.widgets.ColumnWidth
import tessera.widgets.TreeItem
import tessera.widgets.statusBar
import tessera.widgets.table
import tessera.widgets.textField
import tessera.widgets.tree

/** Builds the tree items for [dir] and the folders below it (files are listed in the table instead). */
fun folderItem(app: FilesApp, dir: Entry): TreeItem = TreeItem(
    label = Line(dir.name),
    id = dir.id.toString(),
    children = dir.children.filter { it.isDir && (app.showHidden || !it.isHidden) }.sortedBy { it.name.lowercase() }
        .map { folderItem(app, it) },
)

/** The row under the menu bar: the current path (each segment is clickable) and the filter field. */
fun Ui.toolbar(app: FilesApp) {
    val filterWidth = if (screen.width >= 100) 34 else 26
    row(Modifier.padding(horizontal = 1), gap = 2) {
        breadcrumb(app, maxWidth = screen.width - filterWidth - 4)
        // '/' focuses the field (bound in Main.kt); Enter goes back to the table.
        textField(
            app.filter,
            placeholder = "type to filter",
            label = "Filter",
            compact = true,
            modifier = Modifier.width(filterWidth).key(FILTER_KEY),
            onChange = { app.table.selected = 0 },
            onSubmit = { requestFocus(FILES_KEY) },
        )
    }
}

/** `~/projects/orbit/src/main`: clicking a segment opens that folder. Long paths lose their start. */
private fun Ui.breadcrumb(app: FilesApp, maxWidth: Int) {
    val dirs = app.currentDir.ancestors + app.currentDir
    var shown = dirs
    val prefix = "~/projects/"
    fun width(list: List<Entry>) = prefix.length + list.sumOf { it.name.displayWidth() + 1 }
    while (shown.size > 1 && width(shown) > maxWidth) shown = shown.drop(1)
    row(Modifier.fillWidth()) {
        text(if (shown.size == dirs.size) prefix else theme.glyphs.ellipsis + "/", theme.muted)
        for ((i, dir) in shown.withIndex()) {
            val last = i == shown.lastIndex
            // Any node can be made clickable with Modifier.onClick.
            text(dir.name, if (last) theme.accentStrong else theme.text, Modifier.onClick { app.goTo(dir) })
            if (!last) text("/", theme.muted)
        }
    }
}

/** Left pane: the folder tree. Selecting a folder shows its files in the table. */
fun Ui.folderPane(app: FilesApp, width: Int) {
    box("Folders", Modifier.width(width), padding = Insets.Zero) {
        tree(
            app.tree,
            listOf(folderItem(app, app.fs.root)),
            modifier = Modifier.key(TREE_KEY),
            // Enter on a branch folds it; on a folder without subfolders it moves on to its files.
            onActivate = { requestFocus(FILES_KEY) },
        )
    }
}

/**
 * Center pane: the files of the current folder, sortable by clicking a column header. The columns adapt
 * to the [width] the pane gets: short dates when narrow, an extra Kind column when wide.
 */
fun Ui.filePane(app: FilesApp, width: Int) {
    val t = theme
    val compact = width < 50
    val showKind = width >= 90
    val columns = buildList {
        add(Column("Name", ColumnWidth.Fill()))
        add(Column("Size", ColumnWidth.Fixed(9), align = Alignment.End))
        add(Column("Modified", ColumnWidth.Fixed(if (compact) 13 else 16)))
        if (showKind) add(Column("Kind", ColumnWidth.Fixed(14)))
    }
    val rows = app.entries.map { e ->
        listOfNotNull(
            e.label(t),
            if (e.isDir) Line(items(e.children.size), t.muted) else Line(formatSize(e.size)),
            Line(formatDate(e.modified).let { if (compact) it.replace("Yesterday", "Yest.") else it }, t.muted),
            if (showKind) Line(e.kind.label, t.muted) else null,
        )
    }
    val title = if (app.filter.isEmpty) app.currentDir.name else "${app.currentDir.name} ${t.glyphs.dot} filtered"
    box(title, Modifier.fillWidth(), titleRight = items(app.entries.size), padding = Insets.Zero) {
        table(
            app.table,
            columns,
            rows,
            modifier = Modifier.key(FILES_KEY),
            emptyText = if (app.filter.isEmpty) "Empty folder" else "Nothing matches \"${app.filter.text}\"",
            // The table only tracks the sort column and direction in app.table; FilesApp.refresh() orders
            // the rows by it on the next frame. Passing onSort is what makes the headers clickable.
            onSort = { _, _ -> },
            onActivate = { row -> app.entries.getOrNull(row)?.let { app.open(it) } },
        )
    }
}

/** The bottom bar: what is selected on the left, folder totals on the right. */
fun Ui.statusLine(app: FilesApp) {
    val t = theme
    val dot = " ${t.glyphs.dot} "
    val e = app.target
    val left = if (e == null) {
        Line("No selection")
    } else {
        val size = if (e.isDir) items(e.fileCount, "file") + ", " + formatSize(e.size) else formatSize(e.size)
        Line(listOf(Span(e.name, t.strong), Span(dot + e.kind.label + dot + size + dot + formatDate(e.modified))))
    }
    val dir = app.currentDir
    val hidden = dir.children.count { it.isHidden && !app.showHidden }
    val right = buildString {
        if (app.entries.isNotEmpty() && app.lastPane == Pane.Files) {
            append("item ${app.table.selected + 1} of ${app.entries.size}$dot")
        }
        append("folder ${formatSize(dir.size)}")
        if (hidden > 0) append("$dot$hidden hidden")
    }
    statusBar(left, Line(right))
}
