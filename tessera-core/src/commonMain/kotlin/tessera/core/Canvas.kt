package tessera.core

/**
 * A drawing surface over a region of a [Buffer]. Coordinates are relative to [area]; anything outside
 * [clip] is silently dropped, so widgets can draw without bounds checks.
 *
 * Text and symbols drawn without a background keep the background already in the cell, so a widget can
 * paint a selection bar first and then draw text over it. [fill] replaces cells completely.
 */
public class Canvas(
    public val buffer: Buffer,
    /** The region this canvas covers, in absolute screen coordinates. */
    public val area: Rect,
    clip: Rect = area,
) {
    /** Absolute region that may be modified. */
    public val clip: Rect = clip.intersect(Rect(0, 0, buffer.width, buffer.height))

    public val width: Int get() = area.width
    public val height: Int get() = area.height

    /** This canvas' own bounds in local coordinates: `(0, 0, width, height)`. */
    public val bounds: Rect get() = Rect(0, 0, area.width, area.height)

    /** A canvas for a sub-region (local coordinates); it is clipped by this canvas. */
    public fun sub(x: Int, y: Int, width: Int, height: Int): Canvas {
        val r = Rect(area.x + x, area.y + y, width.coerceAtLeast(0), height.coerceAtLeast(0))
        return Canvas(buffer, r, clip.intersect(r))
    }

    public fun sub(rect: Rect): Canvas = sub(rect.x, rect.y, rect.width, rect.height)

    /** Converts a local position to absolute screen coordinates. */
    public fun absolute(x: Int, y: Int): Position = Position(area.x + x, area.y + y)

    public fun isVisible(x: Int, y: Int): Boolean = clip.contains(area.x + x, area.y + y)

    /** Draws one grapheme at (x, y). Keeps the cell's background unless [style] sets one. */
    public fun put(x: Int, y: Int, symbol: String, style: Style = Style.Default) {
        val ax = area.x + x
        val ay = area.y + y
        if (!clip.contains(ax, ay)) return
        val wide = graphemeWidth(symbol) == 2
        val sym = if (wide && !clip.contains(ax + 1, ay)) " " else symbol
        buffer.setCell(ax, ay, sym, resolve(ax, ay, style))
    }

    private fun resolve(ax: Int, ay: Int, style: Style): Style =
        if (style.bg == null) {
            val existing = buffer.style(ax, ay).bg
            if (existing == null) style else style.copy(bg = existing)
        } else {
            style
        }

    /**
     * Draws a single line of text starting at (x, y), stopping at [maxWidth] cells or the canvas edge.
     * Control characters are skipped. Returns the number of cells advanced.
     */
    public fun text(x: Int, y: Int, text: String, style: Style = Style.Default, maxWidth: Int = Int.MAX_VALUE): Int {
        val limit = if (maxWidth == Int.MAX_VALUE) width else minOf(width, x + maxWidth.coerceAtLeast(0))
        var cx = x
        for (g in text.graphemes()) {
            val w = graphemeWidth(g)
            if (w == 0) continue
            if (cx + w > limit) break
            if (cx >= 0) put(cx, y, g, style) else if (cx + w > 0) put(0, y, " ", style)
            cx += w
        }
        return cx - x
    }

    /** Draws a styled [line]; each span is layered over [base]. Returns the number of cells advanced. */
    public fun line(x: Int, y: Int, line: Line, base: Style = Style.Default, maxWidth: Int = Int.MAX_VALUE): Int {
        var cx = x
        val end = if (maxWidth == Int.MAX_VALUE) Int.MAX_VALUE else x + maxWidth.coerceAtLeast(0)
        for (span in line.spans) {
            val remaining = if (end == Int.MAX_VALUE) Int.MAX_VALUE else end - cx
            if (remaining <= 0) break
            cx += text(cx, y, span.text, base + span.style, remaining)
        }
        return cx - x
    }

    /** Fills [rect] (local) with [symbol], replacing symbols and styles. */
    public fun fill(rect: Rect = bounds, symbol: String = " ", style: Style = Style.Default) {
        val r = Rect(area.x + rect.x, area.y + rect.y, rect.width, rect.height).intersect(clip)
        for (yy in r.y until r.bottom) for (xx in r.x until r.right) buffer.setCell(xx, yy, symbol, style)
    }

    /** Layers [style] over the cells of [rect] (local), keeping their symbols. */
    public fun paint(rect: Rect = bounds, style: Style) {
        val r = Rect(area.x + rect.x, area.y + rect.y, rect.width, rect.height).intersect(clip)
        for (yy in r.y until r.bottom) for (xx in r.x until r.right) buffer.patchStyle(xx, yy, style)
    }

    public fun hline(x: Int, y: Int, length: Int, symbol: String, style: Style = Style.Default) {
        for (i in 0 until length) put(x + i, y, symbol, style)
    }

    public fun vline(x: Int, y: Int, length: Int, symbol: String, style: Style = Style.Default) {
        for (i in 0 until length) put(x, y + i, symbol, style)
    }

    /** Draws a border along the edges of [rect] (local). Needs at least 2×2 cells. */
    public fun border(rect: Rect = bounds, border: BorderStyle, style: Style = Style.Default) {
        if (border === BorderStyle.None || rect.width < 2 || rect.height < 2) return
        val l = rect.x
        val t = rect.y
        val r = rect.right - 1
        val b = rect.bottom - 1
        put(l, t, border.topLeft, style)
        put(r, t, border.topRight, style)
        put(l, b, border.bottomLeft, style)
        put(r, b, border.bottomRight, style)
        hline(l + 1, t, rect.width - 2, border.horizontal, style)
        hline(l + 1, b, rect.width - 2, border.horizontal, style)
        vline(l, t + 1, rect.height - 2, border.vertical, style)
        vline(r, t + 1, rect.height - 2, border.vertical, style)
    }
}
