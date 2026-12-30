package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.scheduled.OpenPlatformDatabase
import am.cyberhayq.chat.scheduled.PlatformDatabase
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.stanza.Iq
import java.util.concurrent.TimeUnit
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class, OpenPlatformDatabase::class, PlatformDatabase::class],
)
class PostViewModelTest {
    @get:Rule val temp = TemporaryFolder()
    private val link = PostLink.Item(Jid.of("writer@example.com"), "older-post")
    private lateinit var service: ReviewFlowsTest.TestService
    private val sent = mutableListOf<Pair<Account, Iq>>()
    private val responses = mutableListOf<SettableFuture<Iq>>()
    private var db: SQLiteDatabase? = null

    @Before
    fun setup() {
        service = ReviewFlowsTest.TestService(ApplicationProvider.getApplicationContext())
        for (account in listOf(service.a, service.b)) {
            account.online = true
            account.xmppConnection = object : XmppConnection(account, service) {
                override fun sendIqPacket(request: Iq): SettableFuture<Iq> {
                    sent += account to request
                    return SettableFuture.create<Iq>().also { responses += it }
                }
            }
        }
    }

    @After
    fun closeDatabase() {
        db?.close()
    }

    @Test
    fun multipleAccountsRequireConfirmationEvenWithAutomaticOpenAndRestorePendingChoice() {
        val saved = SavedStateHandle()
        val first = PostViewModel(saved)
        bind(first, auto = true)
        assertEquals(PostViewModel.Phase.Confirm, first.state.value.phase)
        first.select(service.b.uuid)

        val restored = PostViewModel(saved)
        bind(restored, auto = true)
        assertEquals(service.b.uuid, restored.state.value.selected?.uuid)
        assertTrue(sent.isEmpty())
        restored.confirm(link)
        idle()
        assertEquals(service.b, sent.single().first)
        assertEquals(link.publisher, sent.single().second.to)
        assertEquals(link.id, sent.single().second.getExtension(PubSub::class.java).items.items.single().id)
        restored.cancel()
        idle()
    }

    @Test
    fun externalCancelWithOneAccountSendsNothingAndAutomaticOpenUsesThatAccount() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val awaiting = PostViewModel(SavedStateHandle())
        bind(awaiting, auto = false)
        assertEquals(PostViewModel.Phase.Confirm, awaiting.state.value.phase)
        awaiting.cancel()
        idle()
        assertTrue(sent.isEmpty())

        val automatic = PostViewModel(SavedStateHandle())
        bind(automatic, auto = true)
        idle()
        assertEquals(service.a, sent.single().first)
        automatic.cancel()
        idle()
    }

    @Test
    fun offlineChatAccountStaysSelectedAndRetryDoesNotUseAnotherAccount() {
        service.a.online = false
        val model = PostViewModel(SavedStateHandle())
        bind(model, source = service.a.uuid)
        assertEquals(PostViewModel.Phase.Offline, model.state.value.phase)
        assertEquals(service.a.uuid, model.state.value.selected?.uuid)
        assertTrue(sent.isEmpty())

        service.a.online = true
        model.retry(link)
        idle()
        assertEquals(service.a, sent.single().first)
        model.cancel()
        idle()
    }

    @Test
    fun confirmedLinkWaitsForItsFirstConnectionAndLoadsOnlyOnce() {
        service.a.online = false
        service.b.setOption(Account.OPTION_DISABLED, true)
        val model = PostViewModel(SavedStateHandle())
        bind(model, auto = true)
        idle()
        assertEquals(service.a.uuid, model.state.value.selected?.uuid)
        assertTrue(sent.isEmpty())

        service.a.online = true
        bind(model)
        bind(model)
        idle()
        assertEquals(listOf(service.a), sent.map { it.first })
        assertEquals(PostViewModel.Phase.Loading, model.state.value.phase)
        model.cancel()
        idle()
    }

    @Test
    fun reenabledReaderCanLoadAgainUsingTheSameAccount() {
        storeCopies()
        val model = PostViewModel(SavedStateHandle())
        bind(model, source = service.b.uuid)
        idle()
        assertEquals(0L, displayable(service.b))
        service.b.setOption(Account.OPTION_DISABLED, true)
        bind(model)
        idle()
        assertEquals(PostViewModel.Phase.AccountUnavailable, model.state.value.phase)
        assertTrue(responses.single().isCancelled)
        // The cancelled read confirmed nothing: the stored copy is displayable again.
        assertEquals(1L, displayable(service.b))
        assertEquals(1L, displayable(service.a))

        service.b.setOption(Account.OPTION_DISABLED, false)
        bind(model)
        idle()
        assertEquals(listOf(service.b, service.b), sent.map { it.first })
        assertEquals(PostViewModel.Phase.Loading, model.state.value.phase)
        model.cancel()
        idle()
    }

    @Test
    fun restoredConfirmedReaderDoesNotFallBackWhenDisabled() {
        val saved = SavedStateHandle()
        val before = PostViewModel(saved)
        service.b.online = false
        bind(before, source = service.b.uuid)
        assertEquals(PostViewModel.Phase.Offline, before.state.value.phase)

        service.b.setOption(Account.OPTION_DISABLED, true)
        val restored = PostViewModel(saved)
        bind(restored, auto = true)
        assertEquals(PostViewModel.Phase.AccountUnavailable, restored.state.value.phase)
        assertEquals(service.b.uuid, restored.state.value.selected?.uuid)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun missingEnabledAccountSendsNothing() {
        service.a.setOption(Account.OPTION_DISABLED, true)
        service.b.setOption(Account.OPTION_DISABLED, true)
        val model = PostViewModel(SavedStateHandle())
        bind(model, auto = true)
        assertEquals(PostViewModel.Phase.NoAccounts, model.state.value.phase)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun timeoutReleasesTheRequestAndRetryUsesTheSameReader() {
        storeCopies()
        val model = PostViewModel(SavedStateHandle())
        bind(model, source = service.a.uuid)
        idle()
        assertEquals(0L, displayable(service.a))
        shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.SECONDS)
        assertEquals(PostResult.Failure.Connection, model.state.value.result)
        assertTrue(responses.single().isCancelled)
        assertEquals(1L, displayable(service.a))
        bind(model)
        idle()
        assertEquals(listOf(service.a), sent.map { it.first })
        model.retry(link)
        idle()
        assertEquals(listOf(service.a, service.a), sent.map { it.first })
        model.cancel()
        idle()
    }

    @Test
    fun responseAfterTheChosenAccountIsDisabledDoesNotExposeContent() {
        val model = PostViewModel(SavedStateHandle())
        bind(model, source = service.a.uuid)
        idle()
        service.a.setOption(Account.OPTION_DISABLED, true)
        responses.single().set(Iq(Iq.Type.RESULT).apply {
            addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).apply {
                setNode(MICROBLOG_NODE)
                addExtension(PubSub.Item()).apply {
                    id = link.id
                    addChild("entry", "http://www.w3.org/2005/Atom")
                        .addChild("content", "http://www.w3.org/2005/Atom").setContent("Post text")
                }
            }
        })
        idle()
        assertEquals(PostViewModel.Phase.AccountUnavailable, model.state.value.phase)
        assertEquals(null, model.state.value.result)
    }

    // Finding 1: the viewer reads only after its mark is written.
    @Test
    fun aMarkThatFailsSendsNoReadAndEndsInAConnectionFailure() {
        storeCopies()
        db!!.execSQL("CREATE TRIGGER fixture_fail_update BEFORE UPDATE ON tatrak_blog_post BEGIN SELECT RAISE(ABORT, 'fixture'); END")
        val model = PostViewModel(SavedStateHandle())
        bind(model, source = service.a.uuid)
        idle()

        assertTrue(sent.isEmpty())
        assertEquals(PostViewModel.Phase.Result, model.state.value.phase)
        assertEquals(service.a.uuid, model.state.value.selected?.uuid)
        assertEquals(PostResult.Failure.Connection, model.state.value.result)
    }

    private fun bind(model: PostViewModel, source: String? = null, auto: Boolean = false) {
        model.bound(link, source, auto, service.accounts, service.blogFeedCache) { uuid ->
            service.accounts.firstOrNull { it.uuid == uuid }
        }
    }

    /** Each reader's fresh stored copy of [link], as the Contacts feed leaves it. */
    private fun storeCopies() {
        Settings.Global.putInt(service.contentResolver, Settings.Global.BOOT_COUNT, 1)
        val sqlite = SQLiteDatabase.openOrCreateDatabase(temp.newFile("reader.db"), null)
        db = sqlite
        PlatformDatabase.sqlite = sqlite
        val backend = DatabaseBackend.isolated(service.applicationContext, "unused", ByteArray(0))
        backend.onCreate(Shadow.newInstanceOf(EncryptedDatabase::class.java))
        val now = System.currentTimeMillis()
        for (account in service.accounts) {
            sqlite.execSQL("INSERT INTO accounts (uuid, username, server) VALUES (?, ?, 'example.com')", arrayOf(account.uuid, account.jid.local))
            sqlite.execSQL(
                "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at, validated_elapsed, validated_boot)" +
                    " VALUES (?, ?, ?, 'Saved', ?, ?, ?, 1)",
                arrayOf<Any>(account.uuid, link.publisher.toString(), link.id, now, now, SystemClock.elapsedRealtime()),
            )
        }
        service.databaseBackend = backend
        service.blogFeedCache.executor = MoreExecutors.directExecutor()
    }

    private fun displayable(account: Account): Long = DatabaseUtils.longForQuery(
        db, "SELECT COUNT(*) FROM tatrak_blog_post WHERE account_uuid = ? AND validated_boot = 1", arrayOf(account.uuid),
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The feed's stored copy is on screen while the server is asked, and its denial takes the copy away. */
    @Test
    fun theStoredCopyShowsUntilTheAnswer() {
        storeCopies()
        val model = PostViewModel(SavedStateHandle())
        bind(model, source = service.a.uuid)
        idle()
        assertEquals(PostViewModel.Phase.Loading, model.state.value.phase)
        assertEquals("Saved", model.state.value.copy?.title)
        assertEquals(null, model.state.value.result)

        // no items: the post is gone
        responses.single().set(Iq(Iq.Type.RESULT).apply {
            addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).setNode(MICROBLOG_NODE)
        })
        idle()
        assertEquals(PostResult.Failure.Unavailable, model.state.value.result)
        assertEquals(null, model.state.value.copy)
        assertEquals(0L, displayable(service.a))
    }

    /** After the author's own edit the stored copy is the old text: only the answer is shown. */
    @Test
    fun aReloadAfterAnEditDoesNotShowTheOldCopy() {
        storeCopies()
        val model = PostViewModel(SavedStateHandle())
        bind(model, source = service.a.uuid)
        idle()
        model.reload(link)
        idle()
        assertEquals(PostViewModel.Phase.Loading, model.state.value.phase)
        assertEquals(null, model.state.value.copy)
        model.cancel()
        idle()
    }

    /** The same reader opened the post a second time and was denied it there: the first screen drops its copy too. */
    @Test
    fun aDenialOnAnotherScreenTakesTheCopyAway() {
        storeCopies()
        val first = PostViewModel(SavedStateHandle())
        bind(first, source = service.a.uuid)
        val other = PostViewModel(SavedStateHandle())
        bind(other, source = service.b.uuid)
        idle()
        assertEquals("Saved", first.copy(link, first.state.value)?.title)
        val second = PostViewModel(SavedStateHandle())
        bind(second, source = service.a.uuid)
        idle()
        responses.last().set(Iq(Iq.Type.RESULT).apply {
            addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).setNode(MICROBLOG_NODE)
        })
        idle()
        assertEquals(PostViewModel.Phase.Loading, first.state.value.phase)
        assertEquals(null, first.copy(link, first.state.value))
        assertEquals("Saved", other.copy(link, other.state.value)?.title)
        listOf(first, other).forEach { it.cancel() }
        idle()
    }
}
