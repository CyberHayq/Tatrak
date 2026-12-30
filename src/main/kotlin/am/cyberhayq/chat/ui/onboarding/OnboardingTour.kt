package am.cyberhayq.chat.ui.onboarding

import android.content.Context
import androidx.annotation.StringRes
import androidx.preference.PreferenceManager
import eu.siacs.conversations.R

/** [sceneMs]: how long the page's scene plays. [choiceFrom]: where the part starts that a tap on an option plays again. */
enum class OnboardingPage(@param:StringRes val title: Int, @param:StringRes val text: Int, val sceneMs: Int, val choiceFrom: Float = 0f) {
    NO_PHONE(R.string.tatrak_onboarding_phone_title, R.string.tatrak_onboarding_phone_text, 5000),
    ENCRYPTED(R.string.tatrak_onboarding_encrypted_title, R.string.tatrak_onboarding_encrypted_text, 5500),
    LOOKS(R.string.tatrak_onboarding_looks_title, R.string.tatrak_onboarding_looks_text, 3500),
    REPLY(R.string.tatrak_onboarding_reply_title, R.string.tatrak_onboarding_reply_text, 7000),
    ORDER(R.string.tatrak_onboarding_order_title, R.string.tatrak_onboarding_order_text, 8000, choiceFrom = 0.6f),
    BACKUP(R.string.tatrak_onboarding_backup_title, R.string.tatrak_onboarding_backup_text, 5500),
}

/** Who sees the tour: a fresh install, an existing user once after the update, or anyone from Settings. */
enum class OnboardingTour(val pages: List<OnboardingPage>) {
    NEW(OnboardingPage.entries),
    EXISTING(listOf(OnboardingPage.ENCRYPTED, OnboardingPage.LOOKS, OnboardingPage.REPLY, OnboardingPage.ORDER)),
    /** An existing user who saw the tour before it had choices. */
    CHOICES(listOf(OnboardingPage.LOOKS, OnboardingPage.REPLY, OnboardingPage.ORDER)),
    SETTINGS(OnboardingPage.entries);

    companion object {
        const val PREF = "tatrak_onboarding_seen"
        const val PREF_CHOICES = "tatrak_onboarding_choices_seen"
        const val EXTRA = "tatrak_onboarding_tour"

        @JvmStatic
        fun isSeen(context: Context): Boolean =
            PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF, false)

        /** What a user with an account has not seen yet. */
        @JvmStatic
        fun unseen(context: Context): OnboardingTour? =
            when {
                !isSeen(context) -> EXISTING
                !PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_CHOICES, false) -> CHOICES
                else -> null
            }

        fun markSeen(context: Context) =
            PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF, true).putBoolean(PREF_CHOICES, true).apply()
    }
}
