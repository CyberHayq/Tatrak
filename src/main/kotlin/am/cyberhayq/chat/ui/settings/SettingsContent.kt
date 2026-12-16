package am.cyberhayq.chat.ui.settings

import am.cyberhayq.chat.ui.chat.LocalSwipeBack
import am.cyberhayq.chat.ui.chat.SwipeBackLayout
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.animation.Animator
import android.content.Context
import android.graphics.drawable.Drawable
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
import androidx.core.content.res.use
import androidx.fragment.app.Fragment
import eu.siacs.conversations.ui.dragAnimator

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

/**
 * A settings page's view with the chat's swipe-back: the drag pops the page off the back stack, over the page below.
 * A page that is the activity's first (system notification settings) leaves the drag to `SettingsActivity`'s own layout.
 */
fun settingsPage(fragment: Fragment, content: View): View =
    SwipeBackLayout(fragment.requireActivity()).apply {
        swipeEnabled = fragment.parentFragmentManager.backStackEntryCount > 0
        keepTitle = true
        background = windowBackground(context)
        addView(content)
    }

/** The slide of a settings page under a swipe-back; null otherwise, as a tap changes the page at once. */
fun settingsPageAnimator(fragment: Fragment, enter: Boolean): Animator? {
    val view = fragment.view ?: return null
    val window = fragment.activity?.window ?: return null
    if (!SwipeBackLayout.isDragging(window)) return null
    val width = (view.width.takeIf { it > 0 } ?: view.resources.displayMetrics.widthPixels).toFloat()
    return if (enter) dragAnimator(fragment, view, -0.25f * width, 0f) else dragAnimator(fragment, view, 0f, width)
}

/** The theme's window background: what a dragged page needs behind it to cover the one below. */
fun windowBackground(context: Context): Drawable? =
    context.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground)).use { it.getDrawable(0) }
