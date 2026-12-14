package am.cyberhayq.chat.ui.chat

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.preference.PreferenceManager
import am.cyberhayq.chat.ui.profile.ProfileTimeZone
import am.cyberhayq.chat.ui.theme.rememberPreference
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.services.XmppConnectionService
import java.time.ZoneId

object ContactLocalTime {
    const val ALWAYS = "tatrak_show_contact_local_time"
    const val NIGHT = "tatrak_show_contact_local_time_at_night"

    @JvmStatic
    fun always(context: Context): Boolean = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(ALWAYS, false)

    @JvmStatic
    fun night(context: Context): Boolean = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(NIGHT, true)

    @Composable
    fun rememberAlways(): Boolean = rememberPreference(ALWAYS) { it.getBoolean(ALWAYS, false) }

    @Composable
    fun rememberNight(): Boolean = rememberPreference(NIGHT) { it.getBoolean(NIGHT, true) }

    fun set(context: Context, key: String, show: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(key, show).apply()

    @JvmStatic
    fun zone(service: XmppConnectionService?, conversation: Conversation): ZoneId? {
        if (service == null) return null
        if (conversation.mode != Conversation.MODE_SINGLE) return null
        val account = conversation.account
        if (!account.isOnlineAndConnected || account.isOnion || AppSettings(service).isUseTor) return null
        if (conversation.contact.isSelf || conversation.contact.isBlocked) return null
        return ProfileTimeZone.contactTime(service, conversation)?.zone
    }
}
