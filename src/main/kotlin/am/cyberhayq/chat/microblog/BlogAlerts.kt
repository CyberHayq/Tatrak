package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.notifications.NotificationContent
import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.ui.settings.appLanguageContext
import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationChannelGroupCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.xmpp.Jid
import java.util.concurrent.ConcurrentHashMap

/**
 * Notifications for new posts of followed authors: one per post, by tag, in one group whose summary
 * alone sounds. [BlogFeedCache] decides from storage what to post and what to keep.
 */
internal object BlogAlerts {
    /** The global switch in the default shared preferences; off when absent. */
    const val KEY = "tatrak_blog_alerts"
    const val CHANNEL = "tatrak_blog_posts"
    // NotificationService ids are multiples of 1024 * 1024.
    private const val ID = 0xB106
    private const val CHATS = "chats"
    /** Android shows no more of one app. */
    private const val MOST_SHOWN = 50

    /** How many Blogs pages are resumed; a post found meanwhile raises nothing. Written on the main thread. */
    @Volatile var openPages = 0

    /**
     * By tag, the author's name and the text of a shown notification that may have to hide them for a while.
     * shortcut: only in memory, so after the process ends such a notification stays without its text; read it from
     * [BlogFeedCache] if that matters.
     */
    private val shownTexts = ConcurrentHashMap<String, Pair<String, String?>>()

    /** By tag, how to post again the ones [redraw] had to remove for a moment. */
    private val returning = ConcurrentHashMap<String, (NotificationContent.Allowed) -> Notification>()

    fun enabled(context: Context): Boolean = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, false)

    fun tag(publisher: String, item: String): String = "$publisher\n$item"

    /**
     * Notifies of [rows], [publisher]'s new posts of one read, newest first, which open under [account].
     * With [shown] they replace, in silence, the notifications another account raised. Any thread.
     */
    @Synchronized fun post(context: Context, account: Account, publisher: String, rows: List<BlogFeedCache.Row>, shown: Boolean = false) {
        if (openPages > 0 && !shown) return
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            val texts = appLanguageContext(context)
            val manager = NotificationManagerCompat.from(context)
            // Made again before each post, so their names follow the app language.
            manager.createNotificationChannelGroup(
                NotificationChannelGroupCompat.Builder(CHATS).setName(texts.getString(R.string.notification_group_messages)).build(),
            )
            manager.createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(texts.getString(R.string.tatrak_blog_alerts_channel)).setGroup(CHATS).build(),
            )
            val author = Jid.of(publisher)
            val name = account.roster.getContact(author).displayName
            val allowed = NotificationContent.allowed(context)
            // Those swiped away; not before there are more than can be shown, as Android lists a new one with a delay.
            if (shownTexts.size > MOST_SHOWN) keepTexts(manager.activeNotifications.filter { it.id == ID }.mapNotNull { it.tag })
            val moved = HashMap<String, Pair<PendingIntent, (NotificationContent.Allowed) -> Notification>>()
            for (row in rows.asReversed()) {
                val tag = tag(publisher, row.itemId)
                // The action tells the pending intents apart, which extras do not.
                val open = PostActivity.intent(context, PostLink.Item(author, row.itemId), account.uuid).setAction("${account.uuid}\n$tag")
                shownTexts[tag] = name to (row.title ?: row.body?.lineSequence()?.first())
                val tap = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                returning.remove(tag) // it would open under the account before
                val time = System.currentTimeMillis()
                val draw = { now: NotificationContent.Allowed -> alert(context, now, tag, tap, time) }
                manager.notify(tag, ID, draw(allowed))
                if (shown) moved[tag] = tap to draw
            }
            // Only the summary sounds.
            if (!shown) return manager.notify(ID, builder(context).setGroupSummary(true).build())
            // Android drops updates beyond about five a second: one that would still open under the account before goes.
            val old = manager.activeNotifications.filter { it.id == ID }.associate { it.tag to it.notification.contentIntent }
            val stale = moved.filter { (tag, new) -> tag in old && old[tag] != new.first }
            stale.keys.forEach { manager.cancel(it, ID) }
            returnLater(context, stale.mapValues { it.value.second })
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "could not notify about blog posts", e)
        }
    }

    private fun keepTexts(active: List<String>) = shownTexts.keys.retainAll(active.toSet() + returning.keys)

    private fun alert(
        context: Context, allowed: NotificationContent.Allowed, tag: String, tap: PendingIntent?, time: Long, title: CharSequence? = null,
    ): Notification {
        val texts = appLanguageContext(context)
        val (name, text) = shownTexts[tag] ?: (null to null)
        return builder(context)
            .setContentTitle((name ?: title).takeIf { allowed.name } ?: texts.getString(R.string.app_name))
            .setContentText(text.takeIf { allowed.text } ?: texts.getString(R.string.tatrak_blog_alerts_hidden))
            .setAutoCancel(true)
            .setContentIntent(tap)
            .setWhen(time)
            .apply { allowed.mark(extras) }
            .build()
    }

    /** Draws the shown ones again, in silence, after what they may show has changed. */
    @Synchronized fun redraw(context: Context) {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            val manager = NotificationManagerCompat.from(context)
            val active = manager.activeNotifications.filter { it.id == ID && it.tag != null }
            keepTexts(active.map { it.tag })
            val drawn = active.associate { shown ->
                val old = shown.notification
                shown.tag to { allowed: NotificationContent.Allowed ->
                    alert(context, allowed, shown.tag, old.contentIntent, old.`when`, old.extras.getCharSequence(Notification.EXTRA_TITLE))
                }
            }
            val allowed = NotificationContent.allowed(context)
            for ((tag, draw) in drawn) manager.notify(tag, ID, draw(allowed))
            val removed = NotificationContent.removeStale(context, ID)
            returnLater(context, drawn.filterKeys { it in removed })
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "could not redraw blog post notifications", e)
        }
    }

    /** An update may be dropped, a new notification is not: the removed ones are posted once their removal is through. */
    private fun returnLater(context: Context, removed: Map<String, (NotificationContent.Allowed) -> Notification>) {
        if (removed.isEmpty()) return
        returning += removed
        Handler(Looper.getMainLooper()).postDelayed({ postReturning(context) }, NotificationContent.RETURN_MS)
    }

    @Synchronized private fun postReturning(context: Context) {
        try {
            val allowed = NotificationContent.allowed(context)
            for (tag in returning.keys) returning.remove(tag)?.let { NotificationManagerCompat.from(context).notify(tag, ID, it(allowed)) }
        } catch (e: RuntimeException) { // the permission may be gone by now, too
            Log.w(Config.LOGTAG, "could not post blog notifications again", e)
        }
    }

    /** Removes the notifications whose [tag] is not among those [wanted] returns of the shown ones, asked only when there are any, and the summary with the last one. */
    fun retain(context: Context, wanted: (List<String>) -> Set<String>) {
        try {
            val manager = NotificationManagerCompat.from(context)
            val active = manager.activeNotifications.filter { it.id == ID }
            val shown = (active.mapNotNull { it.tag } + returning.keys).distinct()
            if (active.isEmpty() && shown.isEmpty()) return
            val tags = wanted(shown)
            val (kept, gone) = shown.partition { it in tags }
            gone.forEach { returning.remove(it); shownTexts.remove(it); manager.cancel(it, ID) }
            if (kept.isEmpty()) manager.cancel(ID)
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "could not remove blog post notifications", e)
        }
    }

    private fun builder(context: Context) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_app_icon_notification)
        .setColor(ContextCompat.getColor(context, R.color.tatrak_accent_blue_primary))
        .setGroup(CHANNEL)
        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
}
