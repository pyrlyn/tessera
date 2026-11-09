package tessera.core

/** One screen cell: a grapheme (or `""` for the second half of a wide character) and its style. */
public data class Cell(public val symbol: String, public val style: Style)

/**
 * A grid of cells, the unit of rendering. Widgets draw into a [Buffer] through a [Canvas]; the terminal
 * renderer diffs two buffers and writes only what changed.
 *
 * Wide characters (CJK, emoji) occupy two cells: the first holds the grapheme, the second holds
 * [CONTINUATION]. [setCell] keeps that invariant when characters overwrite each other.
 */
public class Buffer(width: Int, height: Int) {
    public var width: Int = width.coerceAtLeast(0)
        private set
    public var height: Int = height.coerceAtLeast(0)
        private set

    private var symbols: Array<String> = Array(this.width * this.height) { " " }
    private var styles: Array<Style> = Array(this.width * this.height) { Style.Default }

    public val size: Size get() = Size(width, height)

    public fun inBounds(x: Int, y: Int): Boolean = x in 0 until width && y in 0 until height

    public fun symbol(x: Int, y: Int): String = symbols[y * width + x]

    public fun style(x: Int, y: Int): Style = styles[y * width + x]

    public operator fun get(x: Int, y: Int): Cell = Cell(symbol(x, y), style(x, y))

    /** Writes one grapheme at (x, y). Out-of-bounds writes are ignored. */
    public fun setCell(x: Int, y: Int, symbol: String, style: Style) {
        if (!inBounds(x, y)) return
        // Defence in depth: control characters would be sent to the terminal as-is (escape injection).
        if (symbol.any { isControl(it.code) }) {
            val clean = symbol.filterNot { isControl(it.code) }
            return setCell(x, y, clean.ifEmpty { " " }, style)
        }
        val i = y * width + x
        val w = graphemeWidth(symbol).coerceIn(1, 2)
        // Overwriting the right half of a wide character: blank its left half.
        if (symbols[i] == CONTINUATION && x > 0) symbols[i - 1] = " "
        // Overwriting the left half of a wide character: blank its right half.
        if (x + 1 < width && symbols[i + 1] == CONTINUATION) symbols[i + 1] = " "
        if (w == 2) {
            if (x + 1 >= width) {
                symbols[i] = " "
                styles[i] = style
                return
            }
            val j = i + 1
            if (x + 2 < width && symbols[j + 1] == CONTINUATION) symbols[j + 1] = " "
            symbols[i] = symbol
            styles[i] = style
            symbols[j] = CONTINUATION
            styles[j] = style
        } else {
            symbols[i] = symbol
            styles[i] = style
        }
    }

    /** Replaces the style of a cell, keeping its symbol. */
    public fun setStyle(x: Int, y: Int, style: Style) {
        if (inBounds(x, y)) styles[y * width + x] = style
    }

    /** Layers [style] over the existing style of a cell. */
    public fun patchStyle(x: Int, y: Int, style: Style) {
        if (inBounds(x, y)) {
            val i = y * width + x
            styles[i] = styles[i] + style
        }
    }

    public fun fill(rect: Rect, symbol: String = " ", style: Style = Style.Default) {
        val r = rect.intersect(Rect(0, 0, width, height))
        for (yy in r.y until r.bottom) for (xx in r.x until r.right) setCell(xx, yy, symbol, style)
    }

    public fun clear(style: Style = Style.Default) {
        symbols.fill(" ")
        styles.fill(style)
    }

    /** Changes the size; the content is cleared. */
    public fun resize(width: Int, height: Int) {
        if (width == this.width && height == this.height) return
        this.width = width.coerceAtLeast(0)
        this.height = height.coerceAtLeast(0)
        symbols = Array(this.width * this.height) { " " }
        styles = Array(this.width * this.height) { Style.Default }
    }

    public fun copyOf(): Buffer {
        val b = Buffer(width, height)
        symbols.copyInto(b.symbols)
        styles.copyInto(b.styles)
        return b
    }

    public fun contentEquals(other: Buffer): Boolean =
        width == other.width && height == other.height &&
            symbols.contentEquals(other.symbols) && styles.contentEquals(other.styles)

    /** The text of row [y], without styles (wide characters appear once). */
    public fun row(y: Int): String = buildString {
        for (x in 0 until width) {
            val s = symbols[y * width + x]
            if (s != CONTINUATION) append(s)
        }
    }

    /** Finds the first cell where [text] starts, scanning rows top to bottom. */
    public fun find(text: String): Position? {
        for (y in 0 until height) {
            val cols = ArrayList<Int>(width)
            val sb = StringBuilder()
            for (x in 0 until width) {
                val s = symbols[y * width + x]
                if (s == CONTINUATION) continue
                repeat(s.length) { cols.add(x) }
                sb.append(s)
            }
            val i = sb.indexOf(text)
            if (i >= 0) return Position(cols[i], y)
        }
        return null
    }

    override fun toString(): String = (0 until height).joinToString("\n") { row(it) }

    public companion object {
        /** Symbol stored in the right half of a wide character. */
        public const val CONTINUATION: String = ""
    }
}
