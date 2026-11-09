package tessera.core

// Display width of text in terminal cells (a compact wcwidth): combining marks are 0 cells,
// East Asian wide/fullwidth characters and emoji are 2, everything else is 1.

private val ZERO_WIDTH: IntArray = intArrayOf(
    0x0300, 0x036F, 0x0483, 0x0489, 0x0591, 0x05BD, 0x05BF, 0x05BF, 0x05C1, 0x05C2, 0x05C4, 0x05C5,
    0x05C7, 0x05C7, 0x0610, 0x061A, 0x064B, 0x065F, 0x0670, 0x0670, 0x06D6, 0x06DC, 0x06DF, 0x06E4,
    0x06E7, 0x06E8, 0x06EA, 0x06ED, 0x0711, 0x0711, 0x0730, 0x074A, 0x07A6, 0x07B0, 0x07EB, 0x07F3,
    0x0816, 0x0819, 0x081B, 0x0823, 0x0825, 0x0827, 0x0829, 0x082D, 0x0859, 0x085B, 0x08D3, 0x08E1,
    0x08E3, 0x0902, 0x093A, 0x093A, 0x093C, 0x093C, 0x0941, 0x0948, 0x094D, 0x094D, 0x0951, 0x0957,
    0x0962, 0x0963, 0x0981, 0x0981, 0x09BC, 0x09BC, 0x09C1, 0x09C4, 0x09CD, 0x09CD, 0x09E2, 0x09E3,
    0x0A01, 0x0A02, 0x0A3C, 0x0A3C, 0x0A41, 0x0A51, 0x0A70, 0x0A71, 0x0A75, 0x0A75, 0x0A81, 0x0A82,
    0x0ABC, 0x0ABC, 0x0AC1, 0x0AC8, 0x0ACD, 0x0ACD, 0x0AE2, 0x0AE3, 0x0E31, 0x0E31, 0x0E34, 0x0E3A,
    0x0E47, 0x0E4E, 0x0EB1, 0x0EB1, 0x0EB4, 0x0EBC, 0x0EC8, 0x0ECD, 0x1160, 0x11FF, 0x1AB0, 0x1AFF,
    0x1DC0, 0x1DFF, 0x200B, 0x200F, 0x2028, 0x202E, 0x2060, 0x2064, 0x20D0, 0x20FF, 0x302A, 0x302D,
    0x3099, 0x309A, 0xFE00, 0xFE0F, 0xFE20, 0xFE2F, 0xFEFF, 0xFEFF, 0x1F3FB, 0x1F3FF, 0xE0000, 0xE007F,
    0xE0100, 0xE01EF,
)

private val WIDE: IntArray = intArrayOf(
    0x1100, 0x115F, 0x231A, 0x231B, 0x2329, 0x232A, 0x23E9, 0x23EC, 0x23F0, 0x23F0, 0x23F3, 0x23F3,
    0x25FD, 0x25FE, 0x2614, 0x2615, 0x2648, 0x2653, 0x267F, 0x267F, 0x2693, 0x2693, 0x26A1, 0x26A1,
    0x26AA, 0x26AB, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26CE, 0x26CE, 0x26D4, 0x26D4, 0x26EA, 0x26EA,
    0x26F2, 0x26F3, 0x26F5, 0x26F5, 0x26FA, 0x26FA, 0x26FD, 0x26FD, 0x2705, 0x2705, 0x270A, 0x270B,
    0x2728, 0x2728, 0x274C, 0x274C, 0x274E, 0x274E, 0x2753, 0x2755, 0x2757, 0x2757, 0x2795, 0x2797,
    0x27B0, 0x27B0, 0x27BF, 0x27BF, 0x2B1B, 0x2B1C, 0x2B50, 0x2B50, 0x2B55, 0x2B55, 0x2E80, 0x303E,
    0x3041, 0x33FF, 0x3400, 0x4DBF, 0x4E00, 0x9FFF, 0xA000, 0xA4CF, 0xA960, 0xA97F, 0xAC00, 0xD7A3,
    0xF900, 0xFAFF, 0xFE10, 0xFE19, 0xFE30, 0xFE6F, 0xFF00, 0xFF60, 0xFFE0, 0xFFE6, 0x16FE0, 0x16FE4,
    0x17000, 0x18CD5, 0x1B000, 0x1B2FF, 0x1F004, 0x1F004, 0x1F0CF, 0x1F0CF, 0x1F18E, 0x1F18E,
    0x1F191, 0x1F19A, 0x1F200, 0x1F202, 0x1F210, 0x1F23B, 0x1F240, 0x1F248, 0x1F250, 0x1F251,
    0x1F260, 0x1F265, 0x1F300, 0x1F320, 0x1F32D, 0x1F335, 0x1F337, 0x1F37C, 0x1F37E, 0x1F393,
    0x1F3A0, 0x1F3CA, 0x1F3CF, 0x1F3D3, 0x1F3E0, 0x1F3F0, 0x1F3F4, 0x1F3F4, 0x1F3F8, 0x1F43E,
    0x1F440, 0x1F440, 0x1F442, 0x1F4FC, 0x1F4FF, 0x1F53D, 0x1F54B, 0x1F54E, 0x1F550, 0x1F567,
    0x1F57A, 0x1F57A, 0x1F595, 0x1F596, 0x1F5A4, 0x1F5A4, 0x1F5FB, 0x1F64F, 0x1F680, 0x1F6C5,
    0x1F6CC, 0x1F6CC, 0x1F6D0, 0x1F6D2, 0x1F6D5, 0x1F6D7, 0x1F6DC, 0x1F6DF, 0x1F6EB, 0x1F6EC,
    0x1F6F4, 0x1F6FC, 0x1F7E0, 0x1F7EB, 0x1F7F0, 0x1F7F0, 0x1F90C, 0x1F93A, 0x1F93C, 0x1F945,
    0x1F947, 0x1F9FF, 0x1FA70, 0x1FAFF, 0x20000, 0x2FFFD, 0x30000, 0x3FFFD,
)

private fun inRanges(table: IntArray, cp: Int): Boolean {
    var lo = 0
    var hi = table.size / 2 - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val start = table[mid * 2]
        val end = table[mid * 2 + 1]
        when {
            cp < start -> hi = mid - 1
            cp > end -> lo = mid + 1
            else -> return true
        }
    }
    return false
}

/** Code point at UTF-16 index [index] of [text] (combines surrogate pairs). */
public fun codePointAt(text: CharSequence, index: Int): Int {
    val c = text[index]
    if (c.isHighSurrogate() && index + 1 < text.length) {
        val d = text[index + 1]
        if (d.isLowSurrogate()) return ((c.code - 0xD800) shl 10) + (d.code - 0xDC00) + 0x10000
    }
    return c.code
}

/** Number of UTF-16 chars used by [codePoint]. */
public fun charCount(codePoint: Int): Int = if (codePoint >= 0x10000) 2 else 1

/** Cells taken by a single code point: 0 for control and combining characters, 2 for wide ones, else 1. */
public fun codePointWidth(codePoint: Int): Int = when {
    codePoint < 0x20 || codePoint in 0x7F..0x9F -> 0
    codePoint < 0x7F -> 1
    inRanges(ZERO_WIDTH, codePoint) -> 0
    inRanges(WIDE, codePoint) -> 2
    else -> 1
}

private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

private fun extendsCluster(cp: Int): Boolean =
    cp == 0x200D || (cp >= 0x300 && codePointWidth(cp) == 0 && cp >= 0x20)

private fun isAsciiPrintable(text: CharSequence): Boolean {
    for (c in text) if (c.code < 0x20 || c.code > 0x7E) return false
    return true
}

/**
 * Splits text into user-perceived characters: a base character plus combining marks, variation selectors,
 * skin-tone modifiers and zero-width-joiner sequences; flag emoji (regional indicator pairs) stay together.
 */
public fun String.graphemes(): List<String> {
    if (isAsciiPrintable(this)) return map { it.toString() }
    val out = ArrayList<String>(length)
    val current = StringBuilder()
    var previous = -1
    var riCount = 0
    var i = 0
    while (i < length) {
        val cp = codePointAt(this, i)
        val n = charCount(cp)
        val joins = current.isNotEmpty() && (
            extendsCluster(cp) ||
                // A zero-width joiner only links pictographs (👩‍💻); anything else, controls above all, starts anew.
                (previous == 0x200D && isPictographic(cp)) ||
                (isRegionalIndicator(cp) && isRegionalIndicator(previous) && riCount % 2 == 1)
            )
        if (!joins && current.isNotEmpty()) {
            out.add(current.toString())
            current.clear()
            riCount = 0
        }
        current.append(this, i, i + n)
        if (isRegionalIndicator(cp)) riCount++
        previous = cp
        i += n
    }
    if (current.isNotEmpty()) out.add(current.toString())
    return out
}

private fun isPictographic(cp: Int): Boolean =
    cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF || cp in 0x2B00..0x2BFF || cp == 0x2640 || cp == 0x2642

/** Whether [cp] is a C0/C1 control character or DEL, which must never reach the terminal as text. */
internal fun isControl(cp: Int): Boolean = cp < 0x20 || cp in 0x7F..0x9F

/** Cells taken by one grapheme (as produced by [graphemes]). */
public fun graphemeWidth(grapheme: String): Int {
    if (grapheme.isEmpty()) return 0
    val cp = codePointAt(grapheme, 0)
    if (isRegionalIndicator(cp)) return if (grapheme.length >= 4) 2 else 1
    return codePointWidth(cp)
}

/** Display width of this text in terminal cells. Control characters count as 0. */
public fun String.displayWidth(): Int {
    if (isAsciiPrintable(this)) return length
    var w = 0
    for (g in graphemes()) w += graphemeWidth(g)
    return w
}

/**
 * Cuts the text to at most [maxWidth] cells, ending with [ellipsis] when something was removed.
 * Wide characters are never split.
 */
public fun String.truncateToWidth(maxWidth: Int, ellipsis: String = "…"): String {
    if (maxWidth <= 0) return ""
    if (displayWidth() <= maxWidth) return this
    val ellipsisWidth = ellipsis.displayWidth()
    val budget = maxWidth - ellipsisWidth
    if (budget < 0) return ellipsis.takeWidth(maxWidth)
    return takeWidth(budget) + ellipsis
}

/** The longest prefix whose display width is at most [maxWidth]. */
public fun String.takeWidth(maxWidth: Int): String {
    if (maxWidth <= 0) return ""
    val sb = StringBuilder()
    var w = 0
    for (g in graphemes()) {
        val gw = graphemeWidth(g)
        if (w + gw > maxWidth) break
        sb.append(g)
        w += gw
    }
    return sb.toString()
}

/** Removes the first [cells] cells of display width (used for horizontal scrolling). */
public fun String.dropWidth(cells: Int): String {
    if (cells <= 0) return this
    var w = 0
    val gs = graphemes()
    var i = 0
    while (i < gs.size && w < cells) {
        w += graphemeWidth(gs[i])
        i++
    }
    val rest = gs.subList(i, gs.size).joinToString("")
    // A wide character cut in half leaves a blank cell.
    return if (w > cells) " $rest" else rest
}

/** Pads with spaces on the right up to [width] cells (no truncation). */
public fun String.padDisplayEnd(width: Int): String {
    val w = displayWidth()
    return if (w >= width) this else this + " ".repeat(width - w)
}

/** Pads with spaces on the left up to [width] cells (no truncation). */
public fun String.padDisplayStart(width: Int): String {
    val w = displayWidth()
    return if (w >= width) this else " ".repeat(width - w) + this
}

/**
 * Word-wraps the text into lines of at most [width] cells. Explicit `\n` starts a new line; words longer
 * than [width] are broken by characters.
 */
public fun String.wrapToWidth(width: Int): List<String> {
    if (width <= 0) return emptyList()
    val lines = ArrayList<String>()
    for (paragraph in split('\n')) {
        if (paragraph.isEmpty()) {
            lines.add("")
            continue
        }
        val line = StringBuilder()
        var lineWidth = 0
        var hasWord = false // whether a word was placed on the current line (spaces go between words)
        // Leading spaces are indentation: keep them on the first line when they leave room for text.
        val indent = paragraph.length - paragraph.trimStart(' ').length
        if (indent in 1 until width) {
            line.append(" ".repeat(indent))
            lineWidth = indent
        }
        fun flush() {
            lines.add(line.toString())
            line.clear()
            lineWidth = 0
            hasWord = false
        }
        for (word in paragraph.trimStart(' ').split(' ')) {
            val ww = word.displayWidth()
            val sep = if (hasWord) 1 else 0
            if (lineWidth + sep + ww <= width) {
                if (hasWord) line.append(' ')
                line.append(word)
                lineWidth += sep + ww
                hasWord = true
                continue
            }
            // Extra spaces that don't fit at the end of a line are dropped, not wrapped to an empty line.
            if (word.isEmpty()) continue
            if (lineWidth > 0) flush()
            if (ww <= width) {
                line.append(word)
                lineWidth = ww
            } else {
                for (g in word.graphemes()) {
                    val gw = graphemeWidth(g)
                    if (lineWidth > 0 && lineWidth + gw > width) flush()
                    line.append(g)
                    lineWidth += gw
                }
            }
            hasWord = true
        }
        lines.add(line.toString())
    }
    return lines
}
