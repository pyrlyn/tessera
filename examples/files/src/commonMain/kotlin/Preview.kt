import tessera.core.Line
import tessera.core.Span
import tessera.ui.Modifier
import tessera.ui.ScrollState
import tessera.ui.Ui
import tessera.widgets.divider

/**
 * Right pane: the selected entry. Text files show their lines with numbers and syntax colors, folders a
 * summary, binary files their metadata.
 */
fun Ui.previewPane(app: FilesApp, width: Int) {
    val e = app.target ?: app.currentDir
    val scroll = app.previewScrollFor(e)
    val t = theme
    box("Preview", Modifier.width(width).fillHeight(), titleRight = e.kind.label) {
        text(e.label(t), wrap = false)
        val meta = when {
            e.isDir -> items(e.children.size) + " ${t.glyphs.dot} " + formatSize(e.size)
            e.isText -> formatSize(e.size) + " ${t.glyphs.dot} " + items(lines(e).size, "line")
            else -> formatSize(e.size)
        }
        text(meta + " ${t.glyphs.dot} " + formatDate(e.modified), t.muted, wrap = false)
        divider()
        when {
            e.isDir -> folderSummary(e)
            e.isText -> textPreview(e, scroll)
            else -> binaryInfo(e)
        }
    }
}

private fun lines(e: Entry): List<String> = e.content.orEmpty().trimEnd('\n').lines()

/** Numbered, highlighted lines in a scroll area: the mouse wheel and `[` / `]` scroll it. */
private fun Ui.textPreview(e: Entry, scroll: ScrollState) {
    val t = theme
    val all = lines(e)
    val digits = all.size.toString().length
    val bar = if (t.borderStyle.isVisible) t.borderStyle.vertical else " "
    val numbered = all.mapIndexed { i, s ->
        Line(listOf(Span((i + 1).toString().padStart(digits), t.muted), Span(" $bar ", t.border))) + highlight(s, e.kind, t)
    }
    // wrap = false cuts long lines with an ellipsis instead of wrapping them.
    scroll(scroll, Modifier.fillHeight()) { text(numbered, wrap = false) }
}

/** Folder totals and its biggest files. */
private fun Ui.folderSummary(dir: Entry) {
    val t = theme
    val folders = dir.children.count { it.isDir }
    field("Contains", "${items(folders, "folder")}, ${items(dir.children.size - folders, "file")}")
    field("In total", "${items(dir.fileCount, "file")}, ${formatSize(dir.size)}")
    field("Location", dir.ancestors.joinToString("/") { it.name }.ifEmpty { "~/projects" })
    val largest = allFiles(dir).sortedByDescending { it.size }.take(6)
    if (largest.isEmpty()) return
    text("")
    text("Largest files", t.title)
    for (f in largest) {
        row(gap = 1) {
            text(f.label(t), modifier = Modifier.fillWidth(), wrap = false)
            text(formatSize(f.size), t.muted, wrap = false)
        }
    }
}

private fun allFiles(dir: Entry): List<Entry> = dir.children.flatMap { if (it.isDir) allFiles(it) else listOf(it) }

/** Files without text: type details instead of content. */
private fun Ui.binaryInfo(e: Entry) {
    field("Type", e.details.ifEmpty { listOf(e.kind.label) }.joinToString(" ${theme.glyphs.dot} "))
    field("Size", "${formatSize(e.size)} (${e.size} bytes)")
    field("Modified", formatDate(e.modified))
    field("Location", e.ancestors.joinToString("/") { it.name })
    text("")
    text("No text preview for binary files.", theme.muted)
}

/** A `Label     value` row with the label muted. */
private fun Ui.field(label: String, value: String) {
    row {
        text(label.padEnd(10), theme.muted, wrap = false)
        text(value, modifier = Modifier.fillWidth(), wrap = false)
    }
}
