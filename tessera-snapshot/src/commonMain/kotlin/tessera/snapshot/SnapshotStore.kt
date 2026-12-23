package tessera.snapshot

import tessera.terminal.getEnv
import tessera.ui.testing.UiTester

/**
 * A directory of `.snap` files that tests compare the screen with.
 *
 * Paths are relative to the working directory, which for tests started by Gradle is the module's directory.
 */
public class SnapshotStore(
    /** Where the expected snapshots are. Commit this directory. */
    private val directory: String = "src/commonTest/snapshots",
    /** Where a failed comparison leaves the actual screen and a picture of the differences. */
    private val failureDirectory: String = "build/snapshots",
    /** Save the screens instead of comparing them. On when `TESSERA_UPDATE_SNAPSHOTS` is `1` or `true`. */
    private val update: Boolean = getEnv(UPDATE_VARIABLE)?.lowercase() in setOf("1", "true"),
) {
    /**
     * Fails with an [AssertionError] listing the differences unless [actual] looks like the saved snapshot
     * [name]. A snapshot that was never saved is a failure too, so a new one is always saved on purpose.
     */
    public fun assertMatches(name: String, actual: Snapshot) {
        require(name.isNotEmpty() && name.split('/').all { part -> part.isNotEmpty() && part.trim('.').isNotEmpty() }) {
            "Not a snapshot name: '$name'"
        }
        val path = "$directory/$name.snap"
        val actualPath = "$failureDirectory/$name.actual.snap"
        val picturePath = "$failureDirectory/$name.diff.svg"
        val saved = readFile(path)

        if (update) {
            // A file that can't be read any more is replaced like any other outdated one.
            val previous = saved?.let { runCatching { Snapshot.decode(it) }.getOrNull() }
            if (previous != actual) writeFile(path, actual.encode(previous))
            deleteFile(actualPath)
            deleteFile(picturePath)
            return
        }
        if (saved == null) {
            writeFile(actualPath, actual.encode())
            deleteFile(picturePath)
            throw AssertionError("There is no snapshot '$name' yet ($path).\n$HOW_TO_UPDATE\nThe screen now:\n\n$actual")
        }
        val expected = try {
            Snapshot.decode(saved)
        } catch (e: IllegalArgumentException) {
            throw AssertionError("Can't read $path: ${e.message}", e)
        }
        if (expected == actual) {
            deleteFile(actualPath)
            deleteFile(picturePath)
            return
        }
        val diff = expected.diff(actual)
        writeFile(actualPath, actual.encode(expected))
        writeFile(picturePath, diff.toSvg(name))
        throw AssertionError(
            "The screen does not match the snapshot '$name'.\n${diff.report()}\n\n" +
                "Expected: $path\nActual:   $actualPath\nPicture:  $picturePath\n$HOW_TO_UPDATE",
        )
    }

    public companion object {
        /** The environment variable that turns on updating. */
        public const val UPDATE_VARIABLE: String = "TESSERA_UPDATE_SNAPSHOTS"

        private const val HOW_TO_UPDATE = "If the screen is right, save it: run the test with $UPDATE_VARIABLE=1 (and --rerun)."
    }
}

/** Compares [actual] with the saved snapshot [name]; see [SnapshotStore.assertMatches]. */
public fun assertSnapshot(name: String, actual: Snapshot, store: SnapshotStore = SnapshotStore()) {
    store.assertMatches(name, actual)
}

/** Compares the current screen and cursor of the UI under test with the saved snapshot [name]. */
public fun UiTester.assertSnapshot(name: String, store: SnapshotStore = SnapshotStore()) {
    store.assertMatches(name, snapshot())
}
