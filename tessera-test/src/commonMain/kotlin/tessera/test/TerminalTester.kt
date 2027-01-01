package tessera.test

import tessera.snapshot.Snapshot
import tessera.snapshot.SnapshotStore
import tessera.snapshot.TerminalScreen
import tessera.snapshot.snapshot
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.testing.UiTester

/** Headless tests use the existing UI runtime and its virtual clock, not an operating-system terminal. */
public fun testUi(
    width: Int = 80,
    height: Int = 24,
    theme: Theme = Theme.Default,
    content: Ui.() -> Unit,
): UiTester = UiTester(width, height, theme, content)

/** Compares with a reviewed snapshot. Unlike the opt-in snapshot authoring tool, this never updates it. */
public fun UiTester.assertReviewedSnapshot(
    name: String,
    directory: String = "src/commonTest/snapshots",
    failureDirectory: String = "build/snapshots",
): Unit = SnapshotStore(directory, failureDirectory, update = false).assertMatches(name, snapshot())

/**
 * Models output observed from an actual terminal at one size using the existing ANSI screen parser.
 * This is not itself a process launcher. A host adapter supplies the UTF-8 transcript from a real
 * PTY or ConPTY. Capture before exit (the alternate screen is restored on exit).
 *
 * When the terminal is resized, capture a new, self-contained full redraw at its new dimensions.
 * The parser does not emulate arbitrary terminal scrollback reflow or incomplete resize redraws.
 */
public class TerminalTester(width: Int, height: Int) {
    private val screen = TerminalScreen(width, height)

    /** Decoded output; control sequences may be split between calls. */
    public fun feed(output: String) {
        screen.feed(output)
    }

    /** Complete UTF-8 output, failing on corrupt or truncated encoding instead of replacing it. */
    public fun feedUtf8(output: ByteArray) {
        feed(output.decodeToString(throwOnInvalidSequence = true))
    }

    public fun snapshot(): Snapshot = screen.snapshot()

    /** Compares the actual frame to a reviewed file; missing and changed snapshots both fail. */
    public fun assertReviewedSnapshot(
        name: String,
        directory: String = "src/commonTest/snapshots",
        failureDirectory: String = "build/snapshots",
    ) {
        SnapshotStore(directory, failureDirectory, update = false).assertMatches(name, snapshot())
    }
}
