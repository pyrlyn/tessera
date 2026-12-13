import tessera.core.BorderStyle
import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Glyphs
import tessera.core.Style
import tessera.core.export.toPlainText
import tessera.ui.Intent
import tessera.ui.Theme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The kit against the Pyrlyn TUI Kit in Figma: the same component sets and variants, and every state drawn
 * with the theme role the kit's state guide gives it (focus, disabled, error, tones) in every theme.
 */
class KitTest {
    private val cells = allCells()

    private fun props(cell: KitCell): Map<String, String> =
        cell.variant.split(", ").associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun Buffer.styles(): List<Style> = buildList {
        for (y in 0 until height) for (x in 0 until width) add(style(x, y))
    }

    private fun Buffer.usesColor(c: Color): Boolean = styles().any { it.fg == c || it.bg == c }

    private fun KitCell.name() = "$component / $variant"

    /** Cells that pass [test], reported together so one run shows every failing state. */
    private fun assertCells(what: String, cells: List<KitCell>, test: (KitCell) -> String?) {
        assertTrue(cells.isNotEmpty(), "no cells for: $what")
        val failures = cells.mapNotNull { c -> test(c)?.let { "${c.name()}: $it" } }
        if (failures.isNotEmpty()) fail("$what\n" + failures.joinToString("\n"))
    }

    @Test
    fun componentSetsAndVariantsMatchTheFigmaKit() {
        val exported = LinkedHashMap<String, MutableList<String>>()
        for (c in cells) exported.getOrPut(c.component) { ArrayList() }.add(c.variant)
        assertEquals(FIGMA_KIT.keys.sorted(), exported.keys.sorted(), "component sets")
        for ((name, variants) in FIGMA_KIT) assertEquals(variants, exported.getValue(name), "variants of $name")
        assertEquals(213, cells.size)
    }

    @Test
    fun everyComponentSitsInAKitSection() {
        assertEquals(FIGMA_KIT.keys.sorted(), KIT_LEVELS.keys.sorted())
        assertEquals(setOf("Atoms", "Molecules", "Organisms"), cells.map { it.level }.toSet())
    }

    @Test
    fun variantsUseOnePropertySetPerComponent() {
        // Figma rejects a component set whose variants don't all have the same properties.
        for ((name, group) in cells.groupBy { it.component }) {
            assertEquals(1, group.map { props(it).keys }.toSet().size, "properties of $name")
            assertEquals(group.size, group.map { it.variant }.toSet().size, "duplicate variant in $name")
        }
    }

    @Test
    fun everyCellDrawsSomethingInsideItsSize() {
        assertCells("cells that are empty or larger than their size", cells) { c ->
            val (b, _) = renderCell(c)
            when {
                b.toPlainText().isBlank() && b.styles().none { it.bg != null || it.reverse == true } -> "empty"
                b.width > c.width || b.height > c.height -> "${b.width}×${b.height} > ${c.width}×${c.height}"
                else -> null
            }
        }
    }

    @Test
    fun disabledStatesUseTheDisabledRoleAndNoAccent() {
        // A colour no other role uses, so every disabled cell can be traced to Theme.disabled.
        val theme = Theme.Default.copy(disabled = Style.fg(Color.BrightBlue))
        assertCells("disabled states", cells.filter { props(it)["State"] == "Disabled" }) { c ->
            val (b, _) = renderCell(c, theme)
            when {
                !b.usesColor(Color.BrightBlue) -> "does not use Theme.disabled"
                b.usesColor(Color.Magenta) -> "uses the accent"
                else -> null
            }
        }
    }

    @Test
    fun focusedStatesShowTheAccentOrTheCursor() {
        val focusStates = setOf("Focused", "Open", "Editing", "Completion", "Chip selected")
        assertCells("focused states", cells.filter { props(it)["State"] in focusStates }) { c ->
            val (b, cursor) = renderCell(c)
            if (b.usesColor(Color.Magenta) || cursor != null) null else "no accent and no cursor"
        }
    }

    @Test
    fun errorStatesUseTheDangerRole() {
        val errors = cells.filter { props(it)["State"] == "Error" || props(it)["Status"] == "Failed" }
        assertCells("error states", errors) { c -> if (renderCell(c).first.usesColor(Color.Red)) null else "no danger colour" }
    }

    @Test
    fun tonesUseTheirIntentColour() {
        val toned = cells.filter { props(it)["Tone"].let { t -> t != null && t != "Neutral" } }
        assertCells("toned cells", toned) { c ->
            val intent = Intent.valueOf(props(c).getValue("Tone"))
            val colour = Theme.Default.intent(intent).fg ?: return@assertCells "tone $intent has no colour"
            if (renderCell(c).first.usesColor(colour)) null else "no $intent colour"
        }
    }

    @Test
    fun interactionStatesLookDifferentFromDefault() {
        val byName = cells.associateBy { it.name() }
        val pairs = cells.filter { props(it)["State"] in setOf("Focused", "Hover", "Disabled") }.mapNotNull { c ->
            val default = c.variant.replace("State=${props(c)["State"]}", "State=Default")
            byName["${c.component} / $default"]?.let { c to it }
        }
        assertTrue(pairs.size > 40)
        for ((state, default) in pairs) {
            val a = renderCell(state).first
            val b = renderCell(default).first
            assertNotEquals(b.toPlainText() + b.styles(), a.toPlainText() + a.styles(), "${state.name()} looks like Default")
        }
    }

    @Test
    fun monoThemeDrawsWithoutColours() {
        assertCells("cells with colours under Theme.Mono (NO_COLOR)", cells) { c ->
            val coloured = renderCell(c, Theme.Mono).first.styles()
                .flatMap { listOf(it.fg, it.bg) }
                .filter { it != null && it != Color.Default }
                .toSet()
            if (coloured.isEmpty()) null else "uses $coloured"
        }
    }

    @Test
    fun monoThemeKeepsFocusVisible() {
        // Without colour, focus must still show through bold, underline, reverse, glyphs or the cursor.
        val byName = cells.associateBy { it.name() }
        val focused = cells.filter { props(it)["State"] == "Focused" }
        assertCells("focused states that look like Default under Theme.Mono", focused) { c ->
            val default = byName[c.name().replace("State=Focused", "State=Default")] ?: return@assertCells null
            val (a, cursorA) = renderCell(c, Theme.Mono)
            val (b, cursorB) = renderCell(default, Theme.Mono)
            if (a.toPlainText() == b.toPlainText() && a.styles() == b.styles() && cursorA == cursorB) "same as Default" else null
        }
    }

    @Test
    fun asciiThemeDrawsOnlyAscii() {
        val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)
        // Characters from the cells' own text, not from the library's glyphs: "Open…" and "Save as…", the
        // "⇧Tab" key cap, the "↑↓" key hint, the status bar's "main ↑2 · 120×36" and the dialog's "→".
        val data = setOf('…', '⇧', '↑', '↓', '·', '×', '→')
        // Box cells pass their border explicitly; only the ASCII one follows the theme.
        val themed = cells.filter { it.component != "Box" || props(it)["Border"] == "Ascii" }
        assertCells("non-ASCII glyphs under Glyphs.Ascii", themed) { c ->
            val text = renderCell(c, ascii).first.toPlainText()
            val bad = text.filter { it.code > 0x7e && it !in data && !it.isWhitespace() }.toSet()
            if (bad.isEmpty()) null else "draws $bad"
        }
    }
}
