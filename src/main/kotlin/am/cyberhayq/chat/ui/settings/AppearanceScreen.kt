package am.cyberhayq.chat.ui.settings

import am.cyberhayq.chat.ui.accounts.AccountMark
import am.cyberhayq.chat.ui.chat.CallButtons
import am.cyberhayq.chat.ui.chat.ReadMarks
import am.cyberhayq.chat.ui.theme.iconFill
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import am.cyberhayq.chat.ui.chat.ChatScreenTheme
import am.cyberhayq.chat.ui.chat.ChatWallpaper
import am.cyberhayq.chat.ui.chat.WallpaperGrid
import am.cyberhayq.chat.ui.theme.Accent
import android.os.Build
import am.cyberhayq.chat.ui.theme.AvatarShape
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.Corners
import am.cyberhayq.chat.ui.theme.LocalCorners
import am.cyberhayq.chat.ui.theme.LocalTatrakStyle
import am.cyberhayq.chat.ui.chat.bubbleRadii
import am.cyberhayq.chat.ui.chat.swipeBackExclusion
import androidx.compose.material3.Slider
import kotlin.math.roundToInt
import am.cyberhayq.chat.ui.theme.NightBackground
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import am.cyberhayq.chat.ui.chatlist.DockEditorSheet
import am.cyberhayq.chat.ui.common.ChangeVisibility
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R

/**
 * What [AppearanceScreen] shows, in its order: the title of each row and section and its description, if it has one. The one
 * list for the screen and the settings search, so the search finds what is there.
 */
internal fun appearanceRows(style: TatrakStyle, floatingBars: Boolean, dynamicColorsAvailable: Boolean, dynamicColors: Boolean): Map<Int, Int?> {
    val dynamic = dynamicColorsAvailable && dynamicColors
    return buildMap {
        put(R.string.tatrak_appearance_style, if (dynamic) R.string.tatrak_style_dynamic_note else null)
        put(R.string.tatrak_corners, R.string.tatrak_corners_summary)
        // dynamic colours drop the style's surfaces, so the tint would change nothing
        if (style.isGlass && !dynamic) put(R.string.tatrak_glass_tint, null)
        put(R.string.tatrak_floating_bars, R.string.tatrak_floating_bars_summary)
        if (floatingBars) put(R.string.tatrak_search_on_top, R.string.tatrak_search_on_top_summary)
        // the bottom bar: floating, or Slate's classic one
        if (floatingBars || style == TatrakStyle.SLATE_SEA) put(R.string.tatrak_dock_editor, R.string.tatrak_dock_editor_summary)
        // glass bars of either shape; the blur needs API 31 (RenderEffect), below it there is none
        if (style.isGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) put(R.string.tatrak_bar_blur, null)
        put(R.string.tatrak_new_chat_fab, R.string.tatrak_new_chat_fab_summary)
        put(R.string.tatrak_show_contact_local_time, R.string.tatrak_show_contact_local_time_summary)
        put(R.string.tatrak_show_contact_local_time_at_night, R.string.tatrak_show_contact_local_time_at_night_summary)
        put(R.string.tatrak_appearance_theme, null)
        if (dynamicColorsAvailable) put(R.string.pref_dynamic_colors, R.string.tatrak_appearance_dynamic_summary)
        // dynamic colours win over the night background, so the choice (and its stored value) stays out of the way
        if (!dynamic) put(R.string.tatrak_night_background, null)
        put(R.string.tatrak_avatar_shape, null)
        put(R.string.tatrak_account_mark, R.string.tatrak_account_mark_note)
        put(R.string.tatrak_read_marks, null)
        put(R.string.tatrak_call_buttons, null)
        if (!dynamic) put(R.string.tatrak_appearance_accent, null)
        put(R.string.tatrak_wallpaper, null)
    }
}

/** Theme mode, accent and the app-wide chat wallpaper, with a live preview. */
@Composable
fun AppearanceScreen(
    style: TatrakStyle,
    onStyle: (TatrakStyle) -> Unit,
    themes: List<Pair<String, String>>,
    theme: String,
    onTheme: (String) -> Unit,
    dynamicColorsAvailable: Boolean,
    dynamicColors: Boolean,
    onDynamicColors: (Boolean) -> Unit,
    nightBackground: NightBackground,
    onNightBackground: (NightBackground) -> Unit,
    accent: Accent,
    onAccent: (Accent) -> Unit,
    wallpaper: String?,
    onWallpaper: (String) -> Unit,
    onWallpaperPhoto: () -> Unit,
    avatarShape: AvatarShape = AvatarShape.effective(style, null),
    onAvatarShape: (AvatarShape) -> Unit = {},
    floatingBars: Boolean = FloatingBars.effective(style, null),
    onFloatingBars: (Boolean) -> Unit = {},
    corners: Int = Corners.DEFAULT,
    onCorners: (Int) -> Unit = {},
    searchOnTop: Boolean = false,
    onSearchOnTop: (Boolean) -> Unit = {},
    newChatFab: Boolean = true,
    onNewChatFab: (Boolean) -> Unit = {},
    barBlur: BarBlur = BarBlur.FROSTED,
    onBarBlur: (BarBlur) -> Unit = {},
    accountMark: AccountMark = AccountMark.BADGE,
    onAccountMark: (AccountMark) -> Unit = {},
    readMarks: ReadMarks = ReadMarks.AVATARS,
    onReadMarks: (ReadMarks) -> Unit = {},
    callButtons: CallButtons = CallButtons.AUDIO,
    onCallButtons: (CallButtons) -> Unit = {},
    showContactTime: Boolean = false,
    onShowContactTime: (Boolean) -> Unit = {},
    showContactTimeAtNight: Boolean = true,
    onShowContactTimeAtNight: (Boolean) -> Unit = {},
    /** The title of the row a search result opened the page at: scrolled to and lit once, then [onSearchTargetShown]. */
    searchTarget: Int? = null,
    onSearchTargetShown: () -> Unit = {},
) {
    val shown = appearanceRows(style, floatingBars, dynamicColorsAvailable, dynamicColors)
    val scroll = rememberScrollState()
    var searched by remember { mutableStateOf(searchTarget) }
    val page = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val targetTop = with(LocalDensity.current) { SearchTargetTop.toPx() }
    val target =
        SearchTarget(
            searched,
            reveal = { row -> page[0]?.let { scroll.scrollTo((scroll.value + it.localPositionOf(row).y - targetTop).roundToInt()) } },
            shown = {
                searched = null
                onSearchTargetShown()
            },
        )
    // a row hidden since: it must not light up when a switch shows it later
    LaunchedEffect(Unit) { if (searchTarget != null && searchTarget !in shown) target.shown() }
    // Text without a colour would fall back to black outside a Surface (unreadable in the dark theme)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, LocalSearchTarget provides target) {
        Column(
            Modifier.fillMaxSize()
                .onPlaced { page[0] = it }
                .background(MaterialTheme.colorScheme.surface)
                .verticalScroll(scroll)
                .navigationBarsPadding()
        ) {
            val dynamic = dynamicColorsAvailable && dynamicColors
            Preview(wallpaper)
            Section(R.string.tatrak_appearance_style)
            StyleCards(style, accent, ChatScreenTheme.colors.isDark, if (dynamic) NightBackground.BLUE_GREY else nightBackground, onStyle)
            if (dynamic) {
                Text(
                    stringResource(R.string.tatrak_style_dynamic_note),
                    fontSize = 13.sp,
                    lineHeight = SettingsSummaryLineHeight,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            CornersRow(corners, onCorners)
            if (R.string.tatrak_glass_tint in shown) {
                Section(R.string.tatrak_glass_tint)
                for ((option, label, summary) in
                    listOf(
                        Triple(TatrakStyle.GLASS, R.string.tatrak_glass_tint_neutral, R.string.tatrak_style_glass_summary),
                        Triple(TatrakStyle.WARM, R.string.tatrak_glass_tint_warm, R.string.tatrak_style_warm_summary),
                        Triple(TatrakStyle.TINTED, R.string.tatrak_glass_tint_accent, R.string.tatrak_style_tinted_summary),
                    )) RadioRow(stringResource(label), option == style, stringResource(summary)) { onStyle(option) }
            }
            SwitchRow(R.string.tatrak_floating_bars, R.string.tatrak_floating_bars_summary, floatingBars, onFloatingBars)
            ChangeVisibility(R.string.tatrak_search_on_top in shown) { SwitchRow(R.string.tatrak_search_on_top, R.string.tatrak_search_on_top_summary, searchOnTop, onSearchOnTop) }
            ChangeVisibility(R.string.tatrak_dock_editor in shown) {
                var editing by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().searchTarget(R.string.tatrak_dock_editor).clickable { editing = true }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(stringResource(R.string.tatrak_dock_editor), fontSize = 16.sp)
                    Text(
                        stringResource(R.string.tatrak_dock_editor_summary),
                        fontSize = 13.sp,
                        lineHeight = SettingsSummaryLineHeight,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (editing) DockEditorSheet(floatingBars) { editing = false }
            }
            if (R.string.tatrak_bar_blur in shown) {
                Section(R.string.tatrak_bar_blur)
                for ((option, label, summary) in
                    listOf(
                        Triple(BarBlur.OFF, R.string.tatrak_bar_blur_off, null),
                        Triple(BarBlur.FROSTED, R.string.tatrak_bar_blur_frosted, R.string.tatrak_bar_blur_frosted_summary),
                        Triple(BarBlur.CLEAR, R.string.tatrak_bar_blur_clear, null),
                    )) RadioRow(stringResource(label), option == barBlur, summary?.let { stringResource(it) }) { onBarBlur(option) }
            }
            SwitchRow(R.string.tatrak_new_chat_fab, R.string.tatrak_new_chat_fab_summary, newChatFab, onNewChatFab)
            SwitchRow(
                R.string.tatrak_show_contact_local_time,
                R.string.tatrak_show_contact_local_time_summary,
                showContactTime,
                onShowContactTime,
            )
            SwitchRow(
                R.string.tatrak_show_contact_local_time_at_night,
                R.string.tatrak_show_contact_local_time_at_night_summary,
                showContactTimeAtNight,
                onShowContactTimeAtNight,
            )
            Section(R.string.tatrak_appearance_theme)
            for ((value, label) in themes) RadioRow(label, value == theme) { onTheme(value) }
            if (R.string.pref_dynamic_colors in shown) {
                SwitchRow(R.string.pref_dynamic_colors, R.string.tatrak_appearance_dynamic_summary, dynamicColors, onDynamicColors)
            }
            if (R.string.tatrak_night_background in shown) {
                Section(R.string.tatrak_night_background)
                for ((option, label) in
                    listOf(
                        NightBackground.BLUE_GREY to R.string.tatrak_night_background_blue_grey,
                        NightBackground.GRAPHITE to R.string.tatrak_night_background_graphite,
                        NightBackground.AMOLED to R.string.tatrak_night_background_amoled,
                    )) RadioRow(stringResource(label), option == nightBackground) { onNightBackground(option) }
            }
            Section(R.string.tatrak_avatar_shape)
            for ((option, label) in listOf(AvatarShape.ROUND to R.string.tatrak_avatar_shape_round, AvatarShape.SQUARE to R.string.tatrak_avatar_shape_square)) {
                RadioRow(stringResource(label), option == avatarShape) { onAvatarShape(option) }
            }
            Section(R.string.tatrak_account_mark)
            Text(
                stringResource(R.string.tatrak_account_mark_note),
                fontSize = 13.sp,
                lineHeight = SettingsSummaryLineHeight,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            for ((option, label) in
                listOf(
                    AccountMark.BADGE to R.string.tatrak_account_mark_badge,
                    AccountMark.NAME to R.string.tatrak_account_mark_name,
                    AccountMark.BOTH to R.string.tatrak_account_mark_both,
                    AccountMark.OFF to R.string.tatrak_account_mark_off,
                )) RadioRow(stringResource(label), option == accountMark) { onAccountMark(option) }
            Section(R.string.tatrak_read_marks)
            for ((option, label) in
                listOf(
                    ReadMarks.AVATARS to R.string.tatrak_read_marks_avatars,
                    ReadMarks.TEXT to R.string.tatrak_read_marks_text,
                    ReadMarks.MENU to R.string.tatrak_read_marks_menu,
                )) RadioRow(stringResource(label), option == readMarks) { onReadMarks(option) }
            Section(R.string.tatrak_call_buttons)
            for ((option, label) in
                listOf(
                    CallButtons.AUDIO to R.string.tatrak_call_buttons_audio,
                    CallButtons.VIDEO to R.string.tatrak_call_buttons_video,
                    CallButtons.BOTH to R.string.tatrak_call_buttons_both,
                )) RadioRow(stringResource(label), option == callButtons) { onCallButtons(option) }
            if (R.string.tatrak_appearance_accent in shown) {
                Section(R.string.tatrak_appearance_accent)
                AccentRow(accent, onAccent)
            }
            Section(R.string.tatrak_wallpaper)
            WallpaperGrid(wallpaper, forChat = false, onPick = { it?.let(onWallpaper) }, onPhoto = onWallpaperPhoto)
        }
    }
}

/** Telegram's "Message corners": a slider with the value at its end; the preview above follows it. */
@Composable
private fun CornersRow(corners: Int, onCorners: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().searchTarget(R.string.tatrak_corners).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.tatrak_corners), fontSize = 16.sp)
                Text(stringResource(R.string.tatrak_corners_summary), fontSize = 13.sp, lineHeight = SettingsSummaryLineHeight, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(stringResource(R.string.tatrak_corners_value, corners), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val title = stringResource(R.string.tatrak_corners)
        Slider(
            value = corners.toFloat(),
            onValueChange = { v -> (v / Corners.STEP).roundToInt().times(Corners.STEP).let { if (it != corners) onCorners(it) } },
            valueRange = 0f..100f,
            steps = 100 / Corners.STEP - 1,
            // a rightward drag would otherwise start the page's swipe back
            modifier = Modifier.swipeBackExclusion().semantics { contentDescription = title },
        )
    }
}

@Composable
private fun SwitchRow(@StringRes title: Int, @StringRes summary: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .searchTarget(title)
                .toggleable(checked, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), fontSize = 16.sp)
            Text(stringResource(summary), fontSize = 13.sp, lineHeight = SettingsSummaryLineHeight, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun RadioRow(label: String, selected: Boolean, summary: String? = null, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
        if (summary == null) {
            Text(label, fontSize = 16.sp)
        } else {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(label, fontSize = 16.sp)
                Text(summary, fontSize = 14.sp, lineHeight = SettingsSummaryLineHeight, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The nine accents as 48 dp touch targets (40 dp circles): one line where they fit, wrapping on a narrow phone. */
@Composable
private fun AccentRow(accent: Accent, onAccent: (Accent) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        for (option in Accent.entries) {
            val name = stringResource(option.label)
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.size(48.dp)
                        .selectable(selected = option == accent, role = Role.RadioButton) {
                            onAccent(option)
                        }
                        .semantics { contentDescription = name },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.size(40.dp)
                            .clip(CircleShape)
                            .background(if (option == accent) iconFill(option.swatch) else option.swatch)
                            .then(
                                if (option == accent) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                else Modifier
                            ),
                ) {
                    if (option == accent) {
                        Icon(painterResource(R.drawable.ic_check_24dp), contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: Int) {
    Text(
        stringResource(title),
        color = MaterialTheme.colorScheme.primary,
        fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().searchTarget(title).semantics { heading() }.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
    )
}

/** Two bubbles over the wallpaper, in the current accent. */
@Composable
private fun Preview(wallpaper: String?) {
    val colors = TatrakTheme.chatColors
    Box(Modifier.fillMaxWidth().height(170.dp)) {
        ChatWallpaper(wallpaper, ChatScreenTheme.colors.isDark, Modifier.fillMaxSize())
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize().padding(16.dp),
        ) {
            Bubble(stringResource(R.string.tatrak_appearance_preview_in), colors.bubbleIncoming, colors.textIncoming, Alignment.Start)
            Bubble(stringResource(R.string.tatrak_appearance_preview_out), colors.bubbleOutgoing, colors.textOutgoing, Alignment.End)
        }
    }
}

@Composable
private fun Bubble(text: String, background: Color, color: Color, alignment: Alignment.Horizontal) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (alignment == Alignment.Start) Alignment.CenterStart else Alignment.CenterEnd) {
        Text(
            text,
            color = color,
            fontSize = 15.sp,
            modifier =
                Modifier.widthIn(max = 260.dp)
                    .clip(RoundedCornerShape(bubbleRadii(LocalTatrakStyle.current == TatrakStyle.SLATE_SEA, LocalCorners.current).first))
                    .background(background)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
