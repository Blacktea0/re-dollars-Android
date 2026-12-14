package mk.ry.redollars

import mk.ry.redollars.data.historyWindow
import mk.ry.redollars.net.MessageDto
import org.junit.Assert.*
import org.junit.Test

class HistoryWindowTest {
    private val target = MessageDto(id = 42, timestamp = 0, uid = 7)
    private val older = target.copy(id = 40)

    @Test fun missingTargetFailsEvenWithNeighbors() {
        assertNull(historyWindow(42, listOf(older), listOf(target.copy(id = 45)), emptySet()))
    }

    @Test fun blockedOrDeletedTargetsAreNotReachable() {
        assertNull(historyWindow(42, emptyList(), listOf(target), setOf(7L)))
        assertNull(historyWindow(42, emptyList(), listOf(target.copy(isDeleted = true)), emptySet()))
    }

    @Test fun overlapIsDeduplicatedAndSorted() {
        val rows = historyWindow(42, listOf(target, older), listOf(target), emptySet())
        assertEquals(listOf(older, target), rows)
    }
}
