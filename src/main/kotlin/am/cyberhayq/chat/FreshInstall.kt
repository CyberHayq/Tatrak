package am.cyberhayq.chat

import am.cyberhayq.chat.storage.DatabaseStorage
import android.content.Context
import androidx.preference.PreferenceManager
import eu.siacs.conversations.AppSettings

object FreshInstall {
    /**
     * Shares activity by default on a new install only: an update must not start revealing it. Called on every
     * start before the storage is created; saved settings or a storage mean the app was used before.
     */
    @JvmStatic
    fun applyDefaults(context: Context) {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        if (preferences.all.isNotEmpty() || DatabaseStorage.root(context).exists()) return
        // commit: the storage is created next, after which a lost write would never be repeated
        preferences.edit().putBoolean(AppSettings.BROADCAST_LAST_ACTIVITY, true).commit()
    }
}
