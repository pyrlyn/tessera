import tessera.core.Line
import tessera.core.Span
import tessera.core.Style
import tessera.core.toFixed
import tessera.ui.Theme

// How entries look. Everything visual comes from the theme: its glyphs (which fall back to ASCII) and
// its styles (which fall back to bold/underline without colors), so the app reads well in any terminal.

/** The type glyph of a file kind, taken from the theme's glyph set. */
fun FileKind.glyph(t: Theme): String {
    val g = t.glyphs
    return when (this) {
        FileKind.Folder -> g.triangleRight
        FileKind.Kotlin -> g.diamond
        FileKind.Script -> g.prompt
        FileKind.Markdown, FileKind.Text -> g.bulletEmpty
        FileKind.Config, FileKind.Markup, FileKind.Sql -> g.bullet
        FileKind.Log -> g.shadeLight
        FileKind.Image -> g.shadeMedium
        FileKind.Archive -> g.block
    }
}

/** The color of a file kind's glyph. */
fun FileKind.style(t: Theme): Style = when (this) {
    FileKind.Folder -> t.info
    FileKind.Kotlin -> t.accent
    FileKind.Script -> t.success
    FileKind.Markdown -> t.info
    FileKind.Config, FileKind.Markup -> t.warning
    FileKind.Sql -> t.success
    FileKind.Image -> t.success
    FileKind.Log, FileKind.Text, FileKind.Archive -> t.muted
}

/** `◆ Server.kt`: the glyph in the kind's color, folders in bold, hidden files muted. */
fun Entry.label(t: Theme): Line {
    val nameStyle = when {
        isHidden -> t.muted
        isDir -> t.strong
        else -> t.text
    }
    return Line(listOf(Span(kind.glyph(t), kind.style(t)), Span(" "), Span(name, nameStyle)))
}

fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${(bytes / 1024.0).toFixed(1)} KB"
    else -> "${(bytes / (1024.0 * 1024.0)).toFixed(1)} MB"
}

/** `n items`, with the right plural. */
fun items(n: Int, word: String = "item"): String = if (n == 1) "1 $word" else "$n ${word}s"

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** `2026-11-08 17:45` → `Yesterday 17:45`, `Oct 30 12:48` or, for other years, `Mar 18 2025`. */
fun formatDate(stamp: String): String {
    val date = stamp.substringBefore(' ')
    val time = stamp.substringAfter(' ')
    val (year, month, day) = date.split('-')
    val monthDay = "${MONTHS[month.toInt() - 1]} ${day.toInt()}"
    return when {
        date == FileSystem.TODAY -> "Today $time"
        date == FileSystem.YESTERDAY -> "Yesterday $time"
        year == FileSystem.TODAY.take(4) -> "$monthDay $time"
        else -> "$monthDay $year"
    }
}
