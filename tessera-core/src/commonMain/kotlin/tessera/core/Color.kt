package tessera.core

/** How many colors the output may use. */
public enum class ColorDepth {
    /** No color at all (`NO_COLOR`, dumb terminals). Text attributes still work. */
    None,

    /** The 16 colors of the user's terminal theme. Works everywhere and follows the user's palette. */
    Ansi16,

    /** The xterm 256-color palette. */
    Indexed256,

    /** 24-bit RGB. */
    TrueColor,
}

/**
 * A terminal color.
 *
 * Prefer [Default] and the 16 [Ansi] colors: they are drawn with the user's own terminal theme, so the UI
 * looks native in every terminal, light or dark. [Indexed] and [Rgb] are downsampled automatically when
 * the terminal can't show them (see [downsample]).
 */
public sealed class Color {
    /** The terminal's default foreground or background color. */
    public data object Default : Color()

    /** One of the 16 theme colors: 0–7 normal, 8–15 bright. */
    public data class Ansi(public val index: Int) : Color() {
        init {
            require(index in 0..15) { "ANSI color index must be in 0..15, was $index" }
        }
    }

    /** One of the 256 xterm palette colors. */
    public data class Indexed(public val index: Int) : Color() {
        init {
            require(index in 0..255) { "Indexed color must be in 0..255, was $index" }
        }
    }

    /** A 24-bit color. */
    public data class Rgb(public val r: Int, public val g: Int, public val b: Int) : Color() {
        init {
            require(r in 0..255 && g in 0..255 && b in 0..255) { "RGB components must be in 0..255" }
        }

        public fun toHex(): String = "#" + hex2(r) + hex2(g) + hex2(b)
    }

    public companion object {
        public val Black: Color = Ansi(0)
        public val Red: Color = Ansi(1)
        public val Green: Color = Ansi(2)
        public val Yellow: Color = Ansi(3)
        public val Blue: Color = Ansi(4)
        public val Magenta: Color = Ansi(5)
        public val Cyan: Color = Ansi(6)
        public val White: Color = Ansi(7)
        public val BrightBlack: Color = Ansi(8)
        public val BrightRed: Color = Ansi(9)
        public val BrightGreen: Color = Ansi(10)
        public val BrightYellow: Color = Ansi(11)
        public val BrightBlue: Color = Ansi(12)
        public val BrightMagenta: Color = Ansi(13)
        public val BrightCyan: Color = Ansi(14)
        public val BrightWhite: Color = Ansi(15)

        public fun ansi(index: Int): Color = Ansi(index)

        public fun indexed(index: Int): Color = Indexed(index)

        public fun rgb(r: Int, g: Int, b: Int): Color = Rgb(r, g, b)

        /** Parses `#rrggbb`, `rrggbb` or `#rgb`. */
        public fun hex(value: String): Color {
            val s = value.removePrefix("#")
            val full = when (s.length) {
                3 -> buildString { s.forEach { append(it).append(it) } }
                6 -> s
                else -> throw IllegalArgumentException("Not a hex color: $value")
            }
            require(full.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) { "Not a hex color: $value" }
            val v = full.toInt(16)
            return Rgb((v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF)
        }
    }
}

private fun hex2(v: Int): String = v.toString(16).padStart(2, '0')

/** Reference RGB values of the 16 ANSI colors (xterm defaults), used only for downsampling. */
private val ANSI_REFERENCE: Array<IntArray> = arrayOf(
    intArrayOf(0, 0, 0), intArrayOf(205, 0, 0), intArrayOf(0, 205, 0), intArrayOf(205, 205, 0),
    intArrayOf(0, 0, 238), intArrayOf(205, 0, 205), intArrayOf(0, 205, 205), intArrayOf(229, 229, 229),
    intArrayOf(127, 127, 127), intArrayOf(255, 0, 0), intArrayOf(0, 255, 0), intArrayOf(255, 255, 0),
    intArrayOf(92, 92, 255), intArrayOf(255, 0, 255), intArrayOf(0, 255, 255), intArrayOf(255, 255, 255),
)

private val CUBE_LEVELS: IntArray = intArrayOf(0, 95, 135, 175, 215, 255)

/** RGB value of an xterm 256-palette entry. */
public fun indexedToRgb(index: Int): Color.Rgb {
    require(index in 0..255)
    return when {
        index < 16 -> ANSI_REFERENCE[index].let { Color.Rgb(it[0], it[1], it[2]) }
        index < 232 -> {
            val i = index - 16
            Color.Rgb(CUBE_LEVELS[i / 36], CUBE_LEVELS[(i / 6) % 6], CUBE_LEVELS[i % 6])
        }
        else -> (8 + 10 * (index - 232)).let { Color.Rgb(it, it, it) }
    }
}

private fun distance(r1: Int, g1: Int, b1: Int, r2: Int, g2: Int, b2: Int): Int {
    // "Redmean" weighting: cheap and close enough to perceptual distance for palette matching.
    val rm = (r1 + r2) / 2
    val dr = r1 - r2
    val dg = g1 - g2
    val db = b1 - b2
    return (((512 + rm) * dr * dr) shr 8) + 4 * dg * dg + (((767 - rm) * db * db) shr 8)
}

private fun nearestAnsi(c: Color.Rgb): Color.Ansi {
    var best = 0
    var bestD = Int.MAX_VALUE
    for (i in ANSI_REFERENCE.indices) {
        val ref = ANSI_REFERENCE[i]
        val d = distance(c.r, c.g, c.b, ref[0], ref[1], ref[2])
        if (d < bestD) {
            bestD = d
            best = i
        }
    }
    return Color.Ansi(best)
}

private fun nearestIndexed(c: Color.Rgb): Color.Indexed {
    fun level(v: Int): Int = CUBE_LEVELS.indices.minByOrNull { kotlin.math.abs(CUBE_LEVELS[it] - v) } ?: 0
    val ri = level(c.r)
    val gi = level(c.g)
    val bi = level(c.b)
    val cube = 16 + 36 * ri + 6 * gi + bi
    val cubeD = distance(c.r, c.g, c.b, CUBE_LEVELS[ri], CUBE_LEVELS[gi], CUBE_LEVELS[bi])
    val avg = (c.r + c.g + c.b) / 3
    val grayIndex = ((avg - 8 + 5) / 10).coerceIn(0, 23)
    val gv = 8 + 10 * grayIndex
    val grayD = distance(c.r, c.g, c.b, gv, gv, gv)
    return Color.Indexed(if (grayD < cubeD) 232 + grayIndex else cube)
}

/**
 * Returns a color that a terminal with [depth] can show. [ColorDepth.None] maps everything to [Color.Default];
 * the renderer then emits no color codes at all.
 */
public fun Color.downsample(depth: ColorDepth): Color = when (depth) {
    ColorDepth.None -> Color.Default
    ColorDepth.TrueColor -> this
    ColorDepth.Indexed256 -> when (this) {
        is Color.Rgb -> nearestIndexed(this)
        else -> this
    }
    ColorDepth.Ansi16 -> when (this) {
        is Color.Indexed -> if (index < 16) Color.Ansi(index) else nearestAnsi(indexedToRgb(index))
        is Color.Rgb -> nearestAnsi(this)
        else -> this
    }
}
