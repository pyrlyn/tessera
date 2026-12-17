package tessera.core

/**
 * The symbols widgets draw with. [Unicode] uses only characters every mainstream monospace font ships
 * (box drawing, block elements and a few geometric shapes); [Ascii] works on any terminal and any locale.
 */
public data class Glyphs(
    public val check: String,
    public val cross: String,
    public val bullet: String,
    public val bulletEmpty: String,
    public val pointer: String,
    public val prompt: String,
    public val diamond: String,
    public val dot: String,
    public val ellipsis: String,
    public val arrowUp: String,
    public val arrowDown: String,
    public val arrowLeft: String,
    public val arrowRight: String,
    public val enter: String,
    public val triangleUp: String,
    public val triangleDown: String,
    public val triangleRight: String,
    /** Nine steps of vertical fill, from empty to full (sparklines, bar charts). */
    public val verticalEighths: List<String>,
    /** Nine steps of horizontal fill, from empty to full (smooth progress bars). */
    public val horizontalEighths: List<String>,
    public val barFull: String,
    public val barEmpty: String,
    public val shadeLight: String,
    public val shadeMedium: String,
    public val block: String,
    public val scrollTrack: String,
    public val scrollThumb: String,
    /** Marks the start edge of a focused filled button: `› Deploy ‹`. */
    public val focusStart: String = "›",
    /** Marks the end edge of a focused filled button. */
    public val focusEnd: String = "‹",
) {
    init {
        require(verticalEighths.size == 9 && horizontalEighths.size == 9) { "Eighths need 9 steps (0..8)" }
    }

    public companion object {
        public val Unicode: Glyphs = Glyphs(
            check = "✓", cross = "✗", bullet = "●", bulletEmpty = "○", pointer = "▸", prompt = "›",
            diamond = "◆", dot = "·", ellipsis = "…",
            arrowUp = "↑", arrowDown = "↓", arrowLeft = "←", arrowRight = "→", enter = "↵",
            triangleUp = "▴", triangleDown = "▾", triangleRight = "▸",
            verticalEighths = listOf(" ", "▁", "▂", "▃", "▄", "▅", "▆", "▇", "█"),
            horizontalEighths = listOf(" ", "▏", "▎", "▍", "▌", "▋", "▊", "▉", "█"),
            barFull = "━", barEmpty = "─", shadeLight = "░", shadeMedium = "▒", block = "█",
            scrollTrack = "│", scrollThumb = "┃",
        )

        public val Ascii: Glyphs = Glyphs(
            check = "v", cross = "x", bullet = "*", bulletEmpty = "o", pointer = ">", prompt = ">",
            diamond = "*", dot = ".", ellipsis = "...",
            arrowUp = "^", arrowDown = "v", arrowLeft = "<", arrowRight = ">", enter = "<-",
            triangleUp = "^", triangleDown = "v", triangleRight = ">",
            verticalEighths = listOf(" ", ".", ".", "_", "_", "=", "=", "#", "#"),
            horizontalEighths = listOf(" ", " ", " ", " ", "#", "#", "#", "#", "#"),
            barFull = "=", barEmpty = "-", shadeLight = ".", shadeMedium = ":", block = "#",
            scrollTrack = "|", scrollThumb = "#", focusStart = ">", focusEnd = "<",
        )
    }
}

/** Characters of a box border. */
public data class BorderStyle(
    public val topLeft: String,
    public val topRight: String,
    public val bottomLeft: String,
    public val bottomRight: String,
    public val horizontal: String,
    public val vertical: String,
    /** `├`: a divider meeting the left edge. */
    public val teeLeft: String,
    /** `┤`: a divider meeting the right edge. */
    public val teeRight: String,
    /** `┬`: a divider meeting the top edge. */
    public val teeTop: String,
    /** `┴`: a divider meeting the bottom edge. */
    public val teeBottom: String,
    public val cross: String,
) {
    public val isVisible: Boolean get() = this !== None

    public companion object {
        public val Rounded: BorderStyle = BorderStyle("╭", "╮", "╰", "╯", "─", "│", "├", "┤", "┬", "┴", "┼")
        public val Single: BorderStyle = BorderStyle("┌", "┐", "└", "┘", "─", "│", "├", "┤", "┬", "┴", "┼")
        public val Double: BorderStyle = BorderStyle("╔", "╗", "╚", "╝", "═", "║", "╠", "╣", "╦", "╩", "╬")
        public val Heavy: BorderStyle = BorderStyle("┏", "┓", "┗", "┛", "━", "┃", "┣", "┫", "┳", "┻", "╋")
        public val Ascii: BorderStyle = BorderStyle("+", "+", "+", "+", "-", "|", "+", "+", "+", "+", "+")

        /** Draws nothing and takes no space. */
        public val None: BorderStyle = BorderStyle("", "", "", "", "", "", "", "", "", "", "")
    }
}
