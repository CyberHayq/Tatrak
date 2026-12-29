package am.cyberhayq.chat.notifications

import am.cyberhayq.chat.lock.AppLock
import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.Config

/** What a notification may show now: the lesser of the user's choice and what the app lock lets through. Any thread. */
object NotificationContent {
    private fun choice(context: Context) = AppSettings(context).notificationContent

    /** Names, addresses and avatars. The lock hides none of them. */
    @JvmStatic fun showsName(context: Context) = choice(context) != AppSettings.NOTIFICATION_CONTENT_NONE

    @JvmStatic fun showsText(context: Context) = !Config.HIDE_MESSAGE_TEXT_IN_NOTIFICATION &&
        choice(context) == AppSettings.NOTIFICATION_CONTENT_ALL && AppLock.admitsText()

    /** Reply, mark as read and the like on a message; without a name nobody knows what they act on. */
    @JvmStatic fun hasButtons(context: Context) = showsName(context) && !AppLock.locked()

    private const val DRAWN_FOR = "tatrak_drawn_for"

    private fun now(context: Context) = "${showsName(context)} ${showsText(context)} ${hasButtons(context)}"

    /** Notes on a notification what it was allowed to show, for [removeStale]. */
    @JvmStatic fun mark(context: Context, extras: Bundle) = extras.putString(DRAWN_FOR, now(context))

    /**
     * After a redraw: Android silently drops the updates beyond about five a second, but never a removal or a new
     * notification. So those with [id] still drawn for something else go at once, and the caller posts them again after
     * [RETURN_MS], when the removal is surely through. Returns their tags; a group's summary has none. It takes the group
     * along, so then the others are removed by name first: one that only went with the group still counts as shown in
     * Android 16's NotificationManager, and its return would be dropped as an update.
     */
    @JvmStatic fun removeStale(context: Context, id: Int): Set<String?> = try {
        val manager = context.getSystemService(NotificationManager::class.java)
        val now = now(context)
        val shown = manager.activeNotifications.filter { it.id == id }
        val stale = shown.filter { one -> one.notification.extras.getString(DRAWN_FOR).let { it != null && it != now } }
        (if (stale.any { it.tag == null }) shown.sortedBy { it.tag == null } else stale)
            .mapTo(LinkedHashSet()) { it.tag }
            .onEach { manager.cancel(it, id) }
    } catch (e: RuntimeException) {
        Log.w(Config.LOGTAG, "could not remove stale notifications", e)
        emptySet()
    }

    const val RETURN_MS = 1000L
}
