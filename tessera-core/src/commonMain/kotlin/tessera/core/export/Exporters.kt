package tessera.core.export

import tessera.core.Buffer
import tessera.core.Color
import tessera.core.ColorDepth
import tessera.core.Position
import tessera.core.Sgr
import tessera.core.Style
import tessera.core.graphemeWidth
import tessera.core.indexedToRgb

/** The buffer as plain text, one line per row, trailing spaces removed. */
public fun Buffer.toPlainText(): String =
    (0 until height).joinToString("\n") { row(it).trimEnd() }

/** The buffer as text with ANSI escape sequences, ready to `cat` into a terminal. */
public fun Buffer.toAnsi(depth: ColorDepth = ColorDepth.TrueColor): String = buildString {
    for (y in 0 until height) {
        var current: Style? = null
        for (x in 0 until width) {
            val s = symbol(x, y)
            if (s == Buffer.CONTINUATION) continue
            val st = style(x, y)
            if (st != current) {
                append(Sgr.sequence(st, depth))
                current = st
            }
            append(s)
        }
        append(Sgr.RESET)
        if (y < height - 1) append('\n')
    }
}

/** Attribute bits used by [toJson]: bold 1, dim 2, italic 4, underline 8, reverse 16, strikethrough 32. */
public object StyleFlags {
    public const val BOLD: Int = 1
    public const val DIM: Int = 2
    public const val ITALIC: Int = 4
    public const val UNDERLINE: Int = 8
    public const val REVERSE: Int = 16
    public const val STRIKETHROUGH: Int = 32

    public fun of(style: Style): Int {
        var f = 0
        if (style.isBold) f = f or BOLD
        if (style.isDim) f = f or DIM
        if (style.isItalic) f = f or ITALIC
        if (style.isUnderline) f = f or UNDERLINE
        if (style.isReverse) f = f or REVERSE
        if (style.isStrikethrough) f = f or STRIKETHROUGH
        return f
    }
}

/**
 * A compact JSON description of the screen, for design tools and snapshot tests:
 *
 * ```
 * {"cols":80,"rows":24,"lines":["…"],"runs":[[y,x,len,fg,bg,flags],…],"cursor":[x,y]|null}
 * ```
 *
 * `lines` holds the text of each row. `runs` lists the styled stretches of each row that differ from the
 * default style; `x` and `len` count cells. A color is `-1` (terminal default), `0..255` (palette index) or
 * `"#rrggbb"`.
 */
public fun Buffer.toJson(cursor: Position? = null): String = buildString {
    append("{\"cols\":").append(width).append(",\"rows\":").append(height).append(",\"lines\":[")
    for (y in 0 until height) {
        if (y > 0) append(',')
        appendJsonString(row(y))
    }
    append("],\"runs\":[")
    var first = true
    for (y in 0 until height) {
        var x = 0
        while (x < width) {
            val st = style(x, y)
            var end = x + 1
            while (end < width && style(end, y) == st) end++
            if (st != Style.Default && !(st.fg == null && st.bg == null && StyleFlags.of(st) == 0)) {
                if (!first) append(',')
                first = false
                append('[').append(y).append(',').append(x).append(',').append(end - x).append(',')
                appendColor(st.fg)
                append(',')
                appendColor(st.bg)
                append(',').append(StyleFlags.of(st)).append(']')
            }
            x = end
        }
    }
    append("],\"cursor\":")
    if (cursor == null) append("null") else append('[').append(cursor.x).append(',').append(cursor.y).append(']')
    append('}')
}

private fun StringBuilder.appendColor(c: Color?) {
    when (c) {
        null, Color.Default -> append(-1)
        is Color.Ansi -> append(c.index)
        is Color.Indexed -> append(c.index)
        is Color.Rgb -> append('"').append(c.toHex()).append('"')
    }
}

private fun StringBuilder.appendJsonString(s: String) {
    append('"')
    for (ch in s) {
        when {
            ch == '"' -> append("\\\"")
            ch == '\\' -> append("\\\\")
            ch == '\n' -> append("\\n")
            ch < ' ' -> append("\\u").append(ch.code.toString(16).padStart(4, '0'))
            else -> append(ch)
        }
    }
    append('"')
}

/** Concrete colors used to draw a buffer outside a terminal (SVG export). */
public data class Palette(
    public val foreground: String,
    public val background: String,
    /** The 16 ANSI colors as `#rrggbb`. */
    public val ansi: List<String>,
) {
    init {
        require(ansi.size == 16) { "A palette needs 16 ANSI colors" }
    }

    public fun resolve(color: Color?, isForeground: Boolean): String = when (color) {
        null, Color.Default -> if (isForeground) foreground else background
        is Color.Ansi -> ansi[color.index]
        is Color.Indexed -> if (color.index < 16) ansi[color.index] else indexedToRgb(color.index).toHex()
        is Color.Rgb -> color.toHex()
    }

    public companion object {
        /** The palette of the Tessera screenshots: a calm dark theme. */
        public val Tessera: Palette = Palette(
            foreground = "#C5CAD8",
            background = "#0D0F15",
            ansi = listOf(
                "#1E2230", "#F87171", "#4ADE9A", "#F6C35B", "#6F9CF9", "#9B8CFF", "#67D3F5", "#9AA1B5",
                "#565D70", "#FCA5A5", "#86EFBF", "#FCD98B", "#A3BFFF", "#C4B9FF", "#A5E6FA", "#EDEFF5",
            ),
        )

        /** The classic xterm colors. */
        public val Xterm: Palette = Palette(
            foreground = "#E5E5E5",
            background = "#000000",
            ansi = listOf(
                "#000000", "#CD0000", "#00CD00", "#CDCD00", "#0000EE", "#CD00CD", "#00CDCD", "#E5E5E5",
                "#7F7F7F", "#FF0000", "#00FF00", "#FFFF00", "#5C5CFF", "#FF00FF", "#00FFFF", "#FFFFFF",
            ),
        )
    }
}

/** Options for [toSvg]. */
public data class SvgOptions(
    public val palette: Palette = Palette.Tessera,
    public val fontFamily: String = "'JetBrains Mono', 'SF Mono', Menlo, Consolas, monospace",
    public val fontSize: Double = 14.0,
    /** Width of one cell in pixels. */
    public val cellWidth: Double = 8.4,
    /** Height of one cell in pixels. */
    public val cellHeight: Double = 18.0,
    /** Draws a window frame with traffic-light buttons and [title] around the terminal. */
    public val windowChrome: Boolean = true,
    public val title: String = "",
    public val padding: Double = 14.0,
    public val cursor: Position? = null,
)

/** Renders the buffer as a standalone SVG picture of a terminal window. */
public fun Buffer.toSvg(options: SvgOptions = SvgOptions()): String {
    val o = options
    val p = o.palette
    val bar = if (o.windowChrome) 34.0 else 0.0
    val contentW = width * o.cellWidth
    val contentH = height * o.cellHeight
    val w = contentW + o.padding * 2
    val h = contentH + o.padding * 2 + bar
    val ox = o.padding
    val oy = o.padding + bar
    return buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").num(w).append("\" height=\"").num(h)
            .append("\" viewBox=\"0 0 ").num(w).append(' ').num(h).append("\">\n")
        append("<rect width=\"100%\" height=\"100%\" rx=\"10\" fill=\"").append(p.background).append("\"/>\n")
        if (o.windowChrome) {
            append("<rect width=\"100%\" height=\"").num(bar).append("\" rx=\"10\" fill=\"#161922\"/>\n")
            append("<rect y=\"").num(bar - 10).append("\" width=\"100%\" height=\"10\" fill=\"#161922\"/>\n")
            listOf("#FF5F57", "#FEBC2E", "#28C840").forEachIndexed { i, c ->
                append("<circle cx=\"").num(18.0 + i * 20).append("\" cy=\"").num(bar / 2).append("\" r=\"6\" fill=\"")
                    .append(c).append("\"/>\n")
            }
            if (o.title.isNotEmpty()) {
                append("<text x=\"").num(w / 2).append("\" y=\"").num(bar / 2 + 4.5)
                    .append("\" text-anchor=\"middle\" font-family=\"").append(xml(o.fontFamily))
                    .append("\" font-size=\"12\" fill=\"#8A90A2\">").append(xml(o.title)).append("</text>\n")
            }
        }
        // Backgrounds, merged into horizontal runs.
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val st = style(x, y)
                val bg = effectiveBg(st, p)
                var end = x + 1
                while (end < width && effectiveBg(style(end, y), p) == bg) end++
                if (bg != p.background) {
                    append("<rect x=\"").num(ox + x * o.cellWidth).append("\" y=\"").num(oy + y * o.cellHeight)
                        .append("\" width=\"").num((end - x) * o.cellWidth).append("\" height=\"").num(o.cellHeight)
                        .append("\" fill=\"").append(bg).append("\"/>\n")
                }
                x = end
            }
        }
        o.cursor?.let { c ->
            append("<rect x=\"").num(ox + c.x * o.cellWidth).append("\" y=\"").num(oy + c.y * o.cellHeight)
                .append("\" width=\"").num(o.cellWidth).append("\" height=\"").num(o.cellHeight)
                .append("\" fill=\"").append(p.foreground).append("\" opacity=\"0.85\"/>\n")
        }
        append("<g font-family=\"").append(xml(o.fontFamily)).append("\" font-size=\"").num(o.fontSize)
            .append("\" xml:space=\"preserve\">\n")
        val baseline = o.cellHeight * 0.75
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val st = style(x, y)
                val sym = symbol(x, y)
                if (sym == " " || sym == Buffer.CONTINUATION) {
                    x++
                    continue
                }
                // Group graphemes of the same style and script class (ASCII vs. other: renderers pick a
                // fallback font per element, which would otherwise restyle a whole run); wide characters
                // get their own element.
                val ascii = sym.isAsciiSymbol()
                val sb = StringBuilder()
                var end = x
                var cells = 0
                while (end < width) {
                    val s = symbol(end, y)
                    if (style(end, y) != st) break
                    if (s == Buffer.CONTINUATION) {
                        end++
                        continue
                    }
                    if (s != " " && s.isAsciiSymbol() != ascii) break
                    if (graphemeWidth(s) == 2 && cells > 0) break
                    sb.append(s)
                    val cw = graphemeWidth(s).coerceAtLeast(1)
                    cells += cw
                    end += cw
                    if (cw == 2) break
                }
                val text = sb.toString().trimEnd()
                val textCells = cells - (sb.length - text.length)
                if (text.isNotEmpty()) {
                    append("<text x=\"").num(ox + x * o.cellWidth).append("\" y=\"").num(oy + y * o.cellHeight + baseline)
                        .append("\" fill=\"").append(effectiveFg(st, p)).append('"')
                    if (st.isBold) append(" font-weight=\"700\"")
                    if (st.isItalic) append(" font-style=\"italic\"")
                    if (st.isDim) append(" opacity=\"0.6\"")
                    val deco = listOfNotNull(
                        "underline".takeIf { st.isUnderline },
                        "line-through".takeIf { st.isStrikethrough },
                    )
                    if (deco.isNotEmpty()) append(" text-decoration=\"").append(deco.joinToString(" ")).append('"')
                    append(" textLength=\"").num(textCells * o.cellWidth).append("\" lengthAdjust=\"spacingAndGlyphs\">")
                    append(xml(text)).append("</text>\n")
                }
                x = end
            }
        }
        // Like a block cursor in a terminal, the character under the cursor is drawn inverted.
        o.cursor?.let { c ->
            if (!inBounds(c.x, c.y)) return@let
            val sym = symbol(c.x, c.y)
            if (sym.isBlank() || sym == Buffer.CONTINUATION) return@let
            val st = style(c.x, c.y)
            append("<text x=\"").num(ox + c.x * o.cellWidth).append("\" y=\"").num(oy + c.y * o.cellHeight + baseline)
                .append("\" fill=\"").append(effectiveBg(st, p)).append('"')
            if (st.isBold) append(" font-weight=\"700\"")
            append(" textLength=\"").num(graphemeWidth(sym).coerceAtLeast(1) * o.cellWidth)
                .append("\" lengthAdjust=\"spacingAndGlyphs\">").append(xml(sym)).append("</text>\n")
        }
        append("</g>\n</svg>\n")
    }
}

private fun String.isAsciiSymbol(): Boolean = all { it.code < 0x80 }

private fun effectiveFg(st: Style, p: Palette): String =
    if (st.isReverse) p.resolve(st.bg, isForeground = false) else p.resolve(st.fg, isForeground = true)

private fun effectiveBg(st: Style, p: Palette): String =
    if (st.isReverse) p.resolve(st.fg, isForeground = true) else p.resolve(st.bg, isForeground = false)

private fun StringBuilder.num(v: Double): StringBuilder {
    val r = kotlin.math.round(v * 100) / 100
    return if (r == kotlin.math.floor(r)) append(r.toLong()) else append(r)
}

private fun xml(s: String): String = buildString {
    for (ch in s) when (ch) {
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '&' -> append("&amp;")
        '"' -> append("&quot;")
        else -> append(ch)
    }
}
