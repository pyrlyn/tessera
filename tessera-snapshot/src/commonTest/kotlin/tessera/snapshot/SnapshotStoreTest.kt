package tessera.snapshot

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.Style
import tessera.ui.testing.UiTester

class SnapshotStoreTest {
    private val expected = "build/snapshot-store-test/expected"
    private val failed = "build/snapshot-store-test/failed"
    private val saving = SnapshotStore(expected, failed, update = true)
    private val comparing = SnapshotStore(expected, failed, update = false)

    private val ada = screen(5, 1, "Ada" to Style.Default).snapshot()
    private val bob = screen(5, 1, "Bob" to Style.Default).snapshot()

    @AfterTest
    fun cleanUp() {
        for (name in listOf("a", "dir/b", "dir/c")) {
            deleteFile("$expected/$name.snap")
            deleteFile("$failed/$name.actual.snap")
            deleteFile("$failed/$name.diff.svg")
        }
    }

    @Test
    fun aSavedScreenMatches() {
        saving.assertMatches("dir/b", ada)
        comparing.assertMatches("dir/b", ada)
        assertEquals(ada.encode(), readFile("$expected/dir/b.snap"))
    }

    @Test
    fun nestedDirectoriesCanBeReused() {
        saving.assertMatches("dir/b", ada)
        saving.assertMatches("dir/c", bob)
        saving.assertMatches("dir/b", bob)
        assertEquals(bob.encode(), readFile("$expected/dir/b.snap"))
        assertEquals(bob.encode(), readFile("$expected/dir/c.snap"))
    }

    @Test
    fun aMissingSnapshotFailsAndIsNotSaved() {
        val e = assertFailsWith<AssertionError> { comparing.assertMatches("a", ada) }
        assertTrue("There is no snapshot 'a' yet" in e.message.orEmpty(), e.message)
        assertTrue("|Ada  |" in e.message.orEmpty(), e.message)
        assertNull(readFile("$expected/a.snap"))
        assertEquals(ada.encode(), readFile("$failed/a.actual.snap"))
    }

    @Test
    fun aDifferenceIsReportedWithFilesToLookAt() {
        saving.assertMatches("a", ada)
        val e = assertFailsWith<AssertionError> { comparing.assertMatches("a", bob) }
        assertTrue("  - |Ada  |\n  + |Bob  |\n     ^^^" in e.message.orEmpty(), e.message)
        assertEquals(bob, Snapshot.decode(assertNotNull(readFile("$failed/a.actual.snap"))))
        assertTrue(assertNotNull(readFile("$failed/a.diff.svg")).startsWith("<svg"))
        assertEquals(ada.encode(), readFile("$expected/a.snap"))

        // Once the screen matches again nothing is left of the failure.
        comparing.assertMatches("a", ada)
        assertNull(readFile("$failed/a.actual.snap"))
        assertNull(readFile("$failed/a.diff.svg"))
    }

    @Test
    fun updatingReplacesBrokenFilesAndLeavesMatchingOnesAlone() {
        writeFile("$expected/a.snap", "not a snapshot")
        val e = assertFailsWith<AssertionError> { comparing.assertMatches("a", ada) }
        assertTrue("$expected/a.snap: line 1" in e.message.orEmpty(), e.message)
        saving.assertMatches("a", ada)
        assertEquals(ada.encode(), readFile("$expected/a.snap"))

        val windows = ada.encode().replace("\n", "\r\n")
        writeFile("$expected/a.snap", windows)
        saving.assertMatches("a", ada)
        assertEquals(windows, readFile("$expected/a.snap"))
    }

    @Test
    fun namesStayInsideTheDirectory() {
        for (name in listOf("", "/a", "a/", "../a", "a//b", ".")) {
            assertFailsWith<IllegalArgumentException>(name) { comparing.assertMatches(name, ada) }
        }
    }

    @Test
    fun uiTesterShortcutIncludesTheCursor() {
        val t = UiTester(5, 1) { text("Ada") }
        t.assertSnapshot("a", saving)
        assertSnapshot("a", ada, comparing)
        assertFailsWith<AssertionError> { assertSnapshot("a", t.render().snapshot(tessera.core.Position(0, 0)), comparing) }
    }

    @Test
    fun largeFilesAreReadWhole() {
        val text = "0123456789é".repeat(10_000)
        writeFile("$expected/a.snap", text)
        assertEquals(text, readFile("$expected/a.snap"))
    }
}
