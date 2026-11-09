package tessera.widgets

import tessera.ui.Intent
import tessera.ui.Justify
import tessera.ui.Modifier
import tessera.ui.OverlayNode
import tessera.ui.Placement
import tessera.ui.Ui

/**
 * A button in the bottom row of a [dialog]. A [Intent.Neutral] button is drawn outlined (`[ Cancel ]`),
 * any other intent filled in its color.
 */
public data class DialogButton(
    /** The button text. */
    public val label: String,
    /** [Intent.Neutral] for an outlined button, any other intent for a filled one in that color. */
    public val intent: Intent = Intent.Neutral,
    /** Called on Enter, Space or a click; close the dialog here if the button should. */
    public val onClick: () -> Unit,
)

/**
 * A modal dialog centered on the screen: a bordered box with [title], the [content] and a right-aligned row
 * of [buttons]. Build it only while it should be shown. It takes focus while open and gives it back when it
 * closes; Tab, Left and Right move between the buttons, Escape or a click outside calls [onDismiss].
 *
 * The dialog is [width] cells wide (at most the screen) unless [modifier] sets a width. The buttons don't
 * close the dialog by themselves: do it in their handlers.
 *
 * ```
 * if (showAbout) dialog(
 *     title = "About",
 *     onDismiss = { showAbout = false },
 *     buttons = listOf(DialogButton("Close", Intent.Accent) { showAbout = false }),
 * ) {
 *     text("Tessera 1.0 — terminal UIs that work everywhere.")
 * }
 * ```
 */
public fun Ui.dialog(
    title: String,
    onDismiss: () -> Unit,
    buttons: List<DialogButton> = emptyList(),
    modifier: Modifier = Modifier,
    width: Int = DEFAULT_DIALOG_WIDTH,
    content: Ui.() -> Unit,
): OverlayNode = overlay(Placement.Center, modal = true, onDismiss = onDismiss) {
    val base = parentNode.key
    val boxModifier = if (modifier.width == null) modifier.width(width) else modifier
    box(title, modifier = boxModifier, gap = 1) {
        onKey("esc", "close") { onDismiss() }
        column(content = content)
        if (buttons.isNotEmpty()) {
            val keys = buttons.indices.map { "$base/button$it" }
            row(justify = Justify.End, gap = 2) {
                for ((i, b) in buttons.withIndex()) {
                    button(
                        b.label,
                        modifier = Modifier.key(keys[i]),
                        variant = if (b.intent == Intent.Neutral) ButtonVariant.Outlined else ButtonVariant.Filled,
                        intent = b.intent,
                        onClick = b.onClick,
                    )
                }
                val move = { delta: Int ->
                    val i = keys.indexOf(focusedKey)
                    val next = if (i < 0) 0 else (i + delta).mod(keys.size)
                    requestFocus(keys[next])
                }
                onKey("left") { move(-1) }
                onKey("right") { move(1) }
            }
        }
    }
}

/**
 * A yes/no [dialog] showing [message]. The cancel button and Escape call [onDismiss]; the confirm button
 * calls [onConfirm] (close the dialog there too). Focus starts on the cancel button, so a stray Enter does
 * nothing harmful. Use [Intent.Danger] for destructive actions.
 *
 * ```
 * if (confirmDelete) confirmDialog(
 *     title = "Delete file?",
 *     message = "notes.txt will be removed. This cannot be undone.",
 *     confirmLabel = "Delete",
 *     intent = Intent.Danger,
 *     onConfirm = { delete(); confirmDelete = false },
 *     onDismiss = { confirmDelete = false },
 * )
 * ```
 */
public fun Ui.confirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = "OK",
    cancelLabel: String = "Cancel",
    intent: Intent = Intent.Accent,
    modifier: Modifier = Modifier,
    width: Int = DEFAULT_DIALOG_WIDTH,
): OverlayNode = dialog(
    title = title,
    onDismiss = onDismiss,
    buttons = listOf(DialogButton(cancelLabel, Intent.Neutral, onDismiss), DialogButton(confirmLabel, intent, onConfirm)),
    modifier = modifier,
    width = width,
) {
    text(message)
}

private const val DEFAULT_DIALOG_WIDTH: Int = 50
