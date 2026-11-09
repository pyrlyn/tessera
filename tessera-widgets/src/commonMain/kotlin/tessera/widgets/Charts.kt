package tessera.widgets

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import tessera.core.Canvas
import tessera.core.Glyphs
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.padDisplayEnd
import tessera.core.toFixed
import tessera.core.truncateToWidth
import tessera.ui.Dimension
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** True when the glyph set is plain ASCII (decided by its block symbol). */
internal fun Glyphs.isAscii(): Boolean = block.all { it.code < 128 }

/** Whole numbers without decimals (`42`), others with one decimal (`3.5`); huge ones in exponent form. */
internal fun formatNumber(v: Double): String = when {
    v.isNaN() || v.isInfinite() -> v.toFixed(0)
    abs(v) >= 1e15 -> v.toString()
    v == kotlin.math.floor(v) -> v.toLong().toString()
    else -> v.toFixed(1)
}

// ---- sparkline ------------------------------------------------------------------------------------------

/** A one-row mini chart; see [sparkline]. */
public class SparklineNode(
    /** The data, oldest first; NaN and infinite values leave a gap. */
    public val values: List<Double>,
    /** Value drawn as the lowest bar; null uses the smallest visible value. */
    public val min: Double?,
    /** Value drawn as the highest bar; null uses the largest visible value. */
    public val max: Double?,
    /** Color of the bars. */
    public val intent: Intent,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(values.size.coerceAtMost(available.width), 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val w = canvas.width
        if (w <= 0 || canvas.height <= 0 || values.isEmpty()) return
        val levels = ctx.theme.glyphs.verticalEighths
        val style = ctx.theme.intent(intent)
        val visible = values.takeLast(w)
        val finite = visible.filter { it.isFinite() }
        if (finite.isEmpty()) return
        // A non-finite bound would turn every value into NaN: fall back to the data's own range.
        val lo = min?.takeIf { it.isFinite() } ?: finite.min()
        val hi = max?.takeIf { it.isFinite() } ?: finite.max()
        val x0 = w - visible.size
        for ((i, v) in visible.withIndex()) {
            if (!v.isFinite()) continue
            val norm = if (hi > lo) ((v - lo) / (hi - lo)).coerceIn(0.0, 1.0) else 0.5
            val level = 1 + (norm * 7).roundToInt()
            canvas.put(x0 + i, 0, levels[level], style)
        }
    }
}

/**
 * A one-row chart of [values] drawn with vertical eighth blocks (`▁▂▃▅▇`), newest value on the right.
 * Fills the available width by default and shows the last values that fit; set a width with [modifier].
 * The range is taken from the visible values unless [min] / [max] are given.
 *
 * ```
 * row(gap = 1) {
 *     text("req/s", theme.muted)
 *     sparkline(history, modifier = Modifier.width(30), intent = Intent.Info)
 * }
 * ```
 */
public fun Ui.sparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    min: Double? = null,
    max: Double? = null,
    intent: Intent = Intent.Accent,
): SparklineNode = add(SparklineNode(values, min, max, intent), modifier)

// ---- bar chart ------------------------------------------------------------------------------------------

/** A bar chart; see [barChart]. */
public class BarChartNode(
    /** Label and value of each bar, in drawing order. */
    public val bars: List<Pair<String, Double>>,
    /** One row per bar when true, one column per bar when false. */
    public val horizontal: Boolean,
    /** Color of the bars. */
    public val intent: Intent,
    /** Value of a full-length bar; null uses the largest value. */
    public val max: Double?,
    /** Whether each bar's formatted value is shown next to (or above) it. */
    public val showValues: Boolean,
    /** Width of each column of a vertical chart. */
    public val barWidth: Int,
    /** Turns a value into the text shown with [showValues]. */
    public val format: (Double) -> String,
) : Node() {
    override val defaultWidth: Dimension get() = if (horizontal) Dimension.Fill() else Dimension.Auto

    private val scale: Double
        get() {
            val m = max ?: bars.maxOfOrNull { it.second.takeIf { v -> v.isFinite() } ?: 0.0 } ?: 0.0
            return if (m > 0.0) m else 1.0
        }

    private fun fraction(v: Double): Double = if (!v.isFinite()) 0.0 else (v / scale).coerceIn(0.0, 1.0)

    private val columnWidth: Int get() = barWidth.coerceAtLeast(1)

    override fun measureContent(available: Size, ctx: UiContext): Size = if (horizontal) {
        Size(available.width, bars.size.coerceAtMost(available.height))
    } else {
        val w = if (bars.isEmpty()) 0 else bars.size * (columnWidth + 1) - 1
        Size(w.coerceAtMost(available.width), available.height.coerceAtMost(DEFAULT_VERTICAL_HEIGHT))
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        if (canvas.width <= 0 || canvas.height <= 0 || bars.isEmpty()) return
        if (horizontal) renderHorizontal(canvas, ctx) else renderVertical(canvas, ctx)
    }

    private fun renderHorizontal(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val w = canvas.width
        val texts = bars.map { format(it.second) }
        var valueW = if (showValues) texts.maxOf { it.displayWidth() } else 0
        var labelW = bars.maxOf { it.first.displayWidth() }.coerceAtMost(w / 3)
        if (w - labelW - 1 - (valueW + 1) < 1) valueW = 0
        if (w - labelW - 1 < 1) labelW = 0
        val barX = if (labelW > 0) labelW + 1 else 0
        val barW = w - barX - (if (valueW > 0) valueW + 1 else 0)
        val fill = t.intent(intent)
        for ((i, bar) in bars.withIndex()) {
            if (i >= canvas.height) break
            if (labelW > 0) canvas.text(0, i, bar.first.truncateToWidth(labelW, g.ellipsis).padDisplayEnd(labelW), t.text)
            val eighths = (fraction(bar.second) * barW * 8).roundToLong().toInt().coerceIn(0, barW * 8)
            val full = eighths / 8
            val rem = eighths % 8
            canvas.hline(barX, i, full, g.horizontalEighths[8], fill)
            var end = barX + full
            val partial = g.horizontalEighths[rem]
            if (rem > 0 && partial.isNotBlank()) {
                canvas.put(end, i, partial, fill)
                end++
            }
            if (valueW > 0) canvas.text(end + 1, i, texts[i], t.muted)
        }
    }

    private fun renderVertical(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val h = canvas.height
        val cw = columnWidth
        val withLabels = h >= 3
        val withValues = showValues && h >= 3
        val plotTop = if (withValues) 1 else 0
        val plotBottom = if (withLabels) h - 1 else h
        val plotH = plotBottom - plotTop
        if (plotH <= 0) return
        val fill = t.intent(intent)
        for ((j, bar) in bars.withIndex()) {
            val x = j * (cw + 1)
            if (x >= canvas.width) break
            val eighths = (fraction(bar.second) * plotH * 8).roundToLong().toInt().coerceIn(0, plotH * 8)
            val full = eighths / 8
            val rem = eighths % 8
            for (r in 0 until full) canvas.hline(x, plotBottom - 1 - r, cw, g.verticalEighths[8], fill)
            var top = plotBottom - full
            val partial = g.verticalEighths[rem]
            if (rem > 0 && partial.isNotBlank()) {
                top--
                canvas.hline(x, top, cw, partial, fill)
            }
            if (withValues) {
                // Cut with an ellipsis: a silently shortened number ("1000" as "100") would be wrong.
                val v = format(bar.second).truncateToWidth(cw, g.ellipsis)
                canvas.text(x + (cw - v.displayWidth()) / 2, (top - 1).coerceAtLeast(0), v, t.muted)
            }
            if (withLabels) {
                val l = bar.first.truncateToWidth(cw, g.ellipsis)
                canvas.text(x + (cw - l.displayWidth()) / 2, h - 1, l, t.text)
            }
        }
    }

    internal companion object {
        const val DEFAULT_VERTICAL_HEIGHT: Int = 10
    }
}

/**
 * A bar chart of labelled values.
 *
 * Horizontal (the default): one row per bar, `label  ██████▌ 42`, filling the available width with
 * eighth-cell precision. Vertical: one column of [barWidth] cells per bar, values above the bars and labels
 * below; it is up to 10 rows high unless a height is set with [modifier]. Negative values draw as empty
 * bars. The longest bar is [max] (default: the largest value).
 *
 * ```
 * barChart(listOf("Mon" to 12.0, "Tue" to 30.0, "Wed" to 21.5))
 * barChart(stats, horizontal = false, barWidth = 4, modifier = Modifier.height(8))
 * ```
 */
public fun Ui.barChart(
    bars: List<Pair<String, Double>>,
    horizontal: Boolean = true,
    modifier: Modifier = Modifier,
    intent: Intent = Intent.Accent,
    max: Double? = null,
    showValues: Boolean = true,
    barWidth: Int = 3,
    format: (Double) -> String = ::formatNumber,
): BarChartNode = add(BarChartNode(bars, horizontal, intent, max, showValues, barWidth, format), modifier)
