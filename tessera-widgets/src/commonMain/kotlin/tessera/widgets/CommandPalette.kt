package tessera.widgets

import tessera.core.Canvas
import tessera.core.Rect
import tessera.core.Size
import tessera.core.displayWidth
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
import tessera.ui.OverlayNode
import tessera.ui.Placement
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * An entry of a [commandPalette]. [keys] is only displayed (right-aligned, for example `^S`); bind the
 * shortcut yourself with `onKey`. [group] is shown before the label (`File: Save`) and can be searched too.
 */
public data class Command(
    /** The text of the entry; the query is matched against it. */
    public val label: String,
    /** Shortcut shown right-aligned, for example `^S` or `Ctrl+S`; display only. */
    public val keys: String? = null,
    /** Category shown before the label, for example `File`. */
    public val group: String? = null,
    /** Disabled commands are drawn muted and cannot be highlighted or run. */
    public val enabled: Boolean = true,
)

/**
 * The query and highlight of a [commandPalette]. [commandPalette] remembers one while it is shown, so every
 * opening starts empty; hoist it to keep the query between openings or to prefill it.
 */
public class CommandPaletteState {
    /** The search text. */
    public val query: TextFieldState = TextFieldState()

    /** Index of the highlighted entry in the filtered list, or -1 when no entry can be run. */
    public var highlighted: Int = -1
        internal set

    /** First entry shown. */
    internal var scroll: Int = 0

    /** [TextEditState.version] of [query] the highlight was computed for. */
    internal var seenVersion: Int = -1
}

/** A command that matched the query, with the graphemes of its display text to highlight. */
internal class PaletteEntry(val command: Command, val prefix: String, val positions: List<Int>)

/** Matches [query] against the label of [c], then against its group and label together. */
internal fun matchCommand(query: String, c: Command): Pair<PaletteEntry, Int>? {
    val prefix = c.group?.let { "$it: " } ?: ""
    val shift = prefix.graphemes().size
    FuzzyMatch.match(query, c.label)?.let { m ->
        return PaletteEntry(c, prefix, m.positions.map { it + shift }) to m.score
    }
    if (prefix.isEmpty()) return null
    val m = FuzzyMatch.match(query, prefix + c.label) ?: return null
    // Group matches rank below label matches.
    return PaletteEntry(c, prefix, m.positions) to m.score - 4000
}

/** The search box and command list of a [commandPalette]. */
public class CommandPaletteNode internal constructor(
    private val total: Int,
    private val entries: List<PaletteEntry>,
    private val title: String?,
    private val placeholder: String,
    private val paletteWidth: Int,
    private val maxVisible: Int,
    /** Query and highlight, kept while the palette is shown. */
    public val state: CommandPaletteState,
    private val onDismiss: () -> Unit,
    private val onRun: (Command) -> Unit,
) : Node() {
    override val focusable: Boolean get() = true

    /** The commands that match the query, best first. */
    public val matches: List<Command> get() = entries.map { it.command }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val rows = entries.size.coerceIn(1, maxVisible.coerceAtLeast(1))
        return Size(minOf(paletteWidth, available.width), minOf(rows + 4, available.height))
    }

    /** List rows that fit, known after layout. */
    private val listRows: Int get() = (bounds.height - 4).coerceAtLeast(0)

    private fun reveal() {
        val v = listRows
        val h = state.highlighted
        if (v > 0 && h >= 0) {
            if (h < state.scroll) state.scroll = h
            if (h >= state.scroll + v) state.scroll = h - v + 1
        }
        state.scroll = state.scroll.coerceIn(0, (entries.size - v).coerceAtLeast(0))
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        val g = t.glyphs
        val w = canvas.width
        val h = canvas.height
        if (w < 4 || h < 4) return
        reveal()
        val b = popupBorder(t)
        val frame = if (isFocused) t.borderFocused else t.border
        canvas.border(canvas.bounds, b, frame)
        if (title != null && w >= 7) {
            canvas.text(2, 0, " ", frame)
            val n = canvas.text(3, 0, title.truncateToWidth(w - 7, g.ellipsis), t.title + t.accentStrong)
            canvas.text(3 + n, 0, " ", frame)
        }
        // Search line.
        canvas.text(2, 1, g.prompt, t.accentStrong, w - 3)
        val px = 2 + g.prompt.displayWidth() + 1
        val area = Rect(px, 1, (w - 2 - px).coerceAtLeast(0), 1)
        drawEditLine(canvas, ctx, state.query, state.query.chars, area, isFocused, t.text, placeholder)
        // Divider.
        canvas.put(0, 2, b.teeLeft, frame)
        canvas.hline(1, 2, w - 2, b.horizontal, frame)
        canvas.put(w - 1, 2, b.teeRight, frame)
        // Entries.
        val rows = listRows
        if (entries.isEmpty() && rows > 0) {
            canvas.text(2, 3, "No matches".truncateToWidth(w - 4, g.ellipsis), t.muted)
        }
        for (r in 0 until rows) {
            val i = state.scroll + r
            if (i >= entries.size) break
            drawEntry(canvas, ctx, entries[i], 3 + r, i == state.highlighted)
        }
        // Counter and scroll marks in the borders.
        val counter = " ${entries.size}/$total "
        val cx = w - 2 - counter.length
        if (cx > 1) canvas.text(cx, h - 1, counter, t.muted)
        if (state.scroll > 0) canvas.text(2, 2, g.triangleUp, t.muted, w - 4)
        if (state.scroll + rows < entries.size) canvas.text(2, h - 1, g.triangleDown, t.muted, (cx - 2).coerceAtLeast(0))
    }

    private fun drawEntry(canvas: Canvas, ctx: UiContext, e: PaletteEntry, y: Int, active: Boolean) {
        val t = ctx.theme
        val g = t.glyphs
        val w = canvas.width
        val c = e.command
        val rowStyle = if (isFocused) t.selection else t.selectionInactive
        if (active) canvas.fill(Rect(1, y, (w - 2).coerceAtLeast(0), 1), " ", rowStyle)
        val keys = c.keys.orEmpty()
        val keysW = keys.displayWidth()
        val inner = w - 4
        val keysFit = keysW > 0 && keysW + 2 < inner
        val labelMax = if (keysFit) inner - keysW - 2 else inner
        val base = when {
            active -> rowStyle
            !c.enabled -> disabledStyle(t)
            else -> t.text
        }
        val prefixStyle = if (active) rowStyle else disabledStyle(t)
        val marks = matchStyle(t, active)
        val split = e.prefix.graphemes().size
        val prefixMarks = e.positions.filter { it < split }
        val labelMarks = e.positions.filter { it >= split }.map { it - split }
        // The label comes first: the group is shown only when it leaves the label at least half the room (or all
        // it needs), so a cut label always ends in an ellipsis instead of disappearing.
        val labelW = c.label.displayWidth()
        val prefixW = e.prefix.displayWidth()
        val showPrefix = prefixW > 0 && labelMax - prefixW >= minOf(labelW, maxOf(labelMax / 2, g.ellipsis.displayWidth() + 1))
        var x = 2
        if (showPrefix) {
            x += canvas.highlightedText(x, y, e.prefix, prefixMarks, prefixStyle, marks, labelMax, g.ellipsis)
        }
        canvas.highlightedText(x, y, c.label, labelMarks, base, marks, labelMax - (x - 2), g.ellipsis)
        if (keysFit) canvas.text(w - 2 - keysW, y, keys, if (active) rowStyle else t.muted)
    }

    private fun move(delta: Int, steps: Int = 1) {
        repeat(steps) {
            var i = state.highlighted + delta
            while (i in entries.indices && !entries[i].command.enabled) i += delta
            if (i !in entries.indices) return
            state.highlighted = i
        }
    }

    private fun run(index: Int) {
        val c = entries.getOrNull(index)?.command ?: return
        if (!c.enabled) return
        onDismiss()
        onRun(c)
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.isPlain) {
            val page = (listRows - 1).coerceAtLeast(1)
            when (event.code) {
                KeyCode.Up -> move(-1)
                KeyCode.Down -> move(1)
                KeyCode.PageUp -> move(-1, page)
                KeyCode.PageDown -> move(1, page)
                KeyCode.Enter -> run(state.highlighted)
                KeyCode.Home -> state.query.moveToStart()
                KeyCode.End -> state.query.moveToEnd()
                else -> return state.query.handleEditKey(event)
            }
            return true
        }
        return state.query.handleEditKey(event)
    }

    override fun onPaste(event: PasteEvent, ctx: UiContext): Boolean {
        state.query.insert(event.text)
        return true
    }

    private fun rowAt(x: Int, y: Int): Int {
        val lx = x - bounds.x
        val ly = y - bounds.y - 3
        if (lx < 1 || lx >= bounds.width - 1 || ly !in 0 until listRows) return -1
        val i = state.scroll + ly
        return if (i < entries.size) i else -1
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        val i = rowAt(event.x, event.y)
        val runnable = i >= 0 && entries[i].command.enabled
        when (event.action) {
            MouseAction.Move, MouseAction.Drag -> if (runnable) state.highlighted = i
            MouseAction.Press -> {
                if (event.button != MouseButton.Left) return false
                if (runnable) state.highlighted = i
                if (event.y == bounds.y + 1) placeCursor(event, ctx)
            }
            MouseAction.Release -> {
                // Only a release that ends a left press on the list runs (not a right click).
                if (!isPressed) return false
                if (runnable && i == state.highlighted) run(i)
            }
            MouseAction.ScrollUp -> move(-1)
            MouseAction.ScrollDown -> move(1)
            else -> return false
        }
        return true
    }

    private fun placeCursor(event: MouseEvent, ctx: UiContext) {
        val px = 2 + ctx.theme.glyphs.prompt.displayWidth() + 1
        val col = event.x - bounds.x - px + state.query.scrollX
        val widths = state.query.chars.map { graphemeWidth(it) }
        state.query.cursor = indexAtColumn(widths, 0, widths.size, col.coerceAtLeast(0))
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.arrowUp + g.arrowDown, "move"), KeyHint(g.enter, "run"), KeyHint("Esc", "close"))
    }
}

/**
 * A command palette: a modal box near the top of the screen with a search field and the [commands] that
 * match it, fuzzy-filtered as you type (see [FuzzyMatch.match]) with the matched characters highlighted and
 * each command's [Command.keys] right-aligned. Build it only while it should be shown; it takes focus and gives
 * it back when it closes. The box is [width] cells wide (or the width of [modifier] when it sets one), centred
 * horizontally a sixth of the way down the screen. Returns the palette node ([CommandPaletteNode.matches] lists
 * what the query matches).
 *
 * Keys: typing edits the query (the [textField] editing keys), Up/Down/PageUp/PageDown move the highlight
 * (skipping disabled commands), Enter runs the highlighted command, Esc calls [onDismiss]. Mouse: hover
 * highlights, a click runs, the wheel moves the highlight, a click outside calls [onDismiss]. Running a command
 * calls [onDismiss] first, then [onRun].
 *
 * ```
 * var palette by remember { mutableStateOf(false) }
 * onKey("ctrl+p", "commands") { palette = true }
 * if (palette) commandPalette(
 *     commands = listOf(Command("Save", "^S", "File"), Command("Quit", "^Q")),
 *     onDismiss = { palette = false },
 *     onRun = { run(it) },
 * )
 * ```
 */
public fun Ui.commandPalette(
    commands: List<Command>,
    onDismiss: () -> Unit,
    onRun: (Command) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Type a command...",
    title: String? = null,
    width: Int = 60,
    maxVisible: Int = 10,
    state: CommandPaletteState = rememberForChild<OverlayNode, CommandPaletteState>(modifier) { CommandPaletteState() },
): CommandPaletteNode {
    val query = state.query.text
    // sortedByDescending is stable: equal scores keep the given order.
    val entries = commands.mapNotNull { matchCommand(query, it) }.sortedByDescending { it.second }.map { it.first }
    if (state.seenVersion != state.query.version) {
        state.seenVersion = state.query.version
        state.highlighted = entries.indexOfFirst { it.command.enabled }
        state.scroll = 0
    } else if (state.highlighted !in entries.indices || !entries[state.highlighted].command.enabled) {
        state.highlighted = entries.indexOfFirst { it.command.enabled }
    }
    // A width in the modifier wins over [width], as in dialog; the box is centred on whichever applies.
    val wanted = when (val d = modifier.width) {
        is Dimension.Fixed -> d.cells
        is Dimension.Percent -> screen.width * d.percent / 100
        is Dimension.Fill -> screen.width
        else -> width
    }
    val w = minOf(wanted, screen.width).coerceAtLeast(0)
    val x = ((screen.width - w) / 2).coerceAtLeast(0)
    val y = (screen.height / 6).coerceAtLeast(0)
    val node = CommandPaletteNode(commands.size, entries, title, placeholder, w, maxVisible, state, onDismiss, onRun)
    overlay(Placement.Absolute(x, y), modal = true, onDismiss = onDismiss) {
        add(node, modifier.width(w))
    }
    return node
}
