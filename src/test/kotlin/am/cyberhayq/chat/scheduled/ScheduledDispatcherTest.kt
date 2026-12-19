package am.cyberhayq.chat.scheduled

import am.cyberhayq.chat.scheduled.ScheduledStore.BlockReason
import am.cyberhayq.chat.storage.media.supportDatabase
import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.database.sqlite.SQLiteDatabase
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.ImmutableSet
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import eu.siacs.conversations.crypto.axolotl.AxolotlService
import eu.siacs.conversations.crypto.axolotl.FingerprintStatus
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.xmpp.Jid
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.whispersystems.libsignal.IdentityKey
import org.whispersystems.libsignal.SignalProtocolAddress
import org.whispersystems.libsignal.ecc.Curve

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = TestApp::class,
    sdk = [35],
    shadows = [NoAxolotlStore::class, NoPushRenewal::class, OpenPlatformDatabase::class, PlatformDatabase::class],
)
class ScheduledDispatcherTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sqlite = SQLiteDatabase.create(null).also { ScheduledStore.createTable(supportDatabase(it)) }
    private val service = TestService(app, sqlite)
    private val store = ScheduledStore { supportDatabase(sqlite) }
    private var now = 10_000L

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        service.restoredFromDatabaseLatch.countDown()
    }

    @After fun close() {
        ScheduledDispatcher.instance = null
        sqlite.close()
    }

    private fun dispatcher(executor: com.google.common.util.concurrent.ListeningExecutorService = MoreExecutors.newDirectExecutorService()) =
        service.dispatcher(executor).also { it.clock = { now } }

    private fun schedule(chat: Conversation, body: String = "hello", due: Long = 5_000, created: Long = 1_000) =
        store.insert(chat.uuid, chat.mode, chat.address.asBareJid().toString(), body, chat.nextEncryption, due, created)

    private fun row(uuid: String) = store.get(uuid)

    /** The rows of a chat as a new process reads them. */
    private fun stored(conversation: String) = ScheduledStore { supportDatabase(sqlite) }.apply { load() }.forConversation(conversation)

    private fun notifications() = app.getSystemService(NotificationManager::class.java).activeNotifications.map { it.tag }

    /** OMEMO keys as the chat screen's gate reads them. */
    private inner class Keys(account: Account) : AxolotlService(account, service) {
        var targets: Set<Jid>? = null
        var withoutSession = emptySet<SignalProtocolAddress>()
        var pendingFetches = false
        var noTrustedKeys = false
        var emptyDeviceList = false
        var trusted = 1L
        var undecidedContact = false
        var undecidedOwn = false
        var sessionsCreated = 0
        val fetched = ArrayList<Jid>()
        private val key = IdentityKey(Curve.generateKeyPair().publicKey)

        override fun getCryptoTargets(conversation: Conversation): ImmutableSet<Jid> =
            ImmutableSet.copyOf(targets ?: setOf(conversation.address.asBareJid()))
        override fun getKeysWithTrust(status: FingerprintStatus) = if (undecidedOwn) setOf(key) else emptySet()
        override fun getKeysWithTrust(status: FingerprintStatus, jids: Collection<Jid>) = if (undecidedContact) setOf(key) else emptySet()
        override fun findDevicesWithoutSession(conversation: Conversation) = withoutSession
        override fun hasPendingKeyFetches(jids: Collection<Jid>) = pendingFetches
        override fun anyTargetHasNoTrustedKeys(jids: Collection<Jid>) = noTrustedKeys
        override fun hasEmptyDeviceList(jid: Jid) = emptyDeviceList
        override fun getNumTrustedKeys(jid: Jid) = trusted
        override fun fetchDeviceIds(jid: Jid) { fetched += jid }
        override fun createSessionsIfNeeded(conversation: Conversation): Boolean { sessionsCreated++; return true }
    }

    private fun omemo(): Keys = Keys(service.account).also { service.account.axolotl = it }

    @Test fun aReadyRowBecomesExactlyOneMessageWithItsUuidAndTheHandOverTime() {
        val chat = service.chat("bob@example.com")
        val row = schedule(chat)
        val before = System.currentTimeMillis()
        dispatcher().runReady().get()
        val message = service.sent.single()
        assertEquals(row.uuid, message.uuid)
        assertEquals("hello", message.body)
        assertEquals(chat.address.asBareJid(), message.counterpart)
        // The message carries the hand-over time, so the expiry setting counts from there.
        assertTrue(message.timeSent >= before)
        assertNull(row(row.uuid))
        assertTrue(stored(chat.uuid).isEmpty())
    }

    @Test fun aFutureRowWaits() {
        val chat = service.chat("bob@example.com")
        val row = schedule(chat, due = 20_000)
        dispatcher().runReady().get()
        assertTrue(service.sent.isEmpty())
        assertEquals(ScheduledStore.PENDING, row(row.uuid)!!.state)
    }

    @Test fun twoRunsAtOnceProduceOneMessage() {
        schedule(service.chat("bob@example.com"))
        val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
        try {
            val dispatcher = dispatcher(executor)
            listOf(dispatcher.runReady(), dispatcher.runReady()).forEach { it.get(10, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
        assertEquals(1, service.sent.size)
    }

    @Test fun aFailedInsertBlocksWithReason7AndIsNotSentAgain() {
        val row = schedule(service.chat("bob@example.com"))
        service.insertFails = true
        val dispatcher = dispatcher()
        dispatcher.runReady().get()
        now += 120_000
        dispatcher.runReady().get()
        assertEquals(1, service.sent.size)
        assertEquals(ScheduledStore.BLOCKED to BlockReason.HAND_OVER_UNCLEAR, row(row.uuid)!!.let { it.state to it.reason })
        assertEquals(listOf(row.uuid), notifications())
    }

    @Test fun aRowLeftHandingOverIsBlockedAtStartUpWhetherItsMessageExistsOrNot() {
        val chat = service.chat("bob@example.com")
        val sent = schedule(chat)
        val lost = schedule(chat)
        store.claim(sent.uuid)
        store.claim(lost.uuid)
        sqlite.execSQL("INSERT INTO messages (uuid) VALUES (?)", arrayOf(sent.uuid))
        val dispatcher = dispatcher()
        for (uuid in listOf(sent.uuid, lost.uuid)) {
            assertEquals(ScheduledStore.BLOCKED to BlockReason.HAND_OVER_UNCLEAR, row(uuid)!!.let { it.state to it.reason })
        }
        assertEquals(2, dispatcher.store.forConversation(chat.uuid).size)
        dispatcher.runReady().get()
        assertTrue(service.sent.isEmpty())
    }

    @Test fun sendNowChangeTimeAndDeleteOnPendingAndBlockedRows() {
        val chat = service.chat("bob@example.com")
        val dispatcher = dispatcher()
        val future = schedule(chat, due = 50_000)
        assertTrue(dispatcher.sendNow(future.uuid, ScheduledStore.PENDING, 0).get())
        assertEquals(listOf(future.uuid), service.sent.map { it.uuid })

        val blocked = schedule(chat, due = 50_000)
        store.block(blocked.uuid, BlockReason.NETWORK_WAIT_RAN_OUT)
        assertTrue(dispatcher.sendNow(blocked.uuid, ScheduledStore.BLOCKED, BlockReason.NETWORK_WAIT_RAN_OUT).get())
        assertEquals(listOf(future.uuid, blocked.uuid), service.sent.map { it.uuid })

        val pending = schedule(chat, due = 50_000)
        assertTrue(dispatcher.reschedule(pending.uuid, 70_000, ScheduledStore.PENDING, 0).get())
        assertEquals(70_000L to 70_000L, row(pending.uuid)!!.let { it.due to it.nextAttempt })
        store.retry(pending.uuid, 80_000)
        store.block(pending.uuid, BlockReason.ENCRYPTION_CHANGED)
        // The state the user saw is no longer the row's: refused until the user sees the new one.
        assertFalse(dispatcher.reschedule(pending.uuid, 90_000, ScheduledStore.PENDING, 0).get())
        assertTrue(dispatcher.reschedule(pending.uuid, 90_000, ScheduledStore.BLOCKED, BlockReason.ENCRYPTION_CHANGED).get())
        assertEquals(listOf(90_000L, 90_000L, 0L, ScheduledStore.PENDING.toLong(), 0L), row(pending.uuid)!!.let {
            listOf(it.due, it.nextAttempt, it.attempts.toLong(), it.state.toLong(), it.reason.toLong())
        })
        assertFalse(dispatcher.delete(pending.uuid, ScheduledStore.BLOCKED, BlockReason.ENCRYPTION_CHANGED).get())
        assertTrue(dispatcher.delete(pending.uuid, ScheduledStore.PENDING, 0).get())
        assertNull(row(pending.uuid))

        val blockedToDelete = schedule(chat, due = 50_000)
        store.block(blockedToDelete.uuid, BlockReason.ENCRYPTION_CHANGED)
        assertTrue(dispatcher.delete(blockedToDelete.uuid, ScheduledStore.BLOCKED, BlockReason.ENCRYPTION_CHANGED).get())
        assertTrue(stored(chat.uuid).isEmpty())
    }

    @Test fun everyOperationIsRefusedWhileTheRowIsHandedOver() {
        val chat = service.chat("bob@example.com")
        val dispatcher = dispatcher()
        val row = schedule(chat)
        store.claim(row.uuid)
        for (seen in listOf(ScheduledStore.PENDING, ScheduledStore.SENDING)) {
            assertFalse(dispatcher.sendNow(row.uuid, seen, 0).get())
            assertFalse(dispatcher.reschedule(row.uuid, 90_000, seen, 0).get())
            assertFalse(dispatcher.delete(row.uuid, seen, 0).get())
        }
        assertEquals(ScheduledStore.SENDING, row(row.uuid)!!.state)
        assertTrue(service.sent.isEmpty())
    }

    @Test fun deleteForConversationRemovesOnlyThatChatsRows() {
        val chat = service.chat("bob@example.com")
        val other = service.chat("eve@example.com")
        schedule(chat, due = 50_000)
        schedule(chat, due = 60_000)
        val kept = schedule(other, due = 50_000)
        dispatcher().deleteForConversation(chat.uuid).get()
        assertTrue(stored(chat.uuid).isEmpty())
        assertEquals(listOf(kept.uuid), stored(other.uuid).map { it.uuid })
    }

    @Test fun aGroupWithAPrivateMessageTargetGetsTheMessageInTheRoom() {
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI)
        room.setNextCounterpart(Jid.of("room@conference.example.com/eve"))
        schedule(room)
        dispatcher().runReady().get()
        val message = service.sent.single()
        assertEquals(Jid.of("room@conference.example.com"), message.counterpart)
        assertFalse(message.isPrivateMessage)
    }

    @Test fun aChangedChatTypeOrAddressBlocks() {
        val single = service.chat("bob@example.com")
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI)
        val toMulti = store.insert(single.uuid, Conversation.MODE_MULTI, "bob@example.com", "a", 0, 5_000, 1_000)
        val toSingle = store.insert(room.uuid, Conversation.MODE_SINGLE, "room@conference.example.com", "b", 0, 5_000, 1_000)
        val moved = store.insert(single.uuid, Conversation.MODE_SINGLE, "old@example.com", "c", 0, 5_000, 1_000)
        dispatcher().runReady().get()
        assertTrue(service.sent.isEmpty())
        for (row in listOf(toMulti, toSingle, moved)) assertEquals(BlockReason.CHAT_CHANGED, row(row.uuid)!!.reason)
    }

    @Test fun changedEncryptionArchivedChatDisabledAccountAndLostParticipationBlock() {
        val encryption = service.chat("bob@example.com")
        val encrypted = schedule(encryption)
        encryption.encryption = Message.ENCRYPTION_AXOLOTL
        val archivedChat = service.chat("eve@example.com")
        val archived = schedule(archivedChat)
        archivedChat.status = Conversation.STATUS_ARCHIVED
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI)
        room.participant = false
        val visitor = schedule(room)
        dispatcher().runReady().get()
        assertEquals(BlockReason.ENCRYPTION_CHANGED, row(encrypted.uuid)!!.reason)
        assertEquals(BlockReason.UNAVAILABLE, row(archived.uuid)!!.reason)
        assertEquals(BlockReason.NOT_PARTICIPANT, row(visitor.uuid)!!.reason)
        assertTrue(service.sent.isEmpty())

        val disabled = schedule(service.chat("carol@example.com"))
        service.account.setOption(Account.OPTION_DISABLED, true)
        dispatcher().runReady().get()
        assertEquals(BlockReason.UNAVAILABLE, row(disabled.uuid)!!.reason)
        assertTrue(service.sent.isEmpty())
    }

    @Test fun anUndecidedKeyNextToATrustedOneFollowsTheSwitch() {
        val keys = omemo().apply { undecidedContact = true }
        val chat = service.chat("bob@example.com", encryption = Message.ENCRYPTION_AXOLOTL)
        val off = schedule(chat)
        dispatcher().runReady().get()
        assertEquals(listOf(off.uuid), service.sent.map { it.uuid })
        assertEquals(Message.ENCRYPTION_AXOLOTL, service.sent.single().encryption)
        assertEquals(listOf(off.uuid), notifications())

        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean("tatrak_scheduled_ask_new_keys", true).commit()
        val on = schedule(chat)
        keys.undecidedContact = false
        keys.undecidedOwn = true
        dispatcher().runReady().get()
        assertEquals(1, service.sent.size)
        assertEquals(BlockReason.TRUST_NEEDED, row(on.uuid)!!.reason)
    }

    @Test fun noTrustedKeyOrAnUnacceptedMemberBlocks() {
        omemo().apply { noTrustedKeys = true }
        val chat = service.chat("bob@example.com", encryption = Message.ENCRYPTION_AXOLOTL)
        val noKey = schedule(chat)
        dispatcher().runReady().get()
        assertEquals(BlockReason.TRUST_NEEDED, row(noKey.uuid)!!.reason)

        val keys = omemo().apply { targets = setOf(Jid.of("eve@example.com")) }
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI, Message.ENCRYPTION_AXOLOTL)
        val unaccepted = schedule(room)
        dispatcher().also { it.fetchMembers = { done() } }.runReady().get()
        assertEquals(BlockReason.TRUST_NEEDED, row(unaccepted.uuid)!!.reason)
        assertEquals(0, keys.sessionsCreated)
        assertTrue(service.sent.isEmpty())
    }

    @Test fun omemoOfflineWaitsWithoutAnAttemptAndAMissingSessionIsRetriedThenBlocked() {
        val keys = omemo()
        val chat = service.chat("bob@example.com", encryption = Message.ENCRYPTION_AXOLOTL)
        val row = schedule(chat)
        service.account.online = false
        dispatcher().runReady().get()
        assertEquals(listOf(ScheduledStore.PENDING, 0), row(row.uuid)!!.let { listOf(it.state, it.attempts) })
        assertEquals(5_000L, row(row.uuid)!!.nextAttempt)

        service.account.online = true
        keys.withoutSession = setOf(SignalProtocolAddress("bob@example.com", 7))
        dispatcher().runReady().get()
        assertEquals(1, keys.sessionsCreated)
        assertEquals(listOf(ScheduledStore.PENDING.toLong(), 1L, now + 60_000), row(row.uuid)!!.let { listOf(it.state.toLong(), it.attempts.toLong(), it.nextAttempt) })

        // A retry survives a restart: a new process reads it from the table.
        repeat(3) {
            now += 60_000
            dispatcher().runReady().get()
        }
        assertEquals(4, row(row.uuid)!!.attempts)
        now += 60_000
        dispatcher().runReady().get()
        assertEquals(BlockReason.NETWORK_WAIT_RAN_OUT, row(row.uuid)!!.reason)
        assertTrue(service.sent.isEmpty())
    }

    @Test fun anEmptyDeviceListWithTrustedKeysFetchesTheDevices() {
        val keys = omemo().apply { emptyDeviceList = true }
        val chat = service.chat("bob@example.com", encryption = Message.ENCRYPTION_AXOLOTL)
        val row = schedule(chat)
        dispatcher().runReady().get()
        assertEquals(listOf(Jid.of("bob@example.com")), keys.fetched)
        assertEquals(ScheduledStore.PENDING, row(row.uuid)!!.state)
        assertTrue(service.sent.isEmpty())
    }

    @Test fun anOmemoGroupWaitsForTheJoinAndTheMemberList() {
        omemo().apply { targets = setOf(Jid.of("eve@example.com")) }
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI, Message.ENCRYPTION_AXOLOTL)
        room.setAcceptedCryptoTargets(listOf(Jid.of("eve@example.com")))
        val row = schedule(room)
        var fetches = 0
        var members: ListenableFuture<Void> = Futures.immediateFailedFuture(TimeoutException())
        val withMembers = { dispatcher().also { it.fetchMembers = { fetches++; members } } }

        service.account.online = false
        withMembers().runReady().get()
        assertEquals(0 to 0, fetches to row(row.uuid)!!.attempts)

        service.account.online = true
        room.joined = false
        withMembers().runReady().get()
        assertEquals(0 to 1, fetches to row(row.uuid)!!.attempts)
        assertEquals(now + 60_000, row(row.uuid)!!.nextAttempt)

        room.joined = true
        now += 60_000
        withMembers().runReady().get()
        assertEquals(1 to 2, fetches to row(row.uuid)!!.attempts)
        assertTrue(service.sent.isEmpty())

        members = done()
        now += 60_000
        withMembers().runReady().get()
        assertEquals(2, fetches)
        assertEquals(listOf(row.uuid), service.sent.map { it.uuid })
    }

    @Test fun rowsDueTogetherGoInDueCreatedRowidOrder() {
        val chat = service.chat("bob@example.com")
        schedule(chat, "third", due = 5_000, created = 3_000)
        schedule(chat, "second", due = 5_000, created = 2_000)
        schedule(chat, "first", due = 4_000, created = 4_000)
        schedule(chat, "fourth", due = 5_000, created = 3_000)
        dispatcher().runReady().get()
        assertEquals(listOf("first", "second", "third", "fourth"), service.sent.map { it.body })
    }

    @Test fun aRunBeforeTheRestoreWaitsForIt() {
        val waiting = TestService(app, sqlite)
        waiting.chats += TestChat(waiting.account, Jid.of("bob@example.com"), Conversation.MODE_SINGLE, Message.ENCRYPTION_NONE)
        val chat = waiting.chats.single()
        store.insert(chat.uuid, chat.mode, "bob@example.com", "hello", 0, 5_000, 1_000)
        val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
        try {
            val run = waiting.dispatcher(executor).runReady()
            assertThrows(TimeoutException::class.java) { run.get(300, TimeUnit.MILLISECONDS) }
            assertTrue(waiting.sent.isEmpty())
            waiting.restoredFromDatabaseLatch.countDown()
            run.get(10, TimeUnit.SECONDS)
        } finally {
            executor.shutdownNow()
        }
        assertEquals(1, waiting.sent.size)
    }

    @Test fun scheduleWritesTheChatsCurrentState() {
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI, Message.ENCRYPTION_AXOLOTL)
        val uuid = dispatcher().schedule(room, "later", 90_000).get()
        val row = row(uuid)!!
        assertEquals(listOf<Any>(room.uuid, Conversation.MODE_MULTI, "room@conference.example.com", Message.ENCRYPTION_AXOLOTL, 90_000L, 90_000L, now),
            listOf<Any>(row.conversation, row.mode, row.address, row.encryption, row.due, row.nextAttempt, row.created))
    }

    private fun singleThread() = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    @Test fun aSendNowQueuedBehindAHandOverThatTurnsUnclearIsRefused() {
        val row = schedule(service.chat("bob@example.com"))
        val hold = SettableFuture.create<Void>()
        service.hold = hold
        service.insertFails = true
        val executor = singleThread()
        try {
            val dispatcher = dispatcher(executor)
            val run = dispatcher.runReady()
            assertTrue(service.handOvers.tryAcquire(10, TimeUnit.SECONDS))
            // The user saw a pending row and pressed Send now while the hand over was running.
            val sendNow = dispatcher.sendNow(row.uuid, ScheduledStore.PENDING, 0)
            hold.setFuture(done())
            run.get(10, TimeUnit.SECONDS)
            assertFalse(sendNow.get(10, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }
        assertEquals(1, service.sent.size)
        assertEquals(ScheduledStore.BLOCKED to BlockReason.HAND_OVER_UNCLEAR, row(row.uuid)!!.let { it.state to it.reason })
    }

    @Test fun scheduleStoresWhatTheCallerReadNotWhatTheChatSaysLater() {
        val chat = service.chat("bob@example.com", encryption = Message.ENCRYPTION_AXOLOTL)
        val executor = singleThread()
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            val dispatcher = dispatcher(executor)
            executor.execute { gate.await() } // another task holds the dispatcher thread
            val uuid = dispatcher.schedule(chat, "later", 90_000)
            chat.encryption = Message.ENCRYPTION_NONE
            gate.countDown()
            assertEquals(Message.ENCRYPTION_AXOLOTL, row(uuid.get(10, TimeUnit.SECONDS))!!.encryption)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun onlyPlaintextAndOmemoCanBeScheduled() {
        val chat = service.chat("bob@example.com", encryption = Message.ENCRYPTION_PGP)
        val result = dispatcher().schedule(chat, "later", 90_000)
        assertThrows(java.util.concurrent.ExecutionException::class.java) { result.get() }
        assertTrue(stored(chat.uuid).isEmpty())
    }

    @Test fun aRowThatComesDueDuringTheRunIsHandedOverInTheSameRun() {
        omemo().apply { targets = setOf(Jid.of("eve@example.com")) }
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI, Message.ENCRYPTION_AXOLOTL)
        room.setAcceptedCryptoTargets(listOf(Jid.of("eve@example.com")))
        schedule(room, "first", due = 5_000)
        val later = schedule(service.chat("bob@example.com"), "second", due = 15_000)
        val dispatcher = dispatcher().also { it.fetchMembers = { now = 20_000; done() } } // the member list took ten seconds
        dispatcher.runReady().get()
        assertEquals(listOf("first", "second"), service.sent.map { it.body })
        assertNull(row(later.uuid))
        assertNull(shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).peekNextScheduledAlarm())
    }

    @Test fun theGroupIsCheckedAgainAfterTheMemberList() {
        omemo().apply { targets = setOf(Jid.of("eve@example.com")) }
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI, Message.ENCRYPTION_AXOLOTL)
        room.setAcceptedCryptoTargets(listOf(Jid.of("eve@example.com")))
        val left = schedule(room)
        dispatcher().also { it.fetchMembers = { room.participant = false; done() } }.runReady().get()
        assertEquals(BlockReason.NOT_PARTICIPANT, row(left.uuid)!!.reason)

        room.participant = true
        val disconnected = schedule(room)
        dispatcher().also {
            it.fetchMembers = { service.account.online = false; Futures.immediateFailedFuture(TimeoutException()) }
        }.runReady().get()
        // Offline when the fetch failed: released, no attempt counted.
        assertEquals(listOf(ScheduledStore.PENDING, 0), row(disconnected.uuid)!!.let { listOf(it.state, it.attempts) })
        assertTrue(service.sent.isEmpty())
    }

    @Test fun aGroupComparesEncryptionOnlyOnceJoined() {
        val room = service.chat("room@conference.example.com", Conversation.MODE_MULTI, Message.ENCRYPTION_AXOLOTL)
        room.setAcceptedCryptoTargets(listOf(Jid.of("room@conference.example.com")))
        omemo()
        val row = schedule(room)
        // Before the join the room's default encryption is not known yet.
        room.joined = false
        room.encryption = Message.ENCRYPTION_NONE
        dispatcher().runReady().get()
        assertEquals(listOf(ScheduledStore.PENDING, 1, 0), row(row.uuid)!!.let { listOf(it.state, it.attempts, it.reason) })

        room.joined = true
        room.encryption = Message.ENCRYPTION_AXOLOTL
        now += 60_000
        dispatcher().also { it.fetchMembers = { done() } }.runReady().get()
        assertEquals(listOf(row.uuid), service.sent.map { it.uuid })
        assertEquals(Message.ENCRYPTION_AXOLOTL, service.sent.single().encryption)
    }

    @Test fun sendNowKeepsTheNotificationOfItsOwnOutcome() {
        val chat = service.chat("bob@example.com")
        val dispatcher = dispatcher()
        val blocked = schedule(chat, due = 50_000)
        store.block(blocked.uuid, BlockReason.NETWORK_WAIT_RAN_OUT)
        service.insertFails = true
        assertTrue(dispatcher.sendNow(blocked.uuid, ScheduledStore.BLOCKED, BlockReason.NETWORK_WAIT_RAN_OUT).get())
        assertEquals(BlockReason.HAND_OVER_UNCLEAR, row(blocked.uuid)!!.reason)
        assertEquals(listOf(blocked.uuid), notifications())

        service.insertFails = false
        omemo().apply { undecidedContact = true }
        val secure = service.chat("eve@example.com", encryption = Message.ENCRYPTION_AXOLOTL)
        val newKey = schedule(secure, due = 50_000)
        assertTrue(dispatcher.sendNow(newKey.uuid, ScheduledStore.PENDING, 0).get())
        assertNull(row(newKey.uuid))
        assertTrue(notifications().contains(newKey.uuid))
    }

    @Test fun aFailingTableWriteStillReconcilesTheAlarm() {
        val chat = service.chat("bob@example.com")
        val broken = store.insert(chat.uuid, Conversation.MODE_MULTI, "bob@example.com", "x", 0, 5_000, 1_000)
        store.insert(chat.uuid, chat.mode, "bob@example.com", "later", 0, 90_000, 1_000)
        val base = supportDatabase(sqlite)
        val failing = java.lang.reflect.Proxy.newProxyInstance(
            javaClass.classLoader, arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && (args!![0] as String).contains("state = ${ScheduledStore.BLOCKED}")) {
                throw android.database.sqlite.SQLiteFullException("disk full")
            }
            try {
                method.invoke(base, *(args ?: emptyArray()))
            } catch (e: java.lang.reflect.InvocationTargetException) {
                throw e.targetException
            }
        } as androidx.sqlite.db.SupportSQLiteDatabase
        val dispatcher = ScheduledDispatcher(service, ScheduledStore { failing }, MoreExecutors.newDirectExecutorService())
            .also { it.clock = { now } }
        assertThrows(java.util.concurrent.ExecutionException::class.java) { dispatcher.runReady().get() }
        // The claim committed and the block did not: it stays in state 1 for the next start-up.
        assertEquals(ScheduledStore.SENDING, row(broken.uuid)!!.state)
        assertEquals(90_000L, shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).peekNextScheduledAlarm()!!.triggerAtMs)
    }

    @Test fun anOfflineRowGoesOutWhenTheServiceSendsUnsentMessages() {
        omemo()
        val chat = service.chat("bob@example.com", encryption = Message.ENCRYPTION_AXOLOTL)
        val row = schedule(chat)
        ScheduledDispatcher.instance = dispatcher()
        service.account.online = false
        ScheduledDispatcher.get(service).runReady().get()
        assertEquals(ScheduledStore.PENDING, row(row.uuid)!!.state)

        service.account.online = true
        service.sendUnsentMessages(chat) // the account came online; no service start
        assertEquals(listOf(row.uuid), service.sent.map { it.uuid })
    }
}
