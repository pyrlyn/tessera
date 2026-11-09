package tessera.widgets

import tessera.core.Canvas
import tessera.core.Glyphs
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** Animation frames of a [spinner]. Each style has a Unicode set and an ASCII set used with [Glyphs.Ascii]. */
public enum class SpinnerStyle(
    /** Frames drawn with Unicode glyphs. */
    public val unicodeFrames: List<String>,
    /** Frames drawn with ASCII glyphs. */
    public val asciiFrames: List<String>,
) {
    /** Braille dots `⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏`: smooth and supported by every mainstream font. */
    Dots(listOf("⠋", "⠙", "⠹", "⠸", "⠼", "⠴", "⠦", "⠧", "⠇", "⠏"), listOf("|", "/", "-", "\\")),

    /** A turning line `|/-\`. */
    Line(listOf("|", "/", "-", "\\"), listOf("|", "/", "-", "\\")),
    ;

    /** The frames to use with [glyphs]. */
    public fun frames(glyphs: Glyphs): List<String> = if (glyphs.isAscii()) asciiFrames else unicodeFrames
}

/** An animated activity indicator; see [spinner]. */
public class SpinnerNode(
    /** Text after the spinner; null or empty for none. */
    public val label: String?,
    /** Which frames to animate. */
    public val style: SpinnerStyle,
    /** Color of the spinner. */
    public val intent: Intent,
    /** Animation step: the frame shown is `tick % frames.size`. */
    public val tick: Long,
) : Node() {
    override fun measureContent(available: Size, ctx: UiContext): Size {
        val lw = label?.takeIf { it.isNotEmpty() }?.displayWidth()?.plus(1) ?: 0
        return Size((1 + lw).coerceAtMost(available.width), 1)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        if (canvas.width <= 0 || canvas.height <= 0) return
        val t = ctx.theme
        val frames = style.frames(t.glyphs)
        canvas.put(0, 0, frames[(tick % frames.size).toInt()], t.intent(intent))
        if (!label.isNullOrEmpty() && canvas.width > 2) {
            canvas.text(2, 0, label.truncateToWidth(canvas.width - 2, t.glyphs.ellipsis), t.text)
        }
    }
}

/**
 * An animated spinner with an optional [label]: `⠹ Loading…`. It advances every 80 ms while it is on
 * screen; with ASCII glyphs it turns `|/-\`.
 *
 * ```
 * if (loading) spinner("Fetching releases")
 * ```
 */
public fun Ui.spinner(
    label: String? = null,
    modifier: Modifier = Modifier,
    style: SpinnerStyle = SpinnerStyle.Dots,
    intent: Intent = Intent.Accent,
): SpinnerNode = add(SpinnerNode(label, style, intent, ticker(SPINNER_STEP_MILLIS)), modifier)

private const val SPINNER_STEP_MILLIS: Long = 80
