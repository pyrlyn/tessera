package tessera.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cValue
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.windows.ATTACH_PARENT_PROCESS
import platform.windows.AllocConsole
import platform.windows.AttachConsole
import platform.windows.COORD
import platform.windows.CloseHandle
import platform.windows.CreateFileW
import platform.windows.DWORDVar
import platform.windows.ENABLE_ECHO_INPUT
import platform.windows.ENABLE_LINE_INPUT
import platform.windows.ENABLE_PROCESSED_INPUT
import platform.windows.ENABLE_VIRTUAL_TERMINAL_INPUT
import platform.windows.ENABLE_VIRTUAL_TERMINAL_PROCESSING
import platform.windows.FILE_SHARE_READ
import platform.windows.FILE_SHARE_WRITE
import platform.windows.FreeConsole
import platform.windows.GENERIC_READ
import platform.windows.GENERIC_WRITE
import platform.windows.GetConsoleMode
import platform.windows.GetLastError
import platform.windows.GetStdHandle
import platform.windows.HANDLE
import platform.windows.INPUT_RECORD
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.KEY_EVENT
import platform.windows.OPEN_EXISTING
import platform.windows.ReadConsoleOutputCharacterW
import platform.windows.SMALL_RECT
import platform.windows.STD_INPUT_HANDLE
import platform.windows.STD_OUTPUT_HANDLE
import platform.windows.SetConsoleWindowInfo
import platform.windows.SetStdHandle
import platform.windows.TRUE
import platform.windows.WCHARVar
import platform.windows.WriteConsoleInputW
import tessera.core.Line

/** Runs [WindowsTerminal] on a real console: the test process gives itself a new one. */
@OptIn(ExperimentalForeignApi::class)
class WindowsTerminalTest {
    @Test
    fun keysArriveAsEvents() = withConsole { console ->
        console.session { terminal ->
            console.key('A'.code, 'a')
            console.key(VK_UP, '\u0000', state = ENHANCED_KEY)
            console.key('C'.code, '\u0003', state = LEFT_CTRL)
            console.key(0, '€')
            "😀".forEach { console.key(0, it) }
            assertEquals(
                listOf(
                    KeyEvent.char("a"),
                    KeyEvent.of(KeyCode.Up),
                    KeyEvent.char("c", ctrl = true),
                    KeyEvent.char("€"),
                    KeyEvent.char("😀"),
                ),
                List(5) { terminal.poll(2000) },
            )
            assertNull(terminal.poll(50))
        }
    }

    @Test
    fun nonblockingPollLeavesPendingEscapeForNextPoll() = withConsole { console ->
        console.session { terminal ->
            assertNull(terminal.poll(0))
            console.key(0, '\u001b')
            assertNull(terminal.poll(0))
            assertEquals(KeyEvent.of(KeyCode.Escape), terminal.poll(2000))
            assertNull(terminal.poll(0))
        }
    }

    @Test
    fun aLongPasteIsOneEvent() = withConsole { console ->
        console.session { terminal ->
            val text = "жук и 😀\r".repeat(200)
            "\u001b[200~$text\u001b[201~".forEach { console.key(0, it) }
            assertEquals(text.replace('\r', '\n'), (terminal.poll(5000) as PasteEvent).text)
        }
    }

    @Test
    fun outputIsUnicode() = withConsole { console ->
        console.session { terminal ->
            terminal.write("\u001b[2;3H┌─ жук ─┐")
            terminal.flush()
            assertEquals("┌─ жук ─┐", console.text(x = 2, y = 1, length = 9))
        }
    }

    @Test
    fun modesAreRestoredExactly() = withConsole { console ->
        val before = console.modes()
        repeat(2) {
            console.session {
                val (input, output) = console.modes()
                assertEquals(ENABLE_VIRTUAL_TERMINAL_INPUT, input and VT_INPUT_BITS)
                assertTrue(output and ENABLE_VIRTUAL_TERMINAL_PROCESSING != 0)
            }
            assertEquals(before, console.modes())
        }
    }

    @Test
    fun aNewWindowSizeIsAnEvent() = withConsole { console ->
        console.session(TerminalOptions(alternateScreen = false)) { terminal ->
            assertNull(terminal.poll(0))
            val size = terminal.size()
            console.resizeWindow(size.width - 10, size.height - 5)
            assertEquals(ResizeEvent(size.width - 10, size.height - 5), terminal.poll(3000))
        }
    }

    @Test
    fun kittyKeysArriveAsEvents() = withConsole { console ->
        console.session { terminal ->
            "\u001b[13;5u\u001b[27u".forEach { console.key(0, it) }
            assertEquals(
                listOf(KeyEvent.of(KeyCode.Enter, ctrl = true), KeyEvent.of(KeyCode.Escape)),
                List(2) { terminal.poll(2000) },
            )
        }
    }

    @Test
    fun anInlineRegionStartsAtTheCursorAndPrintsAboveItself() = withConsole { console ->
        console.session(TerminalOptions(alternateScreen = false)) { terminal ->
            terminal.write("\u001b[3;1H")
            val screen = InlineScreen(terminal, rows = 2)
            screen.start(timeoutMillis = 2000)
            assertEquals(2, screen.area.y)
            screen.insertAbove(listOf(Line("above")))
            assertEquals(3, screen.area.y)
            assertEquals("above", console.text(x = 0, y = 2, length = 5))
            screen.stop()
        }
    }

    @Test
    fun redirectedOutputIsRefused() = withConsole { console ->
        val before = console.modes()
        val file = openConsoleFile("NUL")
        SetStdHandle(STD_OUTPUT_HANDLE, file)
        try {
            assertFailsWith<IllegalStateException> { WindowsTerminal().start(TerminalOptions()) }
        } finally {
            SetStdHandle(STD_OUTPUT_HANDLE, console.output)
            CloseHandle(file)
        }
        assertEquals(before, console.modes())
    }

    private class Console(val input: HANDLE?, val output: HANDLE?) {
        fun session(
            options: TerminalOptions = TerminalOptions(mouse = MouseMode.Buttons),
            block: (WindowsTerminal) -> Unit,
        ) {
            val terminal = WindowsTerminal()
            terminal.start(options)
            try {
                block(terminal)
            } finally {
                terminal.stop()
            }
        }

        /** Presses and releases a key, the way the console window reports it. */
        fun key(virtualKey: Int, char: Char, state: Int = 0) = memScoped {
            for (down in 1 downTo 0) {
                val record = alloc<INPUT_RECORD>()
                record.EventType = KEY_EVENT.toUShort()
                record.Event.KeyEvent.apply {
                    bKeyDown = down
                    wRepeatCount = 1u
                    wVirtualKeyCode = virtualKey.toUShort()
                    wVirtualScanCode = 0u
                    uChar.UnicodeChar = char.code.toUShort()
                    dwControlKeyState = state.toUInt()
                }
                val written = alloc<DWORDVar>()
                check(WriteConsoleInputW(input, record.ptr, 1u, written.ptr) != 0) { "error ${GetLastError()}" }
            }
        }

        fun text(x: Int, y: Int, length: Int): String = memScoped {
            val chars = CharArray(length)
            val read = alloc<DWORDVar>()
            val at = cValue<COORD> {
                X = x.toShort()
                Y = y.toShort()
            }
            val ok = chars.usePinned {
                ReadConsoleOutputCharacterW(output, it.addressOf(0).reinterpret<WCHARVar>(), length.toUInt(), at, read.ptr)
            }
            check(ok != 0) { "error ${GetLastError()}" }
            chars.concatToString()
        }

        fun modes(): Pair<Int, Int> = memScoped {
            val mode = alloc<DWORDVar>()
            check(GetConsoleMode(input, mode.ptr) != 0) { "error ${GetLastError()}" }
            val inputMode = mode.value.toInt()
            check(GetConsoleMode(output, mode.ptr) != 0) { "error ${GetLastError()}" }
            inputMode to mode.value.toInt()
        }

        fun resizeWindow(columns: Int, rows: Int) = memScoped {
            val window = alloc<SMALL_RECT>()
            window.Left = 0
            window.Top = 0
            window.Right = (columns - 1).toShort()
            window.Bottom = (rows - 1).toShort()
            check(SetConsoleWindowInfo(output, TRUE, window.ptr) != 0) { "error ${GetLastError()}" }
        }
    }

    private companion object {
        const val VK_UP = 0x26
        const val LEFT_CTRL = 0x0008
        const val ENHANCED_KEY = 0x0100
        const val VT_INPUT_BITS =
            ENABLE_VIRTUAL_TERMINAL_INPUT or ENABLE_LINE_INPUT or ENABLE_ECHO_INPUT or ENABLE_PROCESSED_INPUT

        fun openConsoleFile(name: String): HANDLE? {
            val handle = CreateFileW(
                name,
                GENERIC_READ or GENERIC_WRITE.toUInt(),
                (FILE_SHARE_READ or FILE_SHARE_WRITE).toUInt(),
                null,
                OPEN_EXISTING.toUInt(),
                0u,
                null,
            )
            check(handle != INVALID_HANDLE_VALUE) { "cannot open $name: error ${GetLastError()}" }
            return handle
        }

        /** The test runner's own standard handles are pipes; they are back in place before a failure is printed. */
        fun withConsole(block: (Console) -> Unit) {
            val oldInput = GetStdHandle(STD_INPUT_HANDLE)
            val oldOutput = GetStdHandle(STD_OUTPUT_HANDLE)
            FreeConsole()
            check(AllocConsole() != 0) { "AllocConsole failed: error ${GetLastError()}" }
            try {
                val console = Console(openConsoleFile("CONIN$"), openConsoleFile("CONOUT$"))
                SetStdHandle(STD_INPUT_HANDLE, console.input)
                SetStdHandle(STD_OUTPUT_HANDLE, console.output)
                try {
                    block(console)
                } finally {
                    CloseHandle(console.input)
                    CloseHandle(console.output)
                }
            } finally {
                SetStdHandle(STD_INPUT_HANDLE, oldInput)
                SetStdHandle(STD_OUTPUT_HANDLE, oldOutput)
                FreeConsole()
                AttachConsole(ATTACH_PARENT_PROCESS)
            }
        }
    }
}
