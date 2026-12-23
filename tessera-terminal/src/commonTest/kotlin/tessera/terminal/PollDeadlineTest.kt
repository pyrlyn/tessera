package tessera.terminal

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PollDeadlineTest {
    @Test
    fun nonblockingPollDoesNotWaitOnPartialEscape() {
        assertTrue(pollDeadlineReached(0, 0, 0, 30))
        assertTrue(pollDeadlineReached(0, 15, 15, 30))
        assertTrue(pollDeadlineReached(0, 29, 29, 30))
    }

    @Test
    fun finitePollStopsAtItsOwnDeadlineEvenWithPendingInput() {
        assertFalse(pollDeadlineReached(5, 4, 4, 30))
        assertTrue(pollDeadlineReached(5, 5, 5, 30))
        assertTrue(pollDeadlineReached(5, 12, 12, 30))
    }

    @Test
    fun readyEscapeWinsAtTheDeadline() {
        assertFalse(pollDeadlineReached(0, 30, 30, 30))
        assertFalse(pollDeadlineReached(5, 31, 31, 30))
    }

    @Test
    fun ordinaryAndIndefinitePollDeadlinesArePreserved() {
        assertTrue(pollDeadlineReached(0, 0, null, 30))
        assertFalse(pollDeadlineReached(10, 9, null, 30))
        assertTrue(pollDeadlineReached(10, 10, null, 30))
        assertFalse(pollDeadlineReached(-1, 100, null, 30))
        assertFalse(pollDeadlineReached(-1, 100, 20, 30))
    }
}
