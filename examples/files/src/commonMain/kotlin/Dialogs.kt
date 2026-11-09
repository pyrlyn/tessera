import tessera.core.Line
import tessera.core.Span
import tessera.ui.Intent
import tessera.ui.Ui
import tessera.widgets.DialogButton
import tessera.widgets.confirmDialog
import tessera.widgets.dialog
import tessera.widgets.textField

// Modal dialogs. Each one is built only while its state says it is open; Tessera moves focus into a
// modal overlay when it appears and gives it back when it is gone.

fun Ui.dialogs(app: FilesApp) {
    app.prompt?.let { namePrompt(app, it) }
    app.confirmDelete?.let { deleteDialog(app, it) }
    when (app.info) {
        InfoDialog.Shortcuts -> shortcutsDialog(app)
        InfoDialog.About -> aboutDialog(app)
        null -> {}
    }
}

/** Rename and New Folder: a text field that checks the name as you type. */
private fun Ui.namePrompt(app: FilesApp, p: NamePrompt) {
    val close = { app.prompt = null }
    val submit = { name: String ->
        p.onDone(name)
        close()
    }
    dialog(
        title = p.title,
        onDismiss = close,
        buttons = listOf(
            DialogButton("Cancel", onClick = close),
            DialogButton(p.confirmLabel, Intent.Accent) {
                // Buttons don't validate by themselves: mark the field touched so its error shows.
                if (p.validate(p.field.text) == null) submit(p.field.text) else p.field.touched = true
            },
        ),
    ) {
        text(p.message, theme.muted)
        textField(p.field, placeholder = "new name", label = "Name", validate = p::validate, onSubmit = submit)
    }
}

private fun Ui.deleteDialog(app: FilesApp, e: Entry) {
    val what = if (e.isDir) {
        "${e.path} and the ${items(e.fileCount, "file")} inside it (${formatSize(e.size)})"
    } else {
        "${e.path} (${formatSize(e.size)})"
    }
    val message = "$what will be deleted. This can't be undone."
    confirmDialog(
        title = if (e.isDir) "Delete folder?" else "Delete file?",
        message = message,
        confirmLabel = "Delete",
        intent = Intent.Danger,
        onConfirm = {
            app.delete(e)
            app.confirmDelete = null
        },
        onDismiss = { app.confirmDelete = null },
    )
}

private val SHORTCUTS = listOf(
    "Tab" to "next pane",
    "/" to "filter files",
    "Esc" to "clear filter",
    "Enter" to "open",
    "Bksp" to "parent folder",
    "F2" to "rename",
    "Del" to "delete",
    "Ctrl+N" to "new folder",
    "Ctrl+D" to "duplicate",
    "y" to "copy path",
    "." to "hidden files",
    "p" to "preview pane",
    "1-4" to "sort by a column",
    "s S" to "next sort, flip it",
    "[ ]" to "scroll the preview",
    "F10" to "menu bar",
    "Alt+F" to "File menu (E, V, H)",
    "q" to "quit",
)

/** The shortcuts in two side-by-side columns, so the dialog fits on a 24-row terminal. */
private fun Ui.shortcutsDialog(app: FilesApp) {
    val close = { app.info = null }
    fun lines(part: List<Pair<String, String>>) =
        part.map { (key, what) -> Line(listOf(Span(key.padEnd(8), theme.accentStrong), Span(what))) }
    val half = (SHORTCUTS.size + 1) / 2
    val buttons = listOf(DialogButton("Close", Intent.Accent, close))
    dialog("Keyboard shortcuts", onDismiss = close, buttons = buttons, width = 58) {
        row(gap = 3) {
            text(lines(SHORTCUTS.take(half)), wrap = false)
            text(lines(SHORTCUTS.drop(half)), wrap = false)
        }
        text("")
        text(
            "The mouse works too: click a header to sort, a path segment to go there and a selected row to open it.",
            theme.muted,
        )
    }
}

private fun Ui.aboutDialog(app: FilesApp) {
    val close = { app.info = null }
    dialog("About Files", onDismiss = close, buttons = listOf(DialogButton("Close", Intent.Accent, close)), width = 46) {
        text("Files", theme.title)
        text("A file manager example for Tessera, browsing an in-memory copy of a small Kotlin project.")
        text("Nothing on your disk is read or changed.", theme.muted)
    }
}
