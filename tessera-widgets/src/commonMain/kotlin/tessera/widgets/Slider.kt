package tessera.widgets

import kotlin.math.abs
import kotlin.math.round
import tessera.core.Canvas
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.toFixed
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Dimension
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** Digits after the point needed to show multiples of [step] (2 for a continuous slider). */
internal fun decimalsFor(step: Double): Int {
    if (step <= 0.0 || step.isNaN() || step.isInfinite()) return 2
    var d = 0
    var s = step
    while (d < 6 && abs(s - round(s)) > 1e-9 * maxOf(1.0, abs(s))) {
        s *= 10
        d++
    }
    return d
}

/** A horizontal slider; see [slider]. */
public class SliderNode(
    /** The current value. */
    public val value: Double,
    /** The values the slider spans. */
    public val range: ClosedFloatingPointRange<Double>,
    /** Distance between allowed values, or 0 for any value. */
    public val step: Double,
    private val label: String?,
    private val showValue: Boolean,
    private val format: ((Double) -> String)?,
    private val isEnabled: Boolean,
    private val onChange: (Double) -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled
    override val defaultWidth: Dimension get() = Dimension.Fill()

    private val min = range.start
    private val max = range.endInclusive
    private val span = max - min
    // Values are min + k·step, so they need the decimals of both (0.5..10.5 by 1 gives 1.5, 2.5, …).
    private val decimals = if (step > 0.0 && min != 0.0) maxOf(decimalsFor(step), decimalsFor(abs(min))) else decimalsFor(step)

    private fun text(v: Double): String = format?.invoke(v) ?: v.toFixed(decimals)

    private val valueWidth: Int =
        if (showValue) maxOf(text(min).displayWidth(), text(max).displayWidth(), text(value).displayWidth()) else 0

    private val labelWidth: Int = label?.displayWidth() ?: 0

    private fun lead(): Int = if (label != null) labelWidth + 1 else 0
    private fun tail(): Int = if (showValue) valueWidth + 1 else 0

    /** Track start relative to [bounds] and its width. */
    private fun track(): Pair<Int, Int> {
        val ox = contentBounds.x - bounds.x
        return Pair(ox + lead(), (contentBounds.width - lead() - tail()).coerceAtLeast(0))
    }

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(minOf(available.width, lead() + 12 + tail()), 1)

    private fun fraction(v: Double): Double = if (span <= 0.0) 0.0 else ((v - min) / span).coerceIn(0.0, 1.0)

    private fun snap(v: Double): Double {
        if (span <= 0.0) return min
        var r = v.coerceIn(min, max)
        if (step > 0.0) {
            r = min + round((r - min) / step) * step
            if (r > max + 1e-9) r -= step
            var f = 1.0
            repeat(decimals) { f *= 10 }
            r = round(r * f) / f
        }
        return r.coerceIn(min, max)
    }

    private fun set(v: Double) {
        val s = snap(v)
        if (s != value) onChange(s)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        val focused = isFocused && isEnabled
        if (label != null) canvas.text(ox, oy, label, t.controlLabel(focused, isEnabled, isHovered), cw)
        val (tx, tw) = track()
        if (tw > 0) {
            val pos = round(fraction(value) * (tw - 1)).toInt()
            val filled = if (isEnabled) t.accent else t.disabled
            val empty = if (isEnabled) t.border else t.disabled
            val thumb = when {
                !isEnabled -> t.disabled
                focused -> t.accentStrong
                else -> t.accent + Style(bold = true)
            }
            for (i in 0 until tw) {
                when {
                    i < pos -> canvas.put(tx + i, oy, g.barFull, filled)
                    i == pos -> canvas.put(tx + i, oy, g.bullet, thumb)
                    else -> canvas.put(tx + i, oy, g.barEmpty, empty)
                }
            }
        }
        if (showValue) {
            val s = text(value)
            val x = ox + cw - valueWidth + (valueWidth - s.displayWidth())
            val style = when {
                !isEnabled -> t.disabled
                focused -> t.strong
                else -> t.text
            }
            if (x >= tx + tw) canvas.text(x, oy, s, style)
        }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain) return false
        val small = if (step > 0.0) step else span / 100
        val big = if (step > 0.0) step * maxOf(1.0, round(span / 10 / step)) else span / 10
        when (event.code) {
            KeyCode.Left -> set(value - small)
            KeyCode.Right -> set(value + small)
            KeyCode.PageDown -> set(value - big)
            KeyCode.PageUp -> set(value + big)
            KeyCode.Home -> set(min)
            KeyCode.End -> set(max)
            else -> return false
        }
        return true
    }

    private fun setFromX(x: Int) {
        val (tx, tw) = track()
        if (tw <= 1) return
        val cell = (x - bounds.x - tx).coerceIn(0, tw - 1)
        set(min + span * cell / (tw - 1))
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = when (event.action) {
        MouseAction.Press -> {
            if (event.button == MouseButton.Left) {
                val (tx, tw) = track()
                val lx = event.x - bounds.x
                if (lx >= tx && lx < tx + tw) setFromX(event.x)
                true
            } else {
                false
            }
        }
        MouseAction.Drag -> {
            if (isOwnDrag(event)) setFromX(event.x)
            isPressed
        }
        MouseAction.Release -> true
        else -> false
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.arrowLeft + g.arrowRight, "adjust"))
    }
}

/**
 * A horizontal slider: `Volume ━━━━━━●──────  50`. Left/Right change the value by [step],
 * PageDown/PageUp by about a tenth of the range, Home/End jump to the ends; clicking or dragging on the track
 * sets the value. [onChange] receives the new value, snapped to [step] (0 means any value).
 *
 * The value is shown at the right end unless [showValue] is false; [format] overrides its text (by default
 * it has as many decimals as [step]).
 *
 * ```
 * var volume by remember { mutableStateOf(50.0) }
 * slider(volume, 0.0..100.0, step = 5.0, label = "Volume", onChange = { volume = it })
 * ```
 */
public fun Ui.slider(
    value: Double,
    range: ClosedFloatingPointRange<Double>,
    step: Double = 1.0,
    onChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    showValue: Boolean = true,
    format: ((Double) -> String)? = null,
    enabled: Boolean = true,
): SliderNode = add(SliderNode(value, range, step, label, showValue, format, enabled, onChange), modifier)
