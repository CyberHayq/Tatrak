package eu.siacs.conversations.ui

import android.app.Application
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.xmpp.Jid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class MessageSearchResultsTest {
    private fun message(account: Account, key: String): Message {
        val conversation = object : Conversation("Same chat", account, Jid.of("friend@example.com"), Conversational.MODE_SINGLE) {
            override fun getName(): CharSequence = "Same chat"
        }
        return Message(conversation, "hello", Message.ENCRYPTION_NONE, Message.STATUS_SEND).apply { uuid = key }
    }

    @Test fun duplicateChatTitlesUseAccountIdentityWithoutChangingOpenIdentity() {
        val a = Account(Jid.of("me@one.example"), "test")
        val b = Account(Jid.of("me@two.example"), "test")
        val first = message(a, "first")
        val second = message(b, "second")
        val results = MessageSearchResults(RuntimeEnvironment.getApplication(), CoroutineScope(Dispatchers.Unconfined), { null }, true)
        results.publish(listOf("hello"), listOf(first, second))
        assertEquals(listOf("Same chat", "Same chat"), results.state.value.results.map { it.title })
        assertEquals(listOf("me@two.example", "me@one.example"), results.state.value.results.map { it.accountLabel })
        assertTrue(results.message("first") === first)
        assertTrue(results.message("second") === second)
    }

    @Test fun singleAccountAndInChatResultsOmitAccountLabel() {
        val a = Account(Jid.of("me@one.example"), "test")
        for (global in listOf(true, false)) {
            val results = MessageSearchResults(RuntimeEnvironment.getApplication(), CoroutineScope(Dispatchers.Unconfined), { null }, global)
            results.publish(listOf("hello"), listOf(message(a, "first")))
            assertEquals(null, results.state.value.results.single().accountLabel)
        }
    }

    @Test
    fun pendingKeepsPreviousTermsUntilNewResultsArrive() {
        val results = MessageSearchResults(RuntimeEnvironment.getApplication(), CoroutineScope(Dispatchers.Unconfined), { null }, true)
        results.publish(listOf("old"), emptyList())
        assertTrue(results.state.value.searched)
        results.pending()
        assertFalse(results.state.value.searched)
        assertEquals(listOf("old"), results.state.value.terms)
        results.publish(listOf("new"), emptyList())
        assertTrue(results.state.value.searched)
        assertEquals(listOf("new"), results.state.value.terms)
    }
}
