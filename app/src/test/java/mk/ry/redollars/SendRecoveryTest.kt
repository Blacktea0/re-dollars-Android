package mk.ry.redollars

import org.junit.Assert.*
import org.junit.Test

class SendRecoveryTest {
    @Test fun freeComposerRestoresImmediately() {
        val queue = SendRecovery()
        assertEquals("A", queue.failed("A", true))
        assertEquals(0, queue.size)
    }

    @Test fun newDraftSurvivesDelayedFailures() {
        val queue = SendRecovery()
        assertNull(queue.failed("A", false))
        assertNull(queue.failed("B", false))
        assertNull(queue.restore(false))
        assertEquals(2, queue.size)
        assertEquals("A", queue.restore(true))
        assertEquals("B", queue.restore(true))
        assertNull(queue.restore(true))
    }

    @Test fun logoutDiscardsOldAccountFailures() {
        val queue = SendRecovery()
        queue.failed("A", false)
        queue.clear()
        assertNull(queue.restore(true))
    }
}
