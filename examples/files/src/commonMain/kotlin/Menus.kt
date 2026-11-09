import tessera.core.displayWidth
import tessera.ui.Ui
import tessera.widgets.MenuItem

// The menu bar's contents. A MenuItem's shortcut is only a label: the keys themselves are bound with
// onKey in Main.kt, so they also work without opening a menu.

fun Ui.fileMenus(app: FilesApp): List<Pair<String, List<MenuItem>>> {
    val g = theme.glyphs
    // A check mark in front of options that are on; blanks of the same width keep labels aligned.
    fun option(label: String, on: Boolean) = (if (on) g.check else " ".repeat(g.check.displayWidth())) + " " + label
    val sortArrow = if (app.table.ascending) g.triangleUp else g.triangleDown
    // "…" marks items that open a dialog; the glyph set has an ASCII fallback for it.
    val more = g.ellipsis
    fun sortItem(label: String, column: Int, shortcut: String) = MenuItem(
        option(label, app.table.sortColumn == column) + if (app.table.sortColumn == column) " $sortArrow" else "",
        shortcut,
    ) { app.sortBy(column) }

    val target = app.target
    val editable = target != null && target.parent != null
    return listOf(
        "File" to listOf(
            MenuItem("Open", "Enter", enabled = target != null) { target?.let { app.open(it) } },
            MenuItem("New Folder$more", "Ctrl+N") { app.startNewFolder() },
            MenuItem("Duplicate", "Ctrl+D", enabled = editable) { app.duplicate() },
            MenuItem.separator(),
            MenuItem("Go to Parent", "Bksp", enabled = app.currentDir.parent != null) { app.goUp() },
            MenuItem.separator(),
            MenuItem("Quit", "q") { quit() },
        ),
        "Edit" to listOf(
            MenuItem("Rename$more", "F2", enabled = editable) { app.startRename() },
            MenuItem("Delete$more", "Del", enabled = editable) { app.startDelete() },
            MenuItem("Copy Path", "y", enabled = target != null) { app.copyPath() },
            MenuItem.separator(),
            MenuItem("Find$more", "/") { requestFocus(FILTER_KEY) },
            MenuItem("Clear Filter", "Esc", enabled = !app.filter.isEmpty) { app.filter.clear() },
        ),
        "View" to listOf(
            MenuItem(option("Hidden Files", app.showHidden), ".") { app.toggleHidden() },
            MenuItem(option("Preview Pane", app.showPreview), "p") { app.showPreview = !app.showPreview },
            MenuItem.separator(),
            sortItem("Sort by Name", COL_NAME, "1"),
            sortItem("Sort by Size", COL_SIZE, "2"),
            sortItem("Sort by Modified", COL_MODIFIED, "3"),
            sortItem("Sort by Kind", COL_KIND, "4"),
            MenuItem.separator(),
            MenuItem("Expand All Folders") { app.tree.expandAll(listOf(folderItem(app, app.fs.root))) },
            MenuItem("Collapse All Folders") { app.tree.collapseAll() },
        ),
        "Help" to listOf(
            MenuItem("Keyboard Shortcuts", "?") { app.info = InfoDialog.Shortcuts },
            MenuItem("About Files") { app.info = InfoDialog.About },
        ),
    )
}
