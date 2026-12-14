package am.cyberhayq.chat.ui.onboarding

import android.content.Context
import androidx.annotation.StringRes
import androidx.preference.PreferenceManager
import eu.siacs.conversations.R

/** [sceneMs]: how long the page's scene plays. */
enum class OnboardingPage(@param:StringRes val title: Int, @param:StringRes val text: Int, val sceneMs: Int) {
    NO_PHONE(R.string.tatrak_onboarding_phone_title, R.string.tatrak_onboarding_phone_text, 5000),
    ENCRYPTED(R.string.tatrak_onboarding_encrypted_title, R.string.tatrak_onboarding_encrypted_text, 5500),
    ORDER(R.string.tatrak_onboarding_order_title, R.string.tatrak_onboarding_order_text, 8000),
    BACKUP(R.string.tatrak_onboarding_backup_title, R.string.tatrak_onboarding_backup_text, 5500),
}

/** Who sees the tour: a fresh install, an existing user once after the update, or anyone from Settings. */
enum class OnboardingTour(val pages: List<OnboardingPage>) {
    NEW(OnboardingPage.entries),
    EXISTING(listOf(OnboardingPage.ENCRYPTED, OnboardingPage.ORDER)),
    SETTINGS(OnboardingPage.entries);

    companion object {
        const val PREF = "tatrak_onboarding_seen"
        const val EXTRA = "tatrak_onboarding_tour"

        @JvmStatic
        fun isSeen(context: Context): Boolean =
            PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF, false)

        fun markSeen(context: Context) =
            PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF, true).apply()
    }
}
