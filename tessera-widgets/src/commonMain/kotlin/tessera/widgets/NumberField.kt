package tessera.widgets

import kotlin.math.abs
import kotlin.math.round
import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.graphemeWidth
import tessera.core.toFixed
import tessera.core.truncateToWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.terminal.PasteEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * The typing state of a [numberField]: whether the user is editing its text, and that text. [numberField]
 * remembers one by itself.
 */
public class NumberFieldState {
    /** True while typed text waits to be committed with Enter or by leaving the field. */
    public var isEditing: Boolean = false
        internal set

    /** The text being typed. */
    internal val draft: TextFieldState = TextFieldState()

    /** Set when Enter found text that is not a number; cleared by the next edit. */
    internal var rejected: Boolean = false

    /** Drops the typed text and shows the value again. */
    public fun cancel() {
        isEditing = false
        rejected = false
    }
}

private val NUMBER = Regex("[+-]?([0-9]+\\.?[0-9]*|\\.[0-9]+)([eE][+-]?[0-9]+)?")

/** Text that is a number or can still become one by typing more (`-`, `.`, `1e`, `1e-`). */
private val PARTIAL_NUMBER = Regex("[+-]?(([0-9]+\\.?[0-9]*|\\.[0-9]+)([eE][+-]?[0-9]*)?|\\.)?")

/** True when [text] is a number or the start of one, so it is not shown as an error while being typed. */
internal fun isPartialNumber(text: String): Boolean = PARTIAL_NUMBER.matches(text.trim().replace(',', '.'))

/** Fewest cells of the `[- 1 +]` part of a compact field that still have room for the spaces. */
private const val COMPACT_FIELD = 7

/** Parses typed text as a number (`,` counts as the decimal point), or null when it is not one. */
internal fun parseNumber(text: String): Double? {
    val s = text.trim().replace(',', '.')
    if (!NUMBER.matches(s)) return null
    return s.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
}

/** A numeric spin box; see [numberField]. */
public class NumberFieldNode internal constructor(
    value: Double,
    /** The allowed values. */
    public val range: ClosedFloatingPointRange<Double>,
    /** How much one Up/Down changes the value. */
    public val step: Double,
    /** Digits after the decimal point; values are rounded to them. */
    public val decimals: Int,
    private val format: ((Double) -> String)?,
    private val label: String?,
    private val compact: Boolean,
    private val isEnabled: Boolean,
    /** Typing state, kept between frames. */
    public val state: NumberFieldState,
    private val onChange: (Double) -> Unit,
) : Node() {
    /** The value shown (after a commit, the committed one). */
    public var value: Double = value
        private set

    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled

    private val min = range.start
    private val max = range.endInclusive

    /**
     * True while the typed text cannot become a number (drawn in the danger style). Text that is only the start
     * of one (`-`, `.`, `1e`) counts as an error only after Enter rejected it.
     */
    public val hasError: Boolean
        get() {
            if (!state.isEditing) return false
            val text = state.draft.text
            return parseNumber(text) == null && (state.rejected || !isPartialNumber(text))
        }

    private fun plain(v: Double): String = v.toFixed(decimals)

    private fun shownText(): String = format?.invoke(value) ?: plain(value)

    private fun labelWidth(): Int = label?.let { it.displayWidth() + 1 } ?: 0

    /**
     * The label of a compact field [width] cells wide: cut (or dropped) so the `[- value +]` part keeps
     * [COMPACT_FIELD] cells.
     */
    private fun compactLabel(width: Int, ellipsis: String): String? {
        val l = label ?: return null
        if (l.displayWidth() + 1 + COMPACT_FIELD <= width) return l
        val room = width - 1 - COMPACT_FIELD
        return if (room > ellipsis.displayWidth()) l.truncateToWidth(room, ellipsis) else null
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        var textW = maxOf(shownText().displayWidth(), state.draft.chars.sumOf { graphemeWidth(it) }, 3)
        if (!min.isInfinite()) textW = maxOf(textW, (format?.invoke(min) ?: plain(min)).displayWidth())
        if (!max.isInfinite()) textW = maxOf(textW, (format?.invoke(max) ?: plain(max)).displayWidth())
        textW += 1
        val size = if (compact) {
            Size(labelWidth() + textW + 6, 1)
        } else {
            Size(maxOf(textW + 8, (label?.displayWidth() ?: 0) + 6), 3)
        }
        return Size(minOf(size.width, available.width), size.height)
    }

    /** Where the minus sign, the text and the plus sign go, relative to [bounds]. */
    private class Parts(val minusX: Int, val text: Rect, val plusX: Int)

    private fun parts(ctx: UiContext): Parts {
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val right = ox + contentBounds.width
        return if (compact) {
            val lx = ox + (compactLabel(contentBounds.width, ctx.theme.glyphs.ellipsis)?.let { it.displayWidth() + 1 } ?: 0)
            // Below COMPACT_FIELD cells the spaces around the value go first (`[-1+]`).
            val pad = if (right - lx >= COMPACT_FIELD) 1 else 0
            Parts(lx + 1, Rect(lx + 2 + pad, oy, (right - lx - 4 - 2 * pad).coerceAtLeast(0), 1), right - 2)
        } else {
            Parts(ox + 2, Rect(ox + 4, oy + 1, (right - ox - 8).coerceAtLeast(0), 1), right - 3)
        }
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        if (cw <= 0) return
        val focused = isFocused && isEnabled
        val error = hasError
        val frame = t.fieldFrame(focused, isEnabled, error)
        val labelStyle = when {
            !isEnabled -> t.disabled
            focused -> t.title + t.accentStrong
            else -> t.title
        }
        val p = parts(ctx)
        if (compact) {
            var x = ox
            val shownLabel = compactLabel(cw, g.ellipsis)
            if (shownLabel != null) x += canvas.text(x, oy, shownLabel, labelStyle, cw) + 1
            val bracket = if (focused && !error) t.accentStrong else frame
            canvas.text(x, oy, "[", bracket, ox + cw - x)
            if (ox + cw - 1 > x) canvas.text(ox + cw - 1, oy, "]", bracket)
        } else {
            canvas.border(Rect(ox, oy, cw, 3), t.borderStyle, frame)
            if (label != null && cw >= 7) {
                canvas.text(ox + 2, oy, " ", frame)
                val n = canvas.text(ox + 3, oy, label.truncateToWidth(cw - 7, g.ellipsis), labelStyle)
                canvas.text(ox + 3 + n, oy, " ", frame)
            }
        }
        val y = p.text.y
        if (p.plusX > p.minusX) {
            canvas.text(p.minusX, y, "-", affordance(ctx, focused, value > min), 1)
            canvas.text(p.plusX, y, "+", affordance(ctx, focused, value < max), 1)
        }
        val textStyle = when {
            !isEnabled -> t.disabled
            error -> t.danger
            else -> t.text
        }
        if (state.isEditing) {
            drawEditLine(canvas, ctx, state.draft, state.draft.chars, p.text, focused, textStyle, "")
        } else if (p.text.width > 0) {
            canvas.text(p.text.x, y, shownText().truncateToWidth(p.text.width, g.ellipsis), textStyle, p.text.width)
            if (focused) showCursor(ctx, bounds.x + p.text.x, bounds.y + y)
        }
    }

    private fun affordance(ctx: UiContext, focused: Boolean, possible: Boolean) = when {
        !isEnabled || !possible -> disabledStyle(ctx.theme)
        focused -> ctx.theme.accentStrong
        else -> ctx.theme.muted
    }

    /** Rounds [v] to [decimals] and keeps it in [range]. */
    private fun normalize(v: Double): Double {
        var factor = 1.0
        repeat(decimals) { factor *= 10.0 }
        val scaled = v * factor
        val rounded = if (abs(scaled) < 1e15) round(scaled) / factor else v
        return rounded.coerceIn(min, max)
    }

    private fun set(v: Double) {
        val n = normalize(v)
        if (n != value) {
            value = n
            onChange(n)
        }
    }

    private fun stepBy(times: Int) {
        val base = if (state.isEditing) parseNumber(state.draft.text) ?: value else value
        state.cancel()
        set(base + times * step)
    }

    /** Commits the typed text: returns false (and keeps editing) when it is not a number. */
    private fun commit(): Boolean {
        val v = parseNumber(state.draft.text)
        if (v == null) {
            state.rejected = true
            return false
        }
        state.cancel()
        set(v)
        return true
    }

    /** Called when focus left the field: commits valid text, drops anything else. */
    internal fun commitOnBlur() {
        if (state.isEditing && !commit()) state.cancel()
    }

    private fun startEditing(text: String) {
        state.draft.text = text
        state.isEditing = true
        state.rejected = false
    }

    private fun edit(event: KeyEvent): Boolean {
        val before = state.draft.version
        val handled = state.draft.handleEditKey(event)
        if (state.draft.version != before) state.rejected = false
        return handled
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        val editing = state.isEditing
        if (event.isPlain) {
            when (event.code) {
                KeyCode.Up -> stepBy(1)
                KeyCode.Down -> stepBy(-1)
                KeyCode.PageUp -> stepBy(10)
                KeyCode.PageDown -> stepBy(-10)
                KeyCode.Home -> when {
                    editing -> state.draft.moveToStart()
                    min.isInfinite() -> return false
                    else -> set(min)
                }
                KeyCode.End -> when {
                    editing -> state.draft.moveToEnd()
                    max.isInfinite() -> return false
                    else -> set(max)
                }
                KeyCode.Enter -> if (editing) commit() else return false
                KeyCode.Escape -> if (editing) state.cancel() else return false
                KeyCode.Char -> if (!editing) {
                    val c = event.char
                    when {
                        c == "+" || c == "=" -> stepBy(1)
                        // With negative values allowed, `-` starts typing one; otherwise it steps down.
                        c == "-" && min < 0.0 -> startEditing("-")
                        c == "-" -> stepBy(-1)
                        c.length == 1 && (c[0].isDigit() || c == "." || c == ",") -> {
                            startEditing("")
                            state.draft.insert(c)
                        }
                        else -> return false
                    }
                } else {
                    return typeWhileEditing(event)
                }
                else -> return editKey(event)
            }
            return true
        }
        return editKey(event)
    }

    /**
     * A character typed while editing. A sign that cannot be part of the number at the cursor (`12+`), and `=`,
     * step from the typed value like Up/Down; everything else edits the text.
     */
    private fun typeWhileEditing(event: KeyEvent): Boolean {
        val c = event.char
        val delta = when (c) {
            "+", "=" -> 1
            "-" -> -1
            else -> 0
        }
        if (delta != 0 && parseNumber(state.draft.text) != null) {
            val d = state.draft
            val after = d.chars.subList(0, d.cursor).joinToString("") + c + d.chars.subList(d.cursor, d.length).joinToString("")
            if (c == "=" || !isPartialNumber(after)) {
                stepBy(delta)
                return true
            }
        }
        return edit(event)
    }

    /** An editing key: starts editing the current value's text first when needed. */
    private fun editKey(event: KeyEvent): Boolean {
        if (state.isEditing) return edit(event)
        if (event.code == KeyCode.Tab || event.code == KeyCode.Escape) return false
        startEditing(plain(value))
        if (edit(event)) return true
        state.cancel()
        return false
    }

    override fun onPaste(event: PasteEvent, ctx: UiContext): Boolean {
        if (!state.isEditing) startEditing("")
        state.draft.insert(event.text)
        state.rejected = false
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        when (event.action) {
            MouseAction.ScrollUp -> if (isFocused) { stepBy(1); return true } else return false
            MouseAction.ScrollDown -> if (isFocused) { stepBy(-1); return true } else return false
            MouseAction.Press -> if (event.button == MouseButton.Left && state.isEditing) placeCursor(event, ctx)
            else -> {}
        }
        return handleClick(event) {
            val p = parts(ctx)
            val x = event.x - bounds.x
            val onRow = event.y - bounds.y == p.text.y
            when {
                !onRow -> {}
                x <= p.minusX && x >= p.minusX - 1 -> stepBy(-1)
                x >= p.plusX && x <= p.plusX + 1 -> stepBy(1)
            }
        }
    }

    private fun placeCursor(event: MouseEvent, ctx: UiContext) {
        val area = parts(ctx).text
        val col = event.x - bounds.x - area.x
        if (col < 0 || col >= area.width) return
        val widths = state.draft.chars.map { graphemeWidth(it) }
        state.draft.cursor = indexAtColumn(widths, 0, widths.size, col + state.draft.scrollX)
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return if (state.isEditing) {
            listOf(KeyHint(g.enter, "set"), KeyHint("Esc", "cancel"), KeyHint(g.arrowUp + g.arrowDown, "step"))
        } else {
            listOf(KeyHint(g.arrowUp + g.arrowDown, "step"), KeyHint("PgUp/PgDn", "step x10"))
        }
    }
}

/** Digits a [numberField] shows by default: enough for multiples of [step] from [min]. */
private fun defaultDecimals(step: Double, min: Double): Int =
    if (!min.isInfinite() && min != 0.0) maxOf(decimalsFor(step), decimalsFor(abs(min))) else decimalsFor(step)

/**
 * A numeric spin box: the value between `-` and `+` affordances, in a box with [label] in its border, or on one
 * row (`Label [- 42 +]`) when [compact]. Values are rounded to [decimals] (by default as many as [step] needs)
 * and kept in [range]; [format] changes how the value is shown while not typing.
 *
 * Keys: Up/Down or `+`/`-` change the value by [step], PageUp/PageDown by ten steps, Home/End jump to the ends
 * of a finite [range]. Typing a digit replaces the text (Backspace, Left/Right and the other [textField]
 * editing keys edit the current one); Enter or leaving the field commits it, clamped to [range], and Esc
 * cancels. When [range] allows negative values, `-` starts typing a negative number instead of stepping (Down
 * still steps). While typing, `+`, `=` and a `-` that cannot be a sign at the cursor step from the typed value;
 * a sign at the start or after an exponent (`1e-3`) is typed. Text that cannot become a number is drawn in the
 * danger style, and so is unfinished text (`-`, `1e`) that Enter rejected; Enter keeps it for correction.
 * Letters go on to app key bindings while not typing. Mouse: a click on `-` or `+` steps, the wheel steps while
 * the field has focus. A compact field that is too narrow cuts its label first.
 *
 * ```
 * var replicas by remember { mutableStateOf(3.0) }
 * numberField(replicas, onChange = { replicas = it }, range = 1.0..20.0, label = "Replicas")
 * ```
 */
public fun Ui.numberField(
    value: Double,
    onChange: (Double) -> Unit,
    range: ClosedFloatingPointRange<Double> = Double.NEGATIVE_INFINITY..Double.POSITIVE_INFINITY,
    step: Double = 1.0,
    modifier: Modifier = Modifier,
    decimals: Int? = null,
    format: ((Double) -> String)? = null,
    label: String? = null,
    compact: Boolean = false,
    enabled: Boolean = true,
    state: NumberFieldState = rememberForChild<NumberFieldNode, NumberFieldState>(modifier) { NumberFieldState() },
): NumberFieldNode {
    require(range.start <= range.endInclusive) { "range must not be empty: $range" }
    require(step > 0.0 && !step.isInfinite()) { "step must be positive: $step" }
    require(decimals == null || decimals in 0..9) { "decimals must be in 0..9: $decimals" }
    val digits = decimals ?: defaultDecimals(step, range.start).coerceIn(0, 9)
    if (!enabled) state.cancel()
    val node = add(
        NumberFieldNode(value, range, step, digits, format, label, compact, enabled, state, onChange),
        modifier,
    )
    if (state.isEditing && !isFocused(node.key)) node.commitOnBlur()
    return node
}
