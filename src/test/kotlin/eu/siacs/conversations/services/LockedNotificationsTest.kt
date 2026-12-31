package eu.siacs.conversations.services

import am.cyberhayq.chat.lock.PlannedAppLock
import am.cyberhayq.chat.lock.TestPin
import am.cyberhayq.chat.microblog.BlogAlerts
import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.scheduled.ScheduledNotifier
import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.storage.JvmDurable
import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import eu.siacs.conversations.R
import eu.siacs.conversations.crypto.axolotl.AxolotlService
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.Reaction
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.entities.RtpSessionStatus
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.RtpSessionActivity
import eu.siacs.conversations.utils.SerialSingleThreadExecutor
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.jingle.AbstractJingleConnection
import eu.siacs.conversations.xmpp.CallStreamRacesTest
import eu.siacs.conversations.xmpp.jingle.Media
import eu.siacs.conversations.xmpp.manager.ReactionManager
import im.conversations.android.xmpp.model.muc.Affiliation
import im.conversations.android.xmpp.model.muc.Role
import im.conversations.android.xmpp.model.reactions.Reactions
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.openintents.openpgp.IOpenPgpService2
import org.openintents.openpgp.util.OpenPgpServiceConnection
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import im.conversations.android.xmpp.model.reactions.Reaction as ReactionElement
import im.conversations.android.xmpp.model.stanza.Message as Stanza

/**
 * Step 2 of the app lock plan: what notifications show and do while Tatrak is locked, and the choice of what they show
 * at all. Buttons go through the service's real `onStartCommand`. In this package for the service notification.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "en-rUS",
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class, CallStreamRacesTest.NoMessageWrites::class,
        LockedNotificationsTest.SheddingManager::class],
)
class LockedNotificationsTest {

    private class Service(context: Context) : ReviewFlowsTest.TestService(context) {
        val readMarkers = CopyOnWriteArrayList<String>()
        val updated = CopyOnWriteArrayList<Account>()

        init {
            // what the service's own onCreate would set
            ReflectionHelpers.setField(XmppConnectionService::class.java, this, "accounts", CopyOnWriteArrayList(accounts))
            ReflectionHelpers.setField(XmppConnectionService::class.java, this, "mBitmapCache", LruCache<String, Bitmap>(9))
            databaseBackend = DatabaseBackend.isolated(context, "unused", ByteArray(0))
            for (account in listOf(a, b)) account.axolotl = object : AxolotlService(account, this) {
                override fun processPostponed() = Unit
            }
            restoredFromDatabaseLatch.countDown()
            notificationService.initializeChannels()
        }

        override fun sendReadMarker(conversation: Conversation, upToUuid: String?) { readMarkers += conversation.uuid }
        override fun updateAccount(account: Account): Boolean { updated += account; return true }

        /** Runs once, right after what notifications may show was read. */
        var afterReading: (() -> Unit)? = null

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val real = super.getSharedPreferences(name, mode)
            return object : SharedPreferences by real {
                override fun getString(key: String?, default: String?) = real.getString(key, default)
                    .also { if (key == CONTENT) afterReading?.let { change -> afterReading = null; change() } }
            }
        }
    }

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val friend = Jid.of("friend@example.com")
    private val room = Jid.of("room@conference.example.com")
    private lateinit var service: Service

    @Before fun start() {
        JvmDurable.install()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        service = Service(app)
    }

    @After fun stop() {
        SheddingManager.limited = false
        SheddingManager.failures = 0
        TestPin.remove(app)
        JvmDurable.uninstall()
    }

    // --- helpers

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The auto-lock time ends with the process awake: its timer runs. */
    private fun lockComes() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61))

    /** Unlocked with the service attached, as after the user's PIN. */
    private fun unlockedWithService(vararg fields: Pair<String, Any>) {
        TestPin.locked(app, *fields)
        PlannedAppLock.serviceStarted(service)
        TestPin.unlock()
        idle()
    }

    private fun choose(content: String) {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString(CONTENT, content).commit()
    }

    private val chat by lazy { service.chat(service.a, friend) }

    private fun receive(body: String = "secret plan", chat: Conversation = this.chat, change: Message.() -> Unit = {}): Message {
        val message = Message(chat, body, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply(change)
        message.markUnread()
        chat.add(message)
        service.notificationService.push(message)
        return message
    }

    private fun picture() = receive("https://up.example.com/secret.jpg|1000|640|480") {
        type = Message.TYPE_FILE
        service.bitmapCache.put(uuid, Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888))
    }

    private fun group(): Conversation = service.chat(service.a, room, muc = true)
        .also { it.setAlwaysNotify(true) }

    private fun missedCall(chat: Conversation = this.chat) {
        val call = Message(chat, RtpSessionStatus(false, 0).toString(), Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
        call.type = Message.TYPE_RTP_SESSION
        chat.add(call)
        service.notificationService.pushMissedCallNow(call)
    }

    private fun react(chat: Conversation = this.chat) {
        val friend = chat.address.asBareJid()
        val own = Message(chat, "secret question", Message.ENCRYPTION_NONE, Message.STATUS_SEND_RECEIVED).also(chat::add)
        val packet = Stanza().apply {
            type = Stanza.Type.CHAT
            from = friend
            addExtension(Reactions.to(own.uuid)).addExtension(ReactionElement("👍"))
        }
        service.a.xmppConnection.getManager(ReactionManager::class.java).processReactions(packet, friend, null)
    }

    private fun blogPost(
        title: String = "secret post", item: String = "item-1", account: Account = service.a, shown: Boolean = false, context: Context = app,
    ) = BlogAlerts.post(
        context, account, friend.toString(),
        listOf(BlogFeedCache.Row(friend.toString(), item, null, title, "secret body", 1, 1)), shown,
    )

    private fun calls() = all().filter { it.channelId == "missed_calls" && it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }

    private val callId by lazy { AbstractJingleConnection.Id.of(service.a, friend, "session-1") }

    private fun all() = shadowOf(manager).allNotifications
    private fun chats() = all().filter { it.channelId in MESSAGES && it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
    private fun blogs() = all().filter { it.channelId == "tatrak_blog_posts" && it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }

    /** Every text, picture mark, link and shortcut the notification, its buttons and its public version carry. */
    private fun content(n: Notification): List<String> {
        val found = ArrayList<String>()
        fun walk(value: Any?) {
            when {
                value is CharSequence -> found += value.toString()
                value is Bundle -> value.keySet().filter { it != "android.appInfo" }.forEach { @Suppress("DEPRECATION") walk(value.get(it)) }
                value is Array<*> -> value.forEach(::walk)
                value is Iterable<*> -> value.forEach(::walk)
                value is Icon || value is Bitmap -> found += PICTURE
                value is Uri -> found += value.toString()
                Build.VERSION.SDK_INT >= 28 && value is Person -> listOf(value.name, value.uri, value.key, value.icon).forEach(::walk)
            }
        }
        walk(n.extras)
        walk(n.tickerText)
        walk(n.getLargeIcon())
        walk(n.shortcutId?.let { "shortcut $it" })
        n.actions?.forEach { walk(it.title) }
        n.publicVersion?.let { found += content(it) }
        return found
    }

    private fun buttons(n: Notification): List<String> = n.actions.orEmpty().map { it.title.toString() } +
        Notification.WearableExtender(n).actions.map { "watch: ${it.title}" }

    private fun assertShows(text: String, notifications: List<Notification>) {
        assertTrue("a notification is there", notifications.isNotEmpty())
        notifications.forEach { n -> assertTrue("$text in ${content(n)}", content(n).any { text in it }) }
    }

    private fun assertHides(text: Regex, notifications: List<Notification>) {
        assertTrue("a notification is there", notifications.isNotEmpty())
        notifications.forEach { n -> assertEquals("in ${n.channelId}", emptyList<String>(), content(n).filter { text in it }) }
    }

    private fun intent(action: String) = Intent(app, XmppConnectionService::class.java).setAction(action).putExtra("uuid", chat.uuid)

    private fun reply(to: Message, dismiss: Boolean = false) = intent(XmppConnectionService.ACTION_REPLY_TO_CONVERSATION)
        .putExtra("dismiss_notification", dismiss).putExtra("last_message_uuid", to.uuid).also(::typed)

    private fun typed(reply: Intent) = RemoteInput.addResultsToIntent(
        arrayOf(RemoteInput.Builder("text_reply").build()), reply, Bundle().apply { putCharSequence("text_reply", "my answer") })

    private val queue get() = ReflectionHelpers.getField<SerialSingleThreadExecutor>(service, "mNotificationExecutor")

    /** Holds what the service's notification queue does next until the returned latch opens. */
    private fun holdQueue() = CountDownLatch(1).also { queue.execute { it.await(15, TimeUnit.SECONDS) } }

    private fun command(intent: Intent, wait: Boolean = true) {
        service.onStartCommand(intent, 0, 1)
        if (wait) settle()
    }

    private fun settle() {
        val done = CountDownLatch(1)
        queue.execute(done::countDown)
        assertTrue("the service's queue is done", done.await(15, TimeUnit.SECONDS))
        idle()
    }

    // --- what a locked Tatrak shows

    @Test fun lockedShowsTheNameButNoTextAndNoButton() {
        receive()
        assertShows("secret plan", chats())
        assertTrue("the buttons without a lock: ${buttons(chats().single())}", buttons(chats().single()).size >= 3)
        TestPin.locked(app)
        service.notificationService.updateNotification()
        assertShows("friend", chats())
        assertHides(Regex("secret"), all())
        assertEquals(emptyList<String>(), buttons(chats().single()))
    }

    @Test fun lockedWithTextShownStillHasNoButton() {
        TestPin.locked(app, "showText" to true)
        receive()
        assertShows("secret plan", chats())
        assertEquals(emptyList<String>(), buttons(chats().single()))
    }

    @Test fun lockedHasNoDownloadAndNoLocationButton() {
        val file = service.chat(service.a, Jid.of("files@example.com"))
        val place = service.chat(service.a, Jid.of("places@example.com"))
        receive("https://up.example.com/secret.pdf", file) { setOob(true) }
        receive("geo:40.18,44.51", place)
        val before = chats().flatMap(::buttons)
        assertTrue("both buttons without a lock: $before", before.any { "ownload" in it } && before.any { "ocation" in it })
        TestPin.locked(app, "showText" to true)
        service.notificationService.updateNotification()
        assertEquals(emptyList<String>(), chats().flatMap(::buttons))
    }

    /** Before Android 9 as one large picture, later as a link inside the message. */
    @Test @Config(sdk = [27, 35]) fun lockedShowsNoPicture() {
        picture()
        fun shown() = chats().single().extras.containsKey(Notification.EXTRA_PICTURE) || content(chats().single()).any { "content://" in it }
        assertTrue("the picture without a lock", shown())
        TestPin.locked(app)
        service.notificationService.updateNotification()
        assertFalse("the picture while locked", shown())
        TestPin.locked(app, "showText" to true)
        service.notificationService.updateNotification()
        assertTrue("the picture with the text switch on", shown())
    }

    @Test fun lockedHidesTheTextOfReactionsAndBlogPosts() {
        TestPin.locked(app)
        react()
        blogPost()
        assertHides(Regex("secret|👍"), chats())
        assertHides(Regex("secret"), blogs())
        assertShows("friend", chats() + blogs())
        assertEquals(emptyList<String>(), buttons(chats().single()))
    }

    @Test fun lockedServiceNotificationHasNoLogOut() {
        val logOut = app.getString(R.string.log_out)
        assertTrue(logOut in buttons(service.notificationService.createForegroundNotification()))
        TestPin.locked(app)
        assertFalse(logOut in buttons(service.notificationService.createForegroundNotification()))
        TestPin.unlock()
        assertTrue(logOut in buttons(service.notificationService.createForegroundNotification()))
    }

    /** Without unread messages the service restores nothing, and what the earlier process left is still true. */
    @Test fun aReactionOfAnEarlierProcessOutlivesAStartWithoutUnreadMessages() {
        fun nextProcess() {
            PlannedAppLock.serviceStopped(service)
            service = Service(app)
            service.notificationService.finishBacklog()
        }
        unlockedWithService()
        lockComes()
        react()
        nextProcess()
        assertEquals("after the start", 1, chats().size)
        service.notificationService.finishBacklog(true, service.a)
        assertEquals("after a catch-up without news", 1, chats().size)
        command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION).apply { removeExtra("uuid") })
        assertEquals("cleared, the service's own aside", emptyList<Notification>(), all().filter { it.channelId != "foreground" })
    }

    /** Opening a chat takes its notification away, also one an earlier process left, and only that one. */
    @Test fun openingAChatRemovesItsReactionOfAnEarlierProcess() {
        val other = service.chat(service.a, Jid.of("other-friend@example.com"))
        react()
        react(other)
        val chats = listOf(chat, other)
        service = Service(app)
        service.notificationService.finishBacklog()
        assertEquals(2, chats().size)
        service.notificationService.clear(chats[0])
        assertEquals("the other one stays", 1, chats().size)
        service.notificationService.clear(chats[1])
        assertEquals("with the summary", emptyList<Notification>(), all())
    }

    // --- the choice, with or without a PIN

    @Test fun nameOnlyHidesTheTextWithoutAPin() {
        choose("name")
        receive()
        react()
        blogPost()
        assertHides(Regex("secret"), all())
        assertShows("friend", chats() + blogs())
        assertTrue("the buttons stay", buttons(chats().single()).isNotEmpty())
    }

    @Test fun theOldSwitchCountsUntilThereIsANewChoice() {
        val old = PreferenceManager.getDefaultSharedPreferences(app)
        receive()
        assertShows("secret plan", chats())
        old.edit().putBoolean("tatrak_hide_notification_text", true).commit()
        service.notificationService.updateNotification()
        assertHides(Regex("secret"), all())
        choose("all")
        service.notificationService.updateNotification()
        assertShows("secret plan", chats())
        old.edit().putBoolean("tatrak_hide_notification_text", false).commit()
        choose("name")
        service.notificationService.updateNotification()
        assertHides(Regex("secret"), all())
    }

    /** Nothing that tells who, and "Tatrak" as the title. */
    private fun assertNameless(notifications: List<Notification> = all()) {
        assertHides(WHO, notifications)
        notifications.forEach { assertEquals(app.getString(R.string.app_name), it.extras.getCharSequence(Notification.EXTRA_TITLE).toString()) }
    }

    @Test fun namelessMessagesShowOnlyTheirNumber() {
        choose("none")
        repeat(3) { receive("secret $it") }
        receive("secret elsewhere", service.chat(service.a, Jid.of("other-friend@example.com")))
        assertNameless(all().filter { it.channelId in MESSAGES })
        assertShows("3", chats().filter { n -> content(n).any { "3" in it } }.take(1))
        assertEquals("no button", emptyList<String>(), chats().flatMap(::buttons))
    }

    @Test fun theNumberLeavesOutTheRepliesFromANotification() {
        val other = service.chat(service.a, Jid.of("other@example.com"))
        fun summary() = all().single { it.channelId in MESSAGES && it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        val last = HashMap<Conversation, Message>()
        fun reply(to: Conversation) =
            service.notificationService.pushFromDirectReply(Message(to, "mine", Message.ENCRYPTION_NONE, Message.STATUS_SEND), last.getValue(to).uuid)
        choose("name")
        last[chat] = receive()
        reply(chat)
        assertTrue("one chat: ${content(chats().single())}", "1 message" in content(chats().single()))
        receive(chat = other)
        last[other] = receive(chat = other)
        reply(other)
        assertEquals("each chat", 1 to 1, chats().count { "1 message" in content(it) } to chats().count { "2 messages" in content(it) })
        val lines = content(summary())
        assertTrue("the summary by name: $lines", lines.any { it.endsWith(": 1 message") } && lines.any { it.endsWith(": 2 messages") })
        choose("none")
        reply(chat)
        assertTrue("the summary without names: ${content(summary())}", "3 messages" in content(summary()))
    }

    /** Issue #36: with the text hidden, a reaction is counted as one and not as a message. */
    @Test fun hiddenTextTellsReactionsFromMessages() {
        val other = service.chat(service.a, Jid.of("other@example.com"))
        fun summary() = content(all().single { it.channelId in MESSAGES && it.flags and Notification.FLAG_GROUP_SUMMARY != 0 })
        choose("name")
        react()
        assertTrue("a reaction: ${content(chats().single())}", "1 reaction" in content(chats().single()))
        repeat(2) { receive() }
        assertTrue("both: ${content(chats().single())}", "2 messages, 1 reaction" in content(chats().single()))
        react(other)
        assertTrue("the summary by name: ${summary()}", summary().any { it.endsWith(": 2 messages, 1 reaction") } && summary().any { it.endsWith(": 1 reaction") })
        choose("none")
        service.notificationService.updateNotification()
        assertTrue("the summary without names: ${summary()}", "2 messages, 2 reactions" in summary())
    }

    @Test fun namelessGroupChat() {
        choose("none")
        receive("secret", group()) { counterpart = room.withResource("anna") }
        assertNameless()
    }

    @Test fun namelessReaction() { choose("none"); react(); assertNameless() }

    @Test fun namelessBlogPost() { choose("none"); blogPost(); assertNameless(blogs()); assertHides(WHO, all()) }

    @Test fun namelessMissedCall() {
        choose("none")
        missedCall()
        assertHides(WHO, all())
    }

    @Test fun namelessFailedDelivery() {
        choose("none")
        service.notificationService.pushFailedDelivery(
            Message(chat, "secret", Message.ENCRYPTION_NONE, Message.STATUS_SEND_FAILED).also(chat::add))
        assertHides(WHO, all())
    }

    @Test fun namelessScheduledMessages() {
        choose("none")
        fun row(uuid: String) = ScheduledStore.Row(uuid, chat.uuid, 0, friend.toString(), "secret", 0, 1, 1, 0, 1, 0, 0)
        ScheduledNotifier.blocked(app, row("one"), "friend")
        ScheduledNotifier.sentWithNewKey(app, row("two"), chat, listOf(friend), false)
        assertEquals(2, all().size)
        assertHides(WHO, all())
    }

    @Test fun lockedShowsTheLesserOfTheChoiceAndTheLock() {
        choose("none")
        TestPin.locked(app, "showText" to true)
        receive()
        assertNameless()
        choose("name")
        service.notificationService.updateNotification()
        assertShows("friend", chats())
        assertHides(Regex("secret"), all())
    }

    // --- calls

    @Test fun callsShowTheCallerAlsoLocked() {
        TestPin.locked(app)
        service.notificationService.startRinging(callId, setOf(Media.AUDIO))
        assertShows("friend", all())
        assertEquals("decline and answer", 2, all().single().actions.size)
        assertShows("friend", listOf(service.notificationService.getOngoingCallNotification(
            XmppConnectionService.OngoingCall(callId, setOf(Media.AUDIO), false))))
    }

    @Test fun namelessCallsKeepTheirButtonsAndATapDoesNotAnswer() {
        choose("none")
        service.notificationService.startRinging(callId, setOf(Media.AUDIO))
        val incoming = all().single()
        val running = service.notificationService.getOngoingCallNotification(
            XmppConnectionService.OngoingCall(callId, setOf(Media.AUDIO), false))
        assertHides(WHO, listOf(incoming, running))
        assertEquals("decline and answer", 2, incoming.actions.size)
        assertEquals("hang up", 1, running.actions.size)
        val tap = shadowOf(incoming.contentIntent).savedIntent
        assertEquals(RtpSessionActivity::class.java.name, tap.component!!.className)
        assertEquals(Intent.ACTION_VIEW, tap.action)
    }

    // --- locking and unlocking redraw

    @Test fun lockingAndUnlockingRedrawInSilence() {
        unlockedWithService()
        receive()
        blogPost()
        assertShows("secret plan", chats())
        lockComes()
        assertHides(Regex("secret"), all())
        assertEquals(emptyList<String>(), buttons(chats().single()))
        assertEquals("the channel without a sound", "silent_messages", chats().single().channelId)
        TestPin.unlock()
        idle()
        assertShows("secret plan", chats())
        assertTrue("the buttons are back", buttons(chats().single()).isNotEmpty())
        assertEquals("the channel without a sound", "silent_messages", chats().single().channelId)
    }

    @Test fun lockingRedrawsWithEveryAccountDisabled() {
        unlockedWithService()
        receive()
        service.accounts.forEach { it.setOption(Account.OPTION_DISABLED, true) }
        lockComes()
        assertHides(Regex("secret"), all())
    }

    @Test fun lockingRedrawsTheServiceNotification() {
        unlockedWithService()
        service.toggleForegroundService()
        val logOut = app.getString(R.string.log_out)
        fun shown() = buttons(shadowOf(manager).getNotification(NotificationService.FOREGROUND_NOTIFICATION_ID))
        assertTrue("on by default", logOut in shown())
        lockComes()
        assertFalse("while locked", logOut in shown())
        TestPin.unlock()
        idle()
        assertTrue("after unlocking", logOut in shown())
    }

    /** The new process has no message for it, so it cannot be redrawn without its text. */
    @Test fun aNotificationLeftFromAnEarlierProcessGoesWithTheLock() {
        unlockedWithService()
        lockComes()
        react() // drawn without its text, so the start of the next process leaves it
        PlannedAppLock.serviceStopped(service)
        assertEquals(1, chats().size)
        service = Service(app)
        unlockedWithService()
        assertEquals("not by unlocking", 1, chats().size)
        lockComes()
        assertEquals(0, chats().size)
    }

    /** It ended with Tatrak on screen, so no alarm was set; the new one starts locked. */
    @Test fun textsOfAProcessThatEndedUnlockedGoAsTheNextOneStarts() {
        unlockedWithService()
        receive()
        react()
        blogPost()
        PlannedAppLock.serviceStopped(service)
        assertShows("secret", chats() + blogs())
        PlannedAppLock.start(app)
        idle()
        assertHides(Regex("secret"), all())
        assertEquals("buttons", emptyList<String>(), chats().flatMap(::buttons))
        later()
        assertHides(Regex("secret"), all())
        assertShows("friend", blogs())
    }

    @Test fun aRestartWithoutAPinTakesNothingAway() {
        receive()
        blogPost()
        PlannedAppLock.start(app)
        later()
        assertShows("secret", chats() + blogs())
    }

    @Test fun changingTheChoiceRedrawsInSilence() {
        receive()
        PlannedAppLock.serviceStarted(service)
        choose("none")
        idle()
        assertNameless(chats())
        assertEquals("silent_messages", chats().single().channelId)
    }

    // --- a phone that sleeps

    private fun alarm() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms
        .singleOrNull { shadowOf(it.operation).savedIntent.component?.className == PlannedAppLock.alarm.name }

    private fun alarmIntent(): Intent {
        val alarm = alarm() ?: throw AssertionError("no alarm for the end of the auto-lock time")
        return shadowOf(alarm.operation).savedIntent
    }

    /** Time passes while the process sleeps, so its own timer does not run; Android wakes the receiver. */
    private fun alarmFires(intent: Intent = alarmIntent()) {
        PlannedAppLock.alarm.getDeclaredConstructor().newInstance().onReceive(app, intent)
        settle()
    }

    @Test fun theAlarmRedrawsWithTheServiceRunning() {
        unlockedWithService()
        receive()
        val alarm = alarm()
        assertNotNull("an alarm for the end of the auto-lock time", alarm)
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm!!.type)
        assertTrue("also in Doze", alarm.isAllowWhileIdle)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        assertShows("secret plan", chats())
        alarmFires()
        assertHides(Regex("secret"), all())
    }

    @Test fun theAlarmRemovesThemWithoutAService() {
        unlockedWithService()
        receive()
        blogPost()
        missedCall()
        PlannedAppLock.serviceStopped(service)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        alarmFires()
        assertEquals(emptyList<Notification>(), chats() + blogs())
        assertShows("friend", all().filter { it.channelId == "missed_calls" && it.flags and Notification.FLAG_GROUP_SUMMARY == 0 })
    }

    @Test fun anOldAlarmChangesNothingAfterUnlocking() {
        unlockedWithService()
        receive()
        val old = Intent(alarmIntent())
        lockComes()
        TestPin.unlock()
        idle()
        alarmFires(old)
        assertShows("secret plan", chats())
    }

    @Test fun aStoppedServiceDoesNotDetachTheNextOne() {
        val first = service
        service = Service(app)
        unlockedWithService()
        PlannedAppLock.serviceStopped(first)
        receive()
        lockComes()
        assertHides(Regex("secret"), all())
    }

    // --- buttons of an old copy: a watch, another app that keeps notifications

    @Test fun aReplyWhileLockedIsRefusedAndSaysSo() {
        TestPin.locked(app)
        PlannedAppLock.serviceStarted(service)
        val message = receive()
        command(reply(message))
        assertEquals(emptyList<Message>(), service.sent)
        val text = app.resources.getIdentifier("tatrak_lock_not_sent", "string", app.packageName)
        assertTrue("not implemented: the text of a refused reply", text != 0)
        assertShows(app.getString(text), chats())
        TestPin.unlock()
        command(reply(message))
        assertEquals("sent once unlocked", listOf("my answer"), service.sent.map { it.body })
    }

    @Test fun aReplyAndAReadMarkThatWaitedInTheQueueAreRefused() {
        unlockedWithService()
        val message = receive()
        val gate = holdQueue()
        command(reply(message), wait = false)
        command(intent(XmppConnectionService.ACTION_MARK_AS_READ), wait = false)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        gate.countDown()
        settle()
        assertEquals(emptyList<Message>(), service.sent)
        assertEquals(emptyList<String>(), service.readMarkers)
    }

    /** The user's own unlock right after it does not hide that the reply went nowhere. */
    @Test fun aRefusedReplySaysSoAlsoWhenTatrakIsOpenByThen() {
        unlockedWithService()
        val message = receive()
        lockComes()
        val gate = holdQueue()
        command(reply(message), wait = false)
        TestPin.unlock()
        idle()
        gate.countDown()
        settle()
        val text = app.getString(R.string.tatrak_lock_not_sent)
        assertEquals(emptyList<Message>(), service.sent)
        assertShows(text, chats())
        command(reply(message))
        assertEquals("sent once unlocked", listOf("my answer"), service.sent.map { it.body })
        assertHides(Regex(Regex.escape(text)), chats())
    }

    @Test fun theNoteOfARefusedReplyGoesWithItsNotification() {
        val text = app.getString(R.string.tatrak_lock_not_sent)
        fun refused() {
            TestPin.locked(app)
            command(reply(receive()))
            assertShows(text, chats())
        }
        fun newOne(how: String) {
            receive()
            assertEquals(how, emptyList<String>(), chats().flatMap(::content).filter { text in it })
            service.notificationService.clearMessages(chat)
        }
        refused()
        service.notificationService.clearMessages(chat)
        newOne("one chat cleared")
        refused()
        command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION).apply { removeExtra("uuid") })
        newOne("all cleared")
        TestPin.locked(app)
        val only = receive()
        command(reply(only))
        assertShows(text, chats())
        service.notificationService.clear(only)
        newOne("its last message removed")
        command(reply(only)) // without a notification there is nothing to say it on
        newOne("refused without a notification")
    }

    @Test fun markAsReadSnoozeAndLogOutWhileLockedChangeNothing() {
        TestPin.locked(app)
        receive()
        val buttons = listOf(
            intent(XmppConnectionService.ACTION_MARK_AS_READ),
            intent(XmppConnectionService.ACTION_SNOOZE),
            Intent(app, XmppConnectionService::class.java).setAction(XmppConnectionService.ACTION_TEMPORARILY_DISABLE),
        )
        buttons.forEach(::command)
        assertEquals("read", emptyList<String>(), service.readMarkers)
        assertFalse("snoozed", chat.isMuted)
        assertEquals("the notification stays", 1, chats().size)
        assertEquals("logged out", emptyList<Account>(), service.updated)
        assertTrue(service.accounts.all { it.isConnectionEnabled })
        TestPin.unlock()
        buttons.forEach(::command)
        assertEquals("read once unlocked", listOf(chat.uuid), service.readMarkers)
        assertTrue("snoozed once unlocked", chat.isMuted)
        assertFalse("logged out once unlocked", service.accounts.any { it.isConnectionEnabled })
    }

    /** A chat whose last line is the user's own quick reply is marked as read when its notification goes. */
    @Test fun dismissingWhileLockedMarksNothingAsRead() {
        fun dismissed(lock: Boolean): Message {
            val message = receive()
            command(reply(message))
            if (lock) lockComes()
            command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION))
            assertEquals("the notification went", 0, chats().size)
            return message
        }
        unlockedWithService()
        assertTrue("read without a lock", dismissed(lock = false).isRead)
        assertFalse("read while locked", dismissed(lock = true).isRead)
    }

    /** Whoever dismissed it did so under the lock; that the user has unlocked since does not make it read. */
    @Test fun aDismissalUnderTheLockMarksNothingAsReadAfterUnlocking() {
        unlockedWithService()
        val clear = intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION)
        val read = listOf(clear, Intent(clear).apply { removeExtra("uuid") }).map {
            val message = receive()
            command(reply(message))
            lockComes()
            val gate = holdQueue()
            command(it, wait = false)
            TestPin.unlock()
            gate.countDown()
            settle()
            assertEquals("the notification went", 0, chats().size)
            message.isRead
        }
        assertEquals("read: one chat, all chats", listOf(false, false), read)
    }

    /** The reply was still being encrypted when another message came: that one was not answered. */
    @Test fun aMessageThatCameDuringTheReplyIsNotReadByADismissal() {
        val clear = intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION)
        val read = listOf(clear, Intent(clear).apply { removeExtra("uuid") }).map {
            val answered = receive()
            val sending = SettableFuture.create<Void>()
            service.sending = sending
            command(reply(answered))
            val news = receive("news")
            sending.setFuture(Futures.immediateVoidFuture() as ListenableFuture<Void>)
            settle()
            assertShows("news", chats())
            command(it)
            service.sending = null
            assertEquals("the notification went", 0, chats().size)
            news.isRead
        }
        assertEquals("read: one chat, all chats", listOf(false, false), read)
    }

    /** The answered message was swiped away while the reply was sent: what came since is not answered. */
    @Test fun aMessageAfterASwipedAnsweredOneIsNotReadByADismissal() {
        val clear = intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION)
        val sending = SettableFuture.create<Void>()
        service.sending = sending
        command(reply(receive()))
        command(clear)
        val news = receive("news")
        sending.setFuture(Futures.immediateVoidFuture() as ListenableFuture<Void>)
        settle()
        assertShows("news", chats())
        command(clear)
        assertFalse(news.isRead)
    }

    /** A reply sent after a newer message came stands behind it in the chat, unread like it: it is no news to its author. */
    @Test fun theUnreadCountLeavesOutTheUsersOwnLateReply() {
        receive()
        receive("news")
        chat.add(Message(chat, "my answer", Message.ENCRYPTION_NONE, Message.STATUS_SEND).apply { markUnread() })
        assertEquals(2, chat.unreadCount())
    }

    @Test fun aReactionAfterTheAnsweredMessageDoesNotKeepItUnread() {
        val answered = receive()
        react()
        command(reply(answered))
        command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION))
        assertTrue(answered.isRead)
    }

    /** The answered message was retracted, or its notification swiped away before the reply was sent. */
    @Test fun aReplyAloneIsNoNotification() {
        choose("none")
        val other = service.chat(service.a, Jid.of("other@example.com"))
        repeat(2) { receive(chat = other) }
        fun assertOnlyTheOther(how: String) {
            assertEquals(how, listOf(true), chats().map { "2 messages" in content(it) })
            val summary = all().filter { it.channelId in MESSAGES && it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
            assertTrue("$how: ${summary.map(::content)}", summary.all { "2 messages" in content(it) })
        }
        val retracted = receive()
        command(reply(retracted))
        service.notificationService.clear(retracted)
        assertOnlyTheOther("retracted")
        val swiped = receive()
        val sending = SettableFuture.create<Void>()
        service.sending = sending
        command(reply(swiped))
        command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION))
        sending.setFuture(Futures.immediateVoidFuture() as ListenableFuture<Void>)
        settle()
        assertOnlyTheOther("swiped")
    }

    // --- Android drops most updates that come at once

    /**
     * Android's limit: about five updates a second, the others are dropped without an error; a removal and a notification
     * that is not shown yet always pass. Removing a group's summary removes the group, but since Android 16 there
     * is a second limit in the app's own process, which goes on taking those of the group as shown: only one removed by
     * name is new again. That limit lets a burst through and drops what follows it (seen on Android 17). Off until a test
     * sets [limited].
     */
    @Implements(NotificationManager::class)
    class SheddingManager : ShadowNotificationManager() {
        private val updates = ArrayDeque<Long>()
        private val known = HashSet<Pair<String?, Int>>()
        private val sent = ArrayDeque<Long>()

        @Implementation override fun notify(tag: String?, id: Int, notification: Notification) {
            if (notification.channelId == "delivery_failed") failures++
            val now = SystemClock.elapsedRealtime()
            if (!known.add(tag to id) && limited) {
                if (sent.count { it > now - 2000 && it < now } >= 5) return
                sent += now
            }
            if (limited && activeNotifications.any { it.tag == tag && it.id == id }) {
                updates.removeAll { it <= now - 1000 }
                if (updates.size >= 5) return
                updates += now
            }
            super.notify(tag, id, notification)
        }

        @Implementation override fun cancel(tag: String?, id: Int) {
            val gone = activeNotifications.firstOrNull { it.tag == tag && it.id == id }?.notification
            known -= tag to id
            super.cancel(tag, id)
            if (gone == null || gone.flags and Notification.FLAG_GROUP_SUMMARY == 0) return
            activeNotifications.filter { it.notification.group == gone.group }.forEach { super.cancel(it.tag, it.id) }
        }

        companion object {
            var limited = false
            /** How often a "not sent" was posted, also in place of one that is still shown. */
            var failures = 0
        }
    }

    private fun manyChats() {
        repeat(9) { receive("secret $it", service.chat(service.a, Jid.of("friend$it@example.com"))) }
        repeat(9) { blogPost("secret post $it", "item-$it") }
        idle()
        SheddingManager.limited = true
    }

    private fun later() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))

    private fun assertAllAreThere() = assertEquals("chats and posts", 9 to 9, chats().size to blogs().size)

    @Test fun noTextStaysWhenAndroidDropsUpdatesAtTheLock() {
        unlockedWithService()
        manyChats()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60_100))
        assertEquals("texts at the lock", emptyList<String>(), all().flatMap(::content).filter { "secret" in it })
        assertEquals("buttons at the lock", emptyList<String>(), chats().flatMap(::buttons))
        later()
        assertAllAreThere()
        assertHides(Regex("secret"), all())
        assertShows("friend", chats() + blogs())
    }

    @Test fun textsComeBackWhenAndroidDropsUpdatesAtTheUnlock() {
        unlockedWithService()
        manyChats()
        lockComes()
        later()
        TestPin.unlock()
        later()
        assertAllAreThere()
        assertShows("secret", chats() + blogs())
        chats().forEach { assertTrue("buttons: ${buttons(it)}", buttons(it).size >= 3) }
    }

    @Test fun noNameStaysWhenAndroidDropsUpdatesAtTheChoice() {
        unlockedWithService()
        manyChats()
        choose("none")
        idle()
        assertEquals("names at the choice", emptyList<String>(), (chats() + blogs()).flatMap(::content).filter { WHO in it })
        later()
        assertAllAreThere()
        assertNameless(chats() + blogs())
        assertHides(WHO, all())
    }

    /** One that went for good meanwhile does not come back with the others. */
    @Test fun aPostReadBeforeItsReturnStaysAway() {
        unlockedWithService()
        manyChats()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60_100))
        BlogAlerts.retain(app) { emptySet() }
        later()
        assertEquals("posts", 0, blogs().size)
    }

    /** The user takes the names away while a notification is being made, and Android drops its next updates. */
    @Test fun aChoiceMadeDuringARedrawLeavesNoName() {
        PlannedAppLock.serviceStarted(service)
        receive()
        blogPost()
        SheddingManager.limited = true
        repeat(3) { service.notificationService.updateNotification() } // no update passes any more
        service.notificationService.clearMessages(chat)
        BlogAlerts.retain(app) { emptySet() }
        service.afterReading = { choose("none") }
        receive()
        assertEquals("the chat was made as before", "none", PreferenceManager.getDefaultSharedPreferences(app).getString(CONTENT, null))
        idle()
        assertEquals("names in chats", emptyList<String>(), all().flatMap(::content).filter { WHO in it })
        later()
        assertNameless(chats())
        assertHides(WHO, all())
    }

    @Test fun aChoiceMadeDuringABlogPostLeavesNoName() {
        PlannedAppLock.serviceStarted(service)
        repeat(6) { receive("secret $it") }
        SheddingManager.limited = true
        repeat(3) { service.notificationService.updateNotification() }
        service.afterReading = { choose("none") }
        blogPost(context = service)
        idle()
        assertEquals("names in posts", emptyList<String>(), blogs().flatMap(::content).filter { WHO in it })
        later()
        assertNameless(blogs())
    }

    @Test fun noNameStaysOnMissedCallsWhenAndroidDropsUpdatesAtTheChoice() {
        PlannedAppLock.serviceStarted(service)
        repeat(9) { missedCall(service.chat(service.a, Jid.of("friend$it@example.com"))) }
        manyChats()
        choose("none")
        idle()
        assertEquals("names at the choice", emptyList<String>(), all().flatMap(::content).filter { WHO in it })
        later()
        assertEquals("calls", 9, calls().size)
        assertHides(WHO, all())
        calls().forEach { assertEquals("only the silent summary could sound", Notification.GROUP_ALERT_SUMMARY, it.groupAlertBehavior) }
    }

    /** What a missed call shows is the caller, or not; the text and the lock are nothing to it. */
    @Test fun missedCallsStayWhenOnlyTheTextIsHidden() {
        PlannedAppLock.serviceStarted(service)
        repeat(9) { missedCall(service.chat(service.a, Jid.of("friend$it@example.com"))) }
        SheddingManager.limited = true
        choose("name")
        idle()
        assertEquals(9, calls().size)
        assertShows("friend", calls())
    }

    /** The first account read it elsewhere while its notification was away; the other account still has it unread. */
    @Test fun aPostHandedToAnotherAccountBeforeItsReturnOpensThere() {
        unlockedWithService()
        manyChats()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60_100))
        fun shown(tag: String) = manager.activeNotifications.singleOrNull { it.tag == tag }
        val item = (0..8).map { "item-$it" }.first { shown(BlogAlerts.tag(friend.toString(), it)) == null }
        SheddingManager.limited = false
        blogPost(item = item, account = service.b, shown = true)
        later()
        val tap = shadowOf(shown(BlogAlerts.tag(friend.toString(), item))!!.notification.contentIntent).savedIntent
        assertTrue("opens under ${tap.action}", tap.action!!.startsWith(service.b.uuid))
    }

    @Test fun textsOfPostsThatAreGoneAreForgotten() {
        val texts = ReflectionHelpers.getField<Map<String, *>>(BlogAlerts, "shownTexts")
        BlogAlerts.retain(app) { emptySet() }
        blogPost(item = "read")
        blogPost(item = "unread")
        BlogAlerts.retain(app) { setOf(BlogAlerts.tag(friend.toString(), "unread")) }
        assertEquals("read ones", setOf(BlogAlerts.tag(friend.toString(), "unread")), texts.keys.toSet())
        repeat(200) {
            blogPost(item = "swiped-$it")
            manager.activeNotifications.filter { one -> one.tag?.endsWith("swiped-$it") == true }.forEach { one -> manager.cancel(one.tag, one.id) }
        }
        assertTrue("swiped away: ${texts.size}", texts.size <= 60)
        assertTrue("the shown one", BlogAlerts.tag(friend.toString(), "unread") in texts)
    }

    /** The service ends in the second between a removal and the return; the lock's alarm clears what is left. */
    @Test fun nothingComesBackFromAServiceThatEnded() {
        unlockedWithService()
        repeat(9) { missedCall(service.chat(service.a, Jid.of("friend$it@example.com"))) }
        manyChats()
        choose("none")
        idle()
        assertTrue("some wait for their return", chats().size < 9 && calls().size < 9)
        service.onDestroy()
        manager.cancelAll()
        SheddingManager.limited = false
        later()
        assertEquals("came back", emptyList<Notification>(), chats() + calls())
    }

    // --- a reply that is not sent, and nowhere to say so

    private val lockNote get() = app.getString(R.string.tatrak_lock_not_sent)
    private fun failures() = all().filter { it.channelId == "delivery_failed" }

    /** A notification an earlier process left has its reply field while the storage opens. */
    @Test fun aReplyWhileTheStorageOpensSaysThatItWasNotSent() {
        val reply = reply(receive())
        val database = service.databaseBackend
        service.databaseBackend = null
        command(reply)
        assertHides(WHO, failures())
        assertShows(app.resources.getQuantityString(R.plurals.some_messages_could_not_be_delivered, 1), failures())
        assertEquals(chat.uuid, shadowOf(failures().single().contentIntent).savedIntent.getStringExtra("conversationUuid"))
        TestPin.locked(app)
        command(reply)
        assertHides(WHO, failures())
        assertShows(lockNote, failures())
        TestPin.unlock()
        service.databaseBackend = database
        settle()
        assertEquals("sent after all", emptyList<Message>(), service.sent)
    }

    @Test fun aRefusedReplyWithoutItsNotificationStillSaysSo() {
        TestPin.locked(app)
        val message = receive()
        service.notificationService.clear(message)
        command(reply(message))
        assertEquals("the chat's notification", 0, chats().size)
        assertHides(WHO, failures())
        assertShows(lockNote, failures())
    }

    @Test fun aRefusedReplySaysSoWhenAndroidDropsTheUpdate() {
        TestPin.locked(app)
        val message = receive()
        SheddingManager.limited = true
        repeat(3) { service.notificationService.updateNotification() } // no update passes any more
        command(reply(message))
        later()
        assertTrue("said nowhere", all().any { n -> content(n).any { lockNote in it } })
    }

    @Test fun aReplyToAChatThatIsGoneSaysThatItWasNotSent() {
        val message = receive()
        service.chats.remove(chat)
        command(reply(message))
        assertEquals(emptyList<Message>(), service.sent)
        assertHides(WHO, failures())
    }

    /** The first one is still being encrypted or uploaded when the lock comes. */
    @Test fun anOlderReplyThatIsSentLateLeavesTheNoteOfARefusedOne() {
        unlockedWithService()
        val message = receive()
        val first = SettableFuture.create<Void>()
        service.sending = first
        command(reply(message))
        lockComes()
        command(reply(message))
        assertShows(lockNote, chats())
        first.setFuture(Futures.immediateVoidFuture() as ListenableFuture<Void>)
        settle()
        assertShows(lockNote, chats())
        TestPin.unlock()
        service.sending = null
        command(reply(message))
        assertHides(Regex(Regex.escape(lockNote)), chats())
    }

    /** The same with a watch, whose reply takes the notification away once it is sent. */
    @Test fun anOlderWatchReplyThatIsSentLateLeavesTheNoteOfARefusedOne() {
        unlockedWithService()
        val message = receive()
        val first = SettableFuture.create<Void>()
        service.sending = first
        command(reply(message, dismiss = true))
        lockComes()
        command(reply(message, dismiss = true))
        assertShows(lockNote, chats())
        later()
        first.setFuture(Futures.immediateVoidFuture() as ListenableFuture<Void>)
        settle()
        assertShows(lockNote, chats())
        TestPin.unlock()
        service.sending = null
        command(reply(message, dismiss = true))
        assertEquals("the later one was sent", emptyList<Notification>(), chats())
    }

    private fun notes() = all().filter { n -> content(n).any { lockNote in it } }

    @Test fun aReplySentAfterARefusedOneEndsWhatWasSaid() {
        unlockedWithService()
        val message = receive()
        lockComes()
        command(reply(message))
        TestPin.unlock()
        idle()
        command(reply(message))
        assertEquals("sent", 1, service.sent.size)
        later()
        assertEquals("said after it was sent", emptyList<Notification>(), notes())
        // and what was said without the chat's notification
        service.notificationService.clearMessages(chat)
        lockComes()
        command(reply(message))
        assertEquals("said on its own", 1, failures().size)
        TestPin.unlock()
        idle()
        command(reply(message, dismiss = true))
        assertEquals("sent", 2, service.sent.size)
        later()
        assertEquals("said after it was sent", emptyList<Notification>(), notes())
    }

    /** No key, or OpenKeychain wants to be asked, which a notification cannot do. */
    @Test fun aReplyThatCannotBeEncryptedSaysOnceThatItWasNotSent() {
        val message = receive()
        for (dismiss in listOf(false, true)) {
            manager.activeNotifications.filter { it.notification.channelId == "delivery_failed" }.forEach { manager.cancel(it.tag, it.id) }
            SheddingManager.failures = 0
            service.sending = Futures.immediateFailedFuture(IllegalStateException("secret reason"))
            command(reply(message, dismiss))
            later()
            assertEquals("said", 1, failures().size)
            assertEquals("posted", 1, SheddingManager.failures)
            assertHides(WHO, failures())
            assertShows(app.resources.getQuantityString(R.plurals.some_messages_could_not_be_delivered, 1), failures())
            assertEquals("the chat's notification stays", 1, chats().size)
            service.sending = null
            later()
            assertEquals("sent on its own", emptyList<Message>(), service.sent)
        }
        command(reply(message))
        assertEquals("said after it was sent", emptyList<Notification>(), failures())
    }

    /** The process that said it is gone: only Android still knows of the notification. */
    @Test fun aReplySentInANewProcessEndsWhatAnEarlierOneSaid() {
        val message = receive()
        for (dismiss in listOf(false, true)) {
            service.sending = Futures.immediateFailedFuture(IllegalStateException())
            command(reply(message, dismiss))
            assertEquals("said", 1, failures().size)
            ReflectionHelpers.getStaticField<MutableMap<String, Long>>(NotificationService::class.java, "failedReplies").clear()
            service.sending = null
            command(reply(message, dismiss))
            assertEquals("said after it was sent", emptyList<Notification>(), failures())
        }
    }

    @Test fun anOlderReplyThatIsSentLateLeavesTheWarningOfALaterOne() {
        val message = receive()
        val first = SettableFuture.create<Void>()
        service.sending = first
        command(reply(message))
        service.sending = Futures.immediateFailedFuture(IllegalStateException())
        command(reply(message))
        first.setFuture(Futures.immediateVoidFuture() as ListenableFuture<Void>)
        settle()
        assertEquals("said", 1, failures().size)
    }

    @Test fun theNoteOfARefusedReplyGoesWhenAndroidDropsTheUpdateAfterALaterOne() {
        unlockedWithService()
        val message = receive()
        lockComes()
        command(reply(message))
        TestPin.unlock()
        idle()
        assertEquals("said", 1, notes().size)
        SheddingManager.limited = true
        repeat(6) { service.notificationService.updateNotification() } // no update passes any more
        command(reply(message))
        assertEquals("sent", 1, service.sent.size)
        later()
        assertEquals("said after it was sent", emptyList<Notification>(), notes())
        assertEquals("the chat's notification stays", 1, chats().size)
    }

    /** A message that came after the answered one was not seen by whoever answered. */
    @Test fun anOlderWatchReplyThatIsSentLateReadsNothingThatCameAfterIt() {
        unlockedWithService()
        val message = receive()
        val first = SettableFuture.create<Void>()
        service.sending = first
        command(reply(message, dismiss = true))
        val news = receive("secret news")
        lockComes()
        command(reply(news, dismiss = true))
        first.setFuture(Futures.immediateVoidFuture() as ListenableFuture<Void>)
        settle()
        assertFalse("read", news.isRead)
        assertShows(lockNote, chats())
    }

    // --- OpenKeychain

    /** It was updated or killed, and Android bound its service again. */
    @Test fun aNewConnectionToOpenKeychainReplacesTheOneInUse() {
        val connection = OpenPgpServiceConnection(service, "org.sufficientlysecure.keychain")
        ReflectionHelpers.setField(XmppConnectionService::class.java, service, "pgpServiceConnection", connection)
        fun binder() = ReflectionHelpers.createNullProxy(IOpenPgpService2::class.java)
            .also { ReflectionHelpers.setField(connection, "mService", it) }
        fun used(): Any = ReflectionHelpers.getField(ReflectionHelpers.getField<Any>(service.pgpEngine, "api"), "mService")
        val first = binder()
        assertSame("the first one", first, used())
        assertSame("kept while the connection lasts", service.pgpEngine, service.pgpEngine)
        val second = binder()
        assertNotSame(first, second)
        assertSame("the second one", second, used())
    }

    // --- a reply goes to whom its notification shows

    private fun replyFields(chat: Conversation) = manager.activeNotifications.single { it.tag == chat.uuid }.notification.let { n ->
        (n.actions.orEmpty().toList().filter { it.remoteInputs != null }.map { it.actionIntent } +
            Notification.WearableExtender(n).actions.filter { it.remoteInputs != null }.map { it.actionIntent })
            .also { assertEquals("phone and watch", 2, it.size) }
    }

    private fun PendingIntent.answers() = shadowOf(this).savedIntent.getStringExtra("last_message_uuid")

    private fun whisper(chat: Conversation) = receive("secret whisper", chat) { counterpart = room.withResource("anna"); type = Message.TYPE_PRIVATE }

    @Test fun theReplyOfAnEndedServiceLeavesTheRecipientOfAShownReplyField() {
        val group = group()
        receive("secret news", group) { counterpart = room.withResource("anna") }
        val message = receive()
        val sending = SettableFuture.create<Void>()
        service.sending = sending
        command(reply(message))
        service.onDestroy()
        service = Service(app)
        service.chats += group
        val whisper = whisper(group)
        val fields = replyFields(group)
        assertEquals(listOf(whisper.uuid, whisper.uuid), fields.map { it.answers() })
        sending.setFuture(Futures.immediateVoidFuture() as ListenableFuture<Void>)
        idle()
        assertEquals("whom it answers", listOf(whisper.uuid, whisper.uuid), fields.map { it.answers() })
        command(Intent(shadowOf(fields[0]).savedIntent).also(::typed))
        assertEquals("sent to", listOf(Message.TYPE_PRIVATE to whisper.counterpart), service.sent.map { it.type to it.counterpart })
    }

    /** The user is still typing while a message to the whole room arrives. */
    @Test fun aNewMessageLeavesTheRecipientOfAShownReplyField() {
        val group = group()
        val whisper = whisper(group)
        val fields = replyFields(group)
        val news = receive("secret news", group) { counterpart = room.withResource("anna") }
        assertEquals("the new ones", listOf(news.uuid, news.uuid), replyFields(group).map { it.answers() })
        assertEquals("the one in use", listOf(whisper.uuid, whisper.uuid), fields.map { it.answers() })
    }

    @Test fun aReplyToAPrivateMessageThatIsGoneIsNotSentToTheRoom() {
        val group = group()
        val whisper = whisper(group)
        val reply = Intent(shadowOf(replyFields(group)[0]).savedIntent).also(::typed)
        group.remove(whisper)
        command(reply)
        assertEquals("sent", emptyList<Message>(), service.sent)
        assertHides(WHO, failures())
    }

    /** Retracted by its sender: the message stays as a placeholder, which is not private. */
    @Test fun aReplyToAPrivateMessageThatWasRetractedIsNotSentToTheRoom() {
        val group = group()
        val whisper = whisper(group)
        val replies = replyFields(group).map { Intent(shadowOf(it).savedIntent).also(::typed) }
        whisper.eraseContent()
        replies.forEach {
            SheddingManager.failures = 0
            command(it)
            assertEquals("sent", emptyList<Message>(), service.sent)
            assertEquals("said", 1, SheddingManager.failures)
            assertHides(WHO, failures())
        }
    }

    private class Occupant(val id: String? = null, val address: String? = null)

    /** Whether a reply to a private message of the first leaves while the second has its nickname. */
    private fun leaves(author: Occupant, present: Occupant): Boolean {
        val group = group()
        val whisper = whisper(group).apply {
            occupantId = author.id
            trueCounterpart = author.address?.let(Jid::of)
        }
        group.mucOptions.updateUser(MucOptions.User(
            group.mucOptions, whisper.counterpart, present.address?.let(Jid::of), present.id, Role.PARTICIPANT, Affiliation.NONE, emptySet()))
        val before = service.sent.size
        SheddingManager.failures = 0
        command(Intent(shadowOf(replyFields(group)[0]).savedIntent).also(::typed))
        val left = service.sent.size > before
        assertEquals("said", if (left) 0 else 1, SheddingManager.failures)
        if (left) assertEquals(Message.TYPE_PRIVATE to whisper.counterpart, service.sent.last().let { it.type to it.counterpart })
        return left
    }

    @Test fun aPrivateReplyIsNotSentToAnotherOccupantWithTheSameNickname() =
        assertFalse("sent", leaves(Occupant(id = "one"), present = Occupant(id = "two")))

    @Test fun aPrivateReplyIsNotSentToAnotherAddressWithTheSameNickname() =
        assertFalse("sent", leaves(Occupant(address = "anna@example.com"), present = Occupant(address = "eve@example.com")))

    @Test fun aPrivateReplyLeavesForTheSameOccupantAndWhenNothingTellsThemApart() {
        assertTrue("the same id", leaves(Occupant(id = "one"), present = Occupant(id = "one")))
        assertTrue("the same address", leaves(Occupant(address = "anna@example.com/phone"), present = Occupant(address = "anna@example.com")))
        assertTrue("no id then", leaves(Occupant(), present = Occupant(id = "two")))
        assertTrue("no id now", leaves(Occupant(id = "one"), present = Occupant()))
    }

    // --- a dismissal while the messages are still being loaded, and of a chat that is gone

    /** The messages of the storage, not loaded yet; [asked] opens once somebody waits for them. */
    private class Loading : CountDownLatch(1) {
        val asked = CountDownLatch(1)
        override fun await() { asked.countDown(); super.await() }
    }

    private fun backlog(chat: Conversation, call: Boolean) {
        val message = Message(chat, if (call) RtpSessionStatus(false, 0).toString() else "secret plan", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
        if (call) message.type = Message.TYPE_RTP_SESSION
        message.markUnread()
        chat.add(message)
        service.notificationService.pushFromBacklog(message)
    }

    private fun dismissedWhileLoading(action: String, call: Boolean, shown: () -> List<Notification>) {
        val other = service.chat(service.a, Jid.of("other-friend@example.com"))
        val loading = Loading()
        ReflectionHelpers.setField(service, "restoredFromDatabaseLatch", loading)
        command(intent(action), wait = false)
        assertTrue("the dismissal waits", loading.asked.await(15, TimeUnit.SECONDS))
        listOf(chat, other).forEach { backlog(it, call) }
        service.notificationService.finishBacklog()
        loading.countDown()
        settle()
        assertEquals("only the other chat's", 1, shown().size)
        assertShows("other-friend", shown())
    }

    @Test fun aNotificationDismissedWhileTheMessagesLoadStaysAway() =
        dismissedWhileLoading(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION, call = false, ::chats)

    @Test fun aMissedCallDismissedWhileTheMessagesLoadStaysAway() =
        dismissedWhileLoading(XmppConnectionService.ACTION_CLEAR_MISSED_CALL_NOTIFICATION, call = true, ::calls)

    /** What a start reads, without SQLCipher. */
    @Implements(value = DatabaseBackend::class, isInAndroidSdk = false)
    class Storage {
        @Implementation fun getConversations(status: Int) = CopyOnWriteArrayList(stored.keys)
        @Implementation fun getMessages(conversation: Conversation, limit: Int) = ArrayList(stored[conversation].orEmpty())
        @Implementation fun readRoster(account: Account) = emptyMap<Jid, Contact>()
        @Implementation fun updateMessage(message: Message, includeBody: Boolean) = true

        companion object {
            val stored = LinkedHashMap<Conversation, List<Message>>()
            private val backend by lazy { DatabaseBackend.isolated(ApplicationProvider.getApplicationContext(), "unused", ByteArray(0)) }
            @JvmStatic @Implementation fun getInstance(context: Context): DatabaseBackend = backend
        }
    }

    /** The first start only opens the storage and ends; the next one restores the messages, as the real service does. */
    private fun dismissedWhileStarting(intents: List<Intent>, between: () -> Unit = {}) {
        val starting = Service(app).apply { databaseBackend = null }
        intents.forEach { starting.onStartCommand(it, 0, 1) }
        starting.onDestroy()
        between()
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean("tatrak_index_cleanup_due", false).commit()
        ReflectionHelpers.callInstanceMethod<Unit>(XmppConnectionService::class.java, service, "restoreFromDatabase")
        val done = CountDownLatch(1)
        XmppConnectionService.DATABASE_READER.execute(done::countDown)
        assertTrue("restored", done.await(15, TimeUnit.SECONDS))
        settle()
    }

    private fun stored(vararg chats: Conversation) {
        Storage.stored.clear()
        for (one in chats) Storage.stored[one] = listOf(false, true).map { call ->
            Message(one, if (call) RtpSessionStatus(false, 0).toString() else "secret plan", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
                .apply { if (call) type = Message.TYPE_RTP_SESSION; markUnread() }
        }
    }

    @Test @Config(shadows = [Storage::class]) fun aNotificationDismissedWhileTheStorageOpensStaysAway() {
        val other = service.chat(service.a, Jid.of("other-friend@example.com"))
        stored(chat, other)
        TestPin.locked(app)
        dismissedWhileStarting(listOf(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION,
            XmppConnectionService.ACTION_CLEAR_MISSED_CALL_NOTIFICATION).map(::intent))
        assertEquals("chats and calls", 1 to 1, chats().size to calls().size)
        assertShows("other-friend", chats() + calls())
        assertEquals("read", emptyList<String>(), service.readMarkers)
        assertFalse("read", Storage.stored.getValue(chat).any { it.isRead })
        // once: what comes later is shown
        receive()
        missedCall()
        assertEquals("chats and calls", 2 to 2, chats().size to calls().size)
    }

    @Test @Config(shadows = [Storage::class]) fun allNotificationsDismissedWhileTheStorageOpensStayAway() {
        stored(chat, service.chat(service.a, Jid.of("other-friend@example.com")))
        dismissedWhileStarting(listOf(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION).apply { removeExtra("uuid") }))
        assertEquals("chats and calls", 0 to 2, chats().size to calls().size)
        service.notificationService.clearMissedCalls()
        dismissedWhileStarting(listOf(intent(XmppConnectionService.ACTION_CLEAR_MISSED_CALL_NOTIFICATION).apply { removeExtra("uuid") }))
        assertEquals("chats and calls", 2 to 0, chats().size to calls().size)
        // once: a later start shows them all
        manager.cancelAll()
        service = Service(app)
        stored(service.chat(service.a, friend), service.chat(service.a, Jid.of("other-friend@example.com")))
        dismissedWhileStarting(emptyList())
        assertEquals("chats and calls", 2 to 2, chats().size to calls().size)
    }

    /** The user's own quick reply is the last line, so a dismissal reads the chat; not one under the lock, also when it is open by then. */
    @Test @Config(shadows = [Storage::class]) fun aDismissalWhileTheStorageOpensKeepsWhetherTatrakWasLocked() {
        stored()
        unlockedWithService()
        val clear = intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION)
        fun read(lock: Boolean, dismissal: Intent): Boolean {
            val message = receive()
            command(reply(message))
            if (lock) lockComes()
            dismissedWhileStarting(listOf(dismissal)) { TestPin.unlock() }
            assertEquals("the notification went", 0, chats().size)
            return message.isRead
        }
        for (dismissal in listOf(clear, Intent(clear).apply { removeExtra("uuid") })) {
            assertTrue("read without a lock", read(lock = false, dismissal))
            assertFalse("read while locked", read(lock = true, dismissal))
        }
    }

    /** Archived on another device: only the notification is left of it here. */
    @Test fun dismissingTheNotificationOfAnArchivedChatLeavesTheOthers() {
        val other = service.chat(service.a, Jid.of("other-friend@example.com"))
        for (one in listOf(chat, other)) {
            receive(chat = one)
            missedCall(one)
        }
        service.chats.remove(chat)
        command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION))
        command(intent(XmppConnectionService.ACTION_CLEAR_MISSED_CALL_NOTIFICATION))
        assertEquals("chats and calls", 1 to 1, chats().size to calls().size)
        assertShows("other-friend", chats() + calls())
        service.notificationService.updateNotification()
        assertEquals("drawn again", 1, chats().size)
    }

    // --- notifications of an earlier process next to the own ones

    private fun summary() = manager.activeNotifications.singleOrNull { it.id == NotificationService.NOTIFICATION_ID && it.tag == null }?.notification

    @Test fun openingAChatLeavesTheReactionOfAnEarlierProcessInAnother() {
        react()
        service = Service(app)
        val other = service.chat(service.a, Jid.of("other-friend@example.com"))
        receive(chat = other)
        assertEquals(2, chats().size)
        service.notificationService.clear(other)
        assertEquals("opened", 1, chats().size)
        assertHides(Regex("other-friend"), all())
        val last = receive(chat = other)
        service.notificationService.clear(last)
        assertEquals("its last message removed", 1, chats().size)
        service.notificationService.updateNotification()
        assertEquals("drawn again", 1, chats().size)
    }

    @Test fun theSummaryDoesNotOpenAChatThatWasCleared() {
        val other = service.chat(service.a, Jid.of("other-friend@example.com"))
        react()
        react(other)
        fun target() = shadowOf(summary()!!.contentIntent).savedIntent.getStringExtra("conversationUuid")
        assertEquals("the last one", other.uuid, target())
        service = Service(app)
        service.notificationService.clear(other)
        assertEquals(1, chats().size)
        assertNotEquals("the summary opens the cleared chat", other.uuid, target())
        assertHides(Regex("other-friend"), all())
    }

    private fun assertSummaryIsForAll() {
        val summary = checkNotNull(summary()) { "no summary" }
        assertEquals("opens", null, shadowOf(summary.contentIntent).savedIntent.getStringExtra("conversationUuid"))
        assertHides(Regex("friend|secret|\\d"), listOf(summary))
    }

    /** Its messages are not known here, so the summary neither counts nor names only the others. */
    @Test fun theSummaryDoesNotLeaveOutTheReactionOfAnEarlierProcess() {
        react()
        service = Service(app)
        val others = listOf("other-friend", "third-friend").map { service.chat(service.a, Jid.of("$it@example.com")) }
        receive(chat = others[0])
        assertSummaryIsForAll()
        receive(chat = others[1])
        assertSummaryIsForAll()
        service.notificationService.clear(others[0])
        assertEquals(2, chats().size)
        assertSummaryIsForAll()
        manager.cancel(chat.uuid, NotificationService.NOTIFICATION_ID)
        command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION))
        assertEquals("only the own one is left", others[1].uuid, shadowOf(summary()!!.contentIntent).savedIntent.getStringExtra("conversationUuid"))
    }

    /** Android removes a swiped notification before it tells of it. */
    @Test fun swipingTheReactionsOfAnEarlierProcessRepairsTheirSummary() {
        val other = service.chat(service.a, Jid.of("other-friend@example.com"))
        react()
        react(other)
        service = Service(app)
        fun swipe(chat: Conversation) {
            manager.cancel(chat.uuid, NotificationService.NOTIFICATION_ID)
            command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION).putExtra("uuid", chat.uuid))
        }
        swipe(other)
        assertEquals("the other one stays", listOf(chat.uuid), manager.activeNotifications.mapNotNull { it.tag })
        assertSummaryIsForAll()
        swipe(chat)
        assertEquals("the summary went with the last one", null, summary())
    }

    // --- a service that ended while its work went on

    @Test fun workOfAServiceThatEndedLeavesTheNotificationsOfTheNextOne() {
        receive()
        missedCall()
        val old = service
        val oldQueue = queue
        val gate = holdQueue()
        command(intent(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION), wait = false)
        command(intent(XmppConnectionService.ACTION_CLEAR_MISSED_CALL_NOTIFICATION), wait = false)
        old.onDestroy()
        service = Service(app)
        receive("secret news")
        missedCall()
        gate.countDown()
        val done = CountDownLatch(1)
        oldQueue.execute(done::countDown)
        assertTrue(done.await(15, TimeUnit.SECONDS))
        idle()
        assertEquals("chats and calls", 1 to 1, chats().size to calls().size)
        service.notificationService.clear(chat)
        assertEquals("cleared", emptyList<Notification>(), chats() + calls())
        listOf(false, true).forEach { call ->
            val message = Message(chat, if (call) RtpSessionStatus(false, 0).toString() else "old", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
            if (call) message.type = Message.TYPE_RTP_SESSION
            message.markUnread()
            old.notificationService.pushFromBacklog(message)
        }
        old.notificationService.finishBacklog()
        assertEquals("posted by the old one", emptyList<Notification>(), chats() + calls())
    }

    /** The first account read it elsewhere; Android drops the update that makes it open under the other one. */
    @Test fun aShownPostHandedToAnotherAccountOpensThereWhenAndroidDropsTheUpdate() {
        blogPost(item = "item-1")
        SheddingManager.limited = true
        repeat(6) { blogPost(item = "item-1", shown = true) } // no update passes any more
        blogPost(item = "item-1", account = service.b, shown = true)
        later()
        val tag = BlogAlerts.tag(friend.toString(), "item-1")
        val tap = shadowOf(manager.activeNotifications.single { it.tag == tag }.notification.contentIntent).savedIntent
        assertTrue("opens under ${tap.action}", tap.action!!.startsWith(service.b.uuid))
    }

    private companion object {
        const val CONTENT = "tatrak_notification_content"
        const val PICTURE = "<picture>"
        val MESSAGES = setOf("messages", "silent_messages")
        /** The names and addresses of the fixtures, their texts, avatars and shortcuts. */
        val WHO = Regex("friend|example\\.com|room|anna|alice|secret|👍|$PICTURE|^shortcut ")
    }
}
