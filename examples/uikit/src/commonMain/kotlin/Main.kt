import tessera.core.export.toJson
import tessera.terminal.MouseMode
import tessera.terminal.writeTextFile
import tessera.ui.AppConfig
import tessera.ui.Modifier
import tessera.ui.runApp
import tessera.widgets.ListState
import tessera.widgets.keyHints
import tessera.widgets.list
import tessera.ui.ScrollState

private val CATEGORIES = listOf("Foundations", "Inputs", "Collections", "Navigation", "Display", "Panels", "Overlays")

/** All cells of the Figma kit, in the order of its page. */
fun allCells(): List<KitCell> = inPageOrder(coreKit() + extraKit())

/** What the browser shows: the Figma kit and the panels, which the Figma kit does not have yet. */
fun browserCells(): List<KitCell> = inPageOrder(coreKit() + extraKit() + panelKit())

private fun inPageOrder(cells: List<KitCell>): List<KitCell> =
    cells.sortedBy { CATEGORIES.indexOf(it.category) } // stable: keeps component order

/**
 * The UI kit: every control in each of its states.
 *
 * - `uikit` opens a browser: pick a component on the left, its states are live on the right.
 * - `uikit --flow` runs the kit's "Keyboard · Terminal" page: the services table, its menu and the command
 *   palette, driven from the keyboard (see [keyboardFlow]).
 * - `uikit --kit-export=DIR` renders each state headlessly to `DIR/<n>.json` plus `DIR/index.json`,
 *   which `tools/uikit-figma.js` turns into Figma components.
 */
fun main(args: Array<String>) {
    args.firstOrNull { it.startsWith("--kit-export=") }?.let { arg ->
        export(arg.substringAfter('='))
        return
    }
    if ("--flow" in args) {
        runApp(args.filter { it != "--flow" }.toTypedArray(), AppConfig(title = "Tessera keyboard flow")) {
            val state = remember { FlowState() }
            keyboardFlow(state)
            onKey("q", "quit") { quit() }
        }
        return
    }
    val cells = browserCells()
    val names = cells.map { it.category + " / " + it.component }.distinct()
    runApp(args, AppConfig(title = "Tessera UI kit", mouse = MouseMode.Motion)) {
        val nav = remember { ListState() }
        val scrollState = remember { ScrollState() }
        column {
            row(Modifier.fillHeight(), gap = 1) {
                box("Components", Modifier.width(30)) { list(nav, names, Modifier.fillHeight()) }
                val current = names.getOrNull(nav.selected) ?: names.first()
                box(current, Modifier.fillWidth().fillHeight()) {
                    scroll(scrollState, Modifier.fillHeight(), gap = 1) {
                        for (c in cells.filter { it.category + " / " + it.component == current }) {
                            text(c.variant, theme.muted)
                            column(Modifier.key(current + "#" + c.variant)) { c.content(this) }
                        }
                    }
                }
            }
            keyHints()
        }
        onKey("q", "quit") { quit() }
    }
}

private fun export(dir: String) {
    val index = StringBuilder("[\n")
    allCells().forEachIndexed { i, cell ->
        val (buffer, _) = renderCell(cell)
        val file = "cell-$i.json"
        writeTextFile("$dir/$file", buffer.toJson(null))
        if (i > 0) index.append(",\n")
        index.append("  {")
            .append("\"category\":").append(jsonString(cell.category))
            .append(",\"level\":").append(jsonString(cell.level))
            .append(",\"component\":").append(jsonString(cell.component))
            .append(",\"variant\":").append(jsonString(cell.variant))
            .append(",\"usage\":").append(jsonString(cell.usage))
            .append(",\"about\":").append(jsonString(cell.about))
            .append(",\"file\":").append(jsonString(file))
            .append(",\"cols\":").append(buffer.width)
            .append(",\"rows\":").append(buffer.height)
            .append('}')
    }
    index.append("\n]\n")
    writeTextFile("$dir/index.json", index.toString())
    println("${allCells().size} cells → $dir")
}
