package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.theme.rememberStringPreference
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.preference.PreferenceManager

/**
 * Which call buttons the chat's top bar shows, picked in Appearance; unset or unknown: audio (owner, 2026-11-30, as in
 * Telegram: one call button on the bar). The call left off the bar is in the three-dot menu.
 */
enum class CallButtons(val key: String) {
    AUDIO("audio"),
    VIDEO("video"),
    BOTH("both");

    companion object {
        /** Persisted: renaming it resets the choice of existing installs. */
        const val KEY = "tatrak_call_buttons"

        fun of(key: String?): CallButtons = entries.firstOrNull { it.key == key } ?: AUDIO

        fun set(context: Context, value: CallButtons) =
            PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY, value.key).apply()

        @Composable fun remember(): CallButtons = of(rememberStringPreference(KEY))
    }
}
