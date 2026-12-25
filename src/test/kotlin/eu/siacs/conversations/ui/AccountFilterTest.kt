package eu.siacs.conversations.ui

import am.cyberhayq.chat.FreshInstall
import am.cyberhayq.chat.storage.DatabaseStorage
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chat.ChatSnapshot
import am.cyberhayq.chat.ui.chat.ChatViewModel
import am.cyberhayq.chat.ui.chat.TextPalette
import am.cyberhayq.chat.ui.chatlist.ChatListSnapshot
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.TatrakStyle
import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.android.AbstractPhoneContact
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.ListItem
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.Roster
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import eu.siacs.conversations.xml.Namespace
import eu.siacs.conversations.xmpp.manager.DiscoManager
import im.conversations.android.xmpp.model.disco.info.InfoQuery
import im.conversations.android.xmpp.model.idle.Idle
import im.conversations.android.xmpp.model.stanza.Iq
import im.conversations.android.xmpp.model.stanza.Presence
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], shadows = [ReviewFlowsTest.NoAxolotlStore::class])
class AccountFilterTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    /** An in-memory roster for snapshot tests. */
    private class TestAccount(jid: String) : Account(Jid.of(jid), "secret") {
        var presence: List<Presence> = emptyList()
        private val byJid = LinkedHashMap<Jid, Contact>()
        private val roster =
            object : Roster {
                override fun getContacts(): List<Contact> = byJid.values.toList()

                override fun getWithSystemAccounts(clazz: Class<out AbstractPhoneContact>) = emptyList<Contact>()

                override fun getContact(jid: Jid): Contact =
                    byJid.getOrPut(jid.asBareJid()) {
                        object : Contact(jid.asBareJid()) {
                            override fun getPresences() = presence
                        }.also { it.setAccount(this@TestAccount) }
                    }

                override fun getContactFromContactList(jid: Jid): Contact? = byJid[jid.asBareJid()]
            }

        override fun getRoster() = roster
    }

    private val a = TestAccount("alice@example.com")
    private val b = TestAccount("bob@example.com")

    private fun chat(account: Account, peer: String, unread: Int = 0, archived: Boolean = false, muted: Boolean = false) =
        Conversation(peer, peer, null, account.uuid, Jid.of("$peer@example.com"), 0, Conversation.STATUS_AVAILABLE, Conversational.MODE_SINGLE, Conversation.Attributes())
            .apply {
                this.account = account
                repeat(unread) { add(Message(this, "hi", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply { markUnread() }) }
                if (archived) tatrakArchivedAt = 1L
                if (muted) mutedTill = Instant.now().plusSeconds(3600)
            }

    private val a1 = chat(a, "a1", unread = 2)
    private val a2 = chat(a, "a2", unread = 1, archived = true)
    private val b1 = chat(b, "b1", unread = 1)
    private val b2 = chat(b, "b2", unread = 3, muted = true)

    /** The service as the screens see it: its accounts and chats, and the app's preferences. */
    private inner class Service(private val accounts: List<Account> = listOf(a, b)) : XmppConnectionService() {
        init {
            attachBaseContext(context)
        }

        private val chats = listOf(a1, a2, b1, b2)

        override fun getAccounts() = accounts

        override fun getConversations() = chats

        override fun populateWithOrderedConversations(list: MutableList<Conversation>) {
            list.addAll(chats)
        }
    }

    // the switcher lives on the floating dock; the default style (Telegram) has none
    @Before
    fun floatingDock() = FloatingBars.set(context, true)

    private fun snapshot(service: XmppConnectionService) =
        ChatListSnapshot.build(context, service, avatarSize = 48, avatarsCachedOnly = true, thumbnailSize = 20)

    @Test
    fun chatsArchiveAndCountersFollowTheChosenAccount() {
        val service = Service()
        AccountFilter.select(context, a.uuid)
        val filtered = snapshot(service)
        assertEquals(listOf("a1"), filtered.chats.map { it.uuid })
        assertEquals(listOf("a2"), filtered.archived.map { it.uuid })
        assertEquals(a.uuid, filtered.selectedAccount)
        assertEquals("alice@example.com", filtered.account?.address)
        // the switcher counts every account, as the folder tabs do: unmuted chats outside the archive
        assertEquals(mapOf(a.uuid to 1, b.uuid to 1), filtered.accounts.associate { it.uuid to it.unread })

        AccountFilter.select(context, null)
        val all = snapshot(service)
        assertEquals(listOf("a1", "b1", "b2"), all.chats.map { it.uuid })
        assertNull(all.selectedAccount)
    }

    /** My profile's account: the chosen one, else the only one; none under "All accounts" with several. */
    @Test
    fun myProfileFollowsTheChosenAccount() {
        AccountFilter.select(context, a.uuid)
        assertEquals(a.uuid, snapshot(Service()).profile?.key)
        AccountFilter.select(context, null)
        val all = snapshot(Service())
        assertNull(all.profile)
        assertTrue(all.account!!.all)
        assertEquals(a.uuid, snapshot(Service(listOf(a))).profile?.key)
    }

    /** Rows name their account only under "All accounts" with several accounts, disabled ones and the archive included. */
    @Test
    fun rowsCarryTheirAccountOnlyUnderAllAccounts() {
        b.setOption(Account.OPTION_DISABLED, true)
        val all = snapshot(Service())
        assertEquals(listOf(a.uuid, b.uuid, b.uuid), all.chats.map { it.account?.uuid })
        assertEquals(listOf("alice", "bob", "bob"), all.chats.map { it.account?.name })
        assertEquals(listOf(a.uuid), all.archived.map { it.account?.uuid })

        AccountFilter.select(context, a.uuid)
        val filtered = snapshot(Service())
        assertTrue((filtered.chats + filtered.archived).all { it.account == null })

        AccountFilter.select(context, null)
        val single = snapshot(Service(listOf(a)))
        assertTrue((single.chats + single.archived).all { it.account == null })
    }

    /** The open chat's header names its account as the rows do: only under "All accounts" with several accounts. */
    @Test
    fun theChatHeaderNamesItsAccountOnlyUnderAllAccounts() {
        fun header(service: XmppConnectionService) = ChatSnapshot.header(context, service, a1, 48, cachedOnly = true, showLastSeen = false, query = false)
        assertEquals("alice", header(Service()).account)
        AccountFilter.select(context, a.uuid)
        assertNull(header(Service()).account)
        AccountFilter.select(context, null)
        assertNull(header(Service(listOf(a))).account)
    }

    @Test
    fun retainedPresenceDoesNotShowOnlineAfterTheAccountDisconnects() {
        val service = Service()
        a.xmppConnection = XmppConnection(a, service)
        a.presence = listOf(Presence())
        fun header() = ChatSnapshot.header(context, service, a1, 48, cachedOnly = true, showLastSeen = true, query = false)

        a.setStatus(Account.State.ONLINE)
        assertTrue(snapshot(service).chats.first { it.uuid == a1.uuid }.isOnline)
        assertTrue(header().isOnline)
        assertEquals(context.getString(R.string.presence_online), header().subtitle)

        a.setStatus(Account.State.OFFLINE)
        assertFalse(snapshot(service).chats.first { it.uuid == a1.uuid }.isOnline)
        assertFalse(header().isOnline)
        assertNull(header().subtitle)
    }

    @Test
    fun lastActivityIsQueriedOnlyWhenTheContactHasNoPresence() {
        val service = Service()
        val queries = mutableListOf<Iq>()
        a.xmppConnection = object : XmppConnection(a, service) {
            override fun sendIqPacket(request: Iq) = Futures.immediateFuture(Iq.TIMEOUT).also { queries += request }
        }
        a.setStatus(Account.State.ONLINE)
        a1.contact.setOption(Contact.Options.TO)
        a.presence = listOf(Presence().apply { setAvailability(Presence.Availability.AWAY) })
        fun header() = ChatSnapshot.header(context, service, a1, 48, cachedOnly = true, showLastSeen = true)

        assertEquals(context.getString(R.string.presence_online), header().subtitle)
        assertTrue(queries.isEmpty())

        a.presence = emptyList()
        header()
        assertEquals(1, queries.size)
    }

    @Test
    fun refreshingTheSameChatUsesTheCurrentLastSeenSetting() = runBlocking {
        val service = Service()
        a.xmppConnection = XmppConnection(a, service)
        a.setStatus(Account.State.ONLINE)
        a.presence = listOf(Presence())
        a1.setNextEncryption(Message.ENCRYPTION_NONE)
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        preferences.edit().putBoolean(AppSettings.BROADCAST_LAST_ACTIVITY, true).apply()
        val viewModel = ChatViewModel(context).apply { preview = true }
        try {
            viewModel.setPalette(TextPalette(0, 0, 0, 0, 0, 0))
            viewModel.bind(a1, service)
            val online = context.getString(R.string.presence_online)
            withTimeout(5_000) { viewModel.state.first { it.header.subtitle == online } }

            preferences.edit().putBoolean(AppSettings.BROADCAST_LAST_ACTIVITY, false).apply()
            viewModel.bind(a1, service)
            withTimeout(5_000) { viewModel.state.first { it.loaded && it.header.subtitle == null } }
            assertTrue(viewModel.state.value.header.isOnline)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    /** One of the contact's devices; [shares]: its client says in its capabilities that it reports idle time (XEP-0319). */
    private fun device(resource: String, shares: Boolean, idleMinutes: Long? = null, show: Presence.Availability = Presence.Availability.ONLINE): Presence {
        val address = Jid.of("a1@example.com/$resource")
        ReflectionHelpers.callInstanceMethod<Unit>(
            a.xmppConnection.getManager(DiscoManager::class.java),
            "put",
            ClassParameter.from(Jid::class.java, address),
            ClassParameter.from(InfoQuery::class.java, InfoQuery(emptyList(), if (shares) listOf(Namespace.IDLE) else emptyList())),
        )
        return Presence().apply {
            from = address
            setAvailability(show)
            idleMinutes?.let { addExtension(Idle(Instant.now().minusSeconds(it * 60))) }
        }
    }

    private fun connectedService(share: Boolean = true): Service {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(AppSettings.BROADCAST_LAST_ACTIVITY, share).apply()
        return Service().also {
            a.xmppConnection = XmppConnection(a, it)
            a.setStatus(Account.State.ONLINE)
        }
    }

    /** The dot's two flags must be the same in the chat list and the chat header; returns the header's subtitle. */
    private fun assertPresence(service: Service, online: Boolean, inApp: Boolean, share: Boolean = true): String? {
        val row = snapshot(service).chats.first { it.uuid == a1.uuid }
        val header = ChatSnapshot.header(context, service, a1, 48, cachedOnly = true, showLastSeen = share, query = false)
        assertEquals("list online, in app", online to inApp, row.isOnline to row.isInApp)
        assertEquals("header online, in app", online to inApp, header.isOnline to header.isInApp)
        return header.subtitle
    }

    @Test
    fun aSharingContactWithoutIdleTimeIsInTheApp() {
        val service = connectedService()
        a.presence = listOf(device("phone", shares = true))
        assertEquals(context.getString(R.string.tatrak_presence_in_app), assertPresence(service, online = true, inApp = true))
    }

    @Test
    fun aSharingContactInTheBackgroundIsOnlyOnline() {
        val service = connectedService()
        a.presence = listOf(device("phone", shares = true, idleMinutes = 5))
        val subtitle = assertPresence(service, online = true, inApp = false)
        val prefix = context.getString(R.string.tatrak_presence_online_idle, "")
        assertTrue("$subtitle", subtitle!!.startsWith(prefix) && subtitle.length > prefix.length)
    }

    @Test
    fun aContactWhoDoesNotShareIsOnlyOnline() {
        val service = connectedService()
        a.presence = listOf(device("phone", shares = false))
        assertEquals(context.getString(R.string.presence_online), assertPresence(service, online = true, inApp = false))
    }

    @Test
    fun oneDeviceInTheAppIsEnough() {
        val service = connectedService()
        a.presence = listOf(device("desktop", shares = true, idleMinutes = 60), device("phone", shares = true))
        assertEquals(context.getString(R.string.tatrak_presence_in_app), assertPresence(service, online = true, inApp = true))
    }

    @Test
    fun aDeviceThatDoesNotShareDoesNotHideTheIdleOne() {
        val service = connectedService()
        a.presence = listOf(device("desktop", shares = false), device("phone", shares = true, idleMinutes = 5))
        assertEquals(context.getString(R.string.presence_online), assertPresence(service, online = true, inApp = false))
    }

    @Test
    fun awayAndDoNotDisturbAreStillOnline() {
        val service = connectedService()
        for (show in listOf(Presence.Availability.AWAY, Presence.Availability.XA, Presence.Availability.DND)) {
            a.presence = listOf(device("phone", shares = false, show = show))
            assertEquals("$show", context.getString(R.string.presence_online), assertPresence(service, online = true, inApp = false))
        }
    }

    @Test
    fun withoutSharingYourselfYouSeeOnlyWhoIsOnline() {
        val service = connectedService(share = false)
        a.presence = listOf(device("phone", shares = true))
        assertNull(assertPresence(service, online = true, inApp = false, share = false))
    }

    @Test
    fun aContactInTheAppIsNotShownAfterTheAccountDisconnects() {
        val service = connectedService()
        a.presence = listOf(device("phone", shares = true))
        assertPresence(service, online = true, inApp = true)
        a.setStatus(Account.State.OFFLINE)
        assertNull(assertPresence(service, online = false, inApp = false))
    }

    @Test
    fun aNewInstallSharesActivityUntilTheUserTurnsItOff() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        preferences.edit().clear().commit()
        FreshInstall.applyDefaults(context)
        assertTrue(AppSettings(context).isBroadcastLastActivity)

        preferences.edit().putBoolean(AppSettings.BROADCAST_LAST_ACTIVITY, false).commit()
        FreshInstall.applyDefaults(context)
        assertFalse(AppSettings(context).isBroadcastLastActivity)
    }

    @Test
    fun anUpdateDoesNotStartSharingActivity() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        // settings of an existing install, also one restored to a new phone without its database
        preferences.edit().clear().putBoolean("chat_states", true).commit()
        FreshInstall.applyDefaults(context)
        assertFalse(AppSettings(context).isBroadcastLastActivity)

        // an install that never saved a setting, only its storage
        preferences.edit().clear().commit()
        val active = java.io.File(DatabaseStorage.root(context), "active")
        active.parentFile!!.mkdirs()
        active.writeText("x")
        try {
            FreshInstall.applyDefaults(context)
            assertFalse(AppSettings(context).isBroadcastLastActivity)
        } finally {
            active.delete()
        }
    }

    @Test
    fun aSharedAccountNameFallsBackToTheAddress() {
        val other = TestAccount("alice@example.org")
        assertEquals("alice", ChatListSnapshot.accountLabel(a, listOf(a, b)))
        assertEquals("alice@example.com", ChatListSnapshot.accountLabel(a, listOf(a, b, other)))
        assertEquals("bob", ChatListSnapshot.accountLabel(b, listOf(a, b, other)))
    }

    @Test
    fun pickNeedsTwoAccountsAndAnExistingOne() {
        b.setOption(Account.OPTION_DISABLED, true)
        assertNull(AccountFilter.pick(null, listOf(a, b)))
        assertNull(AccountFilter.pick(a.uuid, listOf(a)))
        assertNull(AccountFilter.pick(TestAccount("carol@example.com").uuid, listOf(a, b)))
        assertEquals(a, AccountFilter.pick(a.uuid, listOf(a, b)))
        // a disabled account filters what is viewed too
        assertEquals(b, AccountFilter.pick(b.uuid, listOf(a, b)))
    }

    @Test
    fun aRemovedAccountFallsBackToAllADisabledOneStays() {
        AccountFilter.select(context, b.uuid)
        val c = TestAccount("carol@example.com")
        assertNull(AccountFilter.selected(Service(listOf(a, c))))
        b.setOption(Account.OPTION_DISABLED, true)
        assertEquals(b, AccountFilter.selected(Service(listOf(a, b, c))))
        assertNull(AccountFilter.writable(Service(listOf(a, b, c))))
    }

    /** Down to one account the choice goes, so a new second account does not bring it back. */
    @Test
    fun oneAccountLeftClearsTheChoice() {
        AccountFilter.select(context, b.uuid)
        assertNull(AccountFilter.selected(Service(listOf(b))))
        assertNull(androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getString(AccountFilter.KEY, null))
        assertNull(AccountFilter.selected(Service(listOf(b, TestAccount("carol@example.com")))))
    }

    /** The owner's option A: a disabled account's chats, contacts and calls show; New chat offers the enabled ones. */
    @Test
    fun aDisabledAccountFiltersViewingWhileNewChatOffersTheEnabledOnes() {
        b.setOption(Account.OPTION_DISABLED, true)
        val service = Service()
        for ((account, peer) in listOf(a to "ann", b to "ben")) {
            account.roster.getContact(Jid.of("$peer@example.com")).setOption(Contact.Options.IN_ROSTER)
        }
        AccountFilter.select(context, b.uuid)

        val filtered = snapshot(service)
        assertEquals(listOf("b1", "b2"), filtered.chats.map { it.uuid })
        assertEquals(b.uuid, filtered.selectedAccount)
        // the switcher lists both, the disabled one marked
        assertEquals(mapOf(a.uuid to false, b.uuid to true), filtered.accounts.associate { it.uuid to it.disabled })
        assertEquals(setOf("b1", "b2"), callChats(service).keys)

        val contacts = ArrayList<ListItem>()
        ContactFlows.filterContacts(service, contacts, false, null, AccountFilter.selected(service))
        assertEquals(listOf("ben@example.com"), contacts.map { (it as Contact).address.toString() })

        // New chat: its contacts and its dialogs' accounts are the enabled account's
        ContactFlows.filterContacts(service, contacts, false, null, AccountFilter.writable(service))
        assertEquals(listOf("ann@example.com"), contacts.map { (it as Contact).address.toString() })
        assertEquals(listOf("alice@example.com"), AccountFilter.enabledAccounts(service))

        // all accounts: a disabled account's contacts stay hidden, as upstream
        AccountFilter.select(context, null)
        ContactFlows.filterContacts(service, contacts, false, null, AccountFilter.selected(service))
        assertEquals(listOf("ann@example.com"), contacts.map { (it as Contact).address.toString() })
    }

    @Test
    fun noFloatingDockMeansNoFilterUntilItComesBack() {
        val service = Service()
        AccountFilter.select(context, a.uuid)
        FloatingBars.set(context, false)
        assertNull(AccountFilter.selected(service))
        assertEquals(listOf("a1", "b1", "b2"), snapshot(service).chats.map { it.uuid })
        // the Glass styles have the floating dock while the switch was never touched
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit().remove(FloatingBars.KEY).commit()
        TatrakStyle.set(context, TatrakStyle.GLASS)
        assertEquals(a, AccountFilter.selected(service))
        TatrakStyle.set(context, TatrakStyle.SLATE_SEA)
        assertNull(AccountFilter.selected(service))
    }

    @Test
    fun anOutsideOpenSwitchesToTheChatsAccount() {
        val service = Service()
        AccountFilter.select(context, b.uuid)
        AccountFilter.follow(service, a)
        assertEquals(a, AccountFilter.selected(service))
        // all accounts already show it
        AccountFilter.select(context, null)
        AccountFilter.follow(service, b)
        assertNull(AccountFilter.selected(service))
    }

    @Test
    fun contactsCallsSearchAndNewChatFollowTheChosenAccount() {
        val service = Service()
        for ((account, peer) in listOf(a to "ann", b to "ben")) {
            account.roster.getContact(Jid.of("$peer@example.com")).setOption(Contact.Options.IN_ROSTER)
        }
        AccountFilter.select(context, a.uuid)

        val contacts = ArrayList<ListItem>()
        ContactFlows.filterContacts(service, contacts, false, null, AccountFilter.selected(service))
        assertEquals(listOf("ann@example.com"), contacts.map { (it as Contact).address.toString() })

        assertEquals(setOf("a1", "a2"), callChats(service).keys)

        assertEquals(listOf("alice@example.com"), AccountFilter.enabledAccounts(service))

        val scope = CoroutineScope(Job())
        val search = MessageSearchResults(context, scope, { service }, true)
        val found = listOf(a1, b1).map { c -> Message(c, "hello", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply { uuid = c.uuid + "-m" } }
        search.publish(listOf("hello"), found)
        scope.cancel()
        assertEquals(listOf("a1-m"), search.state.value.results.map { it.key })

        AccountFilter.select(context, null)
        contacts.clear()
        ContactFlows.filterContacts(service, contacts, false, null, AccountFilter.selected(service))
        assertEquals(2, contacts.size)
        assertEquals(setOf("a1", "a2", "b1", "b2"), callChats(service).keys)
    }
}
