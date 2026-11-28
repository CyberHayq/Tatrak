package am.cyberhayq.chat.ui.accounts

import am.cyberhayq.chat.ui.theme.rememberStringPreference
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.preference.PreferenceManager

/** The account a chat row belongs to, set only while the list shows several accounts' chats ("All accounts"). */
@Immutable
data class ChatAccount(val uuid: String, val name: String, val avatar: Bitmap?)

/** How a chat row shows its [ChatAccount], picked in Appearance; unset or unknown: the badge (owner, 2026-11-28). */
enum class AccountMark(val key: String) {
    BADGE("badge"),
    NAME("name"),
    BOTH("both"),
    OFF("off");

    val showsBadge: Boolean
        get() = this == BADGE || this == BOTH

    val showsName: Boolean
        get() = this == NAME || this == BOTH

    companion object {
        /** Persisted: renaming it resets the choice of existing installs. */
        const val KEY = "tatrak_account_mark"

        fun of(key: String?): AccountMark = entries.firstOrNull { it.key == key } ?: BADGE

        fun set(context: Context, value: AccountMark) =
            PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY, value.key).apply()

        @Composable fun remember(): AccountMark = of(rememberStringPreference(KEY))
    }
}

/** Read once per list instead of a preference listener per row. */
val LocalAccountMark = staticCompositionLocalOf { AccountMark.BADGE }
