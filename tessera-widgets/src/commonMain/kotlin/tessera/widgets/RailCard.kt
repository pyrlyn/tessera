package tessera.widgets

import tessera.core.Line
import tessera.core.Span
import tessera.core.Style
import tessera.ui.Axis
import tessera.ui.FlexNode
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Ui

/** The stage of the work a [railCard] shows. */
public enum class CardPhase {
    /** Still running: the rail is a spinner and a status line follows the body. */
    Pending,

    /** Finished: the rail and header take the card's intent; long bodies fold. */
    Done,

    /** Finished with an error: drawn in the danger color, and the body is never folded. */
    Failed,
}

/** Which body lines of a [railCard] are shown: the first [head], a hint for [hidden] lines, the last [tail]. */
public data class CardFold(
    /** Lines kept from the start. */
    public val head: Int,
    /** Lines kept from the end. */
    public val tail: Int,
    /** Lines replaced by the hint; 0 when the body is shown whole. */
    public val hidden: Int,
) {
    public companion object {
        /**
         * How a body of [count] lines folds with [head] and [tail] kept: only when that hides at least two
         * lines, since a hint that replaces a single line saves nothing.
         */
        public fun of(count: Int, head: Int, tail: Int): CardFold {
            val h = head.coerceAtLeast(0)
            val t = tail.coerceAtLeast(0)
            return if (count > h + t + 1) CardFold(h, t, count - h - t) else CardFold(count, 0, 0)
        }
    }
}

/**
 * A [railCard]: its header and body rows, the optional [content] built by the caller, then the footer or
 * the pending status row.
 */
public class RailCardNode(
    /** The header's title. */
    public val title: String,
    /** The card's stage. */
    public val phase: CardPhase,
    /** All body lines, including folded ones. */
    public val body: List<Line>,
    /** How the body was folded for this frame. */
    public val fold: CardFold,
) : FlexNode(Axis.Vertical)

/**
 * A card for one unit of work, such as a command and its output, drawn against a left rail:
 *
 * ```
 * ⚙ build make all · 8ms · exit 0
 * │ line 1
 * │ … 10 more lines
 * │ line 20
 * │ ✓ 2 KB 8ms
 * ```
 *
 * The header is [icon], [title], [subject] and the [meta] items joined with [separator], in the card's
 * color: [intent] while pending or done, the danger color once [CardPhase.Failed]. The rail and the body
 * follow. A body longer than [foldHead] + [foldTail] + 1 lines folds in the middle to a hint (`… N more
 * lines`, or [foldHint]) unless it is [expanded] or the card failed: a failure shows its whole output.
 *
 * While [CardPhase.Pending] the rail is a spinner and the last row is the spinner and [status] (say, the
 * elapsed time). The spinner follows [tick] when given (the frame is `tick % frames`), otherwise it advances
 * every 80 ms on its own; with [reducedMotion] it shows its first frame and asks for no frames, so pass a
 * [status] that doesn't count either. Done and failed cards end with [footer], muted or in the danger color.
 *
 * [content] is built between the body and the footer, at full width without the rail (a diff, say). Body
 * lines wrap with the rail repeated, or are cut with an ellipsis when [wrap] is false; the header is always
 * one row. [rail] defaults to the theme's vertical border line (`│`, `|` in ASCII), [separator] to
 * ` · ` with the theme's dot.
 *
 * ```
 * railCard(
 *     title = "bash", subject = "make all", icon = "⚙", phase = CardPhase.Done,
 *     meta = listOf("8ms", "exit 0"), body = output.lines().map { Line(it) }, footer = Line("✓ 2 KB 8ms"),
 * )
 * ```
 */
public fun Ui.railCard(
    title: String,
    phase: CardPhase = CardPhase.Done,
    body: List<Line> = emptyList(),
    modifier: Modifier = Modifier,
    subject: String? = null,
    meta: List<String> = emptyList(),
    icon: String? = null,
    footer: Line? = null,
    status: String? = null,
    expanded: Boolean = false,
    foldHead: Int = DEFAULT_FOLD_HEAD,
    foldTail: Int = DEFAULT_FOLD_TAIL,
    foldHint: ((hidden: Int) -> Line)? = null,
    intent: Intent = Intent.Info,
    rail: String? = null,
    separator: String? = null,
    tick: Long? = null,
    reducedMotion: Boolean = false,
    spinner: SpinnerStyle = SpinnerStyle.Dots,
    wrap: Boolean = true,
    content: (Ui.() -> Unit)? = null,
): RailCardNode {
    val t = theme
    val g = t.glyphs
    val tint = if (phase == CardPhase.Failed) t.danger else t.intent(intent)
    val fold = if (expanded || phase == CardPhase.Failed) CardFold(body.size, 0, 0) else CardFold.of(body.size, foldHead, foldTail)
    val railGlyph = if (phase == CardPhase.Pending) {
        val frames = spinner.frames(g)
        // The ticker keeps frames coming, so only an animating card may ask for it.
        val step = when {
            reducedMotion -> 0L
            tick != null -> tick
            else -> ticker(CARD_SPINNER_MILLIS)
        }
        frames[step.mod(frames.size.toLong()).toInt()]
    } else {
        rail ?: popupBorder(t).vertical
    }
    val railPrefix = Line(listOf(Span(railGlyph, tint), Span(" ")))
    val sep = separator ?: " ${g.dot} "
    val header = buildString {
        if (!icon.isNullOrEmpty()) append(icon).append(' ')
        append(title)
        if (!subject.isNullOrEmpty()) append(' ').append(subject)
        for (m in meta) append(sep).append(m)
    }
    val rows = ArrayList<PrefixedLine>()
    rows.add(PrefixedLine(Line(header), base = tint, wrap = false))
    fun bodyRow(line: Line, base: Style) = PrefixedLine(line, railPrefix, railPrefix, base, wrap)
    if (fold.hidden > 0) {
        for (l in body.subList(0, fold.head)) rows.add(bodyRow(l, t.text))
        val hint = foldHint?.invoke(fold.hidden) ?: Line("${g.ellipsis} ${fold.hidden} more lines")
        rows.add(bodyRow(hint, t.muted))
        for (l in body.subList(body.size - fold.tail, body.size)) rows.add(bodyRow(l, t.text))
    } else {
        for (l in body) rows.add(bodyRow(l, t.text))
    }
    val last = when (phase) {
        CardPhase.Pending -> bodyRow(Line(status.orEmpty()), t.muted)
        CardPhase.Done -> footer?.let { bodyRow(it, t.muted) }
        CardPhase.Failed -> footer?.let { bodyRow(it, t.danger) }
    }
    return add(RailCardNode(title, phase, body, fold), modifier) {
        add(PrefixedRowsNode(rows))
        if (content != null) column(content = content)
        if (last != null) add(PrefixedRowsNode(listOf(last)))
    }
}

/** Body lines a [railCard] keeps from the start when it folds. */
public const val DEFAULT_FOLD_HEAD: Int = 6

/** Body lines a [railCard] keeps from the end when it folds. */
public const val DEFAULT_FOLD_TAIL: Int = 5

private const val CARD_SPINNER_MILLIS: Long = 80
