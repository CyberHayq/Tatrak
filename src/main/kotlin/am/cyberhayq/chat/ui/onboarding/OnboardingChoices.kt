package am.cyberhayq.chat.ui.onboarding

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import am.cyberhayq.chat.ui.chat.ChatScreenTheme
import am.cyberhayq.chat.ui.chat.SwipeMethod
import am.cyberhayq.chat.ui.chatlist.ChatSwipe
import am.cyberhayq.chat.ui.settings.RadioRow
import am.cyberhayq.chat.ui.settings.StyleCards
import am.cyberhayq.chat.ui.settings.ThemeFade
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.NightBackground
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.rememberAccent
import am.cyberhayq.chat.ui.theme.rememberDynamicColors
import am.cyberhayq.chat.ui.theme.rememberStringPreference
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.annotation.ArrayRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import androidx.appcompat.app.AppCompatDelegate

/** A tap writes the setting at once, under the key and in the words of the settings. */
@Composable
private fun Options(@ArrayRes entries: Int, @ArrayRes values: Int, offered: List<String>, current: String, onChoose: (String) -> Unit) {
    val labels = stringArrayResource(entries)
    val keys = stringArrayResource(values)
    Column(Modifier.selectableGroup()) {
        for (key in offered) RadioRow(labels[keys.indexOf(key)], key == current) { onChoose(key) }
    }
}

private fun write(context: Context, key: String, value: String) =
    PreferenceManager.getDefaultSharedPreferences(context).edit().putString(key, value).apply()

/** The styles and themes of Appearance. The screen itself takes the look, faded in as in the settings. */
@Composable
internal fun LooksChoice(onPlay: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val style = TatrakStyle.remember()
    val night = if (rememberDynamicColors()) NightBackground.BLUE_GREY else NightBackground.remember()
    StyleCards(style, rememberAccent(style), ChatScreenTheme.colors.isDark, night) {
        if (it != style) {
            activity?.let(ThemeFade::keep)
            // another style comes with its own bars: a stored "Floating bars" would make them all look alike
            PreferenceManager.getDefaultSharedPreferences(context).edit().putString(TatrakStyle.KEY, it.key).remove(FloatingBars.KEY).apply()
        } else {
            TatrakStyle.set(context, it)
        }
        activity?.let(ThemeFade::show)
        onPlay()
    }
    val theme = rememberStringPreference(AppSettings.THEME) ?: stringResource(R.string.theme)
    val values = stringArrayResource(R.array.themes_values)
    // chips, not rows: under the style cards the last row would be out of sight
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        stringArrayResource(R.array.themes).forEachIndexed { index, label ->
            FilterChip(
                selected = values[index] == theme,
                onClick = {
                    AppSettings(context).setTheme(values[index])
                    AppCompatDelegate.setDefaultNightMode(AppSettings.getDesiredNightMode(values[index])) // the activity is built anew if this changes the look
                    onPlay()
                },
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

@Composable
internal fun ReplyChoice(onPlay: () -> Unit) {
    val context = LocalContext.current
    Options(
        R.array.tatrak_swipe_method_entries, R.array.tatrak_swipe_method_values,
        listOf(SwipeMethod.SIGNAL.key, SwipeMethod.TELEGRAM.key), SwipeMethod.remember().key,
    ) {
        write(context, SwipeMethod.KEY, it)
        onPlay()
    }
}

@Composable
internal fun ChatSwipeChoice(onPlay: () -> Unit) {
    val context = LocalContext.current
    val current = ChatSwipe.remember()
    // pin, mute or delete, set before in the settings: stays on offer
    val before = rememberSaveable { current.key }
    Options(
        R.array.tatrak_chat_swipe_entries, R.array.tatrak_chat_swipe_values,
        listOf(ChatSwipe.FOLDERS.key, ChatSwipe.ARCHIVE.key, ChatSwipe.READ.key, before).distinct(), current.key,
    ) {
        write(context, ChatSwipe.KEY, it)
        onPlay()
    }
    // keeps its room while hidden, so the page does not jump at a tap
    val names = current != ChatSwipe.FOLDERS
    val shown by animateFloatAsState(if (names) 1f else 0f, tween(200), label = "names")
    Text(
        stringResource(R.string.tatrak_onboarding_order_names),
        fontSize = 15.sp,
        lineHeight = 21.sp,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = shown }.then(if (names) Modifier else Modifier.clearAndSetSemantics {}),
    )
}
