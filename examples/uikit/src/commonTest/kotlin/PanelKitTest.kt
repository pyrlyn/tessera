import tessera.core.BorderStyle
import tessera.core.Buffer
import tessera.core.Color
import tessera.core.Glyphs
import tessera.core.Style
import tessera.core.export.toPlainText
import tessera.ui.Theme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The panels follow the same drawing rules as the cells of the Figma kit, see [KitTest]. */
class PanelKitTest {
    private val cells = panelKit()

    private fun KitCell.name() = "$component / $variant"

    private fun Buffer.styles(): List<Style> = buildList {
        for (y in 0 until height) for (x in 0 until width) add(style(x, y))
    }

    @Test
    fun theBrowserShowsThePanelsNextToTheKit() {
        val kit = allCells().map { it.name() }
        val panels = cells.map { it.name() }
        assertTrue(panels.isNotEmpty() && kit.none { it in panels })
        assertEquals((kit + panels).toSet(), browserCells().map { it.name() }.toSet())
        assertEquals("Panels", browserCells().map { it.category }.distinct().let { it[it.indexOf("Overlays") - 1] })
    }

    @Test
    fun everyPanelDrawsSomethingInsideItsSize() {
        for (c in cells) {
            val (b, _) = renderCell(c)
            assertTrue(b.toPlainText().isNotBlank(), "${c.name()} is empty")
            assertTrue(b.width <= c.width && b.height <= c.height, "${c.name()} is ${b.width}×${b.height}")
        }
    }

    @Test
    fun monoThemeDrawsWithoutColours() {
        for (c in cells) {
            val coloured = renderCell(c, Theme.Mono).first.styles()
                .flatMap { listOf(it.fg, it.bg) }
                .filter { it != null && it != Color.Default }
            assertEquals(emptyList(), coloured, c.name())
        }
    }

    @Test
    fun asciiThemeDrawsOnlyAsciiGlyphs() {
        val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)
        // Characters the cells pass in themselves: icons, tags, footers and the status text.
        val data = setOf('⚙', '✓', '✗', '▰', '▱', '⎇', '−', '—')
        for (c in cells) {
            val bad = renderCell(c, ascii).first.toPlainText().filter { it.code > 0x7e && it !in data }.toSet()
            assertEquals(emptySet(), bad, c.name())
        }
    }
}
