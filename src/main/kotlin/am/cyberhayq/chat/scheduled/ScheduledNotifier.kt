package am.cyberhayq.chat.scheduled

import am.cyberhayq.chat.notifications.NotificationContent
import am.cyberhayq.chat.ui.settings.appLanguageContext
import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.ui.ConversationsActivity
import eu.siacs.conversations.ui.TrustKeysActivity
import eu.siacs.conversations.ui.XmppActivity
import eu.siacs.conversations.xmpp.Jid

/** Notifications about scheduled messages, on the delivery-failed channel, one per row (tag = row uuid). */
internal object ScheduledNotifier {
    // NotificationService ids are multiples of 1024 * 1024; the row uuid tag keeps these apart anyway.
    private const val ID = 0x5C4E
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun blocked(context: Context, row: ScheduledStore.Row, name: CharSequence) {
        val text = appLanguageContext(context)
        val open = Intent(context, ConversationsActivity::class.java)
            .setAction(ConversationsActivity.ACTION_VIEW_CONVERSATION)
            .putExtra(ConversationsActivity.EXTRA_CONVERSATION, row.conversation)
        post(
            context, row.uuid,
            if (NotificationContent.showsName(context)) text.getString(R.string.tatrak_scheduled_not_sent, name)
            else text.getString(R.string.tatrak_scheduled_not_sent_nameless),
            text.getString(R.string.tatrak_scheduled_not_sent_text),
            PendingIntent.getActivity(context, row.uuid.hashCode(), open, FLAGS),
        )
    }

    /** Handed over to trusted devices only, next to an undecided key; opens the trust screen as `TrustKeysGate` does. */
    fun sentWithNewKey(context: Context, row: ScheduledStore.Row, conversation: Conversation, targets: Collection<Jid>, ownKey: Boolean) {
        val text = appLanguageContext(context)
        val trust = Intent(context, TrustKeysActivity::class.java)
            .putExtra("contacts", targets.map(Jid::toString).toTypedArray())
            .putExtra(XmppActivity.EXTRA_ACCOUNT, conversation.account.jid.asBareJid().toString())
            .putExtra("conversation", conversation.uuid)
        val name = conversation.name
        val named = NotificationContent.showsName(context)
        post(
            context, row.uuid,
            if (named) text.getString(R.string.tatrak_scheduled_sent, name)
            else text.getString(R.string.tatrak_scheduled_sent_nameless),
            if (ownKey) text.getString(R.string.tatrak_scheduled_new_key_own)
            else if (named) text.getString(R.string.tatrak_scheduled_new_key_contact, name)
            else text.getString(R.string.tatrak_scheduled_new_key_nameless),
            PendingIntent.getActivity(context, row.uuid.hashCode(), trust, FLAGS),
        )
    }

    fun cancel(context: Context, uuid: String) = NotificationManagerCompat.from(context).cancel(uuid, ID)

    private fun post(context: Context, tag: String, title: String, body: String, intent: PendingIntent) {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val notification = NotificationCompat.Builder(context, "delivery_failed")
            .setSmallIcon(R.drawable.ic_error_24dp)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(intent)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(tag, ID, notification)
        } catch (e: RuntimeException) {
            Log.d(Config.LOGTAG, "unable to post a scheduled message notification", e)
        }
    }
}
