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
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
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
import eu.siacs.conversations.R
import eu.siacs.conversations.crypto.axolotl.AxolotlService
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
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
import im.conversations.android.xmpp.model.reactions.Reactions
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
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

    private fun missedCall() {
        val call = Message(chat, RtpSessionStatus(false, 0).toString(), Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
        call.type = Message.TYPE_RTP_SESSION
        chat.add(call)
        service.notificationService.pushMissedCallNow(call)
    }

    private fun react() {
        val own = Message(chat, "secret question", Message.ENCRYPTION_NONE, Message.STATUS_SEND_RECEIVED).also(chat::add)
        val packet = Stanza().apply {
            type = Stanza.Type.CHAT
            from = friend
            addExtension(Reactions.to(own.uuid)).addExtension(ReactionElement("👍"))
        }
        service.a.xmppConnection.getManager(ReactionManager::class.java).processReactions(packet, friend, null)
    }

    private fun blogPost(title: String = "secret post", item: String = "item-1") = BlogAlerts.post(
        app, service.a, friend.toString(),
        listOf(BlogFeedCache.Row(friend.toString(), item, null, title, "secret body", 1, 1)),
    )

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
        .putExtra("dismiss_notification", dismiss).putExtra("last_message_uuid", to.uuid).also {
            RemoteInput.addResultsToIntent(
                arrayOf(RemoteInput.Builder("text_reply").build()), it, Bundle().apply { putCharSequence("text_reply", "my answer") })
        }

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

        companion object { var limited = false }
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

    private companion object {
        const val CONTENT = "tatrak_notification_content"
        const val PICTURE = "<picture>"
        val MESSAGES = setOf("messages", "silent_messages")
        /** The names and addresses of the fixtures, their texts, avatars and shortcuts. */
        val WHO = Regex("friend|example\\.com|room|anna|alice|secret|👍|$PICTURE|^shortcut ")
    }
}
