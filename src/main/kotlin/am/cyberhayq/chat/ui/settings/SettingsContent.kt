package am.cyberhayq.chat.ui.settings

import am.cyberhayq.chat.ui.chat.LocalSwipeBack
import am.cyberhayq.chat.ui.chat.SwipeBackLayout
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView

/**
 * The theme and insets of a Compose screen shown in `SettingsActivity`. Its CoordinatorLayout (`fitsSystemWindows`)
 * already ends the fragment container above the navigation bar, so the screens' own `navigationBarsPadding()` would add
 * a second, empty strip there (public issue #18); consuming the inset here makes it 0 and leaves it as is in any other host.
 */
@Composable
fun SettingsContent(content: @Composable () -> Unit) {
    val view = LocalView.current
    val swipeBack = remember(view) {
        generateSequence(view) { it.parent as? View }.filterIsInstance<SwipeBackLayout>().firstOrNull()
    }
    TatrakTheme {
        CompositionLocalProvider(LocalSwipeBack provides swipeBack) {
            Box(Modifier.consumeWindowInsets(WindowInsets.navigationBars)) { content() }
        }
    }
}
