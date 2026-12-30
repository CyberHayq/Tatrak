package am.cyberhayq.chat.lock

import am.cyberhayq.chat.storage.DatabaseStorage
import am.cyberhayq.chat.storage.DatabaseStorageActivity
import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.HeadsetMic
import am.cyberhayq.chat.storage.media.VoiceStream
import am.cyberhayq.chat.ui.chat.ChatViewModel
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.Manifest
import android.content.ContextWrapper
import androidx.activity.result.ActivityResultLauncher
import com.google.common.util.concurrent.SettableFuture
import java.util.concurrent.CountDownLatch
import eu.siacs.conversations.utils.BackupFile
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.robolectric.shadows.ShadowToast
import android.app.Activity
import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.preference.PreferenceManager
import androidx.core.os.BundleCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.model.WorkSpec
import androidx.work.impl.model.WorkSpecDao
import com.google.android.material.R as MaterialR
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import de.gultsch.common.MiniUri
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.BuildConfig
import eu.siacs.conversations.crypto.PgpEngine
import eu.siacs.conversations.entities.PresenceTemplate
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.ChatFragment
import eu.siacs.conversations.ui.ConversationActivity
import eu.siacs.conversations.ui.ConversationFragment
import eu.siacs.conversations.ui.ConversationsActivity
import eu.siacs.conversations.ui.EditAccountActivity
import eu.siacs.conversations.ui.EnterJidDialog
import eu.siacs.conversations.ui.ImportBackupActivity
import eu.siacs.conversations.ui.MemorizingActivity
import eu.siacs.conversations.ui.OAuthRedirectActivity
import eu.siacs.conversations.ui.OnboardingActivity
import eu.siacs.conversations.ui.RecordingActivity
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.RtpSessionActivity
import eu.siacs.conversations.ui.ScanQrCodeActivity
import eu.siacs.conversations.ui.SetupModeActivity
import eu.siacs.conversations.ui.ShareWithActivity
import eu.siacs.conversations.ui.StartConversationActivity
import eu.siacs.conversations.ui.UnifiedPushDistributor
import eu.siacs.conversations.ui.YuriLauncherActivity
import eu.siacs.conversations.ui.activity.SettingsActivity
import eu.siacs.conversations.ui.XmppActivity
import eu.siacs.conversations.ui.adapter.MediaPreviewAdapter
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.ui.util.PendingItem
import eu.siacs.conversations.ui.util.SettingsUtils
import eu.siacs.conversations.utils.BackupFileHeader
import eu.siacs.conversations.worker.ImportBackupWorker
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import eu.siacs.conversations.xmpp.manager.OAuthManager
import eu.siacs.conversations.utils.SignupUtils
import im.conversations.android.xmpp.model.stanza.Presence
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.openintents.openpgp.IOpenPgpService2
import org.openintents.openpgp.util.OpenPgpServiceConnection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowActivity
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** The lock over Tatrak's real screens: what is seen, what opens, what connects and what goes out. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "w411dp-h891dp",
    shadows = [
        LockScreensTest.SavedAccounts::class, LockScreensTest.RecentsShadow::class, ReviewFlowsTest.NoAxolotlStore::class,
        ReviewFlowsTest.NoPushRenewal::class, ReviewFlowsTest.SearchTaskShadow::class, ReviewFlowsTest.UploadSizeChecks::class,
        LockScreensTest.Redirects::class, LockScreensTest.Recordings::class,
    ],
)
class LockScreensTest {

    /** The accounts a link is checked against, without SQLCipher (it does not run on the JVM). */
    @Implements(value = DatabaseBackend::class, isInAndroidSdk = false)
    class SavedAccounts {
        @Implementation
        fun getAccountWithOptions() = setOf(DatabaseBackend.AccountWithOptions(Jid.of(ACCOUNT), 0))

        companion object {
            @JvmStatic @Implementation
            fun getInstance(context: Context): DatabaseBackend = DatabaseBackend.isolated(context, "unused", ByteArray(0))
        }
    }

    /** The login redirects given to a connection, which would exchange them over the network. */
    @Implements(value = XmppConnection::class, isInAndroidSdk = false)
    class Redirects {
        @RealObject lateinit var connection: XmppConnection

        @Implementation
        fun processOauthRedirect(uri: MiniUri.Application) { taken += connection to uri.asUri() }

        companion object { val taken = ArrayList<Pair<XmppConnection, Uri>>() }
    }

    /** The recorder starts; none of them gets a microphone. */
    @Implements(value = VoiceStream::class, isInAndroidSdk = false)
    class Recordings {
        companion object {
            var started = 0

            @JvmStatic @Implementation
            fun start(context: Context, headset: HeadsetMic.Route?): VoiceStream.Session? { started++; return null }
        }
    }

    /** The details of a verified backup, which a real one keeps in its own database. */
    @Implements(value = ImportBackupWorker::class, isInAndroidSdk = false)
    class Previews {
        companion object {
            @JvmStatic @Implementation
            fun previewDetails(context: Context, id: String) = "preview $id"
        }
    }

    /** Android keeps no getter for this. */
    @Implements(Activity::class)
    class RecentsShadow : ShadowActivity() {
        var preview = true

        @Implementation(minSdk = 33)
        fun setRecentsScreenshotEnabled(enabled: Boolean) { preview = enabled }
    }

    /** The real chat screen with the real connection; a test may only hold the service's answer back. */
    class Host : ConversationsActivity() {
        companion object {
            var holdAnswer = false
            var held: ServiceConnection? = null
        }

        override fun isOptimizingBattery() = false

        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
            if (holdAnswer) held = conn
            return holdAnswer || super.bindService(service, conn, flags)
        }

        override fun unbindService(conn: ServiceConnection) {
            if (conn === held) held = null else super.unbindService(conn)
        }
    }

    class Service(context: Context) : ReviewFlowsTest.TestService(context) {
        val readMarkers = ArrayList<String>()

        init {
            a.setOption(Account.OPTION_HTTP_UPLOAD_AVAILABLE, true) // a file leaves without a contact that is online
            // what the service's own onCreate would set
            ReflectionHelpers.setField(XmppConnectionService::class.java, this, "accounts", CopyOnWriteArrayList(accounts))
            ReflectionHelpers.setField(XmppConnectionService::class.java, this, "mBitmapCache", LruCache<String, Bitmap>(1))
        }

        override fun sendReadMarker(conversation: Conversation, upToUuid: String?) { readMarkers += conversation.uuid }

        var signature: ListenableFuture<String> = Futures.immediateFuture("signed")
        val statuses = ArrayList<Pair<String, String?>>()

        var openKeychain = true

        override fun getPgpEngine() = if (!openKeychain) null else object : PgpEngine(null, this) {
            override fun generateSignature(intent: Intent?, account: Account, status: String): ListenableFuture<String> =
                signature
        }

        val templates = ArrayList<Pair<Account, PresenceTemplate>>()

        override fun getPresenceTemplates(account: Account) = emptyList<PresenceTemplate>()

        override fun changeStatus(account: Account, template: PresenceTemplate, signature: String?) {
            statuses += template.statusMessage to signature
            templates += account to template
        }
    }

    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val temporary = TemporaryFolder()

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private lateinit var service: Service
    private val controllers = ArrayList<ActivityController<out Activity>>()

    @Before fun start() {
        JvmDurable.install()
        storage(DatabaseStorage.State.READY)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        FloatingBars.set(app, true)
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(AppSettings.SEND_CHAT_STATES, false).apply()
        SettingsUtils.applyThemeSettings(app) // as Conversations.onCreate does: else the first screen is created twice
        Robolectric.setupContentProvider(ReviewFlowsTest.NamedShare::class.java, "test.share")
        service = Service(app)
        logins(service.a)["state"] = OAuthManager.PendingAuthorization(
            "https://example.com/".toHttpUrl(), "state", "", "https://example.com/".toHttpUrl(), "", null, "", "")
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, XmppConnectionService::class.java), service.XmppConnectionBinder())
    }

    /** The lock, the storage and WorkManager are static: the next test class must find them as before. */
    @After fun stop() {
        try {
            idle()
            controllers.forEach { runCatching { it.close() } }
            idle()
        } finally {
            lockFile.delete()
            runCatching { PlannedAppLock.start(app) }
            storage(DatabaseStorage.State.STARTING)
            ReflectionHelpers.getField<MutableMap<*, *>>(DatabaseStorage, "gatedActivities").clear()
            WorkManagerImpl.setDelegate(null)
            JvmDurable.uninstall()
            Host.holdAnswer = false
            Host.held = null
            Redirects.taken.clear()
            Recordings.started = 0
        }
    }

    // --- helpers

    /** The logins through the browser that [account] waits for. */
    private fun logins(account: Account) = ReflectionHelpers.getField<MutableMap<String, OAuthManager.PendingAuthorization>>(
        account.xmppConnection.getManager(OAuthManager::class.java), "pendingAuthorizations")

    private val lockFile get() = File(app.noBackupFilesDir, "tatrak-app-lock")

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** For work on another thread; real time, because the clock of the test stands still. */
    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000
        idle()
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("not in 15 s: $what")
            Thread.sleep(10)
            idle()
        }
    }

    private fun storage(state: DatabaseStorage.State) =
        ReflectionHelpers.setStaticField(DatabaseStorage::class.java, "state", state)

    /** The end of the real start, with everything it does on the main thread. */
    private fun storageOpens() {
        ReflectionHelpers.callInstanceMethod<Unit>(DatabaseStorage, "ready", ClassParameter.from(Context::class.java, app))
        idle()
    }

    private fun storageFails() {
        val task: () -> Unit = { throw java.io.IOException("the test's broken storage") }
        ReflectionHelpers.callInstanceMethod<Unit>(DatabaseStorage, "execute",
            ClassParameter.from(Context::class.java, app), ClassParameter.from(Function0::class.java, task))
        // the storage thread tells the screens after it has set the state
        ReflectionHelpers.getField<ExecutorService>(DatabaseStorage, "executor").submit {}.get(15, TimeUnit.SECONDS)
        waitFor("the storage needs recovery") { DatabaseStorage.state() == DatabaseStorage.State.RECOVERY_REQUIRED }
        idle()
    }

    private fun newProcess() = PlannedAppLock.start(app)

    /** A PIN in the file, with other values in the named fields, and a new process that reads it. */
    private fun pin(vararg fields: Pair<String, Any>, kind: String = "digits6", code: String = CODE) {
        assertTrue(PlannedLockFile(PlannedLockFile.folder(app), { SystemClock.elapsedRealtime() }, { 1 }).setCode(kind, code))
        val json = JSONObject(lockFile.readText().substringAfter("\n"))
        fields.forEach { (name, value) -> json.put(name, value) }
        lockFile.writeText(MessageDigest.getInstance("SHA-256").digest(json.toString().toByteArray())
            .joinToString("") { "%02x".format(it) } + "\n" + json)
        newProcess()
    }

    /** As [pin], already opened with the code; with "at once" that lasts only while a screen is open. */
    private fun openPin(vararg fields: Pair<String, Any>) {
        pin(*fields)
        assertEquals("RIGHT", PlannedAppLock.tryCode(CODE))
    }

    private fun later(seconds: Int) = ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds.toLong()))

    private fun <T : Activity> build(cls: Class<T>, intent: Intent? = null): ActivityController<T> =
        Robolectric.buildActivity(cls, intent).also { controllers += it }

    private fun <T : Activity> open(cls: Class<T>, intent: Intent? = null): ActivityController<T> =
        build(cls, intent).also { it.setup(); idle() }

    /** What was started since the last call, oldest first. */
    private fun launched(from: Activity): List<ShadowActivity.IntentForResult> {
        idle()
        return generateSequence { shadowOf(from).nextStartedActivityForResult }.toList()
    }

    private fun List<ShadowActivity.IntentForResult>.locks() = filter { it.intent.component?.className == LOCK }

    /** Whether the user would see the screen's own content: a mark laid over all of it shows in the drawn window. */
    private fun shows(activity: Activity): Boolean {
        val mark = View(activity).apply { setBackgroundColor(Color.MAGENTA) }
        activity.addContentView(mark, ViewGroup.LayoutParams(400, 800))
        val decor = activity.window.decorView
        decor.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        decor.layout(0, 0, 400, 800)
        val bitmap = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))
        (mark.parent as ViewGroup).removeView(mark)
        return (50 until 800 step 50).any { y -> bitmap.getPixel(200, y) == Color.MAGENTA }
    }

    private fun assertLocked(activity: Activity) {
        assertFalse("admitted", PlannedAppLock.admits(activity))
        assertFalse("its content is seen", shows(activity))
        assertFalse("closed instead of kept", activity.isFinishing)
    }

    private fun assertOpen(activity: Activity) {
        assertTrue("not admitted", PlannedAppLock.admits(activity))
        assertTrue("its content is not seen", shows(activity))
    }

    /** [below] came to the front and exactly one lock opened over it; the lock takes its place as Android does it. */
    private fun lockOver(below: ActivityController<out Activity>): ActivityController<out Activity> {
        val locks = launched(below.get()).locks()
        assertEquals("locks opened", 1, locks.size)
        assertLocked(below.get())
        below.pause()
        val lock = open(PlannedAppLock.lockActivity, locks.single().intent)
        below.stop()
        idle()
        return lock
    }

    /** The right code: the lock closes and [below], stopped under it, starts again. */
    private fun unlock(lock: ActivityController<out Activity>, below: ActivityController<out Activity>) {
        assertEquals("RIGHT", PlannedAppLock.tryCode(CODE))
        waitFor("the lock closes") { lock.get().isFinishing }
        lock.pause()
        below.restart().resume()
        lock.stop().destroy()
        idle()
        assertOpen(below.get())
        assertEquals("locks opened", 0, launched(below.get()).locks().size)
    }

    private fun leave(screen: ActivityController<out Activity>) {
        screen.pause().stop()
        idle()
    }

    private fun back(screen: ActivityController<out Activity>) {
        screen.restart().resume()
        idle()
    }

    /** Saves the screen, ends it with its process and restores it in the next one, up to before its resume. */
    private fun <T : Activity> killed(screen: ActivityController<T>, cls: Class<T>, intent: Intent? = null): ActivityController<T> {
        val state = Bundle()
        screen.saveInstanceState(state).destroy()
        controllers -= screen
        idle()
        newProcess()
        return build(cls, intent).also { it.create(state).start().restoreInstanceState(state).postCreate(state) }
    }

    private fun chat(name: String): Conversation = service.chat(service.a, Jid.of("$name@example.com")).also { received(it) }

    private fun received(chat: Conversation) {
        chat.add(Message(chat, "hello", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply { markUnread() })
    }

    private fun view(chat: Conversation) = Intent(app, Host::class.java)
        .setAction(ConversationsActivity.ACTION_VIEW_CONVERSATION).putExtra(ConversationsActivity.EXTRA_CONVERSATION, chat.uuid)

    private val ActivityController<Host>.fragment get() = get().supportFragmentManager.findFragmentById(R.id.main_fragment)

    private val ActivityController<Host>.shownChat get() = when (val fragment = fragment) {
        is ChatFragment -> fragment.getConversation()
        is ConversationFragment -> fragment.conversation
        else -> null
    }

    /** [chat] open in the new or the classic screen, with everything it draws and reports done. */
    private fun openChat(chat: Conversation, classic: Boolean): ActivityController<Host> {
        val screen = open(Host::class.java, view(chat))
        if (!PlannedAppLock.admits(screen.get())) unlock(lockOver(screen), screen)
        if (classic) screen.get().openClassicConversation(chat)
        settle()
        assertSame(if (classic) ConversationFragment::class.java else ChatFragment::class.java, screen.fragment?.javaClass)
        assertSame(chat, screen.shownChat)
        return screen
    }

    /** Some frames: the messages are laid out and the chat slides in. */
    private fun settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        compose.waitForIdle()
        idle()
    }

    /** The screens connected to the service. */
    private val bound get() = shadowOf(app).boundServiceConnections.count { it.javaClass.name.startsWith("${XmppActivity::class.java.name}$") }

    /** The read marker leaves once the messages are laid out, some frames later. */
    private fun assertRead(chat: Conversation) {
        waitFor("a read marker") { settle(); service.readMarkers.isNotEmpty() }
        assertEquals("read markers", listOf(chat.uuid), service.readMarkers.distinct())
    }

    /** Long enough for a read marker that must not leave. */
    private fun assertNotRead() {
        repeat(30) { Thread.sleep(10); settle() }
        assertEquals("read markers", emptyList<String>(), service.readMarkers)
    }

    private fun answer(screen: Activity, request: Int, result: Int, data: Intent?) =
        ReflectionHelpers.callInstanceMethod<Unit>(Activity::class.java, screen, "dispatchActivityResult",
            ClassParameter.from(String::class.java, null), ClassParameter.from(Int::class.java, request),
            ClassParameter.from(Int::class.java, result), ClassParameter.from(Intent::class.java, data),
            ClassParameter.from(String::class.java, "the test"))

    private fun string(name: String): String {
        val id = app.resources.getIdentifier(name, "string", app.packageName)
        if (id == 0) throw AssertionError("not implemented: R.string.$name")
        return app.getString(id)
    }

    // --- one gate for every screen

    @Test fun everyScreenOfTheManifestLocksExceptTheListedOnes() {
        val all = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DISABLED_COMPONENTS).activities!!.map { it.name }
        fun admitted() = all.filter { name ->
            PlannedAppLock.admits(Robolectric.buildActivity(Class.forName(name).asSubclass(Activity::class.java)).get())
        }.toSet()
        val always = setOf(LOCK, DatabaseStorageActivity::class.java.name, RtpSessionActivity::class.java.name,
            YuriLauncherActivity::class.java.name, OAuthRedirectActivity::class.java.name,
            UnifiedPushDistributor::class.java.name)
        pin()
        assertEquals(always, admitted())
        storage(DatabaseStorage.State.RECOVERY_REQUIRED)
        assertEquals(always + ImportBackupActivity::class.java.name, admitted())
        storage(DatabaseStorage.State.READY)
        assertEquals("RIGHT", PlannedAppLock.tryCode(CODE))
        assertEquals(all.toSet(), admitted())
    }

    @Test fun theChatListLocks() = locks(Host::class.java)

    @Test fun theSettingsLock() = locks(SettingsActivity::class.java)

    @Test fun aPlainActivityLocks() = locks(SetupModeActivity::class.java)

    private fun locks(cls: Class<out Activity>) {
        pin()
        val screen = build(cls)
        screen.create().visible()
        assertFalse("seen after create", shows(screen.get()))
        screen.start().postCreate(null)
        assertFalse("seen after start", shows(screen.get()))
        assertEquals("before the resume, when a picker's result may still come", 0, launched(screen.get()).locks().size)
        screen.resume()
        unlock(lockOver(screen), screen)
    }

    @Test fun withoutAPinNothingChanges() {
        newProcess()
        val chat = chat("friend")
        val screen = openChat(chat, classic = false)
        val dialog = dialog(screen.get())
        assertEquals(1, bound)
        assertRead(chat)
        leave(screen)
        assertTrue(shows(screen.get()))
        assertTrue(dialog.seen)
        later(3600)
        back(screen)
        assertOpen(screen.get())
        assertTrue(dialog.seen)
        assertEquals(0, launched(screen.get()).locks().size)
        assertFalse(screen.get().secure)
        assertTrue(screen.get().preview)
    }

    // --- the storage opens first

    @Test fun nothingLocksBeforeTheStorageIsOpen() {
        pin()
        storage(DatabaseStorage.State.STARTING)
        val screen = open(Host::class.java)
        assertEquals(listOf(DatabaseStorageActivity::class.java.name), launched(screen.get()).map { it.intent.component?.className })
        assertFalse(shows(screen.get()))
        assertEquals(0, bound)
        storageOpens()
        unlock(lockOver(screen), screen)
    }

    @Test fun aRestoreWaitsForTheStorageAndLocksWhenItIsOpen() {
        pin()
        val screen = restoreWhileStarting()
        storageOpens()
        val lock = lockOver(screen)
        assertNull(ShadowDialog.getLatestDialog())
        unlock(lock, screen)
        waitFor("the file's password question") { ShadowDialog.getLatestDialog()?.seen == true }
    }

    @Test fun aRestoreIsFreeUntilItIsLeftWhenTheStorageNeedsRecovery() {
        pin()
        val screen = restoreWhileStarting()
        storageFails()
        waitFor("the file's password question") { ShadowDialog.getLatestDialog()?.seen == true }
        assertOpen(screen.get())
        // the restore repaired the storage: its screen stays until the user leaves it
        val same = screen.get()
        storageOpens()
        assertSame(same, screen.get())
        assertOpen(screen.get())
        assertEquals(0, launched(screen.get()).locks().size)
        leave(screen)
        later(61)
        back(screen)
        lockOver(screen)
    }

    /** The tour opened from the settings, brought back by Android after the process ended. */
    @Test fun theTourOfTheSettingsOpensTheStorageRecovery() {
        pin()
        storage(DatabaseStorage.State.RECOVERY_REQUIRED)
        val screen = open(OnboardingActivity::class.java)
        assertLocked(screen.get())
        assertEquals(listOf(DatabaseStorageActivity::class.java.name), launched(screen.get()).map { it.intent.component?.className })
    }

    @Test fun anOpenPasswordQuestionOfARestoreComesBackAfterUnlocking() = passwordQuestion(Then.SAME)

    @Test fun anOpenPasswordQuestionOfARestoreComesBackAfterARecreation() = passwordQuestion(Then.RECREATED)

    @Test fun anOpenPasswordQuestionOfARestoreComesBackInANewProcess() = passwordQuestion(Then.KILLED)

    private fun passwordQuestion(then: Then) {
        openPin()
        val first = open(ImportBackupActivity::class.java, backup())
        waitFor("the file's password question") { passwordQuestions().isNotEmpty() }
        leave(first)
        later(61)
        back(first)
        assertEquals("seen under the lock", 0, passwordQuestions().size)
        lockedThrough(first, ImportBackupActivity::class.java, then) {
            repeat(30) { Thread.sleep(10); idle() } // the file is read on another thread
            assertEquals("seen under the lock", 0, passwordQuestions().size)
        }
        waitFor("the file's password question") { passwordQuestions().isNotEmpty() }
        repeat(30) { Thread.sleep(10); idle() }
        val question = passwordQuestions().single()
        assertTrue(question.findViewById<TextView>(R.id.explain).text.contains(ACCOUNT))
    }

    /** Holds the thread that reads backup files until the returned function is called. */
    private fun holdBackupReader(): () -> Unit {
        val go = CountDownLatch(1)
        ReflectionHelpers.getStaticField<ExecutorService>(BackupFile::class.java, "BACKUP_FILE_READER_EXECUTOR").execute { go.await() }
        return go::countDown
    }

    private fun Dialog.of(activity: Activity) =
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.any { it === activity }

    @Test fun aBackupStillBeingReadIsAskedForAfterARotation() = readInterrupted { screen, _ -> screen.also { it.recreate() } }

    @Test fun aBackupStillBeingReadIsAskedForInANewProcess() = readInterrupted { screen, file ->
        leave(screen)
        killed(screen, ImportBackupActivity::class.java, file).also { it.resume() }
    }

    private fun readInterrupted(end: (ActivityController<ImportBackupActivity>, Intent) -> ActivityController<ImportBackupActivity>) {
        val file = backup()
        val read = holdBackupReader()
        val screen = try {
            end(open(ImportBackupActivity::class.java, Intent(file)), file)
        } finally {
            read()
        }
        waitFor("the file's password question") { passwordQuestions().any { it.of(screen.get()) } }
        repeat(30) { Thread.sleep(10); idle() }
        val question = passwordQuestions().single() as AlertDialog // none of the screen that is gone
        assertTrue(question.of(screen.get()))
        question.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertTrue("another app opened the file: cancelling goes back to it", screen.get().isFinishing)
    }

    @Test fun aBackupPickedUnderTheLockIsReadAfterUnlocking() {
        pin("autoLockSeconds" to 0, "pickerReturn" to "always")
        val screen = backupPicked()
        repeat(30) { Thread.sleep(10); idle() }
        assertEquals("read under the lock", emptyList<Dialog>(), ShadowDialog.getShownDialogs())
        unlock(lockOver(screen), screen)
        waitFor("the file's password question") { passwordQuestions().isNotEmpty() }
    }

    /** The screen starts locked and is open from its resume on, without another start. */
    @Test fun aBackupPickedInTimeIsReadWithoutTheLock() {
        pin("autoLockSeconds" to 0)
        val screen = backupPicked()
        assertOpen(screen.get())
        waitFor("the file's password question") { passwordQuestions().isNotEmpty() }
    }

    /** The first file is slow to read, and another one is picked meanwhile. */
    private fun twoFiles(first: Intent): Pair<ActivityController<ImportBackupActivity>, Array<() -> Unit>> {
        val readFirst = holdBackupReader()
        val screen = open(ImportBackupActivity::class.java, first)
        val readSecond = holdBackupReader()
        ReflectionHelpers.callInstanceMethod<Unit>(screen.get(), "openBackupFileFromUri",
            ClassParameter.from(Uri::class.java, Uri.fromFile(backupFile("second.ceb", "bob@example.com"))),
            ClassParameter.from(Boolean::class.java, false))
        return screen to arrayOf(readFirst, readSecond)
    }

    private fun onlyTheSecondIsAskedFor(screen: ActivityController<ImportBackupActivity>) {
        waitFor("the file's password question") { passwordQuestions().any { it.of(screen.get()) } }
        repeat(30) { Thread.sleep(10); idle() }
        val question = passwordQuestions().single()
        assertTrue(question.of(screen.get()))
        assertTrue(question.findViewById<TextView>(R.id.explain).text.contains("bob@example.com"))
    }

    @Test fun aBackupThatFailsLateLeavesTheOnePickedAfterIt() {
        backup() // WorkManager
        val broken = temporary.newFile("broken.ceb").apply { writeText("no backup") }
        val (screen, read) = twoFiles(Intent(Intent.ACTION_VIEW, Uri.fromFile(broken)))
        try {
            read[0]()
            repeat(30) { Thread.sleep(10); idle() }
            assertNull("about a file no longer wanted", screen.get().snackbar)
            screen.recreate()
        } finally {
            read.forEach { it() }
        }
        onlyTheSecondIsAskedFor(screen)
    }

    @Test fun aBackupReadLateIsNotAskedForNextToTheOnePickedAfterIt() {
        val (screen, read) = twoFiles(backup())
        read.forEach { it() }
        onlyTheSecondIsAskedFor(screen)
    }

    @Test fun aBackupReadLateIsNotAskedForNextToTheOneChosenInTheList() {
        val listed = BackupFile.read(app, Uri.fromFile(backupFile("listed.ceb", "bob@example.com")))
        val file = backup()
        val read = holdBackupReader()
        val screen = open(ImportBackupActivity::class.java, file)
        screen.get().onClick(listed)
        read()
        onlyTheSecondIsAskedFor(screen)
    }

    @Test fun aBackupReadWhileThePickerIsOpenMakesWayForTheOnePicked() =
        onlyTheSecondIsAskedFor(readUnderThePicker(Uri.fromFile(backupFile("picked.ceb", "bob@example.com"))))

    @Test fun aBackupReadWhileThePickerIsOpenIsStillAskedForWhenNothingIsPicked() {
        readUnderThePicker(null)
        repeat(30) { Thread.sleep(10); idle() }
        assertTrue(passwordQuestions().single().findViewById<TextView>(R.id.explain).text.contains(ACCOUNT))
    }

    /** The first question ends after the second one is asked. */
    @Test fun aPasswordQuestionThatEndedIsNotKept() {
        val screen = readUnderThePicker(Uri.fromFile(backupFile("picked.ceb", "bob@example.com")))
        onlyTheSecondIsAskedFor(screen)
        fun kept() = ReflectionHelpers.getField<AlertDialog?>(screen.get(), "passwordQuestion")
        assertSame("the one asked now", passwordQuestions().single(), kept())
        kept()!!.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertNull("the ended one", kept())
    }

    private fun readUnderThePicker(picked: Uri?): ActivityController<ImportBackupActivity> {
        val file = backup()
        val read = holdBackupReader()
        val screen = open(ImportBackupActivity::class.java, file)
        launched(screen.get())
        ReflectionHelpers.getField<ActivityResultLauncher<String>>(screen.get(), "openBackup").launch("*/*")
        val request = launched(screen.get()).single().requestCode
        screen.pause()
        read()
        waitFor("the first file's password question") { passwordQuestions().isNotEmpty() }
        answer(screen.get(), request, if (picked == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, picked?.let { Intent().setData(it) })
        screen.resume()
        idle()
        return screen
    }

    @Test fun aBackupReadWhileTatrakIsLeftIsAskedForAtTheReturn() {
        openPin()
        val file = backup()
        val read = holdBackupReader()
        val screen = open(ImportBackupActivity::class.java, file)
        leave(screen)
        read()
        repeat(30) { Thread.sleep(10); idle() }
        assertEquals("over another app or the lock", emptyList<Dialog>(), ShadowDialog.getShownDialogs().filter { it.isShowing })
        later(61)
        back(screen)
        lockedThrough(screen, ImportBackupActivity::class.java, Then.SAME) {
            repeat(30) { Thread.sleep(10); idle() }
            assertEquals("seen under the lock", 0, passwordQuestions().size)
        }
        waitFor("the file's password question") { passwordQuestions().isNotEmpty() }
        repeat(30) { Thread.sleep(10); idle() }
        assertEquals(1, passwordQuestions().size)
    }

    @Test fun theResultOfARestoreIsShownAfterUnlocking() = restoreResult(Then.SAME)

    @Test fun theResultOfARestoreIsShownAfterARecreationUnderTheLock() = restoreResult(Then.RECREATED)

    @Test fun theResultOfARestoreIsShownInANewProcess() = restoreResult(Then.KILLED)

    /** The restore ended while Tatrak was closed; its screen comes back locked. */
    private fun restoreResult(then: Then) {
        val result = Data.Builder().putString("reason", "DECRYPTION_FAILED").build()
        val screen = restoreEnded(WorkInfo.State.FAILED, result, then)
        waitFor("the result") { screen.get().snackbar == string("unable_to_decrypt_backup") }
        screen.recreate()
        repeat(30) { Thread.sleep(10); idle() }
        assertNull("told again", screen.get().snackbar)
    }

    private fun restoreEnded(state: WorkInfo.State, result: Data, then: Then = Then.SAME): ActivityController<ImportBackupActivity> {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        val work = WorkSpec(UUID.randomUUID().toString(), state, ImportBackupWorker::class.java.name, output = result)
        // By name: Room, the type behind it, is not on the compile classpath.
        val database = ReflectionHelpers.callInstanceMethod<Any>(WorkManagerImpl.getInstance(app), "getWorkDatabase")
        Thread { ReflectionHelpers.callInstanceMethod<WorkSpecDao>(database, "workSpecDao").insertWorkSpec(work) }.apply { start(); join() }
        openPin()
        val first = open(ImportBackupActivity::class.java)
        ReflectionHelpers.setField(first.get(), "currentWorkRequest", UUID.fromString(work.id))
        leave(first)
        val screen = killed(first, ImportBackupActivity::class.java)
        fun nothingSaid(current: ImportBackupActivity) {
            assertNull("told under the lock", current.snackbar)
            assertEquals("told under the lock", emptyList<Dialog>(), ShadowDialog.getShownDialogs().filter { it.isShowing })
        }
        // only a started screen is told of the work
        waitFor("the locked screen knows that the restore ended") {
            nothingSaid(screen.get())
            ReflectionHelpers.getField<UUID?>(screen.get(), "endedWorkRequest") == UUID.fromString(work.id)
        }
        assertFalse(PlannedAppLock.admits(screen.get()))
        screen.resume()
        idle()
        return lockedThrough(screen, ImportBackupActivity::class.java, then) { current ->
            repeat(30) { Thread.sleep(10); idle() }
            nothingSaid(current)
        }
    }

    private fun waitForDialog(text: String) = waitFor("the dialog: $text") {
        ShadowDialog.getShownDialogs().any { it.isShowing && it.findViewById<TextView>(android.R.id.message)?.text?.contains(text) == true }
    }

    @Test @Config(shadows = [Previews::class]) fun aVerifiedBackupIsAskedAboutAfterUnlocking() {
        restoreEnded(WorkInfo.State.SUCCEEDED, Data.Builder().putString("tatrak_preview", "id-1").build())
        waitForDialog("preview id-1")
    }

    @Test fun thePartialSuccessOfARestoreIsShownAfterUnlocking() {
        restoreEnded(WorkInfo.State.SUCCEEDED, Data.Builder().putInt("skipped-rows", 3).build())
        waitForDialog(app.getString(R.string.tatrak_backup_partial_summary, 3))
    }

    @Test fun aRestoreWithoutItsPasswordAsksForItAfterUnlocking() {
        val file = backup().data.toString()
        restoreEnded(WorkInfo.State.FAILED, Data.Builder().putString("reason", "PASSWORD_MISSING").putString("uri", file).build())
        waitFor("the file's password question") { passwordQuestions().isNotEmpty() }
    }

    private fun backupPicked(): ActivityController<ImportBackupActivity> {
        val file = backup()
        val screen = open(ImportBackupActivity::class.java)
        unlock(lockOver(screen), screen)
        launched(screen.get())
        ReflectionHelpers.getField<ActivityResultLauncher<String>>(screen.get(), "openBackup").launch("*/*")
        val request = launched(screen.get()).single().requestCode
        leave(screen)
        later(1)
        screen.restart()
        answer(screen.get(), request, Activity.RESULT_OK, Intent().setData(file.data))
        screen.resume()
        idle()
        return screen
    }

    private fun passwordQuestions() = ShadowDialog.getShownDialogs().filter { it.seen && it.findViewById<View>(R.id.account_password) != null }

    /** Opens a backup file of [ACCOUNT] as a file manager does. */
    private fun backup(): Intent {
        WorkManager.initialize(app, Configuration.Builder().build())
        return Intent(Intent.ACTION_VIEW, Uri.fromFile(backupFile("test.ceb", ACCOUNT)))
    }

    private fun backupFile(name: String, account: String) = temporary.newFile(name).also { file ->
        DataOutputStream(file.outputStream()).use {
            BackupFileHeader("Tatrak", Jid.of(account), 1L, ByteArray(12), ByteArray(16)).write(it)
        }
    }

    private fun restoreWhileStarting(): ActivityController<ImportBackupActivity> {
        val file = backup()
        storage(DatabaseStorage.State.STARTING)
        val screen = open(ImportBackupActivity::class.java, file)
        assertFalse(shows(screen.get()))
        assertEquals(emptyList<Any>(), launched(screen.get()))
        assertEquals("the file is used up", Intent.ACTION_VIEW, screen.get().intent.action)
        assertNull(ShadowDialog.getLatestDialog())
        return screen
    }

    @Test fun aLinkTappedBeforeTheStorageIsOpenReachesItsScreen() =
        reaches(YuriLauncherActivity::class.java, LINK, StartConversationActivity::class.java) { screen ->
            (screen as StartConversationActivity).supportFragmentManager.fragments.filterIsInstance<EnterJidDialog>()
                .map { it.requireDialog().findViewById<TextView>(R.id.jid).text.toString() }
        }

    @Test fun aLoginRedirectTappedBeforeTheStorageIsOpenReachesItsScreen() =
        reaches(OAuthRedirectActivity::class.java, REDIRECT, EditAccountActivity::class.java) {
            Redirects.taken.map { (connection, uri) ->
                assertSame("another account's connection", service.a.xmppConnection, connection)
                uri.toString()
            }
        }

    /** [used]: the address the screen asks to add, or the redirect the account's connection was given; each time it was. */
    private fun reaches(cls: Class<out Activity>, link: String, target: Class<out Activity>, used: (Activity) -> List<String>) {
        pin()
        storage(DatabaseStorage.State.STARTING)
        val screen = open(cls, Intent(Intent.ACTION_VIEW, Uri.parse(link)))
        assertEquals(emptyList<Any>(), launched(screen.get()))
        assertFalse(screen.get().isFinishing)
        storageOpens()
        val next = launched(screen.get()).single().intent
        assertEquals(target.name, next.component?.className)
        assertEquals(Uri.parse(link), next.data)
        val reached = open(target, next)
        val lock = lockOver(reached)
        // both screens move the link out of their intent and save it until the service connects
        val state = Bundle().also { reached.saveInstanceState(it) }
        val kept = BundleCompat.getParcelable(state, "intent", Intent::class.java)?.data
            ?: BundleCompat.getParcelableArrayList(state, "tatrak_pending_oauth", Uri::class.java)?.single() ?: reached.get().intent.data
        assertEquals("the link is used up under the lock", Uri.parse(link), kept)
        assertEquals("used under the lock", emptyList<String>(), used(reached.get()))
        unlock(lock, reached)
        settle()
        assertEquals(listOf(link.removePrefix("xmpp:")), used(reached.get()))
    }

    @Test fun aLinkOpensTheStorageScreenWhenTheStorageNeedsRecovery() = opensTheStorageScreen(YuriLauncherActivity::class.java, LINK)

    @Test fun aLoginRedirectOpensTheStorageScreenWhenTheStorageNeedsRecovery() =
        opensTheStorageScreen(OAuthRedirectActivity::class.java, REDIRECT)

    private fun opensTheStorageScreen(cls: Class<out Activity>, link: String) {
        pin()
        storage(DatabaseStorage.State.STARTING)
        val screen = open(cls, Intent(Intent.ACTION_VIEW, Uri.parse(link)))
        assertEquals(emptyList<Any>(), launched(screen.get()))
        storageFails()
        assertEquals(listOf(DatabaseStorageActivity::class.java.name), launched(screen.get()).map { it.intent.component?.className })
        assertTrue(screen.get().isFinishing)
    }

    @Test fun aRestoredLockWorksBeforeTheStorageIsOpen() {
        pin()
        storage(DatabaseStorage.State.STARTING)
        val lock = open(PlannedAppLock.lockActivity)
        assertEquals(emptyList<Any>(), launched(lock.get()))
        type(CODE)
        waitFor("the lock closes") { lock.get().isFinishing }
    }

    // --- locked chat screens do not connect

    @Test fun aColdNewChatStaysOffTheService() = coldChat(classic = false)

    @Test fun aColdClassicChatStaysOffTheService() = coldChat(classic = true)

    private fun coldChat(classic: Boolean) {
        openPin()
        val chat = chat("friend")
        val before = openChat(chat, classic)
        assertRead(chat)
        leave(before)
        val screen = killed(before, Host::class.java)
        service.readMarkers.clear()
        screen.resume().visible()
        settle()
        staysOffUntilUnlocked(screen, chat)
    }

    @Test fun aNewChatOpenBeforeStaysOffTheService() = openBefore(classic = false)

    @Test fun aClassicChatOpenBeforeStaysOffTheService() = openBefore(classic = true)

    private fun openBefore(classic: Boolean) {
        openPin()
        val chat = chat("friend")
        val screen = openChat(chat, classic)
        leave(screen)
        received(chat)
        service.readMarkers.clear()
        later(61)
        back(screen)
        staysOffUntilUnlocked(screen, chat)
    }

    @Test fun unsentTextInAClassicChatIsThereAfterUnlocking() = unsentText(Then.SAME)

    @Test fun unsentTextInAClassicChatIsThereAfterARecreation() = unsentText(Then.RECREATED)

    @Test fun unsentTextInAClassicChatIsThereInANewProcess() = unsentText(Then.KILLED)

    private fun unsentText(then: Then) {
        openPin()
        val chat = chat("friend")
        val first = openChat(chat, classic = true)
        composer(first).append("unfinished")
        leave(first)
        assertEquals("saved", listOf(chat.uuid), service.saved.distinct())
        later(61)
        back(first)
        val screen = lockedThrough(first, Host::class.java, then)
        settle()
        assertSame(chat, screen.shownChat)
        assertEquals("unfinished", composer(screen).text.toString())
        assertEquals("unfinished", chat.draft?.message)
    }

    private fun composer(screen: ActivityController<Host>) =
        checkNotNull((screen.fragment as ConversationFragment).view).findViewById<TextView>(R.id.text_input)

    /** Also leaves the locked screen once more: the classic one used the service there. */
    private fun staysOffUntilUnlocked(screen: ActivityController<Host>, chat: Conversation) {
        settle()
        assertEquals("connections", 0, bound)
        val lock = lockOver(screen)
        settle()
        assertEquals("connections", 0, bound)
        assertNotRead()
        unlock(lock, screen)
        settle()
        assertEquals("connections", 1, bound)
        assertSame(chat, screen.shownChat)
        assertRead(chat)
    }

    @Test fun aNotificationForAnotherChatWaitsUnderTheLockOfANewChat() = notificationTap(classic = false, started = true)

    @Test fun aNotificationForAnotherChatWaitsUnderTheLockOfAClassicChat() = notificationTap(classic = true, started = true)

    @Test fun aNotificationComingBeforeTheStartWaitsUnderTheLockOfANewChat() = notificationTap(classic = false, started = false)

    @Test fun aNotificationComingBeforeTheStartWaitsUnderTheLockOfAClassicChat() = notificationTap(classic = true, started = false)

    private fun notificationTap(classic: Boolean, started: Boolean) {
        openPin()
        val other = chat("other")
        val screen = openChat(chat("friend"), classic)
        leave(screen)
        service.readMarkers.clear()
        later(61)
        if (started) screen.restart().newIntent(view(other)) else { screen.newIntent(view(other)); screen.restart() }
        screen.resume()
        staysOffUntilUnlocked(screen, other)
    }

    @Test fun aServiceThatHasNotAnsweredIsLetGoByANewChat() = lateService(classic = false)

    @Test fun aServiceThatHasNotAnsweredIsLetGoByAClassicChat() = lateService(classic = true)

    /** Once let go, Android gives a connection no answer any more; one that was kept would get it under the lock. */
    private fun lateService(classic: Boolean) {
        openPin()
        val chat = chat("friend")
        val before = openChat(chat, classic)
        leave(before)
        val state = Bundle()
        before.saveInstanceState(state).destroy()
        controllers -= before
        Host.holdAnswer = true
        val screen = build(Host::class.java).also { it.setup(state) }
        idle()
        assertOpen(screen.get())
        checkNotNull(Host.held)
        leave(screen)
        assertNull("still waiting for the service", Host.held)
        service.readMarkers.clear()
        later(61)
        back(screen)
        settle()
        assertNull("asked for the service under the lock", Host.held)
        Host.holdAnswer = false
        staysOffUntilUnlocked(screen, chat)
    }

    @Test fun theStartScreenOpensNothingUnderTheLock() {
        pin()
        val screen = open(ConversationActivity::class.java)
        val lock = launched(screen.get()).single()
        assertEquals(LOCK, lock.intent.component?.className)
        assertLocked(screen.get())
        screen.pause()
        val shown = open(PlannedAppLock.lockActivity, lock.intent)
        screen.stop()
        assertEquals("RIGHT", PlannedAppLock.tryCode(CODE))
        waitFor("the lock closes") { shown.get().isFinishing }
        screen.restart()
        assertEquals(listOf(SignupUtils.getRedirectionIntent(app).component), launched(screen.get()).map { it.intent.component })
    }

    @Test fun aCallWorksWhileLocked() {
        pin()
        val call = open(RtpSessionActivity::class.java, Intent(RtpSessionActivity.ACTION_MAKE_VOICE_CALL)
            .putExtra(RtpSessionActivity.EXTRA_ACCOUNT, ACCOUNT).putExtra(RtpSessionActivity.EXTRA_WITH, "friend@example.com"))
        // not [bound]: the call screen recreates itself for its dark theme before the service answers the first one
        assertTrue("not connected", call.get().xmppConnectionServiceBound)
        assertEquals(0, launched(call.get()).locks().size)
        assertOpen(call.get())
        val dialog = dialog(call.get())
        leave(call)
        later(3600)
        back(call)
        assertEquals(0, launched(call.get()).locks().size)
        assertOpen(call.get())
        assertTrue("not connected", call.get().xmppConnectionServiceBound)
        assertTrue(dialog.seen)
        // Tatrak itself is still locked
        call.pause()
        lockOver(open(Host::class.java))
        assertTrue("the call's dialog", dialog.seen)
    }

    // --- shared and picked files

    private enum class Then { SAME, RECREATED, KILLED }

    @Test fun aSharedFileIsThereAfterUnlocking() = sharedFile(Then.SAME)

    @Test fun aSharedFileIsThereAfterARecreation() = sharedFile(Then.RECREATED)

    @Test fun aSharedFileIsThereInANewProcess() = sharedFile(Then.KILLED)

    private fun sharedFile(then: Then) {
        pin()
        val chat = chat("friend")
        val first = open(Host::class.java, Intent(app, Host::class.java).setAction(Intent.ACTION_SEND_MULTIPLE)
            .putExtra(ConversationsActivity.EXTRA_CONVERSATION, chat.uuid).putExtra(ConversationsActivity.EXTRA_TYPE, "image/png")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(FILE)))
        val screen = lockedThrough(first, Host::class.java, then)
        waitFor("the question about the file") { questions().isNotEmpty() }
        questions().single().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertSame(chat, screen.shownChat)
        waitFor("the file is sent") { service.sent.isNotEmpty() }
        settle()
        assertEquals("asked again", 0, questions().size)
        assertEquals(listOf(FILE), service.attached)
        assertEquals(listOf(chat.uuid to FILE.lastPathSegment), service.sent.map { it.conversation.uuid to it.body })
    }

    @Test fun aFileSharedWithTatrakReachesTheChosenChat() = shareScreen(Then.SAME)

    @Test fun aFileSharedWithTatrakReachesTheChosenChatInANewProcess() = shareScreen(Then.KILLED)

    private fun shareScreen(then: Then) {
        pin()
        val chat = chat("friend")
        val first = open(ShareWithActivity::class.java, Intent(Intent.ACTION_SEND).setClass(app, ShareWithActivity::class.java)
            .setType("image/png").putExtra(Intent.EXTRA_STREAM, FILE))
        assertEquals("connections", 0, bound)
        val screen = lockedThrough(first, ShareWithActivity::class.java, then)
        ReflectionHelpers.callInstanceMethod<Unit>(ShareWithActivity::class.java, screen.get(), "share", ClassParameter.from(Conversation::class.java, chat))
        val sent = launched(screen.get()).single().intent
        assertEquals(arrayListOf(FILE), sent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM))
        assertEquals(chat.uuid, sent.getStringExtra(ConversationsActivity.EXTRA_CONVERSATION))
    }

    /** [screen] just came up under the lock: what happens to it there, then the right code. */
    private fun <T : Activity> lockedThrough(
        screen: ActivityController<T>, cls: Class<T>, then: Then, underTheLock: (T) -> Unit = {},
    ): ActivityController<T> {
        val lock = lockOver(screen)
        if (then == Then.RECREATED) {
            val intent = screen.get().intent
            screen.recreate()
            screen.get().intent = intent // Android keeps what setIntent() set, Robolectric does not
            launched(screen.get()) // Robolectric resumes the new screen for a moment, Android does not
        }
        if (then != Then.KILLED) return screen.also { underTheLock(it.get()); unlock(lock, it) }
        lock.pause().stop().destroy()
        controllers -= lock
        // Android starts it again with the intent it was opened with, whatever setIntent() put in its place
        val intent = ReflectionHelpers.getField<Intent?>(screen, "intent")
        val state = Bundle()
        screen.saveInstanceState(state).destroy()
        controllers -= screen
        idle()
        newProcess()
        val restored = build(cls, intent).also { it.setup(state) }
        val next = lockOver(restored)
        underTheLock(restored.get())
        unlock(next, restored)
        return restored
    }

    private fun questions() = ShadowDialog.getShownDialogs().filterIsInstance<AlertDialog>().filter {
        it.seen && it.findViewById<TextView>(android.R.id.message)?.text?.contains("1") == true
    }

    @Test fun aFilePickedInANewChatIsThereAfterUnlocking() = pickedFile(classic = false, Then.SAME)

    @Test fun aFilePickedInANewChatIsThereAfterARecreation() = pickedFile(classic = false, Then.RECREATED)

    @Test fun aFilePickedInANewChatIsThereInANewProcess() = pickedFile(classic = false, Then.KILLED)

    @Test fun aFilePickedInANewChatThatDiedMeanwhileIsThere() = pickedFile(classic = false, Then.SAME, diedMeanwhile = true)

    @Test fun aFilePickedInAClassicChatIsThereAfterUnlocking() = pickedFile(classic = true, Then.SAME)

    @Test fun aFilePickedInAClassicChatIsThereAfterARecreation() = pickedFile(classic = true, Then.RECREATED)

    @Test fun aFilePickedInAClassicChatIsThereInANewProcess() = pickedFile(classic = true, Then.KILLED)

    @Test fun aFilePickedInAClassicChatThatDiedMeanwhileIsThere() = pickedFile(classic = true, Then.SAME, diedMeanwhile = true)

    @Test fun aFilePickedInAClassicChatThatDiedMeanwhileIsThereAfterARecreation() = pickedFile(classic = true, Then.RECREATED, diedMeanwhile = true)

    private fun pickedFile(classic: Boolean, then: Then, diedMeanwhile: Boolean = false) {
        pin("autoLockSeconds" to 0, "pickerReturn" to "always")
        val chat = chat("friend")
        var screen = openChat(chat, classic)
        launched(screen.get())
        when (val fragment = screen.fragment) {
            is ChatFragment -> fragment.attachFile()
            is ConversationFragment -> ReflectionHelpers.callInstanceMethod<Unit>(ConversationFragment::class.java, fragment,
                "invokeAttachFileIntent", ClassParameter.from(Int::class.java, ConversationFragment.ATTACHMENT_CHOICE_CHOOSE_FILE))
        }
        val request = launched(screen.get()).single().requestCode
        leave(screen)
        later(1)
        if (diedMeanwhile) screen = killed(screen, Host::class.java) else screen.restart()
        answer(screen.get(), request, Activity.RESULT_OK, Intent().setData(FILE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        screen.resume()
        if (diedMeanwhile) screen.visible()
        idle()
        screen = lockedThrough(screen, Host::class.java, then)
        settle()
        assertSame(chat, screen.shownChat)
        val picked = when (val fragment = screen.fragment) {
            is ChatFragment -> ReflectionHelpers.callInstanceMethod<ChatViewModel>(fragment, "getViewModel").previews
            else -> ReflectionHelpers.getField<MediaPreviewAdapter>(fragment, "mediaPreviewAdapter").attachments
        }
        assertEquals(listOf(FILE), picked.map(Attachment::getUri))
    }

    @Test fun aFilePickedInAClassicChatSurvivesANotificationForThatChat() {
        pin("autoLockSeconds" to 0, "pickerReturn" to "always")
        val chat = chat("friend")
        val screen = openChat(chat, classic = true)
        launched(screen.get())
        ReflectionHelpers.callInstanceMethod<Unit>(ConversationFragment::class.java, screen.fragment,
            "invokeAttachFileIntent", ClassParameter.from(Int::class.java, ConversationFragment.ATTACHMENT_CHOICE_CHOOSE_FILE))
        val request = launched(screen.get()).single().requestCode
        leave(screen)
        later(1)
        screen.restart()
        answer(screen.get(), request, Activity.RESULT_OK, Intent().setData(FILE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        screen.resume()
        idle()
        val lock = lockOver(screen)
        screen.newIntent(view(chat))
        unlock(lock, screen)
        settle()
        assertSame(chat, screen.shownChat)
        assertEquals(listOf(FILE), ReflectionHelpers.getField<MediaPreviewAdapter>(screen.fragment, "mediaPreviewAdapter").attachments.map(Attachment::getUri))
    }

    @Test fun aLoginRedirectToAnOpenEditorSurvivesARecreationUnderTheLock() {
        openPin()
        val screen = open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT))
        leave(screen)
        later(61)
        screen.newIntent(Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT).setData(Uri.parse(REDIRECT)))
        back(screen)
        lockOver(screen)
        screen.recreate()
        val kept = ReflectionHelpers.getField<List<MiniUri.Application>>(screen.get(), "pendingOauth")
        assertEquals(listOf(Uri.parse(REDIRECT)), kept.map { it.asUri() })
    }

    @Test fun twoLoginRedirectsUnderTheLockBothReachTheirAccounts() = twoRedirects(Then.SAME)

    @Test fun twoLoginRedirectsUnderTheLockSurviveARecreation() = twoRedirects(Then.RECREATED)

    @Test fun twoLoginRedirectsUnderTheLockSurviveInANewProcess() = twoRedirects(Then.KILLED)

    private fun twoRedirects(then: Then) {
        logins(service.b)["state"] = logins(service.a).getValue("state")
        openPin()
        val screen = open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", "bob@example.com"))
        leave(screen)
        later(61)
        val both = listOf(ACCOUNT to REDIRECT, "bob@example.com" to redirect("bob@example.com"))
        for ((account, uri) in both + both.last()) { // Android may deliver one twice
            screen.newIntent(Intent(app, EditAccountActivity::class.java).putExtra("jid", account).setData(Uri.parse(uri)))
        }
        back(screen)
        lockedThrough(screen, EditAccountActivity::class.java, then) { assertEquals("under the lock", emptyList<Any>(), Redirects.taken) }
        settle()
        assertEquals(listOf(service.a.xmppConnection to Uri.parse(REDIRECT), service.b.xmppConnection to Uri.parse(both[1].second)), Redirects.taken)
    }

    /** Only the login in progress takes a redirect; the screen says so. */
    @Test fun aLoginRedirectNobodyWaitsForDoesNotReachTheConnection() {
        logins(service.a).clear()
        open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT).setData(Uri.parse(REDIRECT)))
        settle()
        assertEquals(emptyList<Any>(), Redirects.taken)
        assertEquals(string("could_not_process_oauth_redirect"), ShadowToast.getTextOfLatestToast())
    }

    @Test fun aLoginRedirectOfAnotherAccountReachesItAndLeavesTheOpenEditor() = redirectToAnother("bob@example.com")

    @Test fun aLoginRedirectReachesItsAccountWhileAnotherIsBeingAdded() = redirectToAnother(null)

    private fun redirectToAnother(edited: String?) {
        openPin()
        val screen = open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", edited))
        settle()
        launched(screen.get())
        val port = screen.get().findViewById<TextView>(R.id.port)
        port.text = "5333" // not saved yet
        val redirect = Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT).setData(Uri.parse(REDIRECT))
        screen.newIntent(Intent(redirect))
        settle()
        val taken = service.a.xmppConnection to Uri.parse(REDIRECT)
        assertEquals("the account whose login waits", listOf(taken), Redirects.taken)
        assertEquals("screens opened", 0, launched(screen.get()).size)
        assertFalse("the open editor closed", screen.get().isFinishing)
        assertEquals("5333", port.text.toString())
        // and when the redirect has to wait for the service
        service.b.setHostname("moved.example.com")
        leave(screen)
        later(61)
        screen.newIntent(Intent(redirect))
        back(screen)
        lockedThrough(screen, EditAccountActivity::class.java, Then.SAME)
        settle()
        assertEquals("after unlocking", listOf(taken, taken), Redirects.taken)
        assertFalse("the open editor closed", screen.get().isFinishing)
        assertEquals("typed before the lock", "5333", port.text.toString())
        if (edited != null) {
            assertEquals("not touched, changed meanwhile", "moved.example.com", screen.get().findViewById<TextView>(R.id.hostname).text.toString())
        }
    }

    @Test fun aLoginRedirectIsNotUsedAgainWhenTheScreenComesBack() {
        val redirect = Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT).setData(Uri.parse(REDIRECT))
        var screen = open(EditAccountActivity::class.java, Intent(redirect))
        settle()
        assertEquals("opened", 1, Redirects.taken.size)
        leave(screen)
        back(screen)
        settle()
        assertEquals("came back", 1, Redirects.taken.size)
        leave(screen)
        screen = killed(screen, EditAccountActivity::class.java, Intent(redirect)) // Android hands over the first intent again
        screen.resume()
        settle()
        assertEquals("came back in a new process", 1, Redirects.taken.size)
    }

    // --- the voice recorder

    @Test fun theRecorderWaitsForTheCode() = recorder(Then.SAME)

    @Test fun theRecorderWaitsForTheCodeAfterARecreation() = recorder(Then.RECREATED)

    @Test fun theRecorderWaitsForTheCodeInANewProcess() = recorder(Then.KILLED)

    private fun recorder(then: Then) {
        openPin()
        val screen = open(RecordingActivity::class.java)
        assertEquals("recordings", 1, Recordings.started)
        leave(screen)
        later(61)
        back(screen)
        lockedThrough(screen, RecordingActivity::class.java, then) { assertEquals("under the lock", 1, Recordings.started) }
        assertEquals("after unlocking", 2, Recordings.started)
    }

    // --- answers Android delivers between the start and the resume, before the lock is over the screen

    /** [screen] comes back locked and is not resumed yet. */
    private fun startedLocked(screen: ActivityController<out Activity>) {
        leave(screen)
        later(61)
        screen.restart()
        idle()
        assertFalse(PlannedAppLock.admits(screen.get()))
    }

    @Test fun aPermissionAnswerUnderTheLockOfAClassicChatDoesNothing() {
        openPin()
        val chat = chat("friend")
        val screen = openChat(chat, classic = true)
        val fragment = screen.fragment as ConversationFragment
        startedLocked(screen)
        launched(screen.get())
        val granted = intArrayOf(PackageManager.PERMISSION_GRANTED)
        for (request in listOf(ConversationFragment.REQUEST_START_AUDIO_CALL, ConversationFragment.REQUEST_START_VIDEO_CALL,
            ConversationFragment.REQUEST_START_DOWNLOAD, ConversationFragment.ATTACHMENT_CHOICE_TAKE_PHOTO)) {
            fragment.onRequestPermissionsResult(request, arrayOf(Manifest.permission.RECORD_AUDIO), granted)
        }
        assertEquals("opened under the lock", 0, launched(screen.get()).size)
        screen.resume()
        unlock(lockOver(screen), screen)
        assertSame(chat, screen.shownChat)
    }

    @Test fun aPermissionAnswerAfterTheProcessDiedStartsNoCall() {
        val screen = killed(openChat(chat("friend"), classic = true), Host::class.java)
        screen.get().xmppConnectionService = null // Android connects it only after the answer
        val fragment = screen.fragment as ConversationFragment
        for (request in listOf(ConversationFragment.REQUEST_START_AUDIO_CALL, ConversationFragment.REQUEST_START_VIDEO_CALL)) {
            fragment.onRequestPermissionsResult(request, arrayOf(Manifest.permission.RECORD_AUDIO), intArrayOf(PackageManager.PERMISSION_GRANTED))
        }
        assertEquals("a call without a service", 0, launched(screen.get()).size)
    }

    /** The last step of a classic call when the contact has several devices: the answer of their dialog. */
    @Test @Config(sdk = [30, 35]) fun aDeviceChosenWithoutAServiceOrAScreenStartsNoCall() {
        val chat = chat("friend")
        val screen = openChat(chat, classic = true)
        val fragment = screen.fragment as ConversationFragment
        fun chosen() = ReflectionHelpers.callInstanceMethod<Unit>(fragment, "triggerRtpSession",
            ClassParameter.from(Account::class.java, chat.account), ClassParameter.from(Jid::class.java, Jid.of("friend@example.com/phone")),
            ClassParameter.from(String::class.java, RtpSessionActivity.ACTION_MAKE_VOICE_CALL))
        screen.get().xmppConnectionService = null // Android connects it only after the answer
        chosen()
        screen.get().supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        chosen()
        assertEquals("a call", 0, launched(screen.get()).size)
    }

    @Test fun aStoragePermissionUnderTheLockOpensNoFile() {
        openPin()
        val chat = chat("friend")
        val screen = openChat(chat, classic = true)
        ConversationFragment.registerPendingMessage(screen.get(), Message(chat, "a file", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED))
        startedLocked(screen)
        launched(screen.get())
        screen.get().onRequestPermissionsResult(ConversationsActivity.REQUEST_OPEN_MESSAGE,
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), intArrayOf(PackageManager.PERMISSION_GRANTED))
        assertEquals("opened under the lock", 0, launched(screen.get()).size)
        screen.resume()
        unlock(lockOver(screen), screen)
    }

    /** Android ended the process while its own settings were open. */
    @Test fun theBatteryAndDataSettingsReturnToAScreenWithoutItsAccountYet() {
        openPin()
        val edit = Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT)
        val first = open(EditAccountActivity::class.java, edit)
        settle()
        leave(first)
        val screen = killed(first, EditAccountActivity::class.java, edit)
        for (request in listOf(0x49ff, 0xf244)) answer(screen.get(), request, Activity.RESULT_CANCELED, null)
        screen.resume()
        unlock(lockOver(screen), screen)
        waitFor("the account") { screen.get().findViewById<TextView>(R.id.account_jid).text.toString() == ACCOUNT }
    }

    /** Leaving before the signature is there takes the service from the screen. */
    @Test fun aStatusSignedAfterTheScreenLeftIsSet() {
        openPin()
        val screen = open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT))
        val signature = SettableFuture.create<String>()
        service.signature = signature
        ReflectionHelpers.callInstanceMethod<Unit>(EditAccountActivity::class.java, screen.get(), "generateSignature",
            ClassParameter.from(Intent::class.java, null),
            ClassParameter.from(PresenceTemplate::class.java, PresenceTemplate(Presence.Availability.AWAY, "at lunch")))
        startedLocked(screen)
        signature.set("signed")
        idle()
        assertEquals(listOf("at lunch" to "signed"), service.statuses)
    }

    @Test fun aStatusSignedUnderTheLockIsSetAfterUnlocking() = signedStatus(Then.SAME)

    @Test fun aStatusSignedUnderTheLockIsSetAfterARecreation() = signedStatus(Then.RECREATED)

    @Test fun aStatusSignedUnderTheLockIsSetInANewProcess() = signedStatus(Then.KILLED)

    private fun signedStatus(then: Then) {
        openPin()
        val screen = open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT))
        ReflectionHelpers.getField<PendingItem<PresenceTemplate>>(screen.get(), "mPendingPresenceTemplate")
            .push(PresenceTemplate(Presence.Availability.AWAY, "at lunch"))
        startedLocked(screen)
        answer(screen.get(), 0xee11, Activity.RESULT_OK, Intent())
        idle()
        assertEquals("under the lock", emptyList<Any>(), service.statuses)
        screen.resume()
        lockedThrough(screen, EditAccountActivity::class.java, then)
        waitFor("the status") { service.statuses.isNotEmpty() }
        assertEquals(listOf("at lunch" to "signed"), service.statuses)
    }

    /** OpenKeychain connects on its own, usually a little after the service. */
    @Test fun aSignedStatusWaitsForOpenKeychain() = signedStatusWithoutOpenKeychain { screen ->
        assertEquals(string("unable_to_connect_to_keychain"), screen.snackbar)
        service.openKeychain = true
        screen.refreshUi()
        waitFor("the message goes") { screen.snackbar == null }
    }

    @Test fun aSignedStatusCanBeTriedAgainWithoutOpenKeychain() = signedStatusWithoutOpenKeychain { screen ->
        val again = { screen.findViewById<View>(MaterialR.id.snackbar_action).performClick(); settle() }
        again()
        assertEquals("still not there", string("unable_to_connect_to_keychain"), screen.snackbar)
        service.openKeychain = true
        again()
    }

    /** Its service was not there at the first try, as after an update of OpenKeychain. */
    @Test fun tryAgainConnectsToOpenKeychain() {
        var connected = 0
        signedStatusWithoutOpenKeychain { screen ->
            val connection = OpenPgpServiceConnection(app, "org.sufficientlysecure.keychain", object : OpenPgpServiceConnection.OnBound {
                override fun onBound(openPgp: IOpenPgpService2) { connected++; service.openKeychain = true }
                override fun onError(e: Exception) = Unit
            })
            ReflectionHelpers.setField(XmppConnectionService::class.java, service, "pgpServiceConnection", connection)
            screen.findViewById<View>(MaterialR.id.snackbar_action).performClick()
            settle()
            assertEquals("connections", 1, connected)
            screen.refreshUi() // the service tells its screens
        }
        assertEquals(listOf(service.a to PresenceTemplate(Presence.Availability.AWAY, "at lunch")), service.templates)
    }

    /** The user's own way to a status: the dialog and its button. */
    private fun confirmStatus(screen: EditAccountActivity, availability: Int, text: String) {
        ReflectionHelpers.callInstanceMethod<Unit>(EditAccountActivity::class.java, screen, "changePresence")
        idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.findViewById<TextView>(R.id.status_message)!!.text = text
        dialog.findViewById<View>(availability)!!.performClick()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
    }

    private fun assertOnlyTheMeeting() = assertEquals("the statuses set",
        listOf(service.a to PresenceTemplate(Presence.Availability.DND, "in a meeting")), service.templates)

    @Test fun aNewerStatusReplacesTheOneThatWaitsForOpenKeychain() {
        val screen = open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT)).get()
        settle()
        service.openKeychain = false
        ReflectionHelpers.getField<PendingItem<PresenceTemplate>>(screen, "mPendingPresenceTemplate")
            .push(PresenceTemplate(Presence.Availability.AWAY, "at lunch"))
        answer(screen, 0xee11, Activity.RESULT_OK, Intent())
        settle()
        assertEquals(string("unable_to_connect_to_keychain"), screen.snackbar)
        confirmStatus(screen, R.id.dnd, "in a meeting")
        service.openKeychain = true
        screen.refreshUi()
        settle()
        assertOnlyTheMeeting()
    }

    @Test fun aNewerStatusReplacesTheOneThatIsBeingSigned() = signedLate(recreated = false)

    @Test fun aNewerStatusReplacesTheOneThatIsBeingSignedAlsoAfterARecreation() = signedLate(recreated = true)

    private fun signedLate(recreated: Boolean) {
        val screen = open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT))
        settle()
        val signature = SettableFuture.create<String>()
        service.signature = signature
        ReflectionHelpers.callInstanceMethod<Unit>(EditAccountActivity::class.java, screen.get(), "generateSignature",
            ClassParameter.from(Intent::class.java, null),
            ClassParameter.from(PresenceTemplate::class.java, PresenceTemplate(Presence.Availability.AWAY, "at lunch")))
        if (recreated) { screen.recreate(); settle() }
        confirmStatus(screen.get(), R.id.dnd, "in a meeting")
        signature.set("signed")
        settle()
        assertOnlyTheMeeting()
    }

    private fun signedStatusWithoutOpenKeychain(connects: (EditAccountActivity) -> Unit) {
        openPin()
        val screen = open(EditAccountActivity::class.java, Intent(app, EditAccountActivity::class.java).putExtra("jid", ACCOUNT))
        ReflectionHelpers.getField<PendingItem<PresenceTemplate>>(screen.get(), "mPendingPresenceTemplate")
            .push(PresenceTemplate(Presence.Availability.AWAY, "at lunch"))
        startedLocked(screen)
        answer(screen.get(), 0xee11, Activity.RESULT_OK, Intent())
        service.openKeychain = false
        screen.resume()
        val restored = lockedThrough(screen, EditAccountActivity::class.java, Then.KILLED)
        settle()
        assertEquals("without OpenKeychain", emptyList<Any>(), service.statuses)
        connects(restored.get())
        waitFor("the status") { service.statuses.isNotEmpty() }
        restored.get().refreshUi()
        settle()
        assertEquals("once", listOf("at lunch" to "signed"), service.statuses)
    }

    private val Activity.snackbar get() = findViewById<TextView>(MaterialR.id.snackbar_text)?.text?.toString()

    // --- the classic chat is laid out before the service is back

    @Test fun aClassicChatAtItsOldestMessagesIsLaidOutUnderTheLock() = laidOut(photos = false, moreToLoad = true)

    @Test fun aClassicChatShowsAPhotoRowUnderTheLock() = laidOut(photos = true, moreToLoad = false)

    /** The keyboard was open: the list gets taller under the lock and binds the rows above. */
    private fun laidOut(photos: Boolean, moreToLoad: Boolean) {
        openPin()
        val chat = service.chat(service.a, Jid.of("friend@example.com"))
        repeat(if (photos) 20 else 3) { n ->
            chat.add(Message(chat, "hello $n", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply {
                if (photos && n % 2 == 0) {
                    type = Message.TYPE_IMAGE
                    body = "1000|100|100"
                    setRelativeFilePath(Message.StorageLocation(File("photo$n.jpg"), false))
                }
            })
        }
        val screen = openChat(chat, classic = true)
        val decor = screen.get().window.decorView
        decor.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
        decor.layout(0, 0, 400, 400)
        leave(screen)
        later(61)
        chat.messagesLoaded.set(moreToLoad)
        back(screen)
        unlock(lockOver(screen), screen) // looks at the locked screen at 400 x 800
        assertSame(chat, screen.shownChat)
    }

    // --- the cover and the dialogs

    private val Dialog.seen get() = isShowing && window!!.decorView.isShown

    private fun dialog(on: Context, text: String = "dialog") =
        Dialog(on).apply { setContentView(TextView(on).also { it.text = text }) }.also { it.show(); idle() }

    @Test @Config(sdk = [26, 35])
    fun leavingCoversTheScreenAndHidesItsDialogsBeforeTheNextStart() {
        openPin()
        val screen = open(Host::class.java)
        val first = dialog(screen.get())
        val second = dialog(first.context)
        val hidden = dialog(screen.get()).also { it.hide() }
        assertOpen(screen.get())
        leave(screen)
        assertFalse(shows(screen.get()))
        assertEquals(listOf(false, false, false), listOf(first, second, hidden).map { it.seen })
        later(59)
        screen.restart()
        idle()
        assertTrue(shows(screen.get()))
        assertEquals(listOf(true, true, false), listOf(first, second, hidden).map { it.seen })
        screen.resume()
        assertEquals(0, launched(screen.get()).locks().size)
    }

    @Test @Config(sdk = [26, 35])
    fun openDialogsStayHiddenUnderTheLockAndComeBack() {
        openPin()
        val screen = open(Host::class.java)
        val first = dialog(screen.get())
        val second = dialog(first.context)
        val hidden = dialog(screen.get()).also { it.hide() }
        leave(screen)
        later(61)
        screen.restart()
        idle()
        assertEquals("started", listOf(false, false, false), listOf(first, second, hidden).map { it.seen })
        screen.resume()
        idle()
        assertEquals("resumed", listOf(false, false, false), listOf(first, second, hidden).map { it.seen })
        unlock(lockOver(screen), screen)
        assertEquals("unlocked", listOf(true, true, false), listOf(first, second, hidden).map { it.seen })
    }

    @Test @Config(sdk = [26, 35])
    fun aDialogOpenedInOnResumeIsHiddenUnderTheLock() {
        pin()
        val screen = open(MemorizingActivity::class.java)
        val opened = checkNotNull(ShadowDialog.getLatestDialog())
        assertFalse(opened.seen)
        unlock(lockOver(screen), screen)
        assertTrue(ShadowDialog.getLatestDialog().seen)
    }

    @Test @Config(sdk = [26, 35])
    fun aCertificateQuestionIsAskedOnceAfterUnlocking() {
        pin()
        val screen = open(MemorizingActivity::class.java)
        unlock(lockOver(screen), screen)
        assertEquals("open questions", 1, ShadowDialog.getShownDialogs().count { it.seen })
        leave(screen)
        later(61)
        back(screen)
        unlock(lockOver(screen), screen)
        assertEquals("after a second lock", 1, ShadowDialog.getShownDialogs().count { it.seen })
    }

    // --- return from the camera or a file picker

    private val camera get() = Intent(MediaStore.ACTION_IMAGE_CAPTURE)

    private lateinit var screen: ActivityController<Host>

    private fun openWith(vararg fields: Pair<String, Any>) {
        pin(*fields)
        screen = open(Host::class.java)
        unlock(lockOver(screen), screen)
    }

    /** Whether Tatrak is locked after [seconds] in what [intent] opened. Unlocks it again for the next try. */
    private fun locksAfter(seconds: Int, intent: Intent = camera, result: Int = Activity.RESULT_OK): Boolean {
        screen.get().startActivityForResult(intent, 77)
        launched(screen.get())
        leave(screen)
        later(seconds)
        screen.restart()
        answer(screen.get(), 77, result, if (result == Activity.RESULT_OK) Intent() else null)
        screen.resume()
        return lockedNow()
    }

    private fun lockedNow(): Boolean {
        idle()
        if (!PlannedAppLock.admits(screen.get())) {
            unlock(lockOver(screen), screen)
            return true
        }
        assertOpen(screen.get())
        assertEquals("locks opened", 0, launched(screen.get()).locks().size)
        return false
    }

    @Test fun aMinuteInTheCameraIsFree() {
        openWith("autoLockSeconds" to 0)
        assertFalse(locksAfter(59))
        assertTrue(locksAfter(61))
    }

    @Test fun theCameraGetsNothingWithAlwaysAsk() {
        openWith("autoLockSeconds" to 0, "pickerReturn" to "always")
        assertTrue(locksAfter(1))
        assertTrue(locksAfter(61))
    }

    @Test fun theCameraHasNoLimitWithNeverAsk() {
        openWith("autoLockSeconds" to 0, "pickerReturn" to "never")
        assertFalse(locksAfter(59))
        assertFalse(locksAfter(3600))
    }

    @Test fun aLongerAutoLockTimeAlsoHoldsForTheCamera() {
        openWith("autoLockSeconds" to 300)
        assertFalse(locksAfter(299))
        assertTrue(locksAfter(301))
    }

    @Test fun aCancelledPickerCountsTheSame() {
        openWith("autoLockSeconds" to 0)
        assertFalse(locksAfter(59, result = Activity.RESULT_CANCELED))
        assertTrue(locksAfter(61, result = Activity.RESULT_CANCELED))
    }

    @Test fun everyPickerCountsAlsoInsideAChooser() {
        openWith("autoLockSeconds" to 0)
        val content = Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
        val pickers = listOf(
            Intent(MediaStore.ACTION_VIDEO_CAPTURE), content, Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"),
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), Intent(Intent.ACTION_PICK).setType("image/*"),
            Intent(Intent.ACTION_PICK).setType("video/*"), Intent(MediaStore.ACTION_PICK_IMAGES), Intent.createChooser(content, "Choose"),
        )
        assertEquals(emptyList<Intent>(), pickers.filter { locksAfter(59, it) })
    }

    @Test fun nothingElseGetsTheException() {
        openWith("autoLockSeconds" to 0)
        val others = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${app.packageName}")),
            Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI), Intent(RingtoneManager.ACTION_RINGTONE_PICKER),
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain"), "Send"),
        )
        assertEquals(emptyList<Intent>(), others.filterNot { locksAfter(1, it) })
        screen.get().startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")))
        launched(screen.get())
        leave(screen)
        later(1)
        back(screen)
        assertTrue("a link in a browser", lockedNow())
    }

    @Test fun aSecondAbsenceAfterTheCameraLocks() {
        openWith("autoLockSeconds" to 0)
        assertFalse(locksAfter(59))
        leave(screen)
        later(1)
        back(screen)
        assertTrue(lockedNow())
    }

    @Test fun aNotificationTapWhileTheCameraIsOpenLocks() {
        openWith("autoLockSeconds" to 0, "pickerReturn" to "never")
        screen.get().startActivityForResult(camera, 77)
        launched(screen.get())
        leave(screen)
        later(1)
        screen.restart().newIntent(view(chat("friend"))).resume()
        assertTrue(lockedNow())
    }

    @Test fun aNewProcessLocksWhenTheCameraReturns() {
        openWith("autoLockSeconds" to 0, "pickerReturn" to "never")
        screen.get().startActivityForResult(camera, 77)
        launched(screen.get())
        leave(screen)
        screen = killed(screen, Host::class.java)
        answer(screen.get(), 77, Activity.RESULT_OK, Intent())
        screen.resume().visible()
        assertTrue(lockedNow())
    }

    // --- the recent apps list and screenshots

    private val Activity.secure get() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
    private val Activity.preview get() = Shadow.extract<RecentsShadow>(this).preview

    private fun allowScreenshots(allow: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(AppSettings.ALLOW_SCREENSHOTS, allow).apply()

    @Test @Config(sdk = [33, 35])
    fun fromAndroid13OnlyThePreviewIsOff() {
        openPin()
        for (allow in listOf(true, false)) {
            allowScreenshots(allow)
            val screen = open(Host::class.java)
            assertFalse("preview", screen.get().preview)
            assertEquals("screenshots allowed: $allow", !allow, screen.get().secure)
        }
        assertFalse(open(SetupModeActivity::class.java).get().preview)
    }

    @Test @Config(sdk = [26, 31])
    fun untilAndroid12EveryWindowIsSecure() {
        openPin()
        allowScreenshots(true)
        for (cls in listOf(Host::class.java, SettingsActivity::class.java, SetupModeActivity::class.java, ScanQrCodeActivity::class.java)) {
            val screen = open(cls)
            assertTrue(cls.simpleName, screen.get().secure)
            leave(screen)
            back(screen)
            assertTrue("${cls.simpleName} after a return", screen.get().secure)
        }
    }

    @Test @Config(sdk = [31, 35])
    fun turningThePinOnAndOffChangesTheOpenScreens() {
        newProcess()
        val old = RuntimeEnvironment.getApiLevel() < 33
        for (allow in listOf(true, false)) {
            allowScreenshots(allow)
            val screen = open(Host::class.java)
            val dialog = dialog(screen.get())
            fun dialogSecure() = dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
            assertEquals("before", !allow, screen.get().secure)
            assertTrue(PlannedAppLock.setCode("digits6", CODE))
            idle()
            assertTrue("the one who sets it is not locked out", PlannedAppLock.admits(screen.get()))
            assertEquals("on", old || !allow, screen.get().secure)
            if (old) assertTrue("the open dialog", dialogSecure()) else assertFalse(screen.get().preview)
            assertTrue(PlannedAppLock.turnOff())
            idle()
            assertEquals("off", !allow, screen.get().secure)
            if (!old) assertTrue(screen.get().preview)
            leave(screen)
            later(3600)
            back(screen)
            assertEquals(0, launched(screen.get()).locks().size)
        }
    }

    // --- the lock screen

    private fun key(name: String) = compose.onNode((hasText(name) or hasContentDescription(name)) and hasClickAction())

    private fun type(code: String) = code.forEach { key(it.toString()).performClick(); settle() }

    @Test fun sixDigitsOpenWithoutDone() = opensWithoutDone("digits6", CODE)

    @Test fun fourDigitsOpenWithoutDone() = opensWithoutDone("digits4", "4826")

    private fun opensWithoutDone(kind: String, code: String) {
        pin(kind = kind, code = code)
        val screen = open(Host::class.java)
        val lock = lockOver(screen)
        type(code.reversed())
        assertStaysLocked(lock, screen)
        type(code.dropLast(1))
        assertStaysLocked(lock, screen)
        key(string("tatrak_lock_delete")).performClick()
        type(code.takeLast(2))
        waitFor("the lock closes") { lock.get().isFinishing }
        assertTrue(PlannedAppLock.admits(screen.get()))
    }

    /** An attempt runs on another thread, so it gets a moment in which it could wrongly open the lock. */
    private fun assertStaysLocked(lock: ActivityController<out Activity>, screen: ActivityController<out Activity>) {
        repeat(100) { Thread.sleep(10); idle() }
        settle()
        assertFalse(lock.get().isFinishing)
        assertFalse(PlannedAppLock.admits(screen.get()))
    }

    @Test fun aCodeSentWhileLeavingDoesNotBlockTheKeysWithAutoLockAtOnce() {
        pin("autoLockSeconds" to 0)
        val screen = open(Host::class.java)
        val lock = lockOver(screen)
        type(CODE)
        leave(lock)
        repeat(200) { Thread.sleep(10); idle() } // the attempt ends in the background
        back(lock)
        settle()
        if (lock.get().isFinishing) throw AssertionError("the test needs the lock to be still there")
        type(CODE)
        waitFor("the lock closes") { lock.get().isFinishing }
        assertTrue(PlannedAppLock.admits(screen.get()))
    }

    @Test fun aPauseSeenToEndOnTheLockScreenDoesNotReturnAfterARestartOfThePhone() {
        val counter = JSONObject().put("tries", 5).put("mistakes", 5).put("pauseSeconds", 30)
            .put("pauseStartMs", SystemClock.elapsedRealtime()).put("bootCount", 1)
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 1)
        pin("pin" to counter)
        val screen = open(Host::class.java)
        lockOver(screen)
        settle()
        key("1").assertDoesNotExist()
        later(31)
        waitFor("the keys") { compose.mainClock.advanceTimeBy(200); settle(); compose.onAllNodes(hasText("1") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        repeat(50) { Thread.sleep(10); settle() } // the end is stored on another thread
        val restarted = PlannedLockFile(PlannedLockFile.folder(app), { 1_000 }, { 2 })
        assertEquals("the pause after the restart", 0L, restarted.pinPauseMs)
    }

    @Test fun anOwnCodeOpensWithDone() {
        pin(kind = "own", code = "horse7battery")
        val screen = open(Host::class.java)
        val lock = lockOver(screen)
        compose.onNode(hasSetTextAction()).performTextInput("horse7battery")
        assertStaysLocked(lock, screen)
        compose.onNode(hasSetTextAction()).performImeAction()
        waitFor("the lock closes") { lock.get().isFinishing }
        assertTrue(PlannedAppLock.admits(screen.get()))
    }

    @Test fun backLeavesTatrakAndKeepsTheLock() {
        pin()
        val screen = open(Host::class.java)
        val lock = lockOver(screen)
        (lock.get() as ComponentActivity).onBackPressedDispatcher.onBackPressed()
        idle()
        assertTrue(shadowOf(lock.get()).isTaskMovedToBack)
        assertFalse(lock.get().isFinishing)
        assertLocked(screen.get())
    }

    @Test fun aDestroyedLockComesBackOnlyWithAScreen() {
        pin()
        val screen = open(Host::class.java)
        val lock = lockOver(screen)
        lock.pause().stop().destroy()
        controllers -= lock
        assertEquals(emptyList<Any>(), launched(screen.get()))
        back(screen)
        unlock(lockOver(screen), screen)
    }

    @Test fun aDamagedFileKeepsTatrakLockedAndSaysSo() {
        lockFile.writeText("damaged")
        newProcess()
        val screen = open(Host::class.java)
        val lock = lockOver(screen)
        settle()
        compose.onNodeWithText(string("tatrak_lock_damaged")).assertIsDisplayed()
        key("1").assertDoesNotExist()
        assertNotEquals("RIGHT", PlannedAppLock.tryCode(CODE))
        assertStaysLocked(lock, screen)
    }

    private companion object {
        fun redirect(account: String) = "${BuildConfig.APPLICATION_ID}://${OAuthManager.OAUTH_REDIRECT_HOST}?code=1&state=" +
            Base64.getUrlEncoder().withoutPadding().encodeToString("$account\u0000random".toByteArray())

        const val LOCK = "am.cyberhayq.chat.lock.LockActivity"
        const val CODE = "482615"
        const val ACCOUNT = "alice@example.com"
        const val LINK = "xmpp:friend@example.com"
        val REDIRECT = redirect(ACCOUNT)
        val FILE: Uri = Uri.parse("content://test.share/screenshot.png")
    }
}
