package tessera.terminal

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.wcstr
import platform.posix._wfopen
import platform.posix._wputenv
import platform.posix._wremove
import platform.posix.fclose
import platform.posix.fread
import tessera.core.ColorDepth

@OptIn(ExperimentalForeignApi::class)
class WindowsPlatformTest {
    @Test
    fun systemTerminalSelectsWindowsWithoutStartingIt() {
        assertIs<WindowsTerminal>(systemTerminal())
    }

    @Test
    fun environmentValuesAreUnicode() {
        assertEquals(0, _wputenv("TESSERA_TEST_VALUE=жук".wcstr))
        assertEquals("жук", getEnv("TESSERA_TEST_VALUE"))
        assertNull(getEnv("TESSERA_TEST_MISSING"))
    }

    @Test
    fun textFilesAreUtf8WithoutCarriageReturns() {
        val path = "tessera-жук-${Random.nextInt(Int.MAX_VALUE)}.txt"
        try {
            writeTextFile(path, "раз\ntwo\n")
            assertEquals("раз\ntwo\n", read(path).decodeToString())
            writeTextFile(path, "")
            assertEquals(0, read(path).size)
        } finally {
            _wremove(path.wcstr)
        }
        assertFailsWith<IllegalStateException> { writeTextFile("missing-directory/file.txt", "x") }
    }

    @Test
    fun capabilitiesDoNotNeedUnixVariables() {
        fun caps(vararg env: Pair<String, String>) = windowsCapabilities { env.toMap()[it] }
        assertEquals(Capabilities.Full, caps())
        assertEquals(Capabilities.Full, caps("LANG" to "C"))
        assertEquals(ColorDepth.Indexed256, caps("TERM" to "xterm-256color").colorDepth)
        assertEquals(ColorDepth.None, caps("NO_COLOR" to "1").colorDepth)
        assertEquals(Capabilities(ColorDepth.None, unicode = false), caps("TERM" to "dumb"))
        assertEquals(
            Capabilities(ColorDepth.Ansi16, unicode = false),
            caps("TESSERA_COLOR" to "16", "TESSERA_UNICODE" to "0"),
        )
    }

    private fun read(path: String): ByteArray {
        val f = checkNotNull(_wfopen(path.wcstr, "rb".wcstr)) { "cannot open $path" }
        try {
            val buffer = ByteArray(256)
            val n = buffer.usePinned { fread(it.addressOf(0), 1u, buffer.size.convert(), f) }
            return buffer.copyOf(n.toInt())
        } finally {
            fclose(f)
        }
    }
}
