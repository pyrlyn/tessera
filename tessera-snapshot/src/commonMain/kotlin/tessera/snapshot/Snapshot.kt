package tessera.snapshot

import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Position
import tessera.core.Style
import tessera.terminal.HeadlessTerminal
import tessera.terminal.TerminalModes
import tessera.ui.testing.UiTester

/**
 * What a terminal shows at one moment: the characters, their colors and attributes, and the cursor.
 *
 * Two snapshots are equal when they look the same. Differences nobody can see are dropped when the snapshot
 * is taken: an attribute set to `false` is the same as one never set, [Color.Default] is the same as no color,
 * and the text color of an empty cell does not count.
 *
 * [encode] writes the snapshot as readable text and [decode] reads it back without losing anything.
 */
public class Snapshot(screen: Buffer, cursor: Position? = null) {
    private val screen: Buffer = screen.asDisplayed()

    /** The cursor's cell, or null when the cursor is hidden or off the screen. */
    public val cursor: Position? = cursor?.takeIf { screen.inBounds(it.x, it.y) }

    /** The letters a decoded file used for its styles, kept so that an update changes few lines. */
    internal var letters: Map<Style, Char> = emptyMap()

    public val width: Int get() = screen.width
    public val height: Int get() = screen.height

    internal fun symbol(x: Int, y: Int): String = screen.symbol(x, y)

    internal fun style(x: Int, y: Int): Style = screen.style(x, y)

    internal fun row(y: Int): String = screen.row(y)

    /** A copy of the screen, for example to export it with `toSvg()`. */
    public fun toBuffer(): Buffer = screen.copyOf()

    /**
     * This snapshot in the `.snap` text format. Styles that [previous] also has keep the letters they have
     * there, so a snapshot file changes only where the screen did.
     */
    public fun encode(previous: Snapshot? = null): String = encodeSnapshot(this, previous?.letters.orEmpty())

    /** Compares this snapshot, the expected one, with [actual]. */
    public fun diff(actual: Snapshot): SnapshotDiff = SnapshotDiff(this, actual)

    override fun equals(other: Any?): Boolean =
        other is Snapshot && cursor == other.cursor && screen.contentEquals(other.screen)

    override fun hashCode(): Int {
        var h = 31 * width + height
        h = 31 * h + cursor.hashCode()
        for (y in 0 until height) for (x in 0 until width) {
            h = 31 * (31 * h + symbol(x, y).hashCode()) + style(x, y).hashCode()
        }
        return h
    }

    override fun toString(): String = encode()

    public companion object {
        /** Reads the `.snap` text format. Throws [IllegalArgumentException] naming the line that is wrong. */
        public fun decode(text: String): Snapshot = decodeSnapshot(text)
    }
}

/** The screen of this buffer with an optional [cursor]. */
public fun Buffer.snapshot(cursor: Position? = null): Snapshot = Snapshot(this, cursor)

/** The current screen and cursor of the UI under test. */
public fun UiTester.snapshot(): Snapshot {
    val screen = render()
    return Snapshot(screen, cursor)
}

/**
 * What a real terminal of the current size would show after everything the app has written. After
 * [HeadlessTerminal.stop] this is still the app's last screen, not the shell's that comes back with it.
 */
public fun HeadlessTerminal.snapshot(): Snapshot {
    val screen = TerminalScreen(size().width, size().height)
    screen.feed(if (started) output else output.removeSuffix(TerminalModes.leave(options)))
    return screen.snapshot()
}

private fun Buffer.asDisplayed(): Buffer {
    val out = Buffer(width, height)
    for (y in 0 until height) {
        var x = 0
        while (x < width) {
            // An empty symbol that is not the second half of a wide character shows as a blank cell.
            val symbol = symbol(x, y).ifEmpty { " " }
            out.setCell(x, y, symbol, style(x, y).asDisplayed(symbol))
            // The terminal draws both halves of a wide character with the style of the first.
            x += if (out.isWide(x, y)) 2 else 1
        }
    }
    return out
}

internal fun Buffer.isWide(x: Int, y: Int): Boolean = x + 1 < width && symbol(x + 1, y) == Buffer.CONTINUATION

/** This style without the properties that make no visible difference on [symbol]. */
internal fun Style.asDisplayed(symbol: String): Style {
    val blank = symbol == " " && !isUnderline && !isStrikethrough && !isReverse
    val background = bg.takeUnless { it == Color.Default }
    if (blank) return if (background == null) Style.Default else Style(bg = background)
    return Style(
        fg = fg.takeUnless { it == Color.Default },
        bg = background,
        bold = true.takeIf { isBold },
        dim = true.takeIf { isDim },
        italic = true.takeIf { isItalic },
        underline = true.takeIf { isUnderline },
        reverse = true.takeIf { isReverse },
        strikethrough = true.takeIf { isStrikethrough },
    )
}
