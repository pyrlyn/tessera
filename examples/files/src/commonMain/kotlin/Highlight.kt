import tessera.core.Line
import tessera.core.Span
import tessera.core.Style
import tessera.ui.Theme

// A deliberately small syntax highlighter for the preview pane. It turns one line of source into a
// styled [Line]: a list of [Span]s, each with its own theme style.

private val KOTLIN_KEYWORDS = setOf(
    "package", "import", "class", "data", "object", "companion", "interface", "fun", "val", "var",
    "return", "if", "else", "when", "for", "while", "in", "is", "as", "private", "internal", "override",
    "const", "null", "true", "false", "this", "try", "catch", "throw", "vararg", "constructor",
)

private val SQL_KEYWORDS = setOf(
    "CREATE", "TABLE", "INDEX", "ON", "PRIMARY", "KEY", "NOT", "NULL", "UNIQUE", "DEFAULT", "REFERENCES",
    "DELETE", "CASCADE", "INSERT", "INTO", "VALUES", "SELECT", "FROM", "WHERE",
)

private val SHELL_KEYWORDS = setOf("set", "echo", "if", "then", "fi", "export", "local")

/** Highlights one line of a file of [kind]. */
fun highlight(text: String, kind: FileKind, t: Theme): Line = when (kind) {
    FileKind.Kotlin -> code(text, t, comment = "//", keywords = KOTLIN_KEYWORDS)
    FileKind.Sql -> code(text, t, comment = "--", keywords = SQL_KEYWORDS)
    FileKind.Script -> code(text, t, comment = "#", keywords = SHELL_KEYWORDS)
    FileKind.Config -> keyValue(text, t)
    FileKind.Markup -> markup(text, t)
    FileKind.Markdown -> markdown(text, t)
    FileKind.Log -> log(text, t)
    else -> Line(text, t.text)
}

/** Comments muted, strings green, keywords in the accent color, annotations yellow. */
private fun code(text: String, t: Theme, comment: String, keywords: Set<String>): Line {
    val spans = ArrayList<Span>()
    val plain = StringBuilder()
    fun emit(s: String, style: Style) {
        if (plain.isNotEmpty()) spans.add(Span(plain.toString(), t.text)).also { plain.clear() }
        spans.add(Span(s, style))
    }
    val trimmed = text.trimStart()
    if (trimmed.startsWith("/**") || trimmed.startsWith("*")) return Line(text, t.muted)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            text.startsWith(comment, i) && (i == 0 || text[i - 1] == ' ') -> {
                emit(text.substring(i), t.muted)
                i = text.length
            }
            c == '"' || c == '\'' -> {
                val end = text.indexOf(c, i + 1).let { if (it < 0) text.length else it + 1 }
                emit(text.substring(i, end), t.success)
                i = end
            }
            c.isLetter() || c == '_' || c == '@' -> {
                var end = i + 1
                while (end < text.length && (text[end].isLetterOrDigit() || text[end] == '_')) end++
                val word = text.substring(i, end)
                when {
                    word in keywords -> emit(word, t.accent)
                    c == '@' -> emit(word, t.warning)
                    else -> plain.append(word)
                }
                i = end
            }
            else -> {
                plain.append(c)
                i++
            }
        }
    }
    if (plain.isNotEmpty()) spans.add(Span(plain.toString(), t.text))
    return Line(spans)
}

/** `key = value`, `key: value` and `[section]` lines of configuration files. */
private fun keyValue(text: String, t: Theme): Line {
    val trimmed = text.trimStart()
    if (trimmed.startsWith("#")) return Line(text, t.muted)
    if (trimmed.startsWith("[")) return Line(text, t.accent)
    val sep = text.indexOfFirst { it == '=' || it == ':' }
    if (sep <= 0 || text.substring(0, sep).isBlank()) return code(text, t, "#", emptySet())
    return Line(listOf(Span(text.substring(0, sep), t.info))) + code(text.substring(sep), t, "#", emptySet())
}

/** Tag names in cyan, attribute values as strings. */
private fun markup(text: String, t: Theme): Line {
    val spans = ArrayList<Span>()
    var i = 0
    while (i < text.length) {
        val tag = text.indexOf('<', i)
        if (tag < 0) {
            spans.add(Span(text.substring(i), t.text))
            break
        }
        if (tag > i) spans.add(Span(text.substring(i, tag), t.text))
        var nameEnd = tag + 1
        while (nameEnd < text.length && text[nameEnd] != ' ' && text[nameEnd] != '>') nameEnd++
        spans.add(Span(text.substring(tag, nameEnd), t.info))
        val close = text.indexOf('>', nameEnd).let { if (it < 0) text.length else it + 1 }
        spans.addAll(code(text.substring(nameEnd, close), t, "<!--", emptySet()).spans)
        i = close
    }
    return Line(spans)
}

private fun markdown(text: String, t: Theme): Line = when {
    text.startsWith("#") -> Line(text, t.accentStrong)
    text.startsWith("```") -> Line(text, t.muted)
    text.startsWith("- ") -> Line(listOf(Span("- ", t.accent), Span(text.drop(2), t.text)))
    else -> Line(text, t.text)
}

/**
 * `2026-11-09 09:42:03.477 INFO  orbit.Routes - GET /health 200` becomes `09:42:03 INFO  Routes GET /health 200`:
 * the narrow preview keeps the time, the level in its severity color, a short logger name and the message.
 */
private fun log(text: String, t: Theme): Line {
    val parts = text.split(' ', limit = 4)
    if (parts.size < 4) return Line(text, t.text)
    val levelStyle = when (parts[2]) {
        "WARN" -> t.warning
        "ERROR" -> t.danger
        else -> t.success
    }
    val rest = parts[3].trimStart()
    val logger = if (" - " in rest) rest.substringBefore(" - ").substringAfterLast('.') + " " else ""
    return Line(
        listOf(
            Span(parts[1].take(8) + " ", t.muted),
            Span(parts[2].padEnd(5) + " ", levelStyle),
            Span(logger, t.info),
            Span(rest.substringAfter(" - "), t.text),
        ),
    )
}
