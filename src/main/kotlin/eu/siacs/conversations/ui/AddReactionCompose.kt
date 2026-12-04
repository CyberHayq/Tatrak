package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.chat.AddReactionScreen
import am.cyberhayq.chat.ui.theme.TatrakTheme
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import java.util.function.Consumer

/** Tatrak: [AddReactionActivity] draws the Compose chat's emoji picker; a pick goes to its addReaction. */
internal fun showReactionPicker(activity: AddReactionActivity, onPick: Consumer<String>) {
    WindowCompat.setDecorFitsSystemWindows(activity.window, false)
    // one reaction per opening: addReaction finishes the activity once it sends, and a later tap must
    // not send again; after its error toast the activity stays open for another try
    activity.setContent { TatrakTheme { AddReactionScreen(onPick = { if (!activity.isFinishing) onPick.accept(it) }, onClose = activity::finish) } }
}
