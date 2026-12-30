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
    /**
     * One reading, for everything that is drawn together: the choice and the lock may change meanwhile, and a mark must
     * tell what its notification really shows. [name] stands for addresses and avatars too, and the lock hides none of
     * them; [buttons] are reply, mark as read and the like, and without a name nobody knows what they act on.
     */
    class Allowed internal constructor(@JvmField val name: Boolean, @JvmField val text: Boolean, @JvmField val buttons: Boolean) {
        /** For notifications that have no text and no such buttons: only the name makes them stale. */
        fun nameOnly() = Allowed(name, text = false, buttons = false)

        /** Notes on a notification what it was allowed to show, for [removeStale]. */
        fun mark(extras: Bundle) = extras.putString(DRAWN_FOR, toString())

        override fun toString() = "$name $text $buttons"
    }

    @JvmStatic fun allowed(context: Context): Allowed {
        val choice = AppSettings(context).notificationContent
        val name = choice != AppSettings.NOTIFICATION_CONTENT_NONE
        val text = !Config.HIDE_MESSAGE_TEXT_IN_NOTIFICATION && choice == AppSettings.NOTIFICATION_CONTENT_ALL && AppLock.admitsText()
        return Allowed(name, text, buttons = name && !AppLock.locked())
    }

    @JvmStatic fun showsName(context: Context) = allowed(context).name

    private const val DRAWN_FOR = "tatrak_drawn_for"

    /**
     * After a redraw: Android silently drops the updates beyond about five a second, but never a removal or a new
     * notification. So those with [id] still drawn for something else than [now] go at once, and the caller posts them again after
     * [RETURN_MS], when the removal is surely through. Returns their tags; a group's summary has none. It takes the group
     * along, so then the others are removed by name first: one that only went with the group still counts as shown in
     * Android 16's NotificationManager, and its return would be dropped as an update.
     */
    @JvmStatic @JvmOverloads fun removeStale(context: Context, id: Int, now: Allowed = allowed(context)): Set<String?> = try {
        val manager = context.getSystemService(NotificationManager::class.java)
        val shown = manager.activeNotifications.filter { it.id == id }
        val stale = shown.filter { one -> one.notification.extras.getString(DRAWN_FOR).let { it != null && it != now.toString() } }
        (if (stale.any { it.tag == null }) shown.sortedBy { it.tag == null } else stale)
            .mapTo(LinkedHashSet()) { it.tag }
            .onEach { manager.cancel(it, id) }
    } catch (e: RuntimeException) {
        Log.w(Config.LOGTAG, "could not remove stale notifications", e)
        emptySet()
    }

    const val RETURN_MS = 1000L
}
