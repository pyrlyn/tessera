package tessera.core

/**
 * Colors and attributes of a cell.
 *
 * Every property is optional: `null` means "not set". Styles layer with [plus], where the right-hand side
 * wins for every property it sets: `theme.muted + Style(bold = true)`.
 *
 * Only [bold], [underline] and [reverse] work in every terminal. [dim], [italic] and [strikethrough] are
 * widely supported but not universal, so the built-in themes don't rely on them.
 */
public data class Style(
    public val fg: Color? = null,
    public val bg: Color? = null,
    public val bold: Boolean? = null,
    public val dim: Boolean? = null,
    public val italic: Boolean? = null,
    public val underline: Boolean? = null,
    public val reverse: Boolean? = null,
    public val strikethrough: Boolean? = null,
) {
    /** Layers [other] over this style: every property set in [other] replaces the one here. */
    public operator fun plus(other: Style?): Style {
        if (other == null || other == Default) return this
        if (this == Default) return other
        return Style(
            fg = other.fg ?: fg,
            bg = other.bg ?: bg,
            bold = other.bold ?: bold,
            dim = other.dim ?: dim,
            italic = other.italic ?: italic,
            underline = other.underline ?: underline,
            reverse = other.reverse ?: reverse,
            strikethrough = other.strikethrough ?: strikethrough,
        )
    }

    public val isBold: Boolean get() = bold == true
    public val isDim: Boolean get() = dim == true
    public val isItalic: Boolean get() = italic == true
    public val isUnderline: Boolean get() = underline == true
    public val isReverse: Boolean get() = reverse == true
    public val isStrikethrough: Boolean get() = strikethrough == true

    public companion object {
        public val Default: Style = Style()
        public val Bold: Style = Style(bold = true)
        public val Underline: Style = Style(underline = true)
        public val Reverse: Style = Style(reverse = true)

        public fun fg(color: Color): Style = Style(fg = color)

        public fun bg(color: Color): Style = Style(bg = color)
    }
}
