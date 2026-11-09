package tessera.core

/** A cell position on the screen. `(0, 0)` is the top-left cell. */
public data class Position(public val x: Int, public val y: Int)

/** A size measured in terminal cells. */
public data class Size(public val width: Int, public val height: Int) {
    public val isEmpty: Boolean get() = width <= 0 || height <= 0

    public companion object {
        public val Zero: Size = Size(0, 0)
    }
}

/** Space around content, in cells. */
public data class Insets(
    public val top: Int = 0,
    public val right: Int = 0,
    public val bottom: Int = 0,
    public val left: Int = 0,
) {
    public val horizontal: Int get() = left + right
    public val vertical: Int get() = top + bottom

    public operator fun plus(other: Insets): Insets =
        Insets(top + other.top, right + other.right, bottom + other.bottom, left + other.left)

    public companion object {
        public val Zero: Insets = Insets()

        public fun all(cells: Int): Insets = Insets(cells, cells, cells, cells)

        public fun symmetric(horizontal: Int = 0, vertical: Int = 0): Insets =
            Insets(vertical, horizontal, vertical, horizontal)
    }
}

/** An axis-aligned rectangle of cells. [right] and [bottom] are exclusive. */
public data class Rect(
    public val x: Int,
    public val y: Int,
    public val width: Int,
    public val height: Int,
) {
    public val right: Int get() = x + width
    public val bottom: Int get() = y + height
    public val isEmpty: Boolean get() = width <= 0 || height <= 0
    public val size: Size get() = Size(width, height)
    public val position: Position get() = Position(x, y)

    public fun contains(px: Int, py: Int): Boolean = px >= x && py >= y && px < right && py < bottom

    public fun contains(point: Position): Boolean = contains(point.x, point.y)

    /** True when [other] lies completely inside this rectangle. */
    public fun contains(other: Rect): Boolean =
        !other.isEmpty && other.x >= x && other.y >= y && other.right <= right && other.bottom <= bottom

    public fun intersect(other: Rect): Rect {
        val l = maxOf(x, other.x)
        val t = maxOf(y, other.y)
        val r = minOf(right, other.right)
        val b = minOf(bottom, other.bottom)
        return if (r <= l || b <= t) Empty else Rect(l, t, r - l, b - t)
    }

    public fun inset(insets: Insets): Rect = Rect(
        x + insets.left,
        y + insets.top,
        (width - insets.horizontal).coerceAtLeast(0),
        (height - insets.vertical).coerceAtLeast(0),
    )

    public fun inset(cells: Int): Rect = inset(Insets.all(cells))

    public fun offset(dx: Int, dy: Int): Rect = Rect(x + dx, y + dy, width, height)

    public companion object {
        public val Empty: Rect = Rect(0, 0, 0, 0)

        public fun of(size: Size): Rect = Rect(0, 0, size.width, size.height)
    }
}
