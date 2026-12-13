import tessera.core.BorderStyle
import tessera.core.Glyphs
import tessera.core.line
import tessera.ui.Intent
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.widgets.BadgeVariant
import tessera.widgets.SpinnerStyle
import tessera.widgets.badge

/**
 * Tab 5: the [Theme] every widget draws with — its styles, the intent colors, both glyph sets and the
 * border styles. The theme adapts to the terminal: `--mono` (or NO_COLOR) swaps in [Theme.Mono], `--ascii`
 * (no UTF-8) swaps in ASCII glyphs and borders. Use `theme` instead of hard-coded colors and symbols.
 */
fun Ui.themeTab() {
    panels {
        section {
            styles()
            terminalInfo()
        }
        section {
            intents()
            borders()
        }
        section { glyphs() }
    }
}

private fun Ui.styles() = box("Theme styles") {
    val t = theme
    val samples = listOf(
        "text" to t.text, "muted" to t.muted, "disabled" to t.disabled, "strong" to t.strong, "title" to t.title,
        "accent" to t.accent, "accentStrong" to t.accentStrong, "onAccent" to t.onAccent,
        "info" to t.info, "success" to t.success, "warning" to t.warning, "danger" to t.danger,
        "border" to t.border, "borderFocused" to t.borderFocused,
        "selection" to t.selection, "selectionInactive" to t.selectionInactive, "surface" to t.surface,
    )
    for ((name, style) in samples) {
        text(line {
            span(name.padEnd(18), t.muted)
            span(" Sample text ", style)
        })
    }
}

/** Which variant of the theme this terminal got, and how to try the others. */
private fun Ui.terminalInfo() = box("This terminal", modifier = grow()) {
    val t = theme
    val mono = t.accent.fg == null
    val ascii = t.glyphs == Glyphs.Ascii
    fun entry(name: String, value: String) = text(line { span(name.padEnd(9), t.muted); span(value) })
    entry("Colors", if (mono) "none (Theme.Mono)" else "16 ANSI colors")
    entry("Glyphs", if (ascii) "Glyphs.Ascii" else "Glyphs.Unicode")
    entry("Borders", if (ascii) "BorderStyle.Ascii" else "BorderStyle.Rounded")
    text("Run with --mono or --ascii, or set NO_COLOR, to see the fallbacks.", t.muted)
}

private fun Ui.intents() = box("Intents") {
    val t = theme
    // theme.intent() is the text color of an intent, intentFilled() a solid label in it.
    for (intent in Intent.entries) {
        row(gap = 1) {
            text("${t.glyphs.bullet} ${intent.name.padEnd(8)}", t.intent(intent))
            text(" ${intent.name.padEnd(8)} ", t.intentFilled(intent))
            badge(intent.name.lowercase(), intent, BadgeVariant.Outline)
        }
    }
}

private fun Ui.borders() = box("Border styles", modifier = grow()) {
    val unicode = theme.glyphs != Glyphs.Ascii
    val styles = listOf(
        "Rounded" to BorderStyle.Rounded, "Single" to BorderStyle.Single, "Double" to BorderStyle.Double,
        "Heavy" to BorderStyle.Heavy, "Ascii" to BorderStyle.Ascii, "None" to BorderStyle.None,
    )
    for ((name, style) in styles) {
        // Without UTF-8 the box-drawing styles can't be shown; fall back to the theme's border.
        val shown = if (unicode || style === BorderStyle.None) style else theme.borderStyle
        val sample = when {
            style === BorderStyle.None -> "draws nothing, takes no space"
            shown !== style -> "needs UTF-8"
            else -> with(style) { "$topLeft$horizontal$teeTop$horizontal$topRight $vertical $teeLeft$cross$teeRight" }
        }
        box(name, border = shown, highlightFocus = false) {
            text(sample, theme.muted, wrap = false)
        }
    }
}

private fun Ui.glyphs() = box("Glyphs", modifier = grow(), titleRight = if (theme.glyphs == Glyphs.Ascii) "ASCII in use" else "Unicode in use") {
    text(line { span("name".padEnd(13), theme.strong); span("Unicode".padEnd(11), theme.strong); span("ASCII", theme.strong) })
    for ((name, pick) in GLYPHS) glyphRow(name, pick(Glyphs.Unicode), pick(Glyphs.Ascii))
    // Eighths: nine fill steps; step 0 is a blank, so it is left out here.
    glyphRow("eighths ver", Glyphs.Unicode.verticalEighths.drop(1).joinToString(""), Glyphs.Ascii.verticalEighths.drop(1).joinToString(""))
    glyphRow("eighths hor", Glyphs.Unicode.horizontalEighths.drop(1).joinToString(""), Glyphs.Ascii.horizontalEighths.drop(1).joinToString(""))
    for (style in SpinnerStyle.entries) {
        glyphRow("spinner ${style.name.lowercase()}", style.frames(Glyphs.Unicode).joinToString(""), style.frames(Glyphs.Ascii).joinToString(""))
    }
}

/** One row of the glyph table. Unicode symbols are only drawn when the terminal can show them. */
private fun Ui.glyphRow(name: String, unicode: String, ascii: String) {
    val shown = if (theme.glyphs == Glyphs.Ascii) "-" else unicode
    text(line {
        span(name.padEnd(13), theme.muted)
        span(shown.padEnd(11), theme.accent)
        span(ascii, theme.accent)
    }, wrap = false)
}

/** The single-symbol glyphs, by name. */
private val GLYPHS: List<Pair<String, (Glyphs) -> String>> = listOf(
    "check" to { it.check }, "cross" to { it.cross },
    "bullet" to { it.bullet }, "bulletEmpty" to { it.bulletEmpty },
    "pointer" to { it.pointer }, "prompt" to { it.prompt },
    "diamond" to { it.diamond }, "dot" to { it.dot }, "ellipsis" to { it.ellipsis },
    "arrows" to { it.arrowUp + it.arrowDown + it.arrowLeft + it.arrowRight }, "enter" to { it.enter },
    "triangles" to { it.triangleUp + it.triangleDown + it.triangleRight },
    "bar" to { it.barFull + it.barEmpty },
    "shade, block" to { it.shadeLight + it.shadeMedium + it.block },
    "scrollbar" to { it.scrollTrack + it.scrollThumb },
)
