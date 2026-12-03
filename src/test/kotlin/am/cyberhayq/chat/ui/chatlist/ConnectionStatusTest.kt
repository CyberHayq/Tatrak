package am.cyberhayq.chat.ui.chatlist

import android.app.Application
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.xmpp.Jid
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class ConnectionStatusTest {
    private fun account(jid: String, state: Account.State) = object : Account(Jid.of(jid), "test") {
        override fun isOnlineAndConnected() = status == State.ONLINE
    }.apply { status = state }

    @Test fun selectedHealthyAccountDoesNotInheritOtherFailure() {
        val healthy = account("me@one.example", Account.State.ONLINE)
        val failed = account("me@two.example", Account.State.UNAUTHORIZED)
        val all = listOf(healthy, failed)
        assertTrue(ChatListSnapshot.connectionStatuses(all, healthy).isEmpty())
        assertEquals(listOf(AccountConnection(failed.uuid, "me@two.example", Account.State.UNAUTHORIZED)),
            ChatListSnapshot.connectionStatuses(all, null))
    }

    @Test fun disabledAndLoggedOutAccountsAreExcluded() {
        val disabled = account("a@one.example", Account.State.UNAUTHORIZED).apply { setOption(Account.OPTION_DISABLED, true) }
        val loggedOut = account("b@one.example", Account.State.UNAUTHORIZED).apply { setOption(Account.OPTION_SOFT_DISABLED, true) }
        assertTrue(ChatListSnapshot.connectionStatuses(listOf(disabled, loggedOut), null).isEmpty())
    }

    @Test fun actualStatesRemainDistinct() {
        val states = listOf(Account.State.NO_INTERNET, Account.State.CONNECTING, Account.State.UNAUTHORIZED, Account.State.SERVER_NOT_FOUND)
        val accounts = states.mapIndexed { i, state -> account("user$i@example.com", state) }
        assertEquals(states, ChatListSnapshot.connectionStatuses(accounts, null).map { it.state })
    }

    @Test fun aProblemStaysThroughTheNextAttemptOnly() {
        fun at(state: Account.State) = listOf(AccountConnection("a", "me", state))
        val failed = at(Account.State.SERVER_NOT_FOUND)
        assertEquals(failed, connectionProblems(failed, emptyList()))
        for (attempt in listOf(Account.State.CONNECTING, Account.State.OFFLINE)) {
            assertEquals(failed, connectionProblems(at(attempt), failed))
            assertTrue(connectionProblems(at(attempt), emptyList()).isEmpty())
        }
        assertEquals(at(Account.State.UNAUTHORIZED), connectionProblems(at(Account.State.UNAUTHORIZED), failed))
        // another reason by now, or connected (no status at all)
        assertTrue(connectionProblems(at(Account.State.NO_INTERNET), failed).isEmpty())
        assertTrue(connectionProblems(at(Account.State.AIRPLANE_MODE), failed).isEmpty())
        assertTrue(connectionProblems(emptyList(), failed).isEmpty())
    }

    @Test fun onlyStatesThatPassByThemselvesStayInTheTitle() {
        assertEquals(
            setOf(Account.State.OFFLINE, Account.State.CONNECTING, Account.State.ONLINE, Account.State.NO_INTERNET,
                Account.State.AIRPLANE_MODE, Account.State.REGISTRATION_SUCCESSFUL),
            // never reported for a connection-enabled account
            Account.State.entries.filter { it.isTransient }.toSet(),
        )
        // no error for the account screen, but nothing changes until the user grants it
        assertFalse(Account.State.MISSING_INTERNET_PERMISSION.isTransient)
        assertFalse(Account.State.MISSING_LOCAL_NETWORK_PERMISSION.isTransient)
    }
}
