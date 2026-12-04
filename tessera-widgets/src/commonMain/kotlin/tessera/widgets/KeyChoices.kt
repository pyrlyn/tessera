package tessera.widgets

import tessera.core.Canvas
import tessera.core.Size
import tessera.core.displayWidth
import tessera.core.truncateToWidth
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseEvent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Ui
import tessera.ui.UiContext

/** One answer of a [keyChoices] row: the [key] that picks it (as in key bindings, say `"y"`) and its [label]. */
public data class KeyChoice(
    public val key: String,
    public val label: String,
)

/** How a [keyChoices] row writes each choice. */
public enum class KeyChoiceStyle {
    /**
     * The key in brackets: inside the label when the label starts with it (`[y]es`), before it otherwise
     * (`[enter] run`).
     */
    Mnemonic,

    /** The key and a parenthesis before the label: `1) staging`. */
    Numbered,
    ;

    /** The text drawn for [choice]. */
    public fun format(choice: KeyChoice): String = when (this) {
        Mnemonic -> if (choice.key.isNotEmpty() && choice.label.startsWith(choice.key, ignoreCase = true)) {
            "[" + choice.label.take(choice.key.length) + "]" + choice.label.drop(choice.key.length)
        } else {
            "[${choice.key}] ${choice.label}"
        }
        Numbered -> "${choice.key}) ${choice.label}"
    }
}

/** The highlighted choice of a [keyChoices] row, kept between frames. */
public class KeyChoicesState(highlighted: Int = 0) {
    /** Index of the choice Enter picks. */
    public var highlighted: Int = highlighted.coerceAtLeast(0)
}

/** A focusable row of key choices; see [keyChoices]. */
public class KeyChoicesNode(
    /** The choices, in display order. */
    public val choices: List<KeyChoice>,
    /** How each choice is written. */
    public val style: KeyChoiceStyle,
    /** Cells between two choices. */
    public val gap: Int,
    /** The highlight; kept by the caller or remembered by the builder. */
    public val state: KeyChoicesState,
    private val isEnabled: Boolean,
    private val onChoose: (KeyChoice) -> Unit,
) : Node() {
    override val focusable: Boolean get() = isEnabled && choices.isNotEmpty()
    override val enabled: Boolean get() = isEnabled

    private val texts = choices.map { style.format(it) }

    /** Start column of each choice's text, relative to the content. */
    private val starts: List<Int> = buildList {
        var x = 0
        for (s in texts) {
            add(x)
            x += s.displayWidth() + gap
        }
    }

    private val totalWidth = if (texts.isEmpty()) 0 else starts.last() + texts.last().displayWidth()

    override fun measureContent(available: Size, ctx: UiContext): Size =
        Size(totalWidth.coerceAtMost(available.width), minOf(1, available.height))

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.width <= 0 || cb.height <= 0 || texts.isEmpty()) return
        val t = ctx.theme
        val ox = cb.x - bounds.x
        val oy = cb.y - bounds.y
        val current = state.highlighted.coerceIn(0, texts.size - 1)
        for ((i, s) in texts.withIndex()) {
            val x = starts[i]
            if (x >= cb.width) break
            val room = cb.width - x
            val shown = s.truncateToWidth(room, t.glyphs.ellipsis)
            val style = when {
                !isEnabled -> t.muted
                isFocused && i == current -> t.selection
                else -> t.text
            }
            canvas.text(ox + x, oy, shown, style, room)
        }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (!event.isPlain || choices.isEmpty()) return false
        choices.firstOrNull { event.matches(it.key) }?.let {
            onChoose(it)
            return true
        }
        val current = state.highlighted.coerceIn(0, choices.size - 1)
        when (event.code) {
            KeyCode.Left -> state.highlighted = (current - 1).coerceAtLeast(0)
            KeyCode.Right -> state.highlighted = (current + 1).coerceAtMost(choices.size - 1)
            KeyCode.Home -> state.highlighted = 0
            KeyCode.End -> state.highlighted = choices.size - 1
            KeyCode.Enter -> onChoose(choices[current])
            else -> return false
        }
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean = handleClick(event) {
        val x = event.x - contentBounds.x
        val i = texts.indices.firstOrNull { x >= starts[it] && x < starts[it] + texts[it].displayWidth() }
        if (i != null) {
            state.highlighted = i
            onChoose(choices[i])
        }
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return listOf(KeyHint(g.arrowLeft + g.arrowRight, "move"), KeyHint(g.enter, "choose"))
    }
}

/**
 * A row of answers for a prompt, each with the key that picks it: `[y]es  [s]ession  [n]o  [e]dit` with the
 * default [KeyChoiceStyle.Mnemonic], or `1) staging  2) production` with [KeyChoiceStyle.Numbered]. Choices
 * are [gap] cells apart.
 *
 * The row is focusable. While it has focus, pressing a choice's key calls [onChoose] with that choice;
 * Left/Right (and Home/End) move a highlight and Enter picks the highlighted choice. A click picks a choice
 * too. Inside a [dialog] or another modal overlay it takes focus when it is the first focusable widget, so
 * the keys work at once.
 *
 * ```
 * if (asking) dialog("Run git push --force?", onDismiss = { asking = false }) {
 *     keyChoices(listOf(KeyChoice("y", "yes"), KeyChoice("n", "no"))) { answer(it.key); asking = false }
 * }
 * ```
 */
public fun Ui.keyChoices(
    choices: List<KeyChoice>,
    modifier: Modifier = Modifier,
    style: KeyChoiceStyle = KeyChoiceStyle.Mnemonic,
    gap: Int = 2,
    enabled: Boolean = true,
    state: KeyChoicesState = rememberForChild<KeyChoicesNode, KeyChoicesState>(modifier) { KeyChoicesState() },
    onChoose: (KeyChoice) -> Unit,
): KeyChoicesNode = add(KeyChoicesNode(choices, style, gap.coerceAtLeast(0), state, enabled, onChoose), modifier)
