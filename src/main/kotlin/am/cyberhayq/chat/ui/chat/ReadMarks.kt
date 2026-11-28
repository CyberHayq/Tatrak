package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.theme.rememberStringPreference
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.preference.PreferenceManager

/**
 * How a private group shows who has read what, picked in Appearance; unset or unknown: avatars
 * (owner, 2026-11-29). [TEXT] is the classic "… have read up to this point" row; [MENU] shows
 * nothing in the timeline, only the first line of an own message's long-press menu (Telegram).
 */
enum class ReadMarks(val key: String) {
    AVATARS("avatars"),
    TEXT("text"),
    MENU("menu");

    companion object {
        /** Persisted: renaming it resets the choice of existing installs. */
        const val KEY = "tatrak_read_marks"

        fun of(key: String?): ReadMarks = entries.firstOrNull { it.key == key } ?: AVATARS

        fun get(context: Context): ReadMarks = of(PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, null))

        fun set(context: Context, value: ReadMarks) =
            PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY, value.key).apply()

        @Composable fun remember(): ReadMarks = of(rememberStringPreference(KEY))
    }
}
