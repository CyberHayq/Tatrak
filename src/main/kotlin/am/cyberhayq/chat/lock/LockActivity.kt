package am.cyberhayq.chat.lock

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.os.Build
import android.os.Bundle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import eu.siacs.conversations.R

/**
 * Lies over the locked screens and is closed by [AppLock]. Not a BaseActivity: it needs no service and no storage, and
 * works in every state of both.
 */
class LockActivity : AppCompatActivity() {
    /** Each time it is left the entry starts anew: a code sent before that may have found it locked again. */
    private var visit by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, R.anim.tatrak_lock_exit)
        // back leaves Tatrak, the locked screens below stay
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        setContent {
            TatrakTheme {
                key(visit) {
                    LockScreen(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        visit++
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, R.anim.tatrak_lock_exit)
    }
}
