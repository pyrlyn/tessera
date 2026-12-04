package tessera.widgets

import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Size
import tessera.core.Span
import tessera.core.Style
import tessera.ui.Axis
import tessera.ui.Dimension
import tessera.ui.FlexNode
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/** The style of a [notice] or [banner] message: muted for [Intent.Neutral], the intent's color otherwise. */
public fun Theme.noticeStyle(intent: Intent): Style = if (intent == Intent.Neutral) muted else intent(intent)

/** A message with a level tag; see [notice]. */
public class NoticeNode(
    /** The message; each `\n` starts a new row. */
    public val message: String,
    /** The tag before the message, or null for none. */
    public val tag: String?,
    /** The level, which picks the style. */
    public val intent: Intent,
) : FlexNode(Axis.Vertical)

/**
 * A message line such as `[warn] skill skipped: bad frontmatter`, drawn entirely in the level's style: muted
 * for [Intent.Neutral] (quiet information), the intent's color otherwise, or [style] when given. [tag] goes
 * before the message (`[warn]`, or a glyph such as `✗` for an error line); rows after the first, from `\n` in
 * [message] or from wrapping, are indented under the message.
 *
 * ```
 * notice("hook `fmt` ran", tag = "[info]")
 * notice("skill `deploy` skipped: bad frontmatter", Intent.Warning, tag = "[warn]")
 * notice("budget exceeded", Intent.Danger, tag = theme.glyphs.cross)
 * ```
 */
public fun Ui.notice(
    message: String,
    intent: Intent = Intent.Neutral,
    modifier: Modifier = Modifier,
    tag: String? = null,
    style: Style? = null,
): NoticeNode {
    val base = style ?: theme.noticeStyle(intent)
    val first = if (tag.isNullOrEmpty()) Line.Empty else Line("$tag ")
    val pad = PrefixedLine.blank(first.width)
    val lines = message.split('\n').mapIndexed { i, text -> PrefixedLine(Line(text), if (i == 0) first else pad, pad, base) }
    return add(NoticeNode(message, tag, intent), modifier) { add(PrefixedRowsNode(lines)) }
}

/** A pinned one-row message with a level badge; see [banner]. */
public class BannerNode(
    /** The message after the badge. */
    public val message: String,
    /** The level: the badge's background and the message's color. */
    public val intent: Intent,
    /** The badge text, drawn with a space on each side. */
    public val badge: String,
) : Node() {
    override val defaultWidth: Dimension get() = Dimension.Fill()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(line(ctx.theme).width.coerceAtMost(available.width), minOf(1, available.height))

    private fun line(t: Theme): Line = Line(
        listOf(Span(" $badge ", t.intentFilled(intent)), Span(" "), Span(message, t.noticeStyle(intent) + Style.Bold)),
    )

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.width <= 0 || cb.height <= 0) return
        val t = ctx.theme
        canvas.line(cb.x - bounds.x, cb.y - bounds.y, line(t).truncate(cb.width, t.glyphs.ellipsis), maxWidth = cb.width)
    }
}

/**
 * A one-row banner for something that must stay visible, such as a security warning: a filled badge
 * ` ! ` in the [intent] color (reverse video without colors) and the bold [message] in the same color, cut
 * with an ellipsis when the row is too narrow.
 *
 * ```
 * banner("sandbox off: shell commands run unconfined")
 * ```
 */
public fun Ui.banner(
    message: String,
    intent: Intent = Intent.Danger,
    modifier: Modifier = Modifier,
    badge: String = "!",
): BannerNode = add(BannerNode(message, intent, badge), modifier)
