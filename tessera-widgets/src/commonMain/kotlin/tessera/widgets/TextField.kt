package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.dropWidth
import tessera.core.graphemeWidth
import tessera.core.graphemes
import tessera.core.truncateToWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.terminal.PasteEvent
import tessera.ui.Dimension
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * Editable text with a cursor, shared by [TextFieldState] and [TextAreaState].
 *
 * Text is edited by grapheme (user-perceived character), so CJK characters, emoji and combining marks are
 * inserted, deleted and stepped over as a whole. [cursor] counts graphemes, from 0 (before the first one) to
 * [length] (after the last one).
 */
public abstract class TextEditState internal constructor(
    initialText: String,
    /** The most graphemes the text may hold, or null for no limit. Longer input is cut. */
    public val maxLength: Int?,
    internal val multiline: Boolean,
) {
    init {
        require(maxLength == null || maxLength >= 0) { "maxLength must not be negative: $maxLength" }
    }

    internal val chars: ArrayList<String> = ArrayList(limit(sanitize(initialText).graphemes()))

    private class Snapshot(val chars: List<String>, val cursor: Int)

    private val undoStack = ArrayList<Snapshot>()
    private var typing = false

    /** Increases on every change of the text. */
    internal var version: Int = 0
        private set

    /** Column that Up/Down try to keep (multi-line editing), or -1. */
    internal var preferredColumn: Int = -1

    /** Cursor position in graphemes, `0..length`. */
    public var cursor: Int = chars.size
        set(value) {
            field = value.coerceIn(0, chars.size)
            typing = false
            preferredColumn = -1
        }

    /** The whole text. Setting it moves the cursor to the end and clears the undo history. */
    public var text: String
        get() = chars.joinToString("")
        set(value) {
            chars.clear()
            chars.addAll(limit(sanitize(value).graphemes()))
            undoStack.clear()
            cursor = chars.size
            touched = false
            version++
        }

    /** Number of graphemes in the text. */
    public val length: Int get() = chars.size

    /** True when the text is empty. */
    public val isEmpty: Boolean get() = chars.isEmpty()

    /**
     * True once the text was edited or a submit was tried; validation messages wait for this. [clear] and
     * setting [text] reset it.
     */
    public var touched: Boolean = false

    /** True when [undo] has something to restore. */
    public val canUndo: Boolean get() = undoStack.isNotEmpty()

    private fun limit(list: List<String>): List<String> {
        val max = maxLength ?: return list
        return if (list.size > max) list.subList(0, max.coerceAtLeast(0)) else list
    }

    /** Normalizes input: line breaks become spaces (single line) or `\n`, tabs become spaces, controls go. */
    internal fun sanitize(s: String): String {
        if (s.none { it.code < 0x20 || it.code == 0x7F }) return s
        val norm = s.replace("\r\n", "\n").replace('\r', '\n')
        return buildString {
            for (c in norm) {
                when {
                    c == '\n' -> append(if (multiline) '\n' else ' ')
                    c == '\t' -> append(if (multiline) "    " else " ")
                    c.code < 0x20 || c.code == 0x7F -> {}
                    else -> append(c)
                }
            }
        }
    }

    private fun snapshot(coalesce: Boolean = false) {
        if (coalesce && typing) return
        undoStack.add(Snapshot(ArrayList(chars), cursor))
        if (undoStack.size > UNDO_LIMIT) undoStack.removeAt(0)
    }

    private fun changed() {
        version++
        touched = true
        preferredColumn = -1
    }

    /** Inserts [text] at the cursor (cut to [maxLength]) and moves the cursor after it. */
    public fun insert(text: String) {
        var gs = sanitize(text).graphemes()
        maxLength?.let { max -> gs = gs.take((max - chars.size).coerceAtLeast(0)) }
        if (gs.isEmpty()) return
        val single = gs.size == 1 && gs[0] != " " && gs[0] != "\n"
        snapshot(coalesce = single)
        val at = cursor
        chars.addAll(at, gs)
        cursor = at + gs.size
        typing = single
        changed()
    }

    /**
     * Replaces the whole text with [text] (cut to [maxLength]) as one edit that a single [undo] reverts, and puts
     * the cursor at the end. Unlike setting [text], it keeps the undo history.
     */
    internal fun replaceAll(text: String) {
        val gs = limit(sanitize(text).graphemes())
        if (gs == chars) {
            cursor = chars.size
            return
        }
        snapshot()
        chars.clear()
        chars.addAll(gs)
        cursor = chars.size
        changed()
    }

    /** Removes the graphemes in `from until to` and puts the cursor at [from]. */
    public fun delete(from: Int, to: Int) {
        val a = from.coerceIn(0, chars.size)
        val b = to.coerceIn(a, chars.size)
        if (a == b) return
        snapshot()
        chars.subList(a, b).clear()
        cursor = a
        changed()
    }

    /** Backspace: removes the grapheme before the cursor. */
    public fun deleteBackward(): Unit = delete(cursor - 1, cursor)

    /** Delete: removes the grapheme after the cursor. */
    public fun deleteForward(): Unit = delete(cursor, cursor + 1)

    /** Removes the word before the cursor (Ctrl+W). */
    public fun deleteWordBackward(): Unit = delete(wordStartBefore(cursor), cursor)

    /** Removes the word after the cursor (Alt+D). */
    public fun deleteWordForward(): Unit = delete(cursor, wordEndAfter(cursor))

    /** Removes everything from the start of the line to the cursor (Ctrl+U). */
    public fun deleteToLineStart(): Unit = delete(lineStart(cursor), cursor)

    /** Removes everything from the cursor to the end of the line, or the line break at its end (Ctrl+K). */
    public fun deleteToLineEnd() {
        val end = lineEnd(cursor)
        delete(cursor, if (end == cursor) cursor + 1 else end)
    }

    /**
     * Removes all text and resets [touched], so a form cleared after a submit does not show validation
     * messages until the user types again. It can be undone.
     */
    public fun clear() {
        delete(0, chars.size)
        touched = false
    }

    /** Restores the text before the last edit. Returns false when there is nothing to undo. */
    public fun undo(): Boolean {
        val s = undoStack.removeLastOrNull() ?: return false
        chars.clear()
        chars.addAll(s.chars)
        cursor = s.cursor
        changed()
        return true
    }

    /** Moves the cursor one grapheme left. */
    public fun moveLeft() {
        cursor -= 1
    }

    /** Moves the cursor one grapheme right. */
    public fun moveRight() {
        cursor += 1
    }

    /** Moves the cursor to the start of the previous word. */
    public fun moveWordLeft() {
        cursor = wordStartBefore(cursor)
    }

    /** Moves the cursor to the end of the next word. */
    public fun moveWordRight() {
        cursor = wordEndAfter(cursor)
    }

    /** Moves the cursor to the start of its line. */
    public fun moveLineStart() {
        cursor = lineStart(cursor)
    }

    /** Moves the cursor to the end of its line. */
    public fun moveLineEnd() {
        cursor = lineEnd(cursor)
    }

    /** Moves the cursor before the first grapheme. */
    public fun moveToStart() {
        cursor = 0
    }

    /** Moves the cursor after the last grapheme. */
    public fun moveToEnd() {
        cursor = chars.size
    }

    private fun isWord(g: String): Boolean = g.isNotEmpty() && (g[0].isLetterOrDigit() || g[0] == '_' || g[0].code > 0x2E7F)

    internal fun wordStartBefore(from: Int): Int {
        var i = from.coerceIn(0, chars.size)
        while (i > 0 && !isWord(chars[i - 1])) i--
        while (i > 0 && isWord(chars[i - 1])) i--
        return i
    }

    internal fun wordEndAfter(from: Int): Int {
        var i = from.coerceIn(0, chars.size)
        while (i < chars.size && !isWord(chars[i])) i++
        while (i < chars.size && isWord(chars[i])) i++
        return i
    }

    internal fun lineStart(from: Int): Int {
        var i = from.coerceIn(0, chars.size)
        while (i > 0 && chars[i - 1] != "\n") i--
        return i
    }

    internal fun lineEnd(from: Int): Int {
        var i = from.coerceIn(0, chars.size)
        while (i < chars.size && chars[i] != "\n") i++
        return i
    }

    /**
     * The editing keys both editors share: printable characters, Backspace/Delete, Left/Right (word-wise
     * with Ctrl or Alt), Alt+B/F, Ctrl+A/E (line start/end), Ctrl+U/K/W (kill), Alt+D, Ctrl+D, Ctrl+H, Ctrl+Z.
     */
    internal fun handleEditKey(e: KeyEvent): Boolean {
        if (e.isPrintable) {
            insert(e.char)
            return true
        }
        val word = e.ctrl || e.alt
        when (e.code) {
            KeyCode.Backspace -> if (word) deleteWordBackward() else deleteBackward()
            KeyCode.Delete -> if (word) deleteWordForward() else deleteForward()
            KeyCode.Left -> if (word) moveWordLeft() else moveLeft()
            KeyCode.Right -> if (word) moveWordRight() else moveRight()
            KeyCode.Char -> when {
                e.ctrl && !e.alt -> when (e.char.lowercase()) {
                    "a" -> moveLineStart()
                    "e" -> moveLineEnd()
                    "u" -> deleteToLineStart()
                    "k" -> deleteToLineEnd()
                    "w" -> deleteWordBackward()
                    "d" -> deleteForward()
                    "h" -> deleteBackward()
                    "z" -> undo()
                    else -> return false
                }
                e.alt && !e.ctrl -> when (e.char) {
                    "b" -> moveWordLeft()
                    "f" -> moveWordRight()
                    "d" -> deleteWordForward()
                    else -> return false
                }
                else -> return false
            }
            else -> return false
        }
        return true
    }

    private companion object {
        const val UNDO_LIMIT = 100
    }
}

/**
 * The text and cursor of a [textField]. Create it once and keep it:
 *
 * ```
 * val name = remember { TextFieldState() }
 * textField(name, placeholder = "Your name")
 * text("Hello, ${name.text}")
 * ```
 *
 * Line breaks in typed or pasted text become spaces.
 */
public class TextFieldState(
    initialText: String = "",
    maxLength: Int? = null,
) : TextEditState(initialText, maxLength, multiline = false) {
    /** First visible cell of the text (horizontal scrolling). */
    internal var scrollX: Int = 0
}

/** Cell index → grapheme index: the grapheme whose cells contain [col], or the end. */
internal fun indexAtColumn(widths: List<Int>, from: Int, to: Int, col: Int): Int {
    var i = from
    var acc = 0
    while (i < to && acc + widths[i] <= col) {
        acc += widths[i]
        i++
    }
    return i
}

/**
 * Draws one line of [state] (as the graphemes [shown]) into [area] (relative to the node's bounds), scrolling
 * horizontally to keep the cursor inside, or [placeholder] in muted when the text is empty. Places the
 * terminal cursor when [focused].
 */
internal fun Node.drawEditLine(
    canvas: Canvas,
    ctx: UiContext,
    state: TextFieldState,
    shown: List<String>,
    area: Rect,
    focused: Boolean,
    style: Style,
    placeholder: String,
) {
    val t = ctx.theme
    val w = area.width
    if (w <= 0) return
    if (state.isEmpty) {
        state.scrollX = 0
        if (placeholder.isNotEmpty()) {
            canvas.text(area.x, area.y, placeholder.truncateToWidth(w, t.glyphs.ellipsis), t.muted, w)
        }
        if (focused) showCursor(ctx, bounds.x + area.x, bounds.y + area.y)
        return
    }
    val widths = shown.map { graphemeWidth(it) }
    var cursorCol = 0
    for (i in 0 until state.cursor) cursorCol += widths[i]
    val total = widths.sum()
    // Keep the cursor inside the field (one spare cell for the cursor after the last character).
    var scroll = state.scrollX
    if (cursorCol < scroll) scroll = cursorCol
    if (cursorCol >= scroll + w) scroll = cursorCol - w + 1
    scroll = scroll.coerceAtMost((total + 1 - w).coerceAtLeast(0)).coerceAtLeast(0)
    state.scrollX = scroll
    canvas.text(area.x, area.y, shown.joinToString("").dropWidth(scroll), style, w)
    if (focused) showCursor(ctx, bounds.x + area.x + cursorCol - scroll, bounds.y + area.y)
}

/** A single-line text input; see [textField]. */
public open class TextFieldNode(
    /** The edited text. */
    public val state: TextFieldState,
    private val placeholder: String,
    private val label: String?,
    private val password: Boolean,
    private val compact: Boolean,
    private val isEnabled: Boolean,
    validate: ((String) -> String?)?,
    private val onChange: ((String) -> Unit)?,
    private val onSubmit: ((String) -> Unit)?,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled
    override val defaultWidth: Dimension get() = Dimension.Fill()

    private val validator = validate

    /** The validation message for the current text; shown once the field was [TextEditState.touched]. */
    public val error: String? = if (state.touched && validate != null) validate(state.text) else null

    private val fieldRows get() = if (compact) 1 else 3

    /** Graphemes as drawn: masked for passwords. */
    private fun shown(ctx: UiContext): List<String> =
        if (password) List(state.length) { ctx.theme.glyphs.bullet } else state.chars

    private fun prefixWidth(ctx: UiContext): Int =
        (label?.let { it.displayWidth() + 1 } ?: 0) + ctx.theme.glyphs.prompt.displayWidth() + 1

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val textW = maxOf(shown(ctx).sumOf { graphemeWidth(it) }, placeholder.displayWidth()) + 1
        val w = if (compact) prefixWidth(ctx) + textW else maxOf(textW + 4, (label?.displayWidth() ?: 0) + 6)
        return Size(minOf(w, available.width), fieldRows + if (error != null) 1 else 0)
    }

    /** Where the text goes, relative to [bounds]. */
    internal fun textArea(ctx: UiContext): Rect {
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        return if (compact) {
            val p = prefixWidth(ctx)
            Rect(ox + p, oy, (cw - p).coerceAtLeast(0), 1)
        } else {
            Rect(ox + 2, oy + 1, (cw - 4).coerceAtLeast(0), 1)
        }
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        val cw = contentBounds.width
        val focused = isFocused && isEnabled
        val frame = t.fieldFrame(focused, isEnabled, error != null)
        val labelStyle = when {
            !isEnabled -> t.disabled
            focused -> t.title + t.accentStrong
            else -> t.title
        }
        if (compact) {
            var x = ox
            if (label != null) {
                x += canvas.text(x, oy, label, labelStyle, cw) + 1
            }
            val promptStyle = when {
                !isEnabled -> t.disabled
                error != null -> t.danger
                focused -> t.accentStrong
                else -> t.muted
            }
            canvas.text(x, oy, g.prompt, promptStyle, ox + cw - x)
        } else {
            canvas.border(Rect(ox, oy, cw, 3), t.borderStyle, frame)
            var titleEnd = 2
            if (label != null && cw >= 7) {
                canvas.text(ox + 2, oy, " ", frame)
                val n = canvas.text(ox + 3, oy, label.truncateToWidth(cw - 7, g.ellipsis), labelStyle)
                canvas.text(ox + 3 + n, oy, " ", frame)
                titleEnd = 4 + n
            }
            val max = state.maxLength
            if (max != null) {
                val counter = " ${state.length}/$max "
                val cx = cw - 2 - counter.length
                if (cx > titleEnd) canvas.text(ox + cx, oy, counter, t.muted)
            }
        }
        val area = textArea(ctx)
        drawText(canvas, ctx, area, focused)
        if (error != null) {
            val msg = "${g.cross} $error".truncateToWidth(cw, g.ellipsis)
            canvas.text(ox, oy + fieldRows, msg, t.danger, cw)
        }
    }

    private fun drawText(canvas: Canvas, ctx: UiContext, area: Rect, focused: Boolean) {
        val style = if (isEnabled) ctx.theme.text else ctx.theme.disabled
        drawEditLine(canvas, ctx, state, shown(ctx), area, focused, style, placeholder)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        val before = state.version
        val handled = when {
            event.code == KeyCode.Enter && event.isPlain -> submit()
            event.code == KeyCode.Home && event.isPlain -> { state.moveToStart(); true }
            event.code == KeyCode.End && event.isPlain -> { state.moveToEnd(); true }
            else -> state.handleEditKey(event)
        }
        if (state.version != before) onChange?.invoke(state.text)
        return handled
    }

    private fun submit(): Boolean {
        val submit = onSubmit ?: return false
        state.touched = true
        if (validator?.invoke(state.text) == null) submit(state.text)
        return true
    }

    override fun onPaste(event: PasteEvent, ctx: UiContext): Boolean {
        val before = state.version
        state.insert(event.text)
        if (state.version != before) onChange?.invoke(state.text)
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        when (event.action) {
            MouseAction.Press, MouseAction.Drag -> {
                if (event.action == MouseAction.Press && event.button != MouseButton.Left) return false
                if (event.action == MouseAction.Drag && !isOwnDrag(event)) return false
                val area = textArea(ctx)
                val col = event.x - bounds.x - area.x + state.scrollX
                val widths = shown(ctx).map { graphemeWidth(it) }
                state.cursor = indexAtColumn(widths, 0, widths.size, col)
                return true
            }
            MouseAction.Release -> return true
            else -> return false
        }
    }

    override fun hints(ctx: UiContext): List<KeyHint> =
        if (onSubmit != null) listOf(KeyHint(ctx.theme.glyphs.enter, "submit")) else emptyList()
}

/**
 * A single-line text input. By default it is a box (three rows, [label] in the top border); [compact] makes
 * it one row with a `›` prompt. Text wider than the field scrolls horizontally.
 *
 * Keys: characters insert, Backspace/Delete, Left/Right, Home/End or Ctrl+A/Ctrl+E, Ctrl/Alt+Left/Right word
 * moves, Ctrl+U/Ctrl+K/Ctrl+W delete to the start/end/previous word, Ctrl+Z undo, Enter calls [onSubmit] when
 * [validate] accepts the text. A click places the cursor; pasted line breaks become spaces.
 *
 * [validate] returns an error message or null; the message appears under the field once it was edited.
 *
 * ```
 * val email = remember { TextFieldState() }
 * textField(
 *     email,
 *     placeholder = "you@example.com",
 *     label = "Email",
 *     validate = { if ('@' in it) null else "Enter an email address" },
 *     onSubmit = { send(it) },
 * )
 * ```
 */
public fun Ui.textField(
    state: TextFieldState,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    password: Boolean = false,
    label: String? = null,
    compact: Boolean = false,
    enabled: Boolean = true,
    validate: ((String) -> String?)? = null,
    onChange: ((String) -> Unit)? = null,
    onSubmit: ((String) -> Unit)? = null,
): TextFieldNode = add(
    TextFieldNode(state, placeholder, label, password, compact, enabled, validate, onChange, onSubmit),
    modifier,
)
