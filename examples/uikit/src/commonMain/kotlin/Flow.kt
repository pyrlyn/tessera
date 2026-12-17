import tessera.ui.Justify
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Ui
import tessera.widgets.MenuState
import tessera.widgets.TableState
import tessera.widgets.commandPalette
import tessera.widgets.keyHints
import tessera.widgets.menu
import tessera.widgets.table

/**
 * The screens of the kit's "Keyboard · Terminal" page. The page's Filtered and No matches frames are
 * [Commands] with a query typed into the palette.
 */
enum class FlowScreen {
    /** The services table; nothing has focus, so the first row shows the inactive marker. */
    Services,

    /** The table has focus and its cursor row is highlighted. */
    Selection,

    /** The file menu is open over the screen. */
    Menu,

    /** The command palette is open. */
    Commands,
}

/** Viewport widths of the Keyboard page, the same as the kit's `columns/` grid variables. */
val FLOW_WIDTHS = listOf(60, 80, 140)

/** Rows of the Keyboard page's viewport. */
const val FLOW_HEIGHT = 15

/** Which screen the flow shows and how wide its viewport is. Keys 1, 2 and 3 pick a [FLOW_WIDTHS] entry. */
class FlowState(screen: FlowScreen = FlowScreen.Services, width: Int = FLOW_WIDTHS[1]) {
    var screen: FlowScreen = screen
        internal set
    var width: Int = width
        internal set
    internal val menu = MenuState()
    internal val table = TableState(sortColumn = 2)
}

/** Key hints of each screen. The palette and the menu are modal, so only their own keys work there. */
fun flowHints(screen: FlowScreen): List<KeyHint> = when (screen) {
    FlowScreen.Services, FlowScreen.Selection -> listOf(
        KeyHint("↑↓", "Select"), KeyHint("M", "Menu"), KeyHint("P", "Commands"), KeyHint("1 2 3", "Size"),
    ) + if (screen == FlowScreen.Selection) listOf(KeyHint("Esc", "Back")) else emptyList()
    FlowScreen.Menu -> listOf(KeyHint("↑↓", "Move"), KeyHint("Enter", "Select"), KeyHint("Esc", "Back"))
    FlowScreen.Commands -> listOf(KeyHint("Type", "Filter"), KeyHint("Backspace", "Clear"), KeyHint("Esc", "Back"))
}

/**
 * The kit's keyboard flow: the services table, its file menu and the command palette in a
 * [FlowState.width] × [FLOW_HEIGHT] viewport, centred in the terminal, with the key hints on the last row.
 * It uses the same data as the Table, Menu and Command palette cells of the kit.
 */
fun Ui.keyboardFlow(state: FlowState) {
    if (state.screen == FlowScreen.Menu && !state.menu.isOpen) state.screen = FlowScreen.Services
    onKey("m") { state.menu.open(); state.screen = FlowScreen.Menu }
    onKey("p") { state.screen = FlowScreen.Commands }
    for ((i, w) in FLOW_WIDTHS.withIndex()) onKey("${i + 1}") { state.width = w }
    if (state.screen == FlowScreen.Services) {
        onKey("up") { state.screen = FlowScreen.Selection }
        onKey("down") { state.screen = FlowScreen.Selection }
    }
    if (state.screen == FlowScreen.Selection) onKey("esc") { state.screen = FlowScreen.Services }

    val width = minOf(state.width, screen.width)
    val height = minOf(FLOW_HEIGHT, screen.height)
    center {
        column(Modifier.size(width, height)) {
            column(Modifier.height(2)) {}
            row(Modifier.fillWidth(), justify = Justify.Center) {
                when (state.screen) {
                    FlowScreen.Services, FlowScreen.Selection -> {
                        val focusable = state.screen == FlowScreen.Selection
                        column((if (focusable) Modifier else Modifier.focusable(false)).width(SERVICE_TABLE_WIDTH)) {
                            table(state.table, SERVICE_COLUMNS, SERVICE_ROWS, Modifier.size(SERVICE_TABLE_WIDTH, SERVICE_ROWS.size + 2))
                        }
                    }
                    // The menu drops down from this empty anchor, so it opens on the row below, centred.
                    FlowScreen.Menu -> column(Modifier.key("flow-menu").size(MENU_WIDTH, 0)) {}
                    FlowScreen.Commands -> {}
                }
            }
            if (state.screen == FlowScreen.Menu) menu(state.menu, FILE_MENU, anchorKey = "flow-menu")
            if (state.screen == FlowScreen.Commands) {
                commandPalette(
                    COMMANDS,
                    onDismiss = { state.screen = FlowScreen.Services },
                    onRun = {},
                    title = "Commands",
                    width = PALETTE_WIDTH,
                    maxVisible = 6,
                )
            }
            spacer()
            keyHints(hints = flowHints(state.screen))
        }
    }
}

/** Outer width of the file menu: its longest entry, the shortcut gap and the border. */
private const val MENU_WIDTH = 17

/** Width of the palette on the Keyboard page and in the Command palette cells. */
private const val PALETTE_WIDTH = 56
