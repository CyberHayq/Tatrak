package eu.siacs.conversations.ui

import am.cyberhayq.chat.scheduled.OpenPlatformDatabase
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.viewer.ViewerItem
import am.cyberhayq.chat.ui.viewer.ViewerState
import android.app.Activity
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.os.Looper
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.xmpp.Jid
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class, sdk = [35],
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class,
        OpenPlatformDatabase::class, MediaPreparationTest.Queries::class, MediaPreparationTest.Reads::class],
)
class MediaPreparationTest {
    @Implements(value = EncryptedDatabase::class, isInAndroidSdk = false)
    class Queries {
        @Implementation fun rawQuery(sql: String, args: Array<String>): android.database.Cursor {
            count.incrementAndGet()
            val cursor = if (failure == null) db.rawQuery(sql, args) else null
            if (started.complete(Thread.currentThread())) check(release.await(10, TimeUnit.SECONDS))
            failure?.let { throw it }
            return checkNotNull(cursor)
        }

        companion object {
            lateinit var db: SQLiteDatabase
            lateinit var started: CompletableDeferred<Thread>
            lateinit var release: CountDownLatch
            var failure: RuntimeException? = null
            val count = AtomicInteger()
        }
    }

    // Observe real attachment reads without changing the UUIDs or the production dispatchers.
    @Implements(value = Attachment::class, isInAndroidSdk = false)
    class Reads {
        @RealObject lateinit var attachment: Attachment

        @Implementation fun getUuid(): UUID {
            if (Looper.getMainLooper().isCurrentThread) main.incrementAndGet() else worker.incrementAndGet()
            return Shadow.directlyOn(attachment, Attachment::class.java, "getUuid")
        }

        companion object {
            val main = AtomicInteger()
            val worker = AtomicInteger()
        }
    }

    private val app = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val service = ReviewFlowsTest.TestService(app)
    private val peer = "peer@example.org"
    private val old = UUID.randomUUID().toString()
    private val tapped = UUID.randomUUID().toString()
    private val newest = UUID.randomUUID().toString()
    private val document = UUID.randomUUID().toString()
    private val other = UUID.randomUUID().toString()
    private val video = File(app.cacheDir, "selected.mp4")

    @Before fun setUp() {
        Reads.main.set(0)
        Reads.worker.set(0)
        Queries.started = CompletableDeferred()
        Queries.release = CountDownLatch(0)
        Queries.failure = null
        Queries.count.set(0)
        // findAccountByUuid reads the service field directly, bypassing TestService.getAccounts().
        ReflectionHelpers.setField(service, "accounts", service.accounts)
        service.databaseBackend = DatabaseBackend.isolated(app, "unused", byteArrayOf())
        FloatingBars.set(app, true)
        EncryptedMediaStore.get(app)
        val db = SQLiteDatabase.create(null)
        Queries.db = db
        db.execSQL("CREATE TABLE conversations(uuid TEXT, accountUuid TEXT, contactJid TEXT)")
        db.execSQL("INSERT INTO conversations VALUES ('a',?,?),('b',?,?)", arrayOf(service.a.uuid, peer, service.b.uuid, peer))
        db.execSQL("CREATE TABLE messages(uuid TEXT,relativeFilePath TEXT,conversationUuid TEXT,type INTEGER,deleted INTEGER,timeSent INTEGER,tatrak_file_name TEXT)")
        fun insert(key: String, name: String, time: Int, chat: String = "a") {
            db.execSQL("INSERT INTO messages VALUES(?,?,?,2,0,?,NULL)", arrayOf<Any>(key, File(app.cacheDir, name).path, chat, time))
        }
        video.createNewFile() // Only existence and routing are exercised, no playback.
        insert(old, "missing.jpg", 1)
        insert(tapped, video.name, 2)
        insert(document, "skip.pdf", 2)
        insert(newest, "new.jpg", 2)
        insert(other, "other.jpg", 3, "b")
    }

    @After fun tearDown() {
        Queries.release.countDown()
        Queries.db.close()
        EncryptedMediaStore.install(null)
    }

    private suspend fun checkPreparation() {
        assertFalse("SQL on main", withTimeout(10000) { Queries.started.await() } === Looper.getMainLooper().thread)
        assertEquals("Attachment UUID reads on main (worker reads = ${Reads.worker.get()})", 0, Reads.main.get())
        assertTrue("No attachment reads observed", Reads.worker.get() > 0)
    }

    @Test fun searchPreparesTheLookupOffMain() = runBlocking {
        AccountFilter.select(app, service.a.uuid)
        val search = SearchMedia(this)
        search.load(app, service)
        val items = withTimeout(10000) { search.state.first { it.loaded }.items }
        assertEquals(listOf("new.jpg", "skip.pdf", video.name, "missing.jpg"), items.map { it.name })
        assertEquals(video.path, search.attachment(tapped)?.uri?.path)
        assertNull(search.attachment(other))
        checkPreparation()
    }

    @Test fun searchOpensOnlyExistingFilesInTheSelectedAccount() = runBlocking {
        AccountFilter.select(app, service.a.uuid)
        val search = SearchMedia(this)
        search.load(app, service)
        withTimeout(10000) { search.state.first { it.loaded } }
        Robolectric.buildActivity(Activity::class.java).create().use { controller ->
            val host = controller.get()
            search.open(host, old)
            assertEquals(host.getString(R.string.file_deleted), ShadowToast.getTextOfLatestToast())
            assertNull(shadowOf(host).nextStartedActivity)
            search.open(host, tapped)
            val intent = shadowOf(host).nextStartedActivity
            assertEquals(MediaViewerActivity::class.java.name, intent.component?.className)
            assertEquals(service.a.uuid, intent.getStringExtra("account"))
            assertEquals(tapped, intent.getStringExtra("uuid"))
            assertTrue(intent.getBooleanExtra("all_chats", false))
        }
    }

    @Test fun switchingAccountsDuringSearchDropsTheOldResultAndLookup() = runBlocking {
        Queries.release = CountDownLatch(1)
        AccountFilter.select(app, service.a.uuid)
        val search = SearchMedia(this)
        search.load(app, service)
        withTimeout(10000) { Queries.started.await() }
        val firstLoad = coroutineContext[Job]!!.children.single()
        try {
            AccountFilter.select(app, service.b.uuid)
            search.reset(service.b.uuid)
            search.load(app, service)
            withTimeout(10000) { search.state.first { it.loaded } }
        } finally {
            Queries.release.countDown()
        }
        withTimeout(10000) { firstLoad.join() }
        assertEquals(service.b.uuid, search.state.value.account)
        assertEquals(listOf(other), search.state.value.items.map { it.key })
        assertNull(search.attachment(tapped))
        assertEquals("other.jpg", search.attachment(other)?.uri?.lastPathSegment)
    }

    private fun viewer(allChats: Boolean) = Robolectric.buildActivity(
        MediaViewerActivity::class.java,
        MediaViewerActivity.intent(app, video, tapped, "video/mp4", service.a.uuid, if (allChats) null else peer, allChats),
    ).create()

    private fun MediaViewerActivity.load(): StateFlow<ViewerState> {
        val state = ReflectionHelpers.getField<StateFlow<ViewerState>>(this, "state")
        assertEquals(ViewerState(listOf(ViewerItem(tapped, true))), state.value)
        xmppConnectionService = service
        ReflectionHelpers.callInstanceMethod<Unit>(this, "onBackendConnected")
        return state
    }

    @Test fun oneChatPreparesPagesOffMain() = checkViewer(false)
    @Test fun resolvedConversationPreparesPagesOffMain() {
        service.chat(service.a, Jid.of(peer))
        checkViewer(false)
    }

    @Test fun allChatsPreparesPagesOffMain() = checkViewer(true)

    private suspend fun drainUntil(done: () -> Boolean) = withTimeout(10000) {
        while (!done()) {
            delay(5)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun MediaViewerActivity.chatLookup() =
        ReflectionHelpers.getField<Deferred<Map<String, String>>>(this, "chats")

    private fun checkViewer(allChats: Boolean) = runBlocking {
        viewer(allChats).use { controller ->
            val activity = controller.get()
            val state = activity.load()
            drainUntil { state.value.items.size != 1 }
            assertEquals(service.chats.firstOrNull(), ReflectionHelpers.getField<Any?>(activity, "conversation"))
            assertEquals(ViewerState(listOf(ViewerItem(old), ViewerItem(tapped, true), ViewerItem(newest)), 1), state.value)
            assertEquals(video, activity.videoFile(tapped))
            assertNull(activity.videoFile(other))
            assertEquals("missing.jpg", activity.videoFile(old)?.name)
            assertNull(activity.image(old, 64))
            assertEquals("selected.mp4", withTimeout(10000) { activity.info(tapped) }?.title)
            if (allChats) assertEquals(allFiles, withTimeout(10000) { activity.chatLookup().await() })
            checkPreparation()
        }
    }

    private val allFiles get() = listOf(old, tapped, document, newest).associateWith { "a" }

    @Test fun singletonStillResolvesTheChat() {
        Queries.db.execSQL("DELETE FROM messages WHERE uuid<>?", arrayOf(tapped))
        checkFallback(mapOf(tapped to "a"))
    }

    @Test fun absentSelectionKeepsTheIntentFile() {
        Queries.db.execSQL("DELETE FROM messages WHERE uuid=?", arrayOf(tapped))
        checkFallback(allFiles - tapped)
    }

    @Test fun filteredSelectionStillResolvesTheChat() {
        Queries.db.execSQL("UPDATE messages SET relativeFilePath=? WHERE uuid=?", arrayOf(File(app.cacheDir, "changed.pdf").path, tapped))
        checkFallback(allFiles)
    }

    @Test fun failedQueryReleasesTheHeaderWithTheFilename() {
        Queries.failure = SQLiteException("fixture read failure")
        checkFallback(emptyMap())
    }

    private fun checkFallback(expectedChats: Map<String, String>) = runBlocking {
        Queries.release = CountDownLatch(1)
        viewer(true).use { controller ->
            val activity = controller.get()
            val state = activity.load()
            val info = async(start = CoroutineStart.UNDISPATCHED) { activity.info(tapped) }
            try {
                withTimeout(10000) { Queries.started.await() }
                assertFalse(info.isCompleted)
                activity.load() // A second bind while the query is in flight.
                Queries.release.countDown()
                drainUntil { info.isCompleted }
                assertEquals(video.name, info.await()?.title)
                assertEquals(expectedChats, withTimeout(10000) { activity.chatLookup().await() })
                assertEquals(1, Queries.count.get())
                assertEquals(ViewerState(listOf(ViewerItem(tapped, true))), state.value)
                assertEquals(video, activity.videoFile(tapped))
                assertNull(activity.videoFile(old))
            } finally {
                Queries.release.countDown()
                info.cancel()
            }
        }
    }

    @Test fun destroyedAllChatsViewerDiscardsTheRead() = checkCancelledLoad(destroy = true)

    @Test fun queryCancellationDoesNotPublishAnEmptyLookup() {
        Queries.failure = CancellationException("fixture cancellation")
        checkCancelledLoad(destroy = false)
    }

    private fun checkCancelledLoad(destroy: Boolean) = runBlocking {
        Queries.release = CountDownLatch(1)
        val controller = viewer(true)
        val activity = controller.get()
        val state = activity.load()
        try {
            withTimeout(10000) { Queries.started.await() }
            val load = activity.lifecycleScope.coroutineContext[Job]!!.children.single()
            if (destroy) controller.destroy()
            Queries.release.countDown()
            drainUntil { load.isCompleted }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(load.isCancelled)
            assertEquals("Pages after cancellation", 1, state.value.items.size)
            assertNull(activity.videoFile(old))
            assertFalse(activity.chatLookup().isCompleted)
        } finally {
            Queries.release.countDown()
            if (!activity.isDestroyed) controller.destroy()
        }
    }

    @Test fun lateServiceCallbackDoesNotPublishIntoDestroyedViewer() = runBlocking {
        Queries.release = CountDownLatch(1)
        val controller = viewer(false)
        val activity = controller.get()
        val state = activity.load()
        val reader = withTimeout(10000) { Queries.started.await() }
        try {
            controller.destroy()
        } finally {
            Queries.release.countDown()
        }
        // getAttachments runs its callback on its own short-lived thread.
        reader.join(10000)
        assertFalse(reader.isAlive)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Pages after viewer destruction", 1, state.value.items.size)
        assertNull(activity.videoFile(old))
    }
}
