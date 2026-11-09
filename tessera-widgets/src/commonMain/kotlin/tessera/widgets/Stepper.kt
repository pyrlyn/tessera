package tessera.widgets

import tessera.core.Canvas
import tessera.core.Glyphs
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.takeWidth
import tessera.core.truncateToWidth
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** The progress of a wizard; see [stepper]. */
public class StepperNode(
    /** The step names, in order. */
    public val steps: List<String>,
    /** Index of the step in progress: earlier steps are done; past the end all are. */
    public val current: Int,
    /** Index of a step that failed, or null. */
    public val errorAt: Int?,
    /** Lays the steps out top to bottom instead of left to right. */
    public val vertical: Boolean,
) : Node() {
    private enum class State { Done, Current, Pending, Error }

    private fun state(i: Int): State = when {
        i == errorAt -> State.Error
        i < current -> State.Done
        i == current -> State.Current
        else -> State.Pending
    }

    private fun icon(s: State, g: Glyphs): String = when (s) {
        State.Done -> g.check
        State.Current -> g.bullet
        State.Pending -> g.bulletEmpty
        State.Error -> g.cross
    }

    private fun style(s: State, t: Theme): Style = when (s) {
        State.Done -> t.success
        State.Current -> t.accentStrong
        State.Pending -> t.muted
        State.Error -> t.danger
    }

    private val widths = IntArray(steps.size) { steps[it].displayWidth() }

    /** Index of the step whose label is kept longest when the row is narrow. */
    private val focusStep: Int get() = errorAt?.takeIf { it in steps.indices } ?: current.coerceIn(0, (steps.size - 1).coerceAtLeast(0))

    /**
     * A horizontal layout: connector length (0 means a single space between steps) and, for every step,
     * the label width shown (0 hides the label).
     */
    private class Plan(val connector: Int, val labels: IntArray) {
        fun width(iconWidths: IntArray): Int {
            var w = 0
            for (i in labels.indices) {
                if (i > 0) w += if (connector == 0) 1 else connector + 2
                w += iconWidths[i] + if (labels[i] > 0) 1 + labels[i] else 0
            }
            return w
        }
    }

    private fun iconWidths(g: Glyphs): IntArray = IntArray(steps.size) { icon(state(it), g).displayWidth() }

    private fun plan(width: Int, g: Glyphs): Plan {
        val iw = iconWidths(g)
        val full = widths.copyOf()
        for (p in listOf(Plan(3, full), Plan(1, full))) if (p.width(iw) <= width) return p
        // Only the step in progress (or the failed one) keeps its label, cut to the room left.
        val f = focusStep
        val only = IntArray(steps.size)
        only[f] = widths[f]
        val withoutLabel = Plan(1, IntArray(steps.size)).width(iw)
        val room = width - withoutLabel - 1
        // A cut label must keep at least one character before the ellipsis (a wide one may not fit).
        if (widths[f] > 0 && (room >= widths[f] || steps[f].takeWidth(room - g.ellipsis.displayWidth()).isNotEmpty())) {
            only[f] = steps[f].truncateToWidth(room, g.ellipsis).displayWidth()
            return Plan(1, only)
        }
        if (withoutLabel <= width) return Plan(1, IntArray(steps.size))
        return Plan(0, IntArray(steps.size))
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        if (steps.isEmpty()) return Size.Zero
        val g = ctx.theme.glyphs
        val iw = iconWidths(g)
        return if (vertical) {
            val w = steps.indices.maxOf { iw[it] + 1 + widths[it] }
            Size(minOf(w, available.width), minOf(steps.size * 2 - 1, available.height))
        } else {
            Size(minOf(Plan(3, widths).width(iw), available.width), minOf(1, available.height))
        }
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        if (steps.isEmpty()) return
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        if (cw <= 0) return
        if (vertical) {
            val bottom = oy + contentBounds.height
            for (i in steps.indices) {
                val s = state(i)
                val y = oy + i * 2
                if (y >= bottom) break
                val n = canvas.text(ox, y, icon(s, g), style(s, t), cw)
                if (cw > n + 1) canvas.text(ox + n + 1, y, steps[i].truncateToWidth(cw - n - 1, g.ellipsis), style(s, t))
                if (i < steps.size - 1 && y + 1 < bottom) {
                    canvas.text(ox, y + 1, g.scrollTrack, if (s == State.Done) t.success else t.muted, cw)
                }
            }
            return
        }
        val p = plan(cw, g)
        var x = ox
        val right = ox + cw
        for (i in steps.indices) {
            val s = state(i)
            if (i > 0) {
                if (p.connector == 0) {
                    x += 1
                } else {
                    val lineStyle = if (state(i - 1) == State.Done) t.success else t.muted
                    canvas.hline(x + 1, oy, minOf(p.connector, right - x - 1), g.barEmpty, lineStyle)
                    x += p.connector + 2
                }
            }
            if (x >= right) break
            x += canvas.text(x, oy, icon(s, g), style(s, t), right - x)
            if (p.labels[i] > 0) {
                x += 1
                val label = steps[i].truncateToWidth(p.labels[i], g.ellipsis)
                x += canvas.text(x, oy, label, style(s, t), right - x)
            }
        }
    }
}

/**
 * The progress of a multi-step task: `✓ Plan ─── ● Build ─── ○ Deploy`. Steps before [current] are done
 * (success color), [current] is in progress (strong accent), the rest are pending (muted); the step at
 * [errorAt] shows a cross in the danger color. With ASCII glyphs the marks are `v`, `*`, `o` and `x`.
 *
 * Not focusable. When the row is too narrow the connectors shorten, then only the current (or failed) step
 * keeps its label, then only the marks are left. [vertical] puts one step per row with a line between them.
 *
 * ```
 * stepper(listOf("Plan", "Build", "Deploy"), current = 1)
 * stepper(listOf("Fetch", "Compile", "Test"), current = 2, errorAt = 2, vertical = true)
 * ```
 */
public fun Ui.stepper(
    steps: List<String>,
    current: Int,
    modifier: Modifier = Modifier,
    errorAt: Int? = null,
    vertical: Boolean = false,
): StepperNode = add(StepperNode(steps, current, errorAt, vertical), modifier)
