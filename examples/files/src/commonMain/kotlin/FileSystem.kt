// The in-memory file system the file manager browses. Plain Kotlin, no Tessera here: the UI reads this
// model on every frame, so mutating it (rename, delete, a growing log file) is all it takes to update
// the screen.

/** What a file is, judged by its name; picks the glyph, the color and the preview's syntax colors. */
enum class FileKind(val label: String) {
    Folder("Folder"),
    Kotlin("Kotlin source"),
    Script("Shell script"),
    Markdown("Markdown"),
    Config("Configuration"),
    Markup("XML document"),
    Sql("SQL script"),
    Log("Log file"),
    Image("Image"),
    Archive("Archive"),
    Text("Plain text"),
    ;

    companion object {
        fun of(name: String): FileKind = when (name.substringAfterLast('.', "").lowercase()) {
            "kt", "kts" -> Kotlin
            "sh" -> Script
            "md" -> Markdown
            "yml", "yaml", "toml", "properties", "conf", "gitignore", "editorconfig" -> Config
            "xml" -> Markup
            "sql" -> Sql
            "log" -> Log
            "png", "jpg", "svg", "ico" -> Image
            "jar", "zip", "gz" -> Archive
            else -> Text
        }
    }
}

/** A file or a folder. Files carry their text ([content]) or, for binary files, only a size. */
class Entry(
    val id: Int,
    var name: String,
    val isDir: Boolean,
    /** Last change as `yyyy-MM-dd HH:mm`, which also sorts correctly as a string. */
    var modified: String,
    var content: String? = null,
    private val bytes: Long = 0,
    /** Facts shown in the preview of binary files, such as the image size; joined with the theme's dot. */
    val details: List<String> = emptyList(),
) {
    var parent: Entry? = null
    val children: MutableList<Entry> = mutableListOf()

    val kind: FileKind get() = if (isDir) FileKind.Folder else FileKind.of(name)
    val isHidden: Boolean get() = name.startsWith(".")
    val isText: Boolean get() = content != null

    /** Bytes of the file, or of everything inside the folder. */
    val size: Long get() = if (isDir) children.sumOf { it.size } else content?.encodeToByteArray()?.size?.toLong() ?: bytes

    /** The folders from the root down to (not including) this entry. */
    val ancestors: List<Entry> get() = generateSequence(parent) { it.parent }.toList().asReversed()

    val path: String get() = (ancestors + this).joinToString("/") { it.name }

    /** Number of files below this folder, at any depth. */
    val fileCount: Int get() = children.sumOf { if (it.isDir) it.fileCount else 1 }
}

/** The whole tree plus the operations the UI offers. */
class FileSystem(val root: Entry, private var nextId: Int) {
    private val byId = HashMap<Int, Entry>()

    init {
        index(root)
    }

    private fun index(e: Entry) {
        byId[e.id] = e
        e.children.forEach { index(it) }
    }

    fun find(id: String?): Entry? = id?.toIntOrNull()?.let { byId[it] }

    fun rename(e: Entry, name: String) {
        e.name = name
        e.modified = NOW
    }

    fun delete(e: Entry) {
        e.parent?.children?.remove(e)
        e.parent?.modified = NOW
    }

    fun createFolder(dir: Entry, name: String): Entry {
        val folder = Entry(nextId++, name, isDir = true, modified = NOW)
        folder.parent = dir
        dir.children.add(folder)
        byId[folder.id] = folder
        dir.modified = NOW
        return folder
    }

    /** Copies a file or a whole folder next to itself as `name copy.ext` (then `name copy 2.ext`, …). */
    fun duplicate(e: Entry): Entry {
        val dir = e.parent ?: return e
        // Folders and dot files like .gitignore have no extension.
        val base = if (e.isDir) e.name else e.name.substringBeforeLast('.').ifEmpty { e.name }
        val ext = e.name.substring(base.length)
        var name = "$base copy$ext"
        var n = 2
        while (dir.children.any { it.name == name }) name = "$base copy ${n++}$ext"
        val copy = copyOf(e, name)
        copy.parent = dir
        dir.children.add(dir.children.indexOf(e) + 1, copy)
        return copy
    }

    private fun copyOf(e: Entry, name: String): Entry {
        val copy = Entry(nextId++, name, e.isDir, NOW, e.content, e.size, e.details)
        byId[copy.id] = copy
        for (child in e.children) {
            val c = copyOf(child, child.name)
            c.parent = copy
            copy.children.add(c)
        }
        return copy
    }

    // ---- live data ------------------------------------------------------------------------------------

    private var logTick = 0

    /**
     * The dev server writes a request line to `logs/server.log`. Called from a timer; every line is
     * derived from a counter, so the output is the same on every run (and in snapshots).
     */
    fun appendLog() {
        val logs = root.children.firstOrNull { it.name == "logs" } ?: return
        val log = logs.children.firstOrNull { it.name == "server.log" } ?: return
        val n = logTick++
        val (method, route, status) = REQUESTS[n % REQUESTS.size]
        // Two seconds apart, starting at 09:42:13.
        val clock = (9 * 60 + 42) * 60 + 13 + n * 2
        val hhmm = "${(clock / 3600 % 24).pad()}:${(clock / 60 % 60).pad()}"
        val time = "$hhmm:${(clock % 60).pad()}.${(n * 137 % 1000).toString().padStart(3, '0')}"
        val level = if (status >= 400) "WARN " else "INFO "
        val ms = 3 + (n * 7) % 41
        val line = "$TODAY $time $level orbit.Routes - $method $route $status ($ms ms)"
        val lines = (log.content.orEmpty().lines().filter { it.isNotEmpty() } + line).takeLast(400)
        log.content = lines.joinToString("\n", postfix = "\n")
        log.modified = "$TODAY $hhmm"
    }

    private fun Int.pad() = toString().padStart(2, '0')

    companion object {
        /** "Now" for the demo, so that dates read as "Today" and "Yesterday" in every snapshot. */
        const val NOW: String = "2026-11-09 09:42"
        const val TODAY: String = "2026-11-09"
        const val YESTERDAY: String = "2026-11-08"

        private val REQUESTS = listOf(
            Triple("GET", "/api/users", 200),
            Triple("GET", "/api/users/42", 200),
            Triple("POST", "/api/sessions", 201),
            Triple("GET", "/health", 200),
            Triple("PATCH", "/api/users/42", 204),
            Triple("GET", "/api/users/77", 404),
            Triple("DELETE", "/api/sessions/9f2c", 204),
        )
    }
}

// ---- building the mock project ----------------------------------------------------------------------------

/** A tiny DSL for writing the mock tree: `dir("src", date) { file("Main.kt", date, text) }`. */
class TreeBuilder(private val parent: Entry, private val ids: IntArray) {
    fun dir(name: String, modified: String, build: TreeBuilder.() -> Unit = {}) {
        val e = Entry(ids[0]++, name, isDir = true, modified = modified)
        add(e)
        TreeBuilder(e, ids).build()
    }

    fun file(name: String, modified: String, content: String) =
        add(Entry(ids[0]++, name, false, modified, content.trimIndent() + "\n"))

    fun binary(name: String, modified: String, bytes: Long, vararg details: String) =
        add(Entry(ids[0]++, name, false, modified, null, bytes, details.toList()))

    private fun add(e: Entry) {
        e.parent = parent
        parent.children.add(e)
    }
}

fun buildFileSystem(rootName: String, modified: String, build: TreeBuilder.() -> Unit): FileSystem {
    val ids = intArrayOf(1)
    val root = Entry(ids[0]++, rootName, isDir = true, modified = modified)
    TreeBuilder(root, ids).build()
    return FileSystem(root, ids[0])
}
