package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.chatlist.MainTab.CALLS
import am.cyberhayq.chat.ui.chatlist.MainTab.CHATS
import am.cyberhayq.chat.ui.chatlist.MainTab.MEDIA
import am.cyberhayq.chat.ui.chatlist.MainTab.PROFILE
import am.cyberhayq.chat.ui.chatlist.MainTab.SAVED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextPageTest {

    private val order = listOf(CHATS, SAVED, MEDIA, CALLS, PROFILE)

    @Test
    fun aSwipePassesOverSavedMessages() {
        assertEquals(MEDIA, nextPage(order, CHATS, forward = true, canLeave = null))
        assertEquals(CHATS, nextPage(order, MEDIA, forward = false, canLeave = null))
    }

    @Test
    fun theEndsAndSavedItselfLeadNowhere() {
        assertNull(nextPage(order, CHATS, forward = false, canLeave = null))
        assertNull(nextPage(order, PROFILE, forward = true, canLeave = null))
        assertNull(nextPage(order, SAVED, forward = true, canLeave = null))
    }

    @Test
    fun aClosedGateKeepsTheSwipeOnlyInItsDirection() {
        val forwardOnly = { forward: Boolean -> forward }
        assertEquals(CALLS, nextPage(order, MEDIA, forward = true, canLeave = forwardOnly))
        assertNull(nextPage(order, MEDIA, forward = false, canLeave = forwardOnly))
    }
}
