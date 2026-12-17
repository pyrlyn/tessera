import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Position
import tessera.ui.Modifier
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.testing.UiTester

/**
 * One rendered state of a component, for example `Button` with `Style=Filled, State=Focused`.
 *
 * [variant] uses Figma's variant syntax (`Prop=Value, Prop=Value`) so the exported cells become a
 * component set with properties. [content] builds the control; [act] drives it into the state (focus,
 * keys, hover). Unless [focused] is set, the content is wrapped so nothing has keyboard focus.
 */
class KitCell(
    val category: String,
    val component: String,
    val variant: String,
    val width: Int,
    val height: Int,
    val focused: Boolean,
    val usage: String,
    val about: String,
    val exact: Boolean,
    val act: UiTester.() -> Unit,
    val content: Ui.() -> Unit,
) {
    /** The section of the Figma kit page the component sits in: Atoms, Molecules or Organisms. */
    val level: String get() = KIT_LEVELS[component] ?: error("no kit level for $component")
}

/**
 * The atomic-design section of each component on the Pyrlyn TUI Kit page. The kit groups components by
 * size (atoms, molecules, organisms) rather than by the categories the uikit browser uses.
 */
val KIT_LEVELS: Map<String, String> = buildMap {
    for (c in listOf(
        "Divider", "Button", "Button intent", "Checkbox", "Switch", "Radio group", "Tag input", "Link",
        "Progress bar", "Spinner", "Badge", "Gauge", "Bar chart", "Key hints", "Status bar", "Kbd",
    )) put(c, "Atoms")
    for (c in listOf(
        "Box", "Text field", "Text area", "Select", "Slider", "Autocomplete", "Number field", "Multi-select",
        "Segmented", "Date picker", "Tabs", "Breadcrumbs", "Pagination", "Collapsible", "Sparkline", "Stepper", "Toast",
    )) put(c, "Molecules")
    for (c in listOf("List", "Table", "Tree", "Log view", "Dialog", "Menu", "Menu bar", "Command palette")) put(c, "Organisms")
}

/** Collects [KitCell]s; [component] scopes the category, name and usage line of the cells inside it. */
class KitBuilder {
    val cells: MutableList<KitCell> = ArrayList()
    private var category = ""
    private var component = ""
    private var usage = ""
    private var about = ""
    private var exact = false

    fun category(name: String, block: KitBuilder.() -> Unit) {
        category = name
        block()
    }

    /**
     * A component: [usage] is a one-line code example, [about] a sentence for the docs. With [exact] the
     * cells keep the size given to [state] instead of being cropped to their content (lists, tables).
     */
    fun component(name: String, usage: String, about: String = "", exact: Boolean = false, block: KitBuilder.() -> Unit) {
        component = name
        this.usage = usage
        this.about = about
        this.exact = exact
        block()
    }

    /** A state of the current component, [width]×[height] cells before cropping. */
    fun state(
        variant: String,
        width: Int = 40,
        height: Int = 6,
        focused: Boolean = false,
        act: UiTester.() -> Unit = {},
        content: Ui.() -> Unit,
    ) {
        cells += KitCell(category, component, variant, width, height, focused, usage, about, exact, act, content)
    }
}

fun kit(block: KitBuilder.() -> Unit): List<KitCell> = KitBuilder().apply(block).cells

/** Moves the pointer onto the first occurrence of [text], for hover states. */
fun UiTester.hover(text: String) {
    val p = find(text) ?: error("'$text' not on screen:\n${this.text}")
    moveMouse(p.x, p.y)
}

/** Renders [cell] and crops the result to the cells that hold anything visible. */
fun renderCell(cell: KitCell, theme: Theme = Theme.Default): Pair<Buffer, Position?> {
    val tester = UiTester(cell.width, cell.height, theme) {
        // A plain column keeps the control at its own size; focusable(false) keeps focus off it.
        column(if (cell.focused) Modifier else Modifier.focusable(false)) { cell.content(this) }
    }
    cell.act(tester)
    val full = tester.render()
    val cursor = tester.cursor
    // The terminal draws its own cursor; bake it in as a reversed cell so pictures show it.
    if (cursor != null && full.inBounds(cursor.x, cursor.y)) {
        val st = full.style(cursor.x, cursor.y)
        full.setStyle(cursor.x, cursor.y, st.copy(reverse = st.reverse != true))
    }
    return (if (cell.exact) full else crop(full)) to cursor
}

private fun Buffer.visible(x: Int, y: Int): Boolean {
    val s = symbol(x, y)
    val st = style(x, y)
    return (s.isNotEmpty() && s != " ") || (st.bg != null && st.bg != Color.Default) || st.reverse == true || st.underline == true
}

private fun crop(b: Buffer): Buffer {
    var x0 = b.width
    var y0 = b.height
    var x1 = -1
    var y1 = -1
    for (y in 0 until b.height) for (x in 0 until b.width) {
        if (b.visible(x, y)) {
            if (x < x0) x0 = x
            if (y < y0) y0 = y
            if (x > x1) x1 = x
            if (y > y1) y1 = y
        }
    }
    if (x1 < 0) return Buffer(1, 1)
    val out = Buffer(x1 - x0 + 1, y1 - y0 + 1)
    for (y in y0..y1) for (x in x0..x1) {
        val s = b.symbol(x, y)
        if (s.isEmpty()) continue // continuation half of a wide character
        out.setCell(x - x0, y - y0, s, b.style(x, y))
    }
    return out
}

/** Escapes [s] as a JSON string literal. */
fun jsonString(s: String): String = buildString {
    append('"')
    for (c in s) when (c) {
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        '\n' -> append("\\n")
        else -> if (c.code < 0x20) append("\\u" + c.code.toString(16).padStart(4, '0')) else append(c)
    }
    append('"')
}
