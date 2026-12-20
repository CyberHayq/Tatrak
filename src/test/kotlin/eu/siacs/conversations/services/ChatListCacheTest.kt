package eu.siacs.conversations.services

import am.cyberhayq.chat.activity.ActivityStore
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.ChatListState
import am.cyberhayq.chat.ui.chatlist.ChatListViewModel
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.graphics.Bitmap
import android.os.Looper
import android.util.LruCache
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35],
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class, ChatListCacheTest.Feed::class])
class ChatListCacheTest {
    @Implements(value = ActivityStore::class, isInAndroidSdk = false)
    class Feed {
        var entries = emptyList<ActivityStore.Entry>()
        @Implementation fun pending() = entries
    }

    private val app = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val size = app.resources.getDimensionPixelSize(R.dimen.tatrak_chat_list_avatar)
    private val a = ReviewFlowsTest.TestAccount("alice@example.com")
    private val b = ReviewFlowsTest.TestAccount("bob@example.com")
    private val picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    private val otherPicture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    private val model = ChatListViewModel(app)
    private val job = model.viewModelScope.coroutineContext.job
    private val release = CountDownLatch(1)

    private inner class Service(val owners: List<Account> = listOf(a, b)) : XmppConnectionService() {
        val rows = mutableListOf<Conversation>()
        val passes = mutableListOf<MutableList<Boolean>>()
        val thumbnailReads = mutableListOf<Boolean>()
        private val bitmaps = LruCache<String, Bitmap>(8)
        var onAvatar: (Conversation, Boolean) -> Unit = { _, _ -> }
        var onCachedPass: () -> Unit = {}
        private val files = object : FileBackend(this) {
            override fun getAvatar(avatar: String, size: Int) = when (avatar) {
                "fixture" -> picture
                "other" -> otherPicture
                else -> null
            }
            override fun getPreviewForUri(attachment: Attachment, size: Int, cacheOnly: Boolean): Bitmap? {
                thumbnailReads.add(cacheOnly)
                return super.getPreviewForUri(attachment, size, cacheOnly)
            }
        }
        private val avatars = object : AvatarService(this) {
            private var lastCachedPass = 0

            override fun get(account: Account, size: Int, cachedOnly: Boolean): Bitmap? {
                if (cachedOnly && lastCachedPass != passes.size) {
                    lastCachedPass = passes.size
                    onCachedPass()
                }
                return super.get(account, size, cachedOnly)
            }

            override fun get(conversation: Conversation, size: Int, cachedOnly: Boolean): Bitmap? {
                if (passes.isNotEmpty()) passes.last().add(cachedOnly)
                onAvatar(conversation, cachedOnly)
                return super.get(conversation, size, cachedOnly)
            }
        }

        init {
            attachBaseContext(app)
            for (account in accounts) {
                account.xmppConnection = XmppConnection(account, this)
                avatars.get(account, size, false)
            }
        }

        override fun getAccounts(): List<Account> = owners
        override fun getAvatarService(): AvatarService = avatars
        override fun getBitmapCache() = bitmaps
        override fun getFileBackend(): FileBackend = files
        override fun populateWithOrderedConversations(list: MutableList<Conversation>) {
            passes.add(mutableListOf())
            list.addAll(rows)
        }

        fun chat(account: Account, peer: String) =
            Conversation(peer, account, Jid.of("$peer@example.com"), Conversation.MODE_SINGLE).also(rows::add)
    }

    private val service = Service()

    @After fun stop() {
        release.countDown()
        job.cancel()
        await { job.isCompleted }
    }

    // The builder runs on real IO threads and publication needs the paused main looper.
    private fun await(done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!done()) {
            shadowOf(Looper.getMainLooper()).idle()
            check(System.nanoTime() < deadline) { "Timed out waiting for snapshot" }
            Thread.sleep(5)
        }
    }

    private fun awaitState(done: (ChatListState) -> Boolean): ChatListState {
        await { done(model.state.value) }
        return model.state.value
    }

    private fun CompletableDeferred<ChatListState>.result(): ChatListState {
        await { isCompleted }
        return runBlocking { await() }
    }

    @Test fun warmList() = checkPasses(null, 1)
    @Test fun onlyRow20Missing() = checkPasses(20, 2)
    @Test fun onlyRow21Missing() = checkPasses(21, 3)
    @Test fun onlyArchiveMissing() = checkPasses(0, 3)

    private fun checkPasses(missing: Int?, expected: Int) {
        val rows = (0..21).map { service.chat(a, "peer$it") }
        rows.first().tatrakArchivedAt = 1L
        rows.forEachIndexed { i, row -> if (i != missing) service.avatarService.get(row, size, false) }
        model.invalidate(service)
        awaitState { it.loaded && (it.chats + it.archived).all { row -> row.avatar != null } }
        assertEquals(expected, service.passes.size)
        assertEquals(List(expected) { 22 }, service.passes.map { it.size })
        assertTrue(service.passes.first().all { it })
        if (expected >= 2) assertEquals(listOf(true) + List(20) { false } + true, service.passes[1])
        if (expected == 3) assertTrue(service.passes.last().none { it })
    }

    @Test fun archivedPhotoLoadsLastAndDisappearsAfterDeletion() {
        val row = service.chat(a, "archived").apply { tatrakArchivedAt = 1L }
        service.avatarService.get(row, size, false)
        val file = File(app.cacheDir, "fixture.png")
        file.outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val photo = Message(row, "https://example.com/fixture.png|4000|64|64", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
        photo.type = Message.TYPE_IMAGE
        photo.relativeFilePath = Message.StorageLocation(file, true)
        row.add(photo)
        model.invalidate(service)
        val loaded = awaitState { it.archived.firstOrNull()?.previewThumbnail != null }
        assertEquals(photo.uuid, loaded.archived.single().previewMediaKey)
        assertEquals(listOf(true, true, false), service.thumbnailReads)
        check(file.delete())
        photo.isDeleted = true
        model.invalidate(service)
        val deleted = awaitState { it.archived.single().previewMediaKey == null }
        assertNull(deleted.archived.single().previewThumbnail)
        assertEquals(4, service.passes.size)
    }

    @Test fun cancellingDuringTheCachedPassSkipsLoadingAndPublication() = cancelDuring(1)
    @Test fun cancellingDuringTheTopPassSkipsTheArchiveAndPublication() = cancelDuring(2)
    @Test fun cancellingDuringTheFullPassSkipsPublication() = cancelDuring(3)

    private fun cancelDuring(pass: Int) {
        service.chat(a, "peer")
        service.chat(a, "archived").tatrakArchivedAt = 1L
        val loading = CountDownLatch(1)
        service.onAvatar = { _, _ ->
            if (service.passes.size == pass) {
                loading.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
        }
        model.invalidate(service)
        await { loading.count == 0L }
        val fast = model.state.value
        job.cancel()
        release.countDown()
        await { job.isCompleted }
        assertEquals("passes, published after cancellation", pass to false, service.passes.size to (model.state.value !== fast))
    }

    @Test fun switchingBackBeforeTheOtherSnapshotFinishesDoesNotPublishIt() {
        FloatingBars.set(app, true)
        val first = service.chat(a, "peer")
        val other = service.chat(b, "peer")
        val firstImage = service.avatarService.get(first, size, false)
        other.contact.setAvatar("fixture")
        assertSame(picture, service.avatarService.get(other, size, false))
        AccountFilter.select(app, a.uuid)
        model.invalidate(service)
        assertSame(firstImage, awaitState { it.loaded }.chats.single().avatar)

        val buildingOther = CountDownLatch(1)
        val beforeFollowUp = CompletableDeferred<ChatListState>()
        service.onAvatar = { row, _ ->
            if (row === other) {
                buildingOther.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            } else {
                beforeFollowUp.complete(model.state.value)
            }
        }
        AccountFilter.select(app, b.uuid)
        model.invalidate(service)
        await { buildingOther.count == 0L }
        AccountFilter.select(app, a.uuid)
        repeat(10) { model.invalidate(service) }
        release.countDown()
        val shown = beforeFollowUp.result()
        assertSame(firstImage, awaitState { it.selectedAccount == a.uuid }.chats.single().avatar)
        assertEquals(3, service.passes.size)
        assertEquals("account, stale peer photo", "alice@example.com" to false,
            shown.account?.address to (shown.chats.single().avatar === picture))
    }

    @Test fun switchDuringDiskLoadDropsTheOldPhoto() = switchDuringLoad(rebind = false)
    @Test fun switchDuringDiskLoadKeepsANewerServiceRefresh() = switchDuringLoad(rebind = true)
    @Test fun filterDriftWithoutAnotherRefreshRebuildsForTheLiveAccount() =
        switchDuringLoad(rebind = false, refresh = false)

    private fun switchDuringLoad(rebind: Boolean, refresh: Boolean = true) {
        FloatingBars.set(app, true)
        val next = if (rebind) Service(listOf(Account(Jid.of("new@example.com"), "fixture"))) else service
        val wanted = next.chat(next.owners.first(), "newpeer")
        val old = service.chat(b, "oldpeer")
        old.contact.setAvatar("fixture")
        val loading = CountDownLatch(1)
        service.onAvatar = { row, cachedOnly ->
            if (row === old && !cachedOnly) {
                loading.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
        }
        AccountFilter.select(app, b.uuid)
        model.invalidate(service)
        await { loading.count == 0L }
        val beforeFollowUp = CompletableDeferred<ChatListState>()
        next.onCachedPass = { beforeFollowUp.complete(model.state.value) }
        AccountFilter.select(app, if (rebind) null else a.uuid)
        if (refresh) model.invalidate(next)
        release.countDown()
        val updated = awaitState { it.selectedAccount != b.uuid || it.chats.single().avatar != null }
        assertEquals(listOf(wanted.uuid), updated.chats.map { it.uuid })
        assertNull("old photo published after switch", beforeFollowUp.result().chats.single().avatar)
    }

    @Test fun disabledAccountFiltersUntilDockIsHiddenOrAccountRemoved() {
        FloatingBars.set(app, true)
        b.setOption(Account.OPTION_DISABLED, true)
        val owners = mutableListOf<Account>(a, b)
        val backend = Service(owners)
        val first = backend.chat(a, "one")
        val second = backend.chat(b, "two")
        backend.avatarService.get(first, size, false)
        backend.avatarService.get(second, size, false)
        fun refresh(selected: String?, vararg rows: Conversation) {
            model.invalidate(backend)
            val state = awaitState { it.loaded && it.selectedAccount == selected }
            assertEquals(rows.map { it.uuid }, state.chats.map { it.uuid })
        }
        refresh(null, first, second)
        AccountFilter.select(app, b.uuid)
        refresh(b.uuid, second)
        FloatingBars.set(app, false)
        refresh(null, first, second)
        FloatingBars.set(app, true)
        refresh(b.uuid, second)
        owners.remove(b)
        backend.rows.remove(second)
        refresh(null, first)
        assertNull(PreferenceManager.getDefaultSharedPreferences(app).getString(AccountFilter.KEY, null))
    }

    // Capture the completed refresh before the next cached pass can publish, even on a cache hit.
    private fun activitySnapshot(backend: Service, entries: List<ActivityStore.Entry>): ChatListState {
        Shadow.extract<Feed>(backend.activityStore).entries = entries
        model.invalidate(backend)
        awaitState { it.activity.size == entries.size }
        val settled = CompletableDeferred<ChatListState>()
        backend.onCachedPass = { settled.complete(model.state.value) }
        model.invalidate(backend)
        return settled.result()
    }

    @Test fun warmChatListStillLoadsTheLocalPhotoOfAKnownRequester() {
        val peer = Jid.of("requester@example.com")
        val contact = a.roster.getContact(peer)
        contact.setOption(Contact.Options.IN_ROSTER)
        contact.setAvatar("fixture")
        val shown = activitySnapshot(service, listOf(ActivityStore.Entry("request", a.uuid, peer, false, peer, null, null, 1)))
        assertSame(picture, service.avatarService.get(contact, size, false))
        assertSame("requester's local avatar", picture, shown.activity.single().avatar)
        assertEquals(2, service.passes.size - 1)
        val warm = CompletableDeferred<ChatListState>()
        service.onCachedPass = { warm.complete(model.state.value) }
        model.invalidate(service)
        assertSame(picture, warm.result().activity.single().avatar)
        assertEquals(3, service.passes.size - 1)
    }

    private val peer = Jid.of("sender@example.com")
    private val room = Jid.of("room@conference.example.com")

    private fun known(account: Account, image: String) = account.roster.getContact(peer).apply {
        setOption(Contact.Options.IN_ROSTER)
        setAvatar(image)
    }

    @Test fun requestUsesTheReceivingAccountsPhoto() = receivingAccountPhoto(invite = false)
    @Test fun directInvitationUsesTheReceivingAccountsPhoto() = receivingAccountPhoto(invite = true)

    private fun receivingAccountPhoto(invite: Boolean) {
        val first = Account(Jid.of("first@example.com"), "fixture")
        val second = Account(Jid.of("second@example.com"), "fixture")
        val backend = Service(listOf(first, second))
        FloatingBars.set(app, true)
        AccountFilter.select(app, first.uuid)
        assertSame(picture, backend.avatarService.get(known(first, "fixture"), size, false))
        known(second, "other")
        val entry = ActivityStore.Entry("event", second.uuid, if (invite) room else peer, invite, peer, null, null, 1)
        val shown = activitySnapshot(backend, listOf(entry))
        assertEquals(first.uuid, shown.selectedAccount)
        assertSame(otherPicture, shown.activity.single().avatar)
        assertEquals(2, backend.passes.size - 1)
    }

    @Test fun strangerAndRoomAttributedInviterKeepInitialsWithoutAnotherPass() {
        val account = Account(Jid.of("receiver@example.com"), "fixture")
        val backend = Service(listOf(account))
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean("accept_invites_from_strangers", true).apply()
        known(account, "fixture")
        val stranger = Jid.of("stranger@example.com")
        val request = ActivityStore.Entry("request", account.uuid, stranger, false, stranger, null, null, 1)
        val invite = ActivityStore.Entry("invite", account.uuid, room, true, peer, room, null, 2)
        val shown = activitySnapshot(backend, listOf(request, invite))
        assertNull(account.roster.getContactFromContactList(stranger))
        assertEquals(listOf(request, invite), shown.activity.map { it.entry })
        shown.activity.forEach { assertNull(it.avatar) }
        assertEquals(1, backend.passes.size - 1)
    }

    @Test fun missingLocalFileUsesTheAvatarServiceFallbackWithoutAThirdPass() {
        val account = Account(Jid.of("receiver@example.com"), "fixture")
        val backend = Service(listOf(account))
        val contact = known(account, "missing")
        val request = ActivityStore.Entry("request", account.uuid, peer, false, peer, null, null, 1)
        val shown = activitySnapshot(backend, listOf(request))
        assertNotNull(shown.activity.single().avatar)
        assertSame(backend.avatarService.get(contact, size, true), shown.activity.single().avatar)
        assertEquals(2, backend.passes.size - 1)
    }
}
