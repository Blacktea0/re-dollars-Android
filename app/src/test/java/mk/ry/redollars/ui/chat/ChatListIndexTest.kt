package mk.ry.redollars.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatListIndexTest {
    @Test fun latestIsAlwaysAtTheKeyboardEdge() {
        for (size in listOf(1, 2, 50, 5000)) {
            assertEquals(0, chatListIndex(size, size - 1))
            assertEquals(size - 1, chatListIndex(size, 0))
        }
    }

    @Test fun notificationJumpMapsBackToOriginalMessage() {
        val messages = listOf(7L, 12L, 17L, 67L)
        for (id in messages) {
            val target = chatListIndex(messages.size, messages.indexOf(id))
            assertEquals(id, messages.asReversed()[target])
        }
    }

    @Test fun prependingHistoryDoesNotShiftExistingRows() {
        for (index in 0 until 60) {
            assertEquals(chatListIndex(60, index), chatListIndex(80, index + 20))
        }
    }
}
