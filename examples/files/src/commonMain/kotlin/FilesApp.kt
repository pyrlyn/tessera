import tessera.ui.Intent
import tessera.ui.ScrollState
import tessera.widgets.TableState
import tessera.widgets.TextFieldState
import tessera.widgets.ToastState
import tessera.widgets.TreeState

/** Focus keys: `Modifier.key(…)` gives a node a stable identity, so we can move focus to it. */
const val TREE_KEY = "folders"
const val FILES_KEY = "files"
const val FILTER_KEY = "filter"

/** Columns of the file table, in order. */
const val COL_NAME = 0
const val COL_SIZE = 1
const val COL_MODIFIED = 2

/** Only shown when the table is wide; last, so the other column numbers never change. */
const val COL_KIND = 3

/** Which pane the user worked in last; menu actions apply to its selection. */
enum class Pane { Folders, Files }

/** The open text prompt (rename, new folder): a title, the edited name and what to do with it. */
class NamePrompt(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val dir: Entry,
    initial: String,
    /** The entry being renamed; it may keep its own name. */
    val except: Entry? = null,
    val onDone: (String) -> Unit,
) {
    val field = TextFieldState(initial).apply {
        // Put the cursor before the extension, where renames usually happen.
        val dot = initial.lastIndexOf('.')
        if (dot > 0) cursor = dot
    }

    /** An error message for [name], or null when it is a valid new name in [dir]. */
    fun validate(name: String): String? = when {
        name.isBlank() -> "The name can't be empty"
        '/' in name -> "The name can't contain /"
        dir.children.any { it !== except && it.name == name } -> "$name already exists here"
        else -> null
    }
}

enum class InfoDialog { Shortcuts, About }

/**
 * Everything the file manager remembers between frames. Tessera rebuilds the UI from scratch on every
 * frame, so long-lived state lives in an object like this one, created once with `remember { … }`.
 * Widget states (tree, table, text field, toasts) are plain objects too and live here as well.
 */
class FilesApp(val fs: FileSystem) {
    val tree = TreeState(
        expanded = setOf(fs.root.id.toString()) + pathIds("src", "src/main", "src/main/kotlin"),
        selectedId = pathIds("src/main/kotlin/orbit").first(),
    )
    val table = TableState(sortColumn = COL_NAME)
    val filter = TextFieldState()
    val toasts = ToastState(maxVisible = 3)

    var showHidden = false
    var showPreview = true
    var prompt: NamePrompt? = null
    var confirmDelete: Entry? = null
    var info: InfoDialog? = null
    var lastPane = Pane.Files

    /** The rows of the file table as of the current frame, sorted and filtered. */
    var entries: List<Entry> = emptyList()
        private set
    private var shownDir: Entry? = null

    val currentDir: Entry get() = fs.find(tree.selectedId) ?: fs.root
    val selectedFile: Entry? get() = entries.getOrNull(table.selected)

    /** What Rename, Delete and Copy Path act on: the file under the cursor, or the folder in the tree. */
    val target: Entry? get() = if (lastPane == Pane.Folders) currentDir else selectedFile

    private fun pathIds(vararg paths: String): List<String> = paths.mapNotNull { path ->
        var e: Entry? = fs.root
        for (part in path.split('/')) e = e?.children?.firstOrNull { it.name == part }
        e?.id?.toString()
    }

    /**
     * Recomputes [entries] for this frame. A new folder starts with the cursor on its first row; otherwise
     * the cursor stays on the same entry while the rows move (re-sorting, hidden files, renames, …).
     */
    fun refresh() {
        val dir = currentDir
        val keep = if (dir === shownDir) selectedFile else null
        entries = sortEntries(dir.children.filter { isListed(it) })
        when {
            dir !== shownDir -> table.selected = 0
            keep != null && keep in entries -> table.selected = entries.indexOf(keep)
        }
        shownDir = dir
    }

    /** Moves the cursor to [e] if it is listed in the current folder. */
    fun select(e: Entry) {
        refresh()
        val i = entries.indexOf(e)
        if (i >= 0) table.selected = i
    }

    fun isListed(e: Entry): Boolean =
        (showHidden || !e.isHidden) && (filter.isEmpty || e.name.contains(filter.text.trim(), ignoreCase = true))

    /** Folders first, then files, each group in the table's sort order (ties by name). */
    private fun sortEntries(list: List<Entry>): List<Entry> {
        val byName = compareBy<Entry> { it.name.lowercase() }
        val byColumn: Comparator<Entry> = when (table.sortColumn) {
            // Sorted by what the column shows: folders by their item count, files by bytes.
            COL_SIZE -> compareBy<Entry> { if (it.isDir) it.children.size.toLong() else it.size }.then(byName)
            COL_MODIFIED -> compareBy<Entry> { it.modified }.then(byName)
            COL_KIND -> compareBy<Entry> { it.kind.label }.then(byName)
            else -> byName
        }
        val ordered = if (table.ascending) byColumn else byColumn.reversed()
        return list.sortedWith(compareBy<Entry> { !it.isDir }.then(ordered))
    }

    /** Sorts by [column], or flips the direction if it already is the sort column; [refresh] reorders the rows. */
    fun sortBy(column: Int) = table.sortBy(column)

    /** Scroll position of the preview; see [previewScrollFor]. */
    var previewScroll = ScrollState()
        private set
    private var previewOf: Entry? = null

    /** The preview's scroll state for [e]: every newly previewed entry starts at the top (logs at the bottom). */
    fun previewScrollFor(e: Entry): ScrollState {
        if (e !== previewOf) {
            previewOf = e
            // A log follows new lines as they arrive, like `tail -f`.
            previewScroll = ScrollState(stickToBottom = e.kind == FileKind.Log)
        }
        return previewScroll
    }

    // ---- navigation -------------------------------------------------------------------------------------

    /** Shows [dir] in the table: expands its ancestors in the tree and selects it there. */
    fun openDir(dir: Entry) {
        for (a in dir.ancestors) tree.expand(a.id.toString())
        tree.selectedId = dir.id.toString()
    }

    /** Goes to [dir], an ancestor of the current folder, with the cursor on the folder we came out of. */
    fun goTo(dir: Entry) {
        val path = currentDir.ancestors + currentDir
        val from = path.getOrNull(path.indexOf(dir) + 1)
        openDir(dir)
        if (from != null) select(from)
    }

    fun goUp() {
        currentDir.parent?.let { goTo(it) }
    }

    // ---- file operations --------------------------------------------------------------------------------

    fun startRename() {
        val e = target ?: return
        val dir = e.parent
        if (dir == null) {
            toasts.show("The project folder can't be renamed", Intent.Warning)
            return
        }
        prompt = NamePrompt("Rename", "New name for ${e.path}", "Rename", dir, e.name, except = e) { name ->
            val old = e.name
            if (name != old) {
                fs.rename(e, name)
                val note = if (e.isHidden && !showHidden) " (hidden files are not shown)" else ""
                toasts.show("Renamed $old to $name$note", Intent.Success)
            }
        }
    }

    fun startNewFolder() {
        val dir = currentDir
        prompt = NamePrompt("New folder", "Create a folder in ${dir.path}", "Create", dir, initial = "") { name ->
            val folder = fs.createFolder(dir, name)
            select(folder)
            toasts.show("Created folder $name", Intent.Success)
        }
    }

    fun startDelete() {
        val e = target ?: return
        if (e.parent == null) {
            toasts.show("The project folder can't be deleted", Intent.Warning)
            return
        }
        confirmDelete = e
    }

    fun delete(e: Entry) {
        val parent = e.parent ?: return
        if (e === currentDir || e in currentDir.ancestors) openDir(parent)
        fs.delete(e)
        val what = if (e.isDir) "${e.name} and ${items(e.fileCount, "file")}" else "${e.name} (${formatSize(e.size)})"
        toasts.show("Deleted $what", Intent.Danger)
    }

    fun duplicate() {
        val e = target ?: return
        if (e.parent == null) return
        val copy = fs.duplicate(e)
        select(copy)
        toasts.show("Duplicated ${e.name} as ${copy.name}", Intent.Success)
    }

    fun copyPath() {
        val e = target ?: return
        toasts.show("Copied ~/projects/${e.path}", Intent.Info)
    }

    fun open(e: Entry) {
        if (e.isDir) openDir(e) else toasts.show("Opening ${e.name} with the default editor", Intent.Info)
    }

    fun toggleHidden() {
        showHidden = !showHidden
        // Leave a hidden folder (like .github) when it disappears from the tree.
        val visible = (currentDir.ancestors + currentDir).firstOrNull { it.isHidden }?.parent
        if (!showHidden && visible != null) openDir(visible)
        toasts.show(if (showHidden) "Showing hidden files" else "Hiding hidden files", Intent.Info, 2000)
    }
}
