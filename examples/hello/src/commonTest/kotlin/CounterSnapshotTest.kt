import tessera.core.ColorDepth
import tessera.snapshot.assertSnapshot
import tessera.terminal.Capabilities
import tessera.ui.Theme
import tessera.ui.testing.UiTester
import kotlin.test.Test

/** The counter as the terminal shows it, compared with the files in `src/commonTest/snapshots`. */
class CounterSnapshotTest {
    @Test
    fun counting() {
        val t = UiTester(44, 11) { counter() }
        t.assertSnapshot("counter/start")
        t.click("+1")
        t.assertSnapshot("counter/clicked")
    }

    @Test
    fun withoutColorsAndUnicode() {
        val plain = Theme.forCapabilities(Capabilities(ColorDepth.None, unicode = false))
        UiTester(44, 11, plain) { counter() }.assertSnapshot("counter/plain")
    }
}
