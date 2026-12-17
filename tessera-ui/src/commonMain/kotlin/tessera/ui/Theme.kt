package tessera.ui

import tessera.core.BorderStyle
import tessera.core.Color
import tessera.core.ColorDepth
import tessera.core.Glyphs
import tessera.core.Style
import tessera.terminal.Capabilities

/** The meaning of a colored element; widgets map it to a theme style with [Theme.intent]. */
public enum class Intent { Neutral, Accent, Info, Success, Warning, Danger }

/**
 * Styles and symbols shared by all widgets.
 *
 * [Default] uses only the terminal's default colors and the 16 ANSI colors, so it adopts the user's own
 * color scheme and stays readable on dark and light backgrounds. Colored backgrounds always come with an
 * explicit foreground ([onAccent]), never the default one, so contrast does not depend on the theme.
 */
public data class Theme(
    public val text: Style = Style.Default,
    /** Less important text: hints, labels, units, placeholders. */
    public val muted: Style = Style.fg(Color.BrightBlack),
    /**
     * Disabled controls: their labels, frames, marks and fills. It defaults to the same color as [muted]
     * but is its own role, so a theme can tell "secondary" and "unavailable" apart.
     */
    public val disabled: Style = Style.fg(Color.BrightBlack),
    public val strong: Style = Style.Bold,
    public val accent: Style = Style.fg(Color.Magenta),
    public val accentStrong: Style = Style(fg = Color.Magenta, bold = true),
    /** Text drawn on an accent background (filled buttons, selection, badges). */
    public val onAccent: Style = Style(fg = Color.Black, bg = Color.Magenta),
    public val info: Style = Style.fg(Color.Cyan),
    public val success: Style = Style.fg(Color.Green),
    public val warning: Style = Style.fg(Color.Yellow),
    public val danger: Style = Style.fg(Color.Red),
    public val border: Style = Style.fg(Color.BrightBlack),
    public val borderFocused: Style = Style.fg(Color.Magenta),
    public val title: Style = Style.Bold,
    /** The highlighted row of a focused list, table or menu. */
    public val selection: Style = Style(fg = Color.Black, bg = Color.Magenta),
    /** The highlighted row of a list that does not have focus. */
    public val selectionInactive: Style = Style(fg = Color.Magenta, bold = true),
    /** Raised surfaces such as a status bar: reverse video works with every color scheme. */
    public val surface: Style = Style(reverse = true),
    public val glyphs: Glyphs = Glyphs.Unicode,
    public val borderStyle: BorderStyle = BorderStyle.Rounded,
) {
    /** The foreground style for [intent]. */
    public fun intent(intent: Intent): Style = when (intent) {
        Intent.Neutral -> text
        Intent.Accent -> accent
        Intent.Info -> info
        Intent.Success -> success
        Intent.Warning -> warning
        Intent.Danger -> danger
    }

    /**
     * A solid style for [intent]: colored background with black text. With [Mono] it falls back to reverse
     * video.
     */
    public fun intentFilled(intent: Intent): Style {
        val fg = intent(intent).fg
        return when {
            fg == null || fg == Color.Default -> Style(reverse = true, bold = true)
            else -> Style(fg = Color.Black, bg = fg, bold = true)
        }
    }

    public companion object {
        public val Default: Theme = Theme()

        /** No colors at all: emphasis with bold, underline and reverse video only (`NO_COLOR`). */
        public val Mono: Theme = Theme(
            text = Style.Default,
            muted = Style.Default,
            disabled = Style.Default,
            strong = Style.Bold,
            accent = Style.Bold,
            accentStrong = Style(bold = true),
            onAccent = Style(reverse = true),
            info = Style.Default,
            success = Style.Default,
            warning = Style.Bold,
            danger = Style.Bold,
            border = Style.Default,
            borderFocused = Style.Bold,
            title = Style.Bold,
            selection = Style(reverse = true),
            selectionInactive = Style(underline = true),
            surface = Style(reverse = true),
        )

        /** The theme that suits [capabilities]: [Mono] without colors, ASCII symbols without Unicode. */
        public fun forCapabilities(capabilities: Capabilities, base: Theme = Default): Theme {
            var t = if (capabilities.colorDepth == ColorDepth.None) Mono else base
            if (!capabilities.unicode) t = t.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)
            return t
        }
    }
}
