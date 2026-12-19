package am.cyberhayq.chat.scheduled

import am.cyberhayq.chat.storage.DatabaseStorage
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.AlarmManagerCompat
import eu.siacs.conversations.Config
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.receiver.SystemEventReceiver
import eu.siacs.conversations.ui.ConversationsActivity

/** One wall-clock alarm for the earliest scheduled message still ahead. */
object ScheduledAlarm {
    const val ACTION = "am.cyberhayq.chat.SEND_SCHEDULED"
    const val REQUEST_CODE = 0x5C4E

    /** From the receiver (exact-alarm permission changed): reads the table itself. */
    @JvmStatic
    fun reconcile(context: Context) {
        if (!DatabaseStorage.isReady()) return
        try {
            val store = ScheduledStore { DatabaseBackend.getInstance(context).writableDatabase }
            reconcile(context, store.nextAlarm(System.currentTimeMillis()))
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "unable to reconcile the scheduled messages alarm", e)
        }
    }

    internal fun reconcile(context: Context, next: ScheduledStore.Row?) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val operation = PendingIntent.getBroadcast(
            context, REQUEST_CODE, Intent(context, SystemEventReceiver::class.java).setAction(ACTION), FLAGS,
        )
        if (next == null) {
            alarms.cancel(operation)
            operation.cancel()
            return
        }
        if (AlarmManagerCompat.canScheduleExactAlarms(alarms)) {
            val show = PendingIntent.getActivity(
                context,
                REQUEST_CODE,
                Intent(context, ConversationsActivity::class.java)
                    .setAction(ConversationsActivity.ACTION_VIEW_CONVERSATION)
                    .putExtra(ConversationsActivity.EXTRA_CONVERSATION, next.conversation),
                FLAGS,
            )
            try {
                AlarmManagerCompat.setAlarmClock(alarms, next.nextAttempt, show, operation)
                return
            } catch (e: SecurityException) {
                Log.d(Config.LOGTAG, "exact alarm refused, scheduling an inexact one", e)
            }
        }
        AlarmManagerCompat.setAndAllowWhileIdle(alarms, AlarmManager.RTC_WAKEUP, next.nextAttempt, operation)
    }

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
}
