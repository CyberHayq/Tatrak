package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.ui.settings.appLanguageContext
import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationChannelGroupCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.xmpp.Jid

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

    /** How many Blogs pages are resumed; a post found meanwhile raises nothing. Written on the main thread. */
    @Volatile var openPages = 0

    fun enabled(context: Context): Boolean = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, false)

    fun tag(publisher: String, item: String): String = "$publisher\n$item"

    /**
     * Notifies of [rows], [publisher]'s new posts of one read, newest first, which open under [account].
     * With [shown] they replace, in silence, the notifications another account raised. Any thread.
     */
    fun post(context: Context, account: Account, publisher: String, rows: List<BlogFeedCache.Row>, shown: Boolean = false) {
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
            val hidden = texts.getString(R.string.tatrak_blog_alerts_hidden)
            val hide = AppSettings(context).isHideNotificationText
            val author = Jid.of(publisher)
            val name = account.roster.getContact(author).displayName
            for (row in rows.asReversed()) {
                val tag = tag(publisher, row.itemId)
                // The action tells the pending intents apart, which extras do not.
                val open = PostActivity.intent(context, PostLink.Item(author, row.itemId), account.uuid).setAction("${account.uuid}\n$tag")
                val notification = builder(context)
                    .setContentTitle(name)
                    .setContentText(if (hide) hidden else row.title ?: row.body?.lineSequence()?.first() ?: hidden)
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                    .build()
                manager.notify(tag, ID, notification)
            }
            // Only the summary sounds.
            if (!shown) manager.notify(ID, builder(context).setGroupSummary(true).build())
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "could not notify about blog posts", e)
        }
    }

    /** Removes the notifications whose [tag] is not among those [wanted] returns of the shown ones, asked only when there are any, and the summary with the last one. */
    fun retain(context: Context, wanted: (List<String>) -> Set<String>) {
        try {
            val manager = NotificationManagerCompat.from(context)
            val active = manager.activeNotifications.filter { it.id == ID }
            if (active.isEmpty()) return
            val shown = active.mapNotNull { it.tag }
            val tags = wanted(shown)
            val (kept, gone) = shown.partition { it in tags }
            gone.forEach { manager.cancel(it, ID) }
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
