package eu.siacs.conversations.ui

import am.cyberhayq.chat.storage.DatabaseStorage
import am.cyberhayq.chat.ui.onboarding.OnboardingScreen
import am.cyberhayq.chat.ui.onboarding.OnboardingTour
import am.cyberhayq.chat.ui.settings.ThemeFade
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.SignupUtils

/**
 * Tatrak: the animated tour. Before the first login and once after an update it marks itself seen and the
 * normal start goes on; opened from Settings it only closes.
 */
class OnboardingActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        if (resources.getBoolean(R.bool.portrait_only)) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val tour = OnboardingTour.valueOf(intent.getStringExtra(OnboardingTour.EXTRA) ?: OnboardingTour.SETTINGS.name)
        // restored by Android while the database still opens: no accounts are known yet, so leaving the tour would start the setup
        if (tour != OnboardingTour.SETTINGS && DatabaseStorage.showGate(this)) return
        setContent { TatrakTheme { OnboardingScreen(tour) { finishTour(tour) } } }
        ThemeFade.show(this)
    }

    /** Day or night chosen in the tour: the old theme fades into the new one. */
    override fun recreate() {
        ThemeFade.keep(this)
        super.recreate()
    }

    private fun finishTour(tour: OnboardingTour) {
        if (isFinishing) return // a double tap starts the next screen once
        if (tour != OnboardingTour.SETTINGS) {
            OnboardingTour.markSeen(this)
            startActivity(SignupUtils.getRedirectionIntent(this))
        }
        finish()
    }

    companion object {
        @JvmStatic
        fun intent(context: Context, tour: OnboardingTour): Intent =
            Intent(context, OnboardingActivity::class.java).putExtra(OnboardingTour.EXTRA, tour.name)
    }
}
