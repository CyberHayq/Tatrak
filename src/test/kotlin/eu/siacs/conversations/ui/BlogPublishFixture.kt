package eu.siacs.conversations.ui

import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.microblog.BlogReadMode
import am.cyberhayq.chat.ui.microblog.ComposeActivity
import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.Manifest
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.os.Looper
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.ui.BlogServer.Kind
import eu.siacs.conversations.xml.Element
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Alice's and Bob's own blogs on a [BlogServer] each, with the screens of slice 3a. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    qualifiers = "w411dp-h891dp-xxhdpi",
    shadows = [
        ReviewFlowsTest.NoAxolotlStore::class,
        ReviewFlowsTest.NoPushRenewal::class,
        ReviewFlowsTest.SearchTaskShadow::class,
        BlogFeedFlowsTest.FailingOpenDatabase::class,
        PlatformDatabase::class,
    ],
)
internal abstract class BlogPublishFixture {
    @get:Rule val compose = createEmptyComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })
    @get:Rule val temp = TemporaryFolder()

    protected lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    protected val h = BlogFeedHarness(temp)
    protected val service get() = h.service
    protected val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    protected val db get() = checkNotNull(h.readerDatabase)
    protected lateinit var server: BlogServer
    protected lateinit var bobServer: BlogServer
    private val screens = ArrayList<ActivityController<out XmppActivity>>()

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        FloatingBars.set(app, true)
        AccountFilter.select(app, null)
        DockItems.set(app, listOf(MainTab.CHATS, MainTab.BLOGS, MainTab.PROFILE))
        // Only a tap reads a post.
        preferences().edit().putString(BlogReadMode.KEY, BlogReadMode.POST.key).commit()
        h.onIdle = { compose.runOnIdle(it) }
        h.start(app)
        server = BlogServer(service.a.jid.asBareJid())
        bobServer = BlogServer(service.b.jid.asBareJid())
        server.connect(service.a, service)
        bobServer.connect(service.b, service)
        host()
        h.connectReaderDatabase()
    }

    @After
    fun stop() {
        try {
            screens.toList().forEach(::close)
            shadowOf(Looper.getMainLooper()).idle()
            if (::controller.isInitialized) controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            BlogFeedFlowsTest.FailingOpenDatabase.failReads = false
            BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
            ReviewFlowsTest.Host.service = null
            h.stop()
        }
    }

    private fun host() {
        ReviewFlowsTest.Host.service = service
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
    }

    /** A new process on the same storage, its accounts back online. */
    protected fun restart() {
        settle()
        for (screen in screens.toList()) {
            screens -= screen
            screen.get().xmppConnectionServiceBound = false
            screen.pause().stop().destroy()
        }
        val restarted = h.restartOfflineReaderService(db)
        controller.close()
        h.service = restarted
        for ((account, own) in listOf(restarted.a to server, restarted.b to bobServer)) {
            h.recordPageRequests(account, restarted)
            own.connect(account, restarted)
            account.online = true
        }
        host()
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(controller.get(), "onBackendConnected") }
        online()
    }

    /** Alice's stream is up again. */
    protected fun online() {
        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        settle()
    }

    /** [saved] is the state a screen left at a process death, see [kill]. */
    protected fun <T : XmppActivity> launch(type: Class<T>, intent: Intent, saved: Bundle? = null): ActivityController<T> {
        // Android destroys a screen that finished itself; Robolectric leaves its window in the tree.
        screens.filter { it.get().isFinishing }.forEach(::close)
        // The activities resolve their account through the real service lookup.
        ReflectionHelpers.setField(service, "accounts", ArrayList(service.accounts))
        val screen = Robolectric.buildActivity(type, intent).create(saved)
        screen.get().xmppConnectionService = service
        screen.get().xmppConnectionServiceBound = true
        screen.start().postCreate(saved).resume().visible()
        screens += screen
        return screen
    }

    /** What a process death leaves of [screen]: its saved state; the screen goes away without finishing. */
    protected fun kill(screen: ActivityController<out XmppActivity>): Bundle {
        screens -= screen
        val saved = Bundle()
        screen.pause().saveInstanceState(saved).stop()
        screen.get().xmppConnectionServiceBound = false
        screen.destroy()
        compose.waitForIdle()
        return saved
    }

    protected fun close(screen: ActivityController<out XmppActivity>) {
        screens -= screen
        screen.get().xmppConnectionServiceBound = false
        screen.get().finish()
        screen.pause().stop().destroy()
        compose.waitForIdle()
    }

    protected fun composer(account: Account = service.a, item: String? = null): ActivityController<ComposeActivity> =
        launch(ComposeActivity::class.java, ComposeActivity.intent(app, account.uuid, item))

    /** Opens the composer and waits for its editor. */
    protected fun openComposer(account: Account = service.a, item: String? = null): ActivityController<ComposeActivity> =
        composer(account, item).also {
            assertTrue("the composer has no Text field", eventually { nodes(field(TEXT)).isNotEmpty() })
            settle()
        }

    protected fun openViewer(item: String, author: Account = service.a): ActivityController<PostActivity> =
        launch(PostActivity::class.java, PostActivity.intent(app, PostLink.Item(author.jid.asBareJid(), item), service.a.uuid))

    protected fun openBlogs(tab: String) {
        val chats = controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        compose.runOnIdle { chats.openBlogs() }
        tap(tab)
    }

    protected fun selectAccount(account: Account?) {
        val chats = controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(chats, "selectAccount", ClassParameter.from(String::class.java, account?.uuid)) }
        settle()
    }

    protected fun field(label: String) = hasSetTextAction() and hasText(label)

    protected fun button(label: String) = (hasText(label) or hasContentDescription(label)) and hasClickAction()

    protected fun nodes(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes()

    protected fun shown(text: String) = nodes(hasText(text)).isNotEmpty()

    protected fun assertShown(text: String) = assertTrue("not shown: $text", eventually { shown(text) })

    protected fun assertDialog(text: String) =
        assertTrue("no dialog says: $text", eventually { nodes(hasText(text) and hasAnyAncestor(isDialog())).isNotEmpty() })

    protected fun tap(label: String) = tap(label, button(label))

    /** Taps [label] in the open dialog. */
    protected fun confirm(label: String) = tap(label, button(label) and hasAnyAncestor(isDialog()))

    private fun tap(label: String, button: SemanticsMatcher) {
        assertTrue("no $label button", eventually { nodes(button and isEnabled()).isNotEmpty() })
        compose.onAllNodes(button and isEnabled()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    /** True when [label] is offered and can be tapped. */
    protected fun offers(label: String) = nodes(button(label) and isEnabled()).isNotEmpty()

    protected fun assertOffers(label: String) = assertTrue("$label is not offered", eventually { offers(label) })

    protected fun write(text: String, title: String? = null) {
        title?.let { compose.onNode(field(TITLE)).performTextReplacement(it) }
        compose.onNode(field(TEXT)).performTextReplacement(text)
        compose.waitForIdle()
    }

    /** What the composer's [label] field holds, null without that field. */
    protected fun written(label: String = TEXT): String? =
        nodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText) and hasText(label))
            .firstOrNull()?.config?.getOrNull(SemanticsProperties.EditableText)?.text

    protected fun assertWritten(text: String, label: String = TEXT) {
        eventually { written(label) == text }
        assertEquals("the $label field", text, written(label))
    }

    /** A picture of the window opened last, for a reader to look at. */
    protected fun picture(name: String) =
        compose.onAllNodes(isRoot()).onLast().captureRoboImage("build/outputs/roborazzi/$name.png")

    protected fun publish() = tap(PUBLISH)

    /** The system's Back. */
    protected fun back(screen: ActivityController<out XmppActivity>) {
        compose.runOnIdle { screen.get().onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    /** Whether the composer takes text. */
    protected fun writable() = nodes(field(TEXT) and isEnabled()).isNotEmpty()

    protected fun assertSent(count: Int, vararg kinds: Kind) {
        eventually { server.sent(*kinds).size >= count }
        settle()
        assertEquals("the ${kinds.joinToString()} requests", count, server.sent(*kinds).size)
    }

    protected fun assertUnresolved() {
        assertShown(UNRESOLVED)
        assertTrue("Publish is enabled while the operation is unresolved", !offers(PUBLISH))
    }

    /** Runs the app's timers for [ms], which a paused looper and the test clock keep apart. */
    protected fun pass(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
        settle()
    }

    /** Storage under load: its work queues up here until [catchUp]. */
    protected fun busyStorage(): ArrayDeque<Runnable> =
        ArrayDeque<Runnable>().also { work -> service.blogFeedCache.executor = Executor { work += it } }

    protected fun catchUp(work: ArrayDeque<Runnable>) {
        service.blogFeedCache.executor = Executor { it.run() }
        while (work.isNotEmpty()) work.removeFirst().run()
        settle()
    }

    /** A tap on [label] as the screen shows it, handled right after [change] and before the next frame. */
    protected fun tapBeforeTheNextFrame(label: String, change: () -> Unit) {
        assertOffers(label)
        val click = nodes(button(label) and isEnabled()).first().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread {
            change()
            click()
        }
        settle()
    }

    protected fun preferences() = PreferenceManager.getDefaultSharedPreferences(app)

    protected fun acceptedLimit(account: Account = service.a) = preferences().all["tatrak_blog_limit_ok_${account.uuid}"]?.toString()

    /** The stored draft of the new post, or of the edited [item], by column name; null without one. */
    protected fun draft(item: String? = null, account: Account = service.a): Map<String, String?>? =
        if (item == null) rows("SELECT * FROM tatrak_blog_draft WHERE account_uuid = ? AND slot = 'new'", account.uuid).singleOrNull()
        else rows("SELECT * FROM tatrak_blog_draft WHERE account_uuid = ? AND slot != 'new' AND item_id = ?", account.uuid, item).singleOrNull()

    protected fun drafts(): List<Map<String, String?>> = rows("SELECT * FROM tatrak_blog_draft ORDER BY slot")

    private fun rows(sql: String, vararg args: String): List<Map<String, String?>> {
        assertDraftTable(db)
        return db.rawQuery(sql, args).use { c ->
            buildList { while (c.moveToNext()) add(c.columnNames.indices.associate { c.getColumnName(it) to c.getString(it) }) }
        }
    }

    protected fun assertNoDraft(item: String? = null) {
        eventually { draft(item) == null }
        assertEquals("the draft of ${item ?: "the new post"}", null, draft(item))
    }

    /** The entry of the [n]th publish IQ. */
    protected fun publishedEntry(n: Int = 0): Element = publishedItem(n).children.single()

    protected fun publishedItem(n: Int = 0): Element =
        server.sent(Kind.PUBLISH)[n].iq.findChild("pubsub")!!.findChild("publish")!!.findChild("item")!!

    protected fun settle() {
        val end = System.nanoTime() + 300 * 1_000_000L
        while (System.nanoTime() < end) {
            compose.waitForIdle()
            Thread.sleep(10)
        }
    }

    /** Idles the UI until [done] or three seconds; false when it timed out, so a missing result fails as an assertion. */
    protected fun eventually(done: () -> Boolean): Boolean {
        val end = System.nanoTime() + 3_000 * 1_000_000L
        while (true) {
            compose.waitForIdle()
            if (done()) return true
            if (System.nanoTime() > end) return false
            Thread.sleep(10)
        }
    }

    companion object {
        const val TITLE = "Title"
        const val TEXT = "Text"
        const val PUBLISH = "Publish"
        const val ANYWAY = "Publish anyway"
        const val COMPOSE = "Write a post"
        const val OPTIONS = "Post options"
        const val UNRESOLVED = "The server has not confirmed this yet."
        const val CHECK = "Check again"
        const val AGAIN = "Send again"
        const val CHANGED = "The post was changed elsewhere"
        const val DELETED = "The post was deleted elsewhere"
        const val NEWER = "Edit the newer version"
        const val LATER = "Publishing to this audience comes in a later version"
        const val FOR_CONTACTS = "Who can read: People who see my status"
        const val FOR_ALL = "Who can read: Everyone"
        const val UNKNOWN_LIMIT = "The server did not say how many posts it keeps; it may delete the oldest"
        const val CONFIG_FAILED = "The blog settings could not be read. Nothing was published; the draft is kept."
        const val REFUSED = "The server refused this. The draft is kept."
        const val NOT_SAVED = "The draft could not be saved."
        const val CONFIG_CHANGED = "The blog settings have changed. Check them and publish again."

        fun limit(n: Int) = "The server keeps only the $n newest posts; publishing more deletes the oldest"
    }
}

internal fun assertDraftTable(db: SQLiteDatabase) = assertEquals(
    "the tatrak_blog_draft table", 1L,
    android.database.DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'tatrak_blog_draft'", null),
)

/** A raw text entry; [more] goes after the author, [content] replaces the whole content element. */
internal fun atomEntry(
    id: String,
    title: String? = "Title of $id",
    text: String = "Text of $id",
    published: String? = "2026-12-20T10:00:00Z",
    updated: String? = published,
    content: String = "<content type='text'>$text</content>",
    more: String = "",
) = "<entry xmlns='http://www.w3.org/2005/Atom'><id>tag:example.com,2026-12-20:$id</id>" +
    title?.let { "<title>$it</title>" }.orEmpty() + content +
    published?.let { "<published>$it</published>" }.orEmpty() + updated?.let { "<updated>$it</updated>" }.orEmpty() +
    "<author><name>Alice</name><uri>xmpp:alice@example.com</uri></author>$more</entry>"
