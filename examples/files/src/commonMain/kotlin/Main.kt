import tessera.terminal.MouseMode
import tessera.ui.AppConfig
import tessera.ui.Modifier
import tessera.ui.Ui
import tessera.ui.runApp
import tessera.widgets.keyHints
import tessera.widgets.menuBar
import tessera.widgets.toasts

/**
 * A file manager: a folder tree, a sortable file table and a preview, over an in-memory project.
 *
 * Try it headless: `files.kexe --snapshot=files.svg --size=120x36 --key=down,down`
 */
fun main(args: Array<String>) = runApp(args, AppConfig(title = "Files", mouse = MouseMode.Motion)) {
    // State that outlives a frame is created once with remember.
    val app = remember { FilesApp(mockProject()) }
    // Runs only on the first frame: start with the file table focused instead of the first focusable node.
    remember { requestFocus(FILES_KEY) }
    // Live data: the mock dev server writes a request to logs/server.log every two seconds.
    every(2000) { app.fs.appendLog() }

    if (isFocused(TREE_KEY)) app.lastPane = Pane.Folders
    if (isFocused(FILES_KEY)) app.lastPane = Pane.Files
    app.refresh()

    // Pane widths follow the screen (`screen` is the terminal size, known while building).
    val treeWidth = (screen.width / 5).coerceIn(20, 28)
    val previewWidth = (screen.width * 36 / 100).coerceIn(30, 72)
    // The preview only appears when the table keeps enough room; narrow terminals give it all to the table.
    val showPreview = app.showPreview && screen.width - treeWidth - previewWidth >= MIN_TABLE_WIDTH
    val tableWidth = screen.width - treeWidth - if (showPreview) previewWidth else 0
    column(Modifier.fillHeight()) {
        // Kept out of the Tab order; F10, Alt+letter and the mouse open it.
        menuBar(fileMenus(app), Modifier.focusable(false))
        toolbar(app)
        row(Modifier.fillHeight()) {
            folderPane(app, treeWidth)
            filePane(app, tableWidth)
            if (showPreview) previewPane(app, previewWidth)
        }
        statusLine(app)
        keyHints(Modifier.padding(horizontal = 1))
    }
    dialogs(app)
    toasts(app.toasts, margin = 3)
    bindKeys(app)
}

/**
 * App-wide keys. Bindings made at the top level work wherever focus is (except in modal dialogs); a
 * focused widget sees the key first, so typing "q" in the filter field types a "q". Bindings with a
 * description show up in the key-hint bar.
 */
private fun Ui.bindKeys(app: FilesApp) {
    onKey("/", "filter") { requestFocus(FILTER_KEY) }
    onKey("f2", "rename") { app.startRename() }
    onKey("delete", "delete") { app.startDelete() }
    onKey("ctrl+n") { app.startNewFolder() }
    onKey("ctrl+d") { app.duplicate() }
    onKey("y") { app.copyPath() }
    onKey("backspace") { app.goUp() }
    onKey(".") { app.toggleHidden() }
    onKey("p") { app.showPreview = !app.showPreview }
    onKey("1") { app.sortBy(COL_NAME) }
    onKey("2") { app.sortBy(COL_SIZE) }
    onKey("3") { app.sortBy(COL_MODIFIED) }
    onKey("4") { app.sortBy(COL_KIND) }
    onKey("[") { app.previewScroll.scrollBy(-3) }
    onKey("]") { app.previewScroll.scrollBy(3) }
    onKey("esc") {
        app.filter.clear()
        requestFocus(FILES_KEY)
    }
    onKey("?", "help") { app.info = InfoDialog.Shortcuts }
    onKey("q", "quit") { quit() }
}

/** Below this many columns for the file table the preview pane is hidden. */
private const val MIN_TABLE_WIDTH = 42
