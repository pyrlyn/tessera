package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** A month calendar; see [datePicker]. */
public class DatePickerNode(
    /** The selected date; the calendar shows its month. */
    public val date: Date,
    /** The first column of the calendar. */
    public val firstDayOfWeek: DayOfWeek,
    /**
     * A date to mark, usually today; null marks none. It is drawn in the accent color and underlined, or bold
     * instead of underlined when the theme's inactive selection is itself an underline (as in `Theme.Mono`), so
     * the mark never looks like the selected day of an unfocused calendar.
     */
    public val today: Date?,
    private val isEnabled: Boolean,
    private val onChange: (Date) -> Unit,
    private val onSubmit: ((Date) -> Unit)?,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled

    /** Column (0..6) of the first day of the month. */
    private val leading: Int = (date.firstOfMonth.dayOfWeek.ordinal - firstDayOfWeek.ordinal).mod(7)

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(minOf(WIDTH, available.width), minOf(HEIGHT, available.height))

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        if (cw <= 0) return
        val focused = isFocused && isEnabled
        // Header: ← November 2026 →
        val arrowStyle = when {
            !isEnabled -> t.disabled
            focused -> t.accentStrong
            else -> t.muted
        }
        val titleStyle = when {
            !isEnabled -> t.disabled
            focused -> t.title + t.accentStrong
            else -> t.title
        }
        val title = "${Date.monthNames[date.month - 1]} ${date.year}"
        val inner = (minOf(cw, WIDTH) - 2 * ARROW_CELLS).coerceAtLeast(0)
        val tw = title.displayWidth()
        val tx = ox + ARROW_CELLS + ((inner - tw) / 2).coerceAtLeast(0)
        canvas.text(tx, oy, fitLabel(title, inner, g), titleStyle, inner)
        canvas.text(ox, oy, g.arrowLeft, arrowStyle, cw)
        val rx = ox + minOf(cw, WIDTH) - g.arrowRight.displayWidth()
        if (rx > ox + g.arrowLeft.displayWidth()) canvas.text(rx, oy, g.arrowRight, arrowStyle)
        // Weekday row.
        for (c in 0 until 7) {
            val name = (firstDayOfWeek + c).shortName
            canvas.text(ox + c * CELL, oy + 1, name, t.muted, cw - c * CELL)
        }
        // Day grid. The today mark must differ from every selection style, also in themes (Mono) whose
        // inactive selection is a plain underline.
        val todayMark = if (t.selectionInactive.isUnderline) Style(bold = true) else Style(underline = true)
        val length = date.lengthOfMonth
        for (d in 1..length) {
            val cell = leading + d - 1
            val x = ox + (cell % 7) * CELL
            val y = oy + 2 + cell / 7
            val selected = d == date.day
            val isToday = today != null && today.year == date.year && today.month == date.month && today.day == d
            var style = when {
                !isEnabled && selected -> t.disabled + Style(reverse = true)
                !isEnabled -> t.disabled
                selected && focused -> t.selection
                selected -> t.selectionInactive
                isToday -> t.accent
                else -> t.text
            }
            if (isToday) style += todayMark
            canvas.text(x, y, d.toString().padStart(2), style, ox + cw - x)
        }
    }

    private fun go(target: Date) {
        if (target != date) onChange(target)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain) return false
        val months = if (event.shift) 12 else 1
        when {
            event.code == KeyCode.Left -> go(date.plusDays(-1))
            event.code == KeyCode.Right -> go(date.plusDays(1))
            event.code == KeyCode.Up -> go(date.plusDays(-7))
            event.code == KeyCode.Down -> go(date.plusDays(7))
            event.code == KeyCode.PageUp -> go(date.plusMonths(-months))
            event.code == KeyCode.PageDown -> go(date.plusMonths(months))
            event.code == KeyCode.Home -> go(date.firstOfMonth)
            event.code == KeyCode.End -> go(date.lastOfMonth)
            event.code == KeyCode.Enter -> {
                val submit = onSubmit ?: return false
                submit(date)
            }
            CollectionRows.isChar(event, "t") && today != null -> go(today)
            else -> return false
        }
        return true
    }

    /** The day of the month at absolute ([x], [y]), or 0. */
    private fun dayAt(x: Int, y: Int): Int {
        val lx = x - contentBounds.x
        val row = y - contentBounds.y - 2
        if (lx !in 0 until WIDTH || row < 0 || lx % CELL == 2) return 0
        val d = row * 7 + lx / CELL - leading + 1
        return if (d in 1..date.lengthOfMonth) d else 0
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (!isEnabled) return false
        when (event.action) {
            MouseAction.Press -> {
                if (event.button != MouseButton.Left) return false
                val lx = event.x - contentBounds.x
                val ly = event.y - contentBounds.y
                val w = minOf(contentBounds.width, WIDTH)
                if (ly == 0) {
                    if (lx in 0 until ARROW_CELLS) go(date.plusMonths(-1))
                    if (lx in w - ARROW_CELLS until w) go(date.plusMonths(1))
                } else {
                    val d = dayAt(event.x, event.y)
                    if (d > 0) go(Date(date.year, date.month, d))
                }
            }
            MouseAction.Release -> {}
            MouseAction.ScrollUp -> go(date.plusMonths(-1))
            MouseAction.ScrollDown -> go(date.plusMonths(1))
            else -> return false
        }
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        val hints = mutableListOf(
            KeyHint(g.arrowLeft + g.arrowRight + g.arrowUp + g.arrowDown, "day"),
            KeyHint("PgUp/PgDn", "month"),
        )
        if (onSubmit != null) hints += KeyHint(g.enter, "choose")
        if (today != null) hints += KeyHint("t", "today")
        return hints
    }

    private companion object {
        /** Cells per day column: two digits and a gap. */
        const val CELL = 3
        const val WIDTH = 7 * CELL - 1
        /** Header, weekday names and six weeks. */
        const val HEIGHT = 8
        /** Header cells that count as the previous/next month arrow when clicked. */
        const val ARROW_CELLS = 2
    }
}

/**
 * A month calendar for picking a [date]:
 *
 * ```
 * ←  November 2026   →
 * Mo Tu We Th Fr Sa Su
 *                    1
 *  2  3  4  5  6  7  8
 *  9 10 11 12 13 14 15
 * ```
 *
 * The calendar always shows the month of [date] and is 20×8 cells. Left/Right move by a day, Up/Down by a
 * week, PageUp/PageDown by a month (Shift+PageUp/PageDown by a year), Home/End go to the first/last day of the
 * month, `t` jumps to [today], and Enter calls [onSubmit]. Clicking a day selects it, clicking the header
 * arrows or turning the wheel changes the month. Moving to another month keeps the day where it can (Jan 31 +
 * 1 month is Feb 28 or 29). [onChange] receives the new date; [today], when given, is marked in the accent
 * color and underlined (bold instead in themes whose inactive selection is an underline, such as `Theme.Mono`).
 *
 * ```
 * var day by remember { mutableStateOf(Date(2026, 11, 9)) }
 * datePicker(day, onChange = { day = it }, today = Date(2026, 11, 9))
 * ```
 */
public fun Ui.datePicker(
    date: Date,
    onChange: (Date) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    firstDayOfWeek: DayOfWeek = DayOfWeek.Monday,
    today: Date? = null,
    onSubmit: ((Date) -> Unit)? = null,
): DatePickerNode = add(DatePickerNode(date, firstDayOfWeek, today, enabled, onChange, onSubmit), modifier)
