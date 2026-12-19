package tessera.terminal

import kotlin.test.Test
import kotlin.test.assertIs

class PosixPlatformTest {
    @Test
    fun systemTerminalSelectsPosixWithoutStartingIt() {
        assertIs<PosixTerminal>(systemTerminal())
    }
}
