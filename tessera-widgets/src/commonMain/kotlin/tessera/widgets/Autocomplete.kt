package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.graphemeWidth
import tessera.core.graphemes
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.terminal.PasteEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Placement
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * Whether the suggestion dropdown of an [autocomplete] is open and which suggestion is highlighted.
 * [autocomplete] remembers one by itself; hoist it to open or close the dropdown from code.
 */
public class AutocompleteState {
    /** True while the dropdown should be shown (it also needs focus and at least one suggestion). */
    public var expanded: Boolean = false

    /** Index of the highlighted suggestion in the filtered list. */
    public var highlighted: Int = 0
        internal set

    /** First suggestion shown in the dropdown. */
    internal var scroll: Int = 0

    /** Opens the dropdown with the first suggestion highlighted. */
    public fun open() {
        expanded = true
        highlighted = 0
        scroll = 0
    }

    /** Closes the dropdown. */
    public fun close() {
        expanded = false
    }
}

/** A suggestion that passed the matcher, with the graphemes to highlight. */
internal class Suggestion(val text: String, val positions: List<Int>)

/** A text field with a suggestion dropdown; see [autocomplete]. */
public class AutocompleteNode internal constructor(
    state: TextFieldState,
    placeholder: String,
    label: String?,
    compact: Boolean,
    enabled: Boolean,
    private val suggestions: List<Suggestion>,
    private val maxVisible: Int,
    /** Dropdown state, kept between frames. */
    public val dropdown: AutocompleteState,
    private val onChange: ((String) -> Unit)?,
    private val onSelect: (String) -> Unit,
    private val onSubmit: ((String) -> Unit)?,
) : TextFieldNode(state, placeholder, label, false, compact, enabled, null, onChange, null) {
    /** The filtered suggestions, best first, as shown in the dropdown. */
    public val matches: List<String> get() = suggestions.map { it.text }

    /** True when the dropdown is on screen this frame. */
    public var isDropdownShown: Boolean = false
        internal set

    /** The rest of the highlighted suggestion when it continues the typed text (shown after the cursor). */
    private fun ghost(): String? {
        if (!isDropdownShown || state.cursor != state.length || state.isEmpty) return null
        val s = suggestions.getOrNull(dropdown.highlighted)?.text ?: return null
        val gs = s.graphemes()
        if (gs.size <= state.length) return null
        for (i in 0 until state.length) if (!gs[i].equals(state.chars[i], ignoreCase = true)) return null
        return gs.subList(state.length, gs.size).joinToString("")
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        super.render(canvas, ctx)
        val rest = ghost() ?: return
        val area = textArea(ctx)
        val col = state.chars.sumOf { graphemeWidth(it) } - state.scrollX
        val room = area.width - col
        if (room > 0) canvas.text(area.x + col, area.y, rest, disabledStyle(ctx.theme), room)
    }

    private fun move(delta: Int) {
        dropdown.highlighted = (dropdown.highlighted + delta).coerceIn(0, (suggestions.size - 1).coerceAtLeast(0))
    }

    internal fun accept(index: Int) {
        val s = suggestions.getOrNull(index)?.text ?: return
        dropdown.close()
        if (state.text != s) {
            // One edit, so a single Ctrl+Z brings back what was typed.
            state.replaceAll(s)
            onChange?.invoke(state.text)
        } else {
            state.cursor = state.length
        }
        onSelect(state.text)
    }

    private fun edited() {
        dropdown.open()
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        val open = isDropdownShown
        val plain = event.isPlain
        if (open && plain) {
            val page = (minOf(maxVisible, suggestions.size) - 1).coerceAtLeast(1)
            when {
                event.code == KeyCode.Up -> move(-1)
                event.code == KeyCode.Down -> move(1)
                event.code == KeyCode.PageUp -> move(-page)
                event.code == KeyCode.PageDown -> move(page)
                event.code == KeyCode.Enter -> accept(dropdown.highlighted)
                event.code == KeyCode.Tab && !event.shift -> accept(dropdown.highlighted)
                event.code == KeyCode.Escape -> dropdown.close()
                event.code == KeyCode.Right && ghost() != null -> accept(dropdown.highlighted)
                else -> return editKey(event, ctx)
            }
            return true
        }
        if (!open && (event.code == KeyCode.Down && (plain || (event.alt && !event.ctrl)))) {
            if (suggestions.isEmpty()) return false
            dropdown.open()
            return true
        }
        if (event.code == KeyCode.Enter && plain) {
            val submit = onSubmit ?: return false
            dropdown.close()
            submit(state.text)
            return true
        }
        return editKey(event, ctx)
    }

    private fun editKey(event: KeyEvent, ctx: UiContext): Boolean {
        val before = state.version
        val handled = super.onKey(event, ctx)
        if (state.version != before) edited()
        return handled
    }

    override fun onPaste(event: PasteEvent, ctx: UiContext): Boolean {
        val before = state.version
        val handled = super.onPaste(event, ctx)
        if (state.version != before) edited()
        return handled
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return if (isDropdownShown) {
            listOf(KeyHint(g.arrowUp + g.arrowDown, "move"), KeyHint("Tab", "complete"), KeyHint("Esc", "close"))
        } else {
            listOfNotNull(
                if (suggestions.isNotEmpty()) KeyHint(g.arrowDown, "suggestions") else null,
                if (onSubmit != null) KeyHint(g.enter, "submit") else null,
            )
        }
    }
}

/** The suggestion list of an open [autocomplete]. It never takes focus: typing stays in the field. */
internal class AutocompleteMenuNode(
    private val field: AutocompleteNode,
    /** Cells of the field left of the menu. */
    private val fieldOffset: Int,
    private val suggestions: List<Suggestion>,
    private val maxVisible: Int,
    private val state: AutocompleteState,
) : tessera.ui.Node() {
    override fun measureContent(available: Size, ctx: UiContext): Size {
        val textW = suggestions.maxOfOrNull { it.text.displayWidth() } ?: 0
        val w = maxOf(field.bounds.width - fieldOffset, textW + 4, 8)
        // Never taller than the room below or above the field: the list must not cover what is being typed.
        val f = field.bounds
        val room = maxOf(ctx.screen.height - f.bottom, f.y).coerceAtMost(available.height)
        if (room < 3) {
            // Not even one row fits beside the field: no list this frame, and keys go to the field.
            field.isDropdownShown = false
            return Size(0, 0)
        }
        val h = minOf(suggestions.size, maxVisible.coerceAtLeast(1)) + 2
        return Size(minOf(w, available.width), minOf(h, room))
    }

    private val visibleRows: Int get() = (bounds.height - 2).coerceAtLeast(0)

    private fun reveal() {
        val v = visibleRows
        if (v <= 0) return
        val h = state.highlighted
        if (h < state.scroll) state.scroll = h
        if (h >= state.scroll + v) state.scroll = h - v + 1
        state.scroll = state.scroll.coerceIn(0, (suggestions.size - v).coerceAtLeast(0))
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val w = canvas.width
        val h = canvas.height
        if (w <= 0 || h <= 0) return
        state.highlighted = state.highlighted.coerceIn(0, (suggestions.size - 1).coerceAtLeast(0))
        reveal()
        canvas.border(canvas.bounds, popupBorder(t), t.borderFocused)
        val rows = visibleRows
        for (r in 0 until rows) {
            val i = state.scroll + r
            if (i >= suggestions.size) break
            val y = 1 + r
            val hl = i == state.highlighted
            if (hl) canvas.fill(Rect(1, y, (w - 2).coerceAtLeast(0), 1), " ", t.selection)
            val base = if (hl) t.selection else t.text
            val s = suggestions[i]
            canvas.highlightedText(2, y, s.text, s.positions, base, matchStyle(t, hl), w - 4, g.ellipsis)
        }
        if (w >= 4) {
            if (state.scroll > 0) canvas.text(w - 2, 0, g.triangleUp, t.muted)
            if (state.scroll + rows < suggestions.size) canvas.text(w - 2, h - 1, g.triangleDown, t.muted)
        }
    }

    private fun rowAt(x: Int, y: Int): Int {
        val lx = x - bounds.x
        val ly = y - bounds.y - 1
        if (lx < 1 || lx >= bounds.width - 1 || ly !in 0 until visibleRows) return -1
        val i = state.scroll + ly
        return if (i < suggestions.size) i else -1
    }

    private fun highlight(i: Int) {
        state.highlighted = i.coerceIn(0, (suggestions.size - 1).coerceAtLeast(0))
        reveal()
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        when (event.action) {
            MouseAction.Move -> rowAt(event.x, event.y).let { if (it >= 0) highlight(it) }
            MouseAction.Press, MouseAction.Drag -> {
                if (event.action == MouseAction.Press && event.button != MouseButton.Left) return false
                if (event.action == MouseAction.Drag && !isOwnDrag(event)) return false
                val i = rowAt(event.x, event.y)
                if (i >= 0) highlight(i)
            }
            MouseAction.Release -> {
                // Only a release that ends a left press on the list accepts (not a right click).
                if (!isPressed) return false
                val i = rowAt(event.x, event.y)
                if (i >= 0) field.accept(i)
            }
            MouseAction.ScrollUp -> highlight(state.highlighted - 1)
            MouseAction.ScrollDown -> highlight(state.highlighted + 1)
            else -> return false
        }
        return true
    }
}

/** The default matcher of [autocomplete]: [FuzzyMatch.match]. */
private val defaultMatcher: (String, String) -> FuzzyMatch? = { query, text -> FuzzyMatch.match(query, text) }

/**
 * A text field with a suggestion dropdown. Typing opens a list of the [suggestions] that match the text,
 * best first, with the matched characters highlighted; [matcher] decides what matches and how well (by
 * default a case-insensitive fuzzy match where prefix matches rank first, see [FuzzyMatch.match]). The rest
 * of the highlighted suggestion appears after the cursor in a dim style when it continues the typed text.
 *
 * Keys: the [textField] editing keys; while the list is open Up/Down/PageUp/PageDown move, Tab, Enter (or
 * Right at the end of the text, over the dim completion) accept the highlighted suggestion, Esc closes the
 * list (a second Esc goes to the parent, closing an enclosing dialog). With the list closed Down opens it and
 * Enter calls [onSubmit]. Mouse: a click on a suggestion accepts it, the wheel moves the highlight, hover
 * highlights.
 *
 * The list is a non-modal overlay: the field keeps focus and typing continues in it. It opens below the field,
 * or above it when there is more room there, and shrinks to fit so it never covers the field. Accepting fills
 * the field with the suggestion as one edit (one Ctrl+Z restores the typed text), calls [onChange] (when the
 * text changed) and [onSelect]. Suggestions longer than the state's `maxLength` are not offered.
 *
 * ```
 * val city = remember { TextFieldState() }
 * autocomplete(city, listOf("Amsterdam", "Berlin", "Bern", "Lisbon"), label = "City", onSelect = { pick(it) })
 * ```
 */
public fun Ui.autocomplete(
    state: TextFieldState,
    suggestions: List<String>,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    label: String? = null,
    compact: Boolean = false,
    enabled: Boolean = true,
    maxVisible: Int = 6,
    matcher: (query: String, suggestion: String) -> FuzzyMatch? = defaultMatcher,
    onChange: ((String) -> Unit)? = null,
    onSelect: (String) -> Unit = {},
    onSubmit: ((String) -> Unit)? = null,
    dropdown: AutocompleteState = rememberForChild<AutocompleteNode, AutocompleteState>(modifier) { AutocompleteState() },
): AutocompleteNode {
    val query = state.text
    val ranked = FuzzyMatch.rank(suggestions) { matcher(query, it) }.map { Suggestion(it.first, it.second.positions) }
    return autocompleteField(state, ranked, modifier, placeholder, label, compact, enabled, maxVisible, onChange, onSelect, onSubmit, dropdown)
}

/**
 * An [autocomplete] whose suggestions come from [suggestions], called with the current text on every frame:
 * use it when the candidates depend on the query (a search, a file system). The returned list is shown as is,
 * in its order; [matcher] only marks the characters to highlight.
 *
 * ```
 * val path = remember { TextFieldState() }
 * autocomplete(path, suggestions = { q -> files.filter { it.startsWith(q) }.take(50) }, label = "Path")
 * ```
 */
public fun Ui.autocomplete(
    state: TextFieldState,
    suggestions: (query: String) -> List<String>,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    label: String? = null,
    compact: Boolean = false,
    enabled: Boolean = true,
    maxVisible: Int = 6,
    matcher: (query: String, suggestion: String) -> FuzzyMatch? = defaultMatcher,
    onChange: ((String) -> Unit)? = null,
    onSelect: (String) -> Unit = {},
    onSubmit: ((String) -> Unit)? = null,
    dropdown: AutocompleteState = rememberForChild<AutocompleteNode, AutocompleteState>(modifier) { AutocompleteState() },
): AutocompleteNode {
    val query = state.text
    val list = suggestions(query).map { Suggestion(it, matcher(query, it)?.positions ?: emptyList()) }
    return autocompleteField(state, list, modifier, placeholder, label, compact, enabled, maxVisible, onChange, onSelect, onSubmit, dropdown)
}

private fun Ui.autocompleteField(
    state: TextFieldState,
    suggestions: List<Suggestion>,
    modifier: Modifier,
    placeholder: String,
    label: String?,
    compact: Boolean,
    enabled: Boolean,
    maxVisible: Int,
    onChange: ((String) -> Unit)?,
    onSelect: (String) -> Unit,
    onSubmit: ((String) -> Unit)?,
    dropdown: AutocompleteState,
): AutocompleteNode {
    // A suggestion longer than maxLength could only be accepted cut, so it is not offered.
    val max = state.maxLength
    val offered = if (max == null) suggestions else suggestions.filter { it.text.graphemes().size <= max }
    val node = AutocompleteNode(
        state, placeholder, label, compact, enabled, offered, maxVisible, dropdown, onChange, onSelect, onSubmit,
    )
    // The list is a child of the field, so a click on it keeps focus in the field.
    return add(node, modifier) {
        if (dropdown.expanded && (!enabled || !isFocused(node.key))) dropdown.close()
        if (dropdown.expanded && offered.isNotEmpty()) {
            node.isDropdownShown = true
            dropdown.highlighted = dropdown.highlighted.coerceIn(0, offered.size - 1)
            // Line the suggestions up with the typed text: the list's text column is 2 cells in.
            val offset = if (compact) (prefixCells(label) - 2).coerceAtLeast(0) else 0
            overlay(
                placement = Placement.Anchored(node.key, offsetX = offset),
                modal = false,
                dimBackground = false,
                onDismiss = { dropdown.close() },
            ) {
                add(AutocompleteMenuNode(node, offset, offered, maxVisible, dropdown))
            }
        }
    }
}

/** Cells before the text of a compact field: the label and a space, the prompt and a space. */
private fun Ui.prefixCells(label: String?): Int =
    (label?.let { it.displayWidth() + 1 } ?: 0) + theme.glyphs.prompt.displayWidth() + 1
