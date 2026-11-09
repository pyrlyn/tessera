import tessera.ui.Modifier
import tessera.ui.ScrollState
import tessera.ui.Ui

// Responsive layout helpers. `screen` is known while the UI is built, so a layout can adapt to the
// terminal size: big terminals show a whole tab with panels stretched to fill it, small ones stack the
// panels in a scrolling area.

/** Screens at least this wide put panels side by side (three columns of ~36 cells); narrower ones stack them. */
const val WIDE_SCREEN = 110

/** Screens at least this tall show a whole tab at once; shorter ones scroll. */
const val TALL_SCREEN = 32

/** Whether the whole tab fits, so panels can stretch instead of scrolling. */
fun Ui.roomy(): Boolean = screen.width >= WIDE_SCREEN && screen.height >= TALL_SCREEN

/** The content of a tab: fills it when there is room, scrolls otherwise (wheel, PageUp/PageDown). */
fun Ui.page(state: ScrollState, content: Ui.() -> Unit) {
    if (roomy()) column(Modifier.fillHeight(), content = content) else scroll(state, content = content)
}

/**
 * Lays out its children (usually [section]s) side by side on wide screens and stacks them on narrow ones.
 * Several [panels] in one tab share its height equally.
 */
fun Ui.panels(content: Ui.() -> Unit) {
    when {
        roomy() -> row(Modifier.fillHeight(), gap = 1, content = content)
        screen.width >= WIDE_SCREEN -> row(gap = 1, content = content)
        else -> column(content = content)
    }
}

/**
 * One column of boxes inside [panels]. In a row, `Fill` widths share the free space by weight, so
 * [weight] gives this column a bigger share.
 */
fun Ui.section(weight: Int = 1, content: Ui.() -> Unit) {
    val m = Modifier.fillWidth(weight)
    column(if (roomy()) m.fillHeight() else m, content = content)
}

/** For the last box of a [section]: takes the rest of the height when the tab fills the screen. */
fun Ui.grow(otherwise: Modifier = Modifier): Modifier = if (roomy()) Modifier.fillHeight() else otherwise
