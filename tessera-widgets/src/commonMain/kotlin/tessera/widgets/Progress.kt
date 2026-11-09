package tessera.widgets

import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import tessera.core.Canvas
import tessera.core.Glyphs
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.padDisplayEnd
import tessera.core.padDisplayStart
import tessera.core.truncateToWidth
import tessera.ui.Dimension
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** How a [progressBar] draws its track. */
public enum class ProgressStyle {
    /** Solid blocks with eighth-cell precision: `██████▌░░░░` (ASCII: `######----`). */
    Smooth,

    /** A thin line: `━━━━━━────` (ASCII: `======----`). */
    Thin,
}

/** A one-row progress bar; see [progressBar]. */
public class ProgressBarNode(
    /** Progress in `0.0..1.0`, or `null` for an indeterminate (animated) bar. */
    public val progress: Double?,
    /** Text on the left of the track; it takes at most half of the width. */
    public val label: String?,
    /** Whether the percentage is shown on the right (determinate bars only). */
    public val showPercent: Boolean,
    /** Color of the filled part. */
    public val intent: Intent,
    /** How the track is drawn. */
    public val style: ProgressStyle,
    /** Animation step of the indeterminate bar. */
    public val tick: Long,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    override fun measureContent(available: Size, ctx: UiContext): Size = Size(available.width, 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val w = canvas.width
        if (w <= 0 || canvas.height <= 0) return
        var x = 0
        if (!label.isNullOrEmpty()) {
            val text = label.truncateToWidth(w / 2, g.ellipsis)
            if (text.isNotEmpty()) {
                canvas.text(0, 0, text, t.text)
                x = text.displayWidth() + 1
            }
        }
        var end = w
        val p = progress?.let(::clampUnit)
        if (p != null && showPercent && w - x >= PERCENT_WIDTH + 2) {
            // Rounded down, so 100% means done.
            val pct = "${floor(p * 100).toInt()}%".padDisplayStart(PERCENT_WIDTH)
            canvas.text(w - PERCENT_WIDTH, 0, pct, t.text)
            end = w - PERCENT_WIDTH - 1
        }
        drawTrack(canvas, t, x, end - x, p, style, intent, tick)
    }

    internal companion object {
        const val PERCENT_WIDTH: Int = 4
    }
}

/** [v] clamped to `0.0..1.0`; NaN counts as 0. */
internal fun clampUnit(v: Double): Double = if (v.isNaN()) 0.0 else v.coerceIn(0.0, 1.0)

/** The glyph for an empty cell of a smooth track: a light shade, or `-` with ASCII glyphs. */
internal fun smoothEmpty(g: Glyphs): String = if (g.isAscii()) g.barEmpty else g.shadeLight

/** Draws a progress track of [width] cells at ([x], 0); `progress == null` draws the moving segment. */
internal fun drawTrack(
    canvas: Canvas,
    t: Theme,
    x: Int,
    width: Int,
    progress: Double?,
    style: ProgressStyle,
    intent: Intent,
    tick: Long,
) {
    if (width <= 0) return
    val g = t.glyphs
    val fill = t.intent(intent)
    val emptyGlyph = if (style == ProgressStyle.Smooth) smoothEmpty(g) else g.barEmpty
    val fullGlyph = if (style == ProgressStyle.Smooth) g.horizontalEighths[8] else g.barFull
    canvas.hline(x, 0, width, emptyGlyph, t.border)
    if (progress == null) {
        val seg = (width / 4).coerceIn(1, width)
        val range = width - seg
        val pos = if (range == 0) {
            0
        } else {
            val phase = (tick % (2L * range)).toInt()
            if (phase <= range) phase else 2 * range - phase
        }
        canvas.hline(x + pos, 0, seg, fullGlyph, fill)
        return
    }
    val p = clampUnit(progress)
    when (style) {
        ProgressStyle.Smooth -> {
            val eighths = (p * width * 8).roundToLong().toInt().coerceIn(0, width * 8)
            val full = eighths / 8
            val rem = eighths % 8
            canvas.hline(x, 0, full, fullGlyph, fill)
            val partial = g.horizontalEighths[rem]
            if (rem > 0 && partial.isNotBlank()) canvas.put(x + full, 0, partial, fill)
        }
        ProgressStyle.Thin -> {
            val cells = (p * width).roundToInt().coerceIn(0, width)
            canvas.hline(x, 0, cells, fullGlyph, fill)
        }
    }
}

/**
 * A one-row progress bar that fills the available width: an optional [label] on the left, the track and
 * the percentage on the right.
 *
 * Pass `null` as [progress] for an indeterminate bar: a short segment moves back and forth while the bar
 * is on screen. Values outside `0.0..1.0` are clamped, NaN counts as 0.
 *
 * ```
 * progressBar(downloaded / total.toDouble(), label = "Downloading")
 * progressBar(null, label = "Waiting", style = ProgressStyle.Thin)
 * ```
 */
public fun Ui.progressBar(
    progress: Double?,
    modifier: Modifier = Modifier,
    label: String? = null,
    showPercent: Boolean = true,
    intent: Intent = Intent.Accent,
    style: ProgressStyle = ProgressStyle.Smooth,
): ProgressBarNode {
    val tick = if (progress == null) ticker(INDETERMINATE_STEP_MILLIS) else 0L
    val p = progress?.let(::clampUnit)
    return add(ProgressBarNode(p, label, showPercent, intent, style, tick), modifier)
}

private const val INDETERMINATE_STEP_MILLIS: Long = 80

/**
 * Where a [gauge] changes color, as fractions of its maximum: below [warning] it is `success`, from
 * [warning] it is `warning`, from [danger] it is `danger`.
 */
public data class GaugeThresholds(public val warning: Double = 0.6, public val danger: Double = 0.85) {
    /** The intent for a value that is [ratio] of the maximum. */
    public fun intentFor(ratio: Double): Intent = when {
        ratio >= danger -> Intent.Danger
        ratio >= warning -> Intent.Warning
        else -> Intent.Success
    }

    /** Predefined thresholds. */
    public companion object {
        /** 60 % warning, 85 % danger. */
        public val Default: GaugeThresholds = GaugeThresholds()
    }
}

/** A labelled meter row; see [gauge]. */
public class GaugeNode(
    /** The measured value. */
    public val value: Double,
    /** The value of a full track. */
    public val max: Double,
    /** Text on the left; may be empty. */
    public val label: String,
    /** Appended to the value, for example `%` or `G`. */
    public val unit: String,
    /** Fixed color; when null the color comes from [thresholds]. */
    public val intent: Intent?,
    /** Where the color changes when [intent] is null; null keeps the accent color. */
    public val thresholds: GaugeThresholds?,
    /** Width of the label column (to line up several gauges); null uses the label's own width. */
    public val labelWidth: Int?,
    /** Width of the value column; null fits the value and the maximum. */
    public val valueWidth: Int? = null,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    /** `value / max`, clamped to `0.0..1.0`. */
    public val ratio: Double
        get() = if (max <= 0.0 || max.isNaN()) 0.0 else clampUnit(value / max)

    /** The intent the gauge is drawn with. */
    public val resolvedIntent: Intent get() = intent ?: thresholds?.intentFor(ratio) ?: Intent.Accent

    override fun measureContent(available: Size, ctx: UiContext): Size = Size(available.width, 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val w = canvas.width
        if (w <= 0 || canvas.height <= 0) return
        val valueText = formatNumber(value) + unit
        val valueW = maxOf(valueText.displayWidth(), valueWidth ?: (formatNumber(max) + unit).displayWidth())
        val style = t.intent(resolvedIntent)
        // The value column comes first: the label gives way so that `label  track value` keeps a track cell.
        val labelCol = (labelWidth ?: label.displayWidth()).coerceAtMost((w - valueW - 4).coerceAtLeast(0))
        var x = 0
        if (labelCol > 0) {
            canvas.text(0, 0, label.truncateToWidth(labelCol, t.glyphs.ellipsis).padDisplayEnd(labelCol), t.text)
            x = labelCol + 2
        }
        var end = w
        if (w - x >= valueW + 2) {
            canvas.text(w - valueW, 0, valueText.padDisplayStart(valueW), style + Style(bold = true))
            end = w - valueW - 1
        }
        drawTrack(canvas, t, x, end - x, ratio, ProgressStyle.Thin, resolvedIntent, 0)
    }
}

/**
 * A labelled meter row such as `CPU  ━━━━━━━━──── 63%`, colored by [thresholds] (green, then yellow, then
 * red as the value grows) unless a fixed [intent] is given. The value is shown as `value + unit`.
 * To line up the tracks of several gauges, give them the same [labelWidth] and [valueWidth].
 *
 * ```
 * column {
 *     gauge(63.0, label = "CPU", labelWidth = 4, valueWidth = 5)
 *     gauge(3.2, max = 16.0, label = "Mem", unit = "G", labelWidth = 4, valueWidth = 5)
 * }
 * ```
 */
public fun Ui.gauge(
    value: Double,
    max: Double = 100.0,
    label: String = "",
    unit: String = "%",
    modifier: Modifier = Modifier,
    intent: Intent? = null,
    thresholds: GaugeThresholds? = GaugeThresholds.Default,
    labelWidth: Int? = null,
    valueWidth: Int? = null,
): GaugeNode = add(GaugeNode(value, max, label, unit, intent, thresholds, labelWidth, valueWidth), modifier)
