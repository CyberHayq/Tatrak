package am.cyberhayq.chat.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.lazy.rememberLazyListState
import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.LocalTatrakFont
import am.cyberhayq.chat.ui.theme.LocalCorners
import am.cyberhayq.chat.ui.theme.LocalTatrakStyle
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.frostedContent
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import am.cyberhayq.chat.ui.theme.glassBackdrop
import am.cyberhayq.chat.ui.theme.iconFill
import am.cyberhayq.chat.ui.theme.outerShadow
import am.cyberhayq.chat.ui.theme.barAlpha
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.Arrangement
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import am.cyberhayq.chat.ui.media.mediaDecodeDispatcher
import android.util.LruCache
import android.view.ViewGroup
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import am.cyberhayq.chat.ui.commands.CommandsButton
import am.cyberhayq.chat.ui.commands.LocalCommandsButton
import am.cyberhayq.chat.ui.common.TextTab
import am.cyberhayq.chat.ui.common.ChangeFade
import am.cyberhayq.chat.ui.common.ChangeVisibility
import am.cyberhayq.chat.ui.common.changeProgress
import am.cyberhayq.chat.ui.common.fadesIn
import am.cyberhayq.chat.ui.common.inertWhile
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.runtime.mutableFloatStateOf
import kotlin.math.roundToInt
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import am.cyberhayq.chat.ui.theme.rememberPreference
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import eu.siacs.conversations.AppSettings
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import eu.siacs.conversations.R
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Composer(
    composer: ComposerInfo,
    input: TextFieldValue,
    onInputChange: (TextFieldValue) -> Unit,
    reply: ReplyPreview?,
    actions: ChatActions,
    recording: StateFlow<VoiceRecording>,
    modifier: Modifier = Modifier,
    previews: List<String> = emptyList(),
    /** Key of the newest message in the list: a sent text keeps the field's height until it lands there. */
    newest: String? = null,
    /** Floating bars with blur: the pills draw it blurred behind them. */
    backdrop: BarBackdrop? = null,
    /**
     * A group private message's occupant, from the main-thread state the send reads: text and a reply only (no attach,
     * mic or stickers), the classic hint (ConversationFragment.updateChatMsgHint), writable without taking part.
     */
    privateTo: String? = null,
    /** This chat's scheduled messages: the panel above the composer, which opens the sheet through [onScheduled]. */
    scheduled: List<ScheduledStore.Row> = emptyList(),
    onScheduled: () -> Unit = {},
    /** Opened by a long press on the send button; the caller draws the [SendMenu]. */
    sendMenu: SendMenuState,
    /** Each new value opens the keyboard. */
    typeRequest: Int = 0,
) {
    val unencrypted = stringResource(R.string.send_unencrypted_message)
    @Suppress("NAME_SHADOWING")
    val composer =
        when {
            privateTo != null -> remember(composer, unencrypted) { composer.copy(hint = unencrypted, canWrite = true, canSchedule = false) }
            // a reply is not scheduled (the row holds text only)
            reply != null && composer.canSchedule -> remember(composer) { composer.copy(canSchedule = false) }
            else -> composer
        }
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    // floating bars, in any style: Slate's pill composer over the messages
    val pills = LocalTatrakStyle.current == TatrakStyle.SLATE_SEA || LocalFloatingBars.current
    var panel by rememberSaveable { mutableStateOf(KeyboardPanel.NONE) }
    // the keyboard was asked back in place of this panel: it stays until the keyboard is up
    var leaving by remember { mutableStateOf(KeyboardPanel.NONE) }
    BackHandler(enabled = panel != KeyboardPanel.NONE) { panel = KeyboardPanel.NONE }
    // a private message is text only: an open attach panel closes
    LaunchedEffect(privateTo != null) { if (privateTo != null && panel == KeyboardPanel.ATTACH) panel = KeyboardPanel.NONE }
    // NONE asks the keyboard back
    val onPanel: (KeyboardPanel) -> Unit = { next ->
        leaving = if (next == KeyboardPanel.NONE) (if (panel != KeyboardPanel.NONE) panel else leaving) else KeyboardPanel.NONE
        panel = next
    }
    val emojiPicker = remember { EmojiPickerSlot() }
    var keyboardPx by rememberSaveable { mutableIntStateOf(0) }
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    val nav = WindowInsets.navigationBars
    KeyboardHeight(ime, imeTarget, nav) { keyboardPx = it }
    LaunchedEffect(leaving) {
        if (leaving != KeyboardPanel.NONE) {
            awaitKeyboard(density, ime, imeTarget, nav)
            leaving = KeyboardPanel.NONE
        }
    }
    val focus = remember { FocusRequester() }
    val rec = recording.collectAsState()
    val recActive by remember { derivedStateOf { rec.value.active } }
    // a private message is text only: the attach panel is never shown, also in the frame before it is closed
    val shown = (if (panel != KeyboardPanel.NONE) panel else leaving).takeUnless { privateTo != null && it == KeyboardPanel.ATTACH } ?: KeyboardPanel.NONE
    val panelShown = shown != KeyboardPanel.NONE && !recActive && composer.canWrite && !composer.requiresClassic
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(typeRequest) {
        if (typeRequest == 0 || recActive || !composer.canWrite || composer.requiresClassic) return@LaunchedEffect
        onPanel(KeyboardPanel.NONE)
        focus.requestFocus()
        keyboard?.show()
    }
    val panelPx = if (keyboardPx > 0) keyboardPx else with(density) { 280.dp.roundToPx() }
    val panelHeight = with(density) { panelPx.toDp() }
    // at once also under a held mic (a composer that moves counts as a slide of the finger) and in a private message
    val panelOpen = panelProgress(panelShown) { recActive || privateTo != null || ime.getBottom(density) > nav.getBottom(density) }
    val panelDrawn by remember(panelOpen) { derivedStateOf { panelOpen() > 0f } }
    val insets = remember(ime, nav, panelOpen, panelPx) { ComposerInsets(ime, nav) { (panelPx * panelOpen()).roundToInt() } }
    // the panel sliding away is still the one that was open
    val lastPanel = remember { arrayOf(shown) }
    if (shown != KeyboardPanel.NONE) lastPanel[0] = shown
    val drawn = lastPanel[0]
    // a pick closes the panel without the keyboard: the camera, picker or map opens over the chat
    fun picked(action: () -> Unit): () -> Unit = {
        panel = KeyboardPanel.NONE
        leaving = KeyboardPanel.NONE
        action()
    }
    val glass = LocalGlassBars.current
    val panelFill = if (pills || glass) colors.surfaceContainer else colors.surface
    val panelContent: @Composable () -> Unit = {
        if (drawn == KeyboardPanel.ATTACH) {
            AttachPanel(
                panelHeight,
                picked(actions::takePhoto),
                picked(actions::recordVideo),
                picked(actions::attachGallery),
                picked(actions::attachFile),
                picked(actions::attachLocation),
                if (composer.contacts) picked(actions::attachContact) else null,
            )
        } else {
            EmojiPanel(panelHeight, input, onInputChange, actions, emojiPicker, panelFill, stickers = privateTo == null)
        }
    }
    val mentions =
        rememberMentionSuggestions(
            composer.mentions && composer.canWrite && !composer.requiresClassic,
            input,
            onInputChange,
            actions,
        )
    if (pills) {
        val fill = if (LocalFloatingBars.current) floatingPill(backdrop?.mode ?: BarBlur.OFF) else colors.surfaceContainer
        SlateComposer(composer, input, onInputChange, contextPanels(composer, reply, privateTo, actions, scheduled, onScheduled), actions, recording, modifier, previews, panel, onPanel, (Modifier.panelSlide(panelOpen).inertWhile(!panelShown)).takeIf { panelShown || panelDrawn }, panelContent, insets, focus, mentions, newest, fill, backdrop, privateTo != null, sendMenu)
        return
    }
    // glass bars: the same full-width panel, glass over the messages running under it (no rim, as Telegram's input panel)
    Surface(
        color = if (glass) floatingPill(backdrop?.mode ?: BarBlur.OFF) else colors.surface,
        modifier = modifier.fillMaxWidth().outerShadow(3.dp, RectangleShape).glassBackdrop(backdrop, RectangleShape, rim = false),
    ) {
        Column(Modifier.windowInsetsPadding(insets)) {
            ChangeVisibility(mentions) {
                Column {
                    MentionList(it, actions)
                    HorizontalDivider(color = colors.outlineVariant)
                }
            }
            ContextPanels(contextPanels(composer, reply, privateTo, actions, scheduled, onScheduled)) { it() }
            when {
                composer.requiresClassic -> Notice(stringResource(R.string.tatrak_chat_pgp_notice), actions)
                !composer.canWrite ->
                    Text(
                        composer.hint,
                        color = colors.onSurfaceVariant,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp),
                    )
                else -> {
                    val rec by recording.collectAsState()
                    InputRow(composer, input, onInputChange, actions, rec, panel, previews, onPanel, focus, mentions, newest, privateTo != null, sendMenu)
                    // opaque also over glass, as Slate's panel
                    if (panelShown || panelDrawn) Box(Modifier.panelSlide(panelOpen).inertWhile(!panelShown).background(panelFill)) { panelContent() }
                    BlockSwipeBack(panel != KeyboardPanel.NONE || rec.active)
                }
            }
        }
    }
}

/**
 * Floating bars: the fill of the composer's and the banner's pills, surfaceContainer (raised over the wallpaper) at
 * [barAlpha] for the text, hint and link on it, as the floating top bar is (per the [blur] mode); opaque outside the Glass
 * styles, as [floatingBar]. The full-width glass composer and banner use it too: by day the classic `surface` has no contrast
 * headroom (0.97 to 1.00, not glass).
 */
@Composable
internal fun floatingPill(blur: BarBlur = BarBlur.OFF): Color {
    val scheme = MaterialTheme.colorScheme
    val chat = TatrakTheme.chatColors
    val link = chat.link
    if (!LocalTatrakStyle.current.isGlass) return scheme.surfaceContainer
    return remember(scheme, chat, blur) {
        // the recording dot and primary (send, reply title) are the non-text parts: Telegram's blue-grey night needs 0.98 for the dot
        scheme.surfaceContainer.copy(
            alpha = barAlpha(scheme.surfaceContainer, scheme.onSurface, scheme.onSurfaceVariant, link, listOf(RecordingRed, scheme.primary), blur, frostedContent(chat, scheme.background, scheme.primary))
        )
    }
}

/**
 * Slate and Sea, and floating bars in any style: the same content in a floating pill over the wallpaper. The insets stay
 * outside the pill (so the keyboard height is measured as before), the reply or edit panel and the emoji panel are separate
 * blocks around it. [fill] colours the pills; the emoji or attach panel stays opaque.
 */
@Composable
private fun SlateComposer(
    composer: ComposerInfo,
    input: TextFieldValue,
    onInputChange: (TextFieldValue) -> Unit,
    contextPanel: (@Composable () -> Unit)?,
    actions: ChatActions,
    recording: StateFlow<VoiceRecording>,
    modifier: Modifier,
    previews: List<String>,
    panel: KeyboardPanel,
    onPanel: (KeyboardPanel) -> Unit,
    /** Null: no panel. */
    panelModifier: Modifier?,
    panelContent: @Composable () -> Unit,
    insets: WindowInsets,
    focus: FocusRequester,
    mentions: MentionSuggestions?,
    newest: String?,
    fill: Color,
    backdrop: BarBackdrop?,
    textOnly: Boolean,
    sendMenu: SendMenuState,
) {
    val colors = MaterialTheme.colorScheme
    // raised over the wallpaper (in the night style the plain surface equals it)
    val pill = colors.surfaceContainer
    // floating: Telegram 13's input island, 7 dp from the sides and 9 dp from the bottom; the "@" list and the reply block take
    // the input's radius (Telegram's mention list does, its reply sits inside the island); Slate keeps its own
    val floating = LocalFloatingBars.current
    val side = if (floating) 7.dp else 10.dp
    // the "Corners" setting rounds the floating island only, as it does the other floating bars
    val corners = if (floating) LocalCorners.current else 1f
    val inputShape = RoundedCornerShape(if (floating) InputRadius * corners else 28.dp)
    val block = RoundedCornerShape(if (floating) InputRadius * corners else 16.dp)
    Column(modifier.fillMaxWidth().windowInsetsPadding(insets)) {
        ChangeVisibility(mentions) {
            // opaque, unlike the other pills: a blurred bubble behind the list showed as a white band across the names (owner, 2026-12-04)
            Surface(
                color = fill.copy(alpha = 1f),
                shape = block,
                shadowElevation = 3.dp,
                modifier = Modifier.fillMaxWidth().padding(start = side, end = side, bottom = 6.dp),
            ) {
                MentionList(it, actions)
            }
        }
        ContextPanels(contextPanel) { panel ->
            Surface(
                color = fill,
                shape = block,
                modifier = Modifier.fillMaxWidth().padding(start = side, end = side, bottom = 6.dp).outerShadow(3.dp, block).glassBackdrop(backdrop, block),
                content = panel,
            )
        }
        Surface(
            color = fill,
            shape = inputShape,
            modifier = Modifier.fillMaxWidth().padding(start = side, end = side, bottom = if (floating) 9.dp else 8.dp).outerShadow(6.dp, inputShape).glassBackdrop(backdrop, inputShape),
        ) {
            when {
                composer.requiresClassic -> Notice(stringResource(R.string.tatrak_chat_pgp_notice), actions)
                !composer.canWrite ->
                    Text(
                        composer.hint,
                        color = colors.onSurfaceVariant,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp),
                    )
                else -> {
                    val rec by recording.collectAsState()
                    InputRow(composer, input, onInputChange, actions, rec, panel, previews, onPanel, focus, mentions, newest, textOnly, sendMenu)
                    BlockSwipeBack(panel != KeyboardPanel.NONE || rec.active)
                }
            }
        }
        if (panelModifier != null) {
            // floating: Telegram's panel under the keyboard island, 29 dp corners
            val top = if (floating) 29.dp * corners else 16.dp
            Surface(color = pill, shape = RoundedCornerShape(topStart = top, topEnd = top), modifier = panelModifier.fillMaxWidth(), content = panelContent)
        }
    }
}

/** Floating: half the one-line input's height (about 53 dp: a capsule), kept as it grows, as Telegram's 22 dp on its 44 dp island. */
private val InputRadius = 27.dp

@Composable
private fun InputRow(
    composer: ComposerInfo,
    input: TextFieldValue,
    onInputChange: (TextFieldValue) -> Unit,
    actions: ChatActions,
    recording: VoiceRecording,
    panel: KeyboardPanel,
    previews: List<String>,
    onPanel: (KeyboardPanel) -> Unit,
    focus: FocusRequester,
    mentions: MentionSuggestions?,
    newest: String?,
    /** A group private message: no attach button, no mic. */
    textOnly: Boolean,
    sendMenu: SendMenuState,
) {
    val context = LocalContext.current
    val currentInput by rememberUpdatedState(input)
    // the field keeps the sent text's height until the message is in the list: both then move in one frame
    // (shrinking first dropped the list for a frame before the new bubble pushed it up)
    val fieldPx = remember { intArrayOf(0) }
    var heldPx by remember { mutableIntStateOf(0) }
    var heldFor by remember { mutableStateOf<String?>(null) }
    val held = if (heldPx > 0 && newest == heldFor) heldPx else 0
    // an edit adds no message; keyed by the send too, so a second send at the same height gets its own 500 ms
    LaunchedEffect(heldPx, heldFor) { if (heldPx > 0) { delay(500); heldPx = 0 } }
    fun send() {
        heldFor = newest
        heldPx = fieldPx[0]
        actions.send()
    }
    val currentMentions by rememberUpdatedState(mentions)
    val styles =
        listOf(
            '*' to stringResource(R.string.tatrak_format_bold),
            '_' to stringResource(R.string.tatrak_format_italic),
            '`' to stringResource(R.string.tatrak_format_monospace),
            '~' to stringResource(R.string.tatrak_format_strikethrough),
        )
    val enterIsSend =
        rememberPreference(AppSettings.ENTER_IS_SEND) {
            it.getBoolean(AppSettings.ENTER_IS_SEND, context.resources.getBoolean(R.bool.enter_is_send))
        }
    val colors = MaterialTheme.colorScheme
    val editing = composer.editing != null
    var locked by remember { mutableStateOf(false) }
    // how far the finger has slid towards cancel, 0..1, so the hint follows it
    var slide by remember { mutableFloatStateOf(0f) }
    var askDiscard by remember { mutableStateOf(false) }
    LaunchedEffect(recording.active) {
        if (!recording.active) {
            locked = false
            slide = 0f
            askDiscard = false
        }
    }
    // the system back would leave the chat and silently discard the note: ask first
    BackHandler(enabled = recording.active) { askDiscard = true }
    if (askDiscard && recording.active) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.tatrak_voice_discard_title)) },
            confirmButton = {
                TextButton(onClick = {
                    askDiscard = false
                    actions.stopRecording(send = false)
                }) { Text(stringResource(R.string.tatrak_voice_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.tatrak_voice_keep)) }
            },
        )
    }
    val keyboard = LocalSoftwareKeyboardController.current
    // the clip and the emoji button swap their panel in for the keyboard; tapped again, the keyboard comes back
    fun toggle(target: KeyboardPanel) {
        if (panel == target) {
            onPanel(KeyboardPanel.NONE)
            focus.requestFocus()
            keyboard?.show()
        } else {
            keyboard?.hide()
            onPanel(target)
        }
    }
    // the field and its buttons fade back in after a recording
    val typing = changeProgress(!recording.active, 150)
    val typed = Modifier.graphicsLayer { alpha = typing() }
    Column {
        ChangeVisibility(previews.takeIf { it.isNotEmpty() && !recording.active }) { PreviewStrip(it, actions, Modifier.fillMaxWidth()) }
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(end = 2.dp),
        ) {
            if (recording.active) {
                RecordingIndicator(recording, locked, slide, actions, Modifier.weight(1f).fadesIn(atOnce = false))
            } else {
                // the chat's ad-hoc commands (XEP-0050): Telegram's bot menu pill, an icon once typing starts
                val openCommands = LocalCommandsButton.current
                val ime = WindowInsets.ime
                val density = LocalDensity.current
                val imeUp by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
                AnimatedVisibility(openCommands != null, enter = scaleIn(initialScale = 0.6f) + fadeIn(), exit = scaleOut() + fadeOut()) {
                    CommandsButton(
                        expanded = input.text.isEmpty() && !imeUp && panel == KeyboardPanel.NONE,
                        onClick = { openCommands?.invoke() },
                        modifier = Modifier.padding(start = 8.dp, bottom = 9.dp),
                    )
                }
                val emojiOpen = panel == KeyboardPanel.EMOJI
                IconButton(onClick = { toggle(KeyboardPanel.EMOJI) }, modifier = Modifier.padding(bottom = 1.dp).then(typed)) {
                    ChangeFade(emojiOpen, 200) { open ->
                        Icon(
                            painterResource(if (open) R.drawable.ic_keyboard_24dp else R.drawable.tatrak_ic_emoji_24dp),
                            contentDescription = stringResource(if (open) R.string.tatrak_chat_keyboard else R.string.tatrak_chat_emoji),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            val interactions = remember { MutableInteractionSource() }
            val pressed by interactions.collectIsPressedAsState()
            // tapping the field brings the keyboard back in place of the panel
            LaunchedEffect(pressed) { if (pressed) onPanel(KeyboardPanel.NONE) }
            // kept at zero width under a recording: dropping the field would drop the focus and the
            // keyboard, and the composer falling under the held mic counted as a slide up to the lock
            Box(if (recording.active) Modifier.width(0.dp).clearAndSetSemantics {} else Modifier.weight(1f).then(typed)) {
                BasicTextField(
                    value = input,
                    // typing into the hidden field would turn the mic into Send and end the recording
                    onValueChange = { if (!recording.active) onInputChange(it) },
                    textStyle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, color = colors.onSurface, fontFamily = LocalTatrakFont.current),
                    cursorBrush = SolidColor(colors.primary),
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    interactionSource = interactions,
                    modifier =
                        Modifier.fillMaxWidth()
                            .onSizeChanged { fieldPx[0] = it.height }
                            // the default spring of animateItem: on send the list slides up as the field shrinks
                            // bottom-aligned: a pasted block grows upwards, the caret line stays visible
                            .animateContentSize(alignment = Alignment.BottomStart)
                            .heightIn(min = with(LocalDensity.current) { held.toDp() })
                            .padding(vertical = 14.dp)
                            .focusRequester(focus)
                            // the system selection toolbar, after Cut / Copy / Paste / Select all
                            .appendTextContextMenuComponents {
                                if (currentInput.selection.collapsed) return@appendTextContextMenuComponents
                                separator()
                                for ((marker, label) in styles) {
                                    item(key = marker, label = label) {
                                        onInputChange(currentInput.wrapSelection(marker))
                                        close()
                                    }
                                }
                            }
                            // hardware keyboard, as EditMessage.onKeyDown: Enter (or Ctrl+Enter) sends,
                            // Shift+Enter is a new line, Ctrl+Up edits the last own message; Tab picks the
                            // first "@" suggestion
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                                when {
                                    enter && !event.isShiftPressed && (event.isCtrlPressed || enterIsSend) -> {
                                        send()
                                        true
                                    }
                                    event.key == Key.DirectionUp && event.isCtrlPressed -> actions.editLast()
                                    event.key == Key.Tab && currentMentions != null -> {
                                        currentMentions?.let { it.pick(it.matches.first()) }
                                        true
                                    }
                                    else -> false
                                }
                            },
                    decorationBox = { field ->
                        Box {
                            if (input.text.isEmpty()) {
                                Text(
                                    composer.hint,
                                    fontSize = 17.sp,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            field()
                        }
                    },
                )
            }
            if (!recording.active && !editing && !textOnly) {
                IconButton(onClick = { toggle(KeyboardPanel.ATTACH) }, modifier = Modifier.padding(bottom = 1.dp).then(typed)) {
                    Icon(
                        painterResource(R.drawable.ic_attach_file_24dp),
                        contentDescription = stringResource(R.string.tatrak_chat_attach),
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
            val canSend = input.text.isNotEmpty() || editing || locked || previews.isNotEmpty()
            AnimatedContent(
                targetState = canSend,
                transitionSpec = {
                    (scaleIn(initialScale = 0.6f) + fadeIn()) togetherWith
                        (scaleOut(targetScale = 0.6f) + fadeOut())
                },
                label = "send",
                modifier = Modifier.padding(bottom = 1.dp),
            ) { send ->
                if (send) {
                    val schedulable = composer.canSchedule && input.text.isNotBlank() && !locked && !recording.active && previews.isEmpty()
                    SendButton(editing, schedulable, sendMenu) { if (locked) actions.stopRecording(send = true) else send() }
                } else if (!textOnly || recording.active) {
                    MicButton(recording, actions, onSlide = { slide = it }) { locked = true }
                } else {
                    // a private message: the classic Send button shows Cancel here, which is the bar's X
                    IconButton(onClick = {}, enabled = false) {
                        Icon(painterResource(R.drawable.ic_send_24dp), contentDescription = stringResource(R.string.tatrak_chat_send))
                    }
                }
            }
        }
    }
}

/**
 * The send button: an IconButton's 48 dp target and 40 dp ripple; a long press opens [menu], which holds "Schedule
 * message", while [schedulable].
 */
@Composable
private fun SendButton(editing: Boolean, schedulable: Boolean, menu: SendMenuState, onSend: () -> Unit) {
    // the menu closes when scheduling stops being possible or the button goes
    DisposableEffect(schedulable, menu) { onDispose { menu.open = false } }
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.onGloballyPositioned { menu.button = it }
                .minimumInteractiveComponentSize().size(40.dp).clip(CircleShape).combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = if (schedulable) stringResource(R.string.tatrak_scheduled_menu) else null,
                    onLongClick = if (schedulable) { { menu.open = true } } else null,
                    onClick = onSend,
                ),
    ) {
        Icon(
            painterResource(if (editing) R.drawable.ic_check_24dp else R.drawable.ic_send_24dp),
            contentDescription = stringResource(R.string.tatrak_chat_send),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * Telegram's lock above the held mic: a pill with an open padlock and an arrow that follows the
 * finger up and closes the padlock as it reaches the lock distance. A popup, so the composer
 * surface does not clip it.
 */
@Composable
private fun LockHint(active: Boolean, lift: Float, lockPx: Float, onGone: () -> Unit) {
    val density = LocalDensity.current
    val base = with(density) { (48 + 12).dp.roundToPx() }
    val smooth by animateFloatAsState(lift, spring(stiffness = Spring.StiffnessMedium), label = "lift")
    val travel = (smooth * lockPx * 0.5f).roundToInt()
    val appear = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            appear.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium))
        } else {
            appear.animateTo(0f, tween(150))
            onGone()
        }
    }
    Popup(alignment = Alignment.BottomCenter, offset = IntOffset(0, -(base + travel))) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.graphicsLayer {
                        alpha = appear.value.coerceIn(0f, 1f)
                        scaleX = 0.6f + 0.4f * appear.value
                        scaleY = 0.6f + 0.4f * appear.value
                    }
                    .shadow(4.dp, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
        ) {
            Icon(
                painterResource(if (lift >= 1f) R.drawable.ic_lock_24dp else R.drawable.ic_lock_open_outline_24dp),
                contentDescription = stringResource(R.string.tatrak_voice_lock_hint),
                tint = if (lift >= 1f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Icon(
                painterResource(R.drawable.ic_arrow_back_24dp),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 1f - lift),
                modifier = Modifier.padding(top = 4.dp).size(16.dp).rotate(90f),
            )
        }
    }
}

/** Telegram's hold-to-record: release sends, slide left cancels, slide up locks. */
@Composable
private fun MicButton(recording: VoiceRecording, actions: ChatActions, onSlide: (Float) -> Unit, onLock: () -> Unit) {
    val active = recording.active
    val currentRecording by rememberUpdatedState(recording)
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val currentActions by rememberUpdatedState(actions)
    val currentOnLock by rememberUpdatedState(onLock)
    val currentOnSlide by rememberUpdatedState(onSlide)
    val hint = stringResource(R.string.tatrak_voice_hold_hint)
    val label = stringResource(R.string.tatrak_chat_record_voice)
    val cancelPx = with(density) { 100.dp.toPx() }
    val lockPx = with(density) { 80.dp.toPx() }
    // how far the finger has gone towards the lock, 0..1, for the floating hint
    var lift by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) { if (!active) lift = 0f }
    var lockHint by remember { mutableStateOf(false) }
    if (active) lockHint = true
    if (lockHint) LockHint(active, lift, lockPx) { lockHint = false }
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(48.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = label
                    // TalkBack users can't hold and slide: a click starts a locked recording
                    onClick(label) {
                        if (currentActions.startRecording()) currentOnLock()
                        true
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val released = withTimeoutOrNull(HoldMillis) { waitForUpOrCancellation() ?: Unit }
                        if (released != null) {
                            Toast.makeText(context, hint, Toast.LENGTH_SHORT).show()
                            return@awaitEachGesture
                        }
                        if (!currentActions.startRecording()) return@awaitEachGesture
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        val startedAt = SystemClock.elapsedRealtime()
                        var done = false
                        try {
                            while (!done) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) {
                                    // under a second is a slip of the finger, not a message; counted from
                                    // when the recorder started, after a headset connected
                                    val shown = currentRecording
                                    val long =
                                        shown.active && !shown.connecting &&
                                            SystemClock.elapsedRealtime() - maxOf(startedAt, shown.startedAt) >= MinRecordingMillis
                                    currentActions.stopRecording(send = long)
                                    if (!long) Toast.makeText(context, hint, Toast.LENGTH_SHORT).show()
                                    done = true
                                } else {
                                    change.consume()
                                    val delta = change.position - down.position
                                    lift = (-delta.y / lockPx).coerceIn(0f, 1f)
                                    currentOnSlide((-delta.x / cancelPx).coerceIn(0f, 1f))
                                    if (delta.x < -cancelPx) {
                                        currentActions.stopRecording(send = false)
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        done = true
                                    } else if (delta.y < -lockPx) {
                                        currentOnLock()
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        done = true
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            // the button left composition mid-hold; don't leave the microphone on
                            if (!done) currentActions.stopRecording(send = false)
                            throw e
                        }
                    }
                },
    ) {
        // the button swells under the finger and settles back with a spring, like Telegram's
        val slate = LocalTatrakStyle.current == TatrakStyle.SLATE_SEA
        // Slate and Sea: a ring inside the 48 dp box, so the button swells less to leave room for it
        if (slate && active) {
            Box(Modifier.fillMaxSize().border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), CircleShape))
        }
        val scale by animateFloatAsState(
            if (active) (if (slate) 1.05f else 1.2f) else 1f,
            spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
            label = "micScale",
        )
        val fill by animateColorAsState(
            if (active) iconFill(MaterialTheme.colorScheme.primary) else Color.Transparent,
            tween(160),
            label = "micFill",
        )
        val tint by animateColorAsState(
            if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            tween(160),
            label = "micTint",
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(40.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .background(fill),
        ) {
            Icon(painterResource(R.drawable.ic_mic_24dp), contentDescription = null, tint = tint)
        }
    }
}

@Composable
private fun RecordingIndicator(
    recording: VoiceRecording,
    locked: Boolean,
    slide: Float,
    actions: ChatActions,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var elapsed by remember(recording.startedAt) {
        mutableLongStateOf(SystemClock.elapsedRealtime() - recording.startedAt)
    }
    LaunchedEffect(recording.startedAt) {
        while (true) {
            elapsed = SystemClock.elapsedRealtime() - recording.startedAt
            delay(200)
        }
    }
    val blink by
        rememberInfiniteTransition(label = "rec")
            .animateFloat(1f, 0.2f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "dot")
    // the row slides in from the left and fades in instead of popping into place
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(220, easing = FastOutSlowInEasing)) }
    val enterShift = with(LocalDensity.current) { 32.dp.toPx() }
    val slideShift = with(LocalDensity.current) { 64.dp.toPx() }
    val mark = stringResource(R.string.tatrak_voice_plain_mark)
    val connecting = stringResource(R.string.tatrak_voice_headset_connecting)
    val description =
        if (recording.connecting) connecting
        else stringResource(R.string.tatrak_voice_recording).let { if (recording.plainFile) "$it, $mark" else it }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .heightIn(min = 50.dp)
                .graphicsLayer {
                    alpha = appear.value
                    translationX = -(1f - appear.value) * enterShift
                }
                .padding(start = 16.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = description
                },
    ) {
        if (LocalTatrakStyle.current == TatrakStyle.SLATE_SEA) {
            // a static halo behind the blinking dot (no second animation)
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(RecordingRed.copy(alpha = 0.18f)))
                Box(Modifier.size(10.dp).alpha(blink).clip(CircleShape).background(RecordingRed))
            }
            Spacer(Modifier.width(6.dp))
        } else {
            Box(Modifier.size(10.dp).alpha(blink).clip(CircleShape).background(RecordingRed))
            Spacer(Modifier.width(10.dp))
        }
        val seconds = elapsed / 1000
        if (recording.connecting) Text(connecting, fontSize = 16.sp, color = colors.onSurfaceVariant, maxLines = 1)
        else Text("%d:%02d".format(seconds / 60, seconds % 60), fontSize = 16.sp, color = colors.onSurface)
        if (recording.plainFile) {
            Spacer(Modifier.width(6.dp))
            Icon(
                painterResource(R.drawable.ic_lock_open_outline_24dp),
                contentDescription = mark,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        if (locked) {
            TextButton(onClick = { actions.stopRecording(send = false) }) {
                Text(stringResource(R.string.cancel), color = colors.error)
            }
        } else {
            // follows the finger to the left and fades out as the cancel distance is reached
            Text(
                stringResource(R.string.tatrak_voice_slide_hint),
                fontSize = 14.sp,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier.graphicsLayer {
                        translationX = -slide * slideShift
                        alpha = 1f - slide
                    },
            )
        }
    }
}

/**
 * The keyboard's height once it has settled (not a frame of its animation), so the emoji panel
 * takes exactly its place. Its own scope, so only this recomposes while the keyboard animates.
 */
@Composable
private fun KeyboardHeight(ime: WindowInsets, target: WindowInsets, nav: WindowInsets, onHeight: (Int) -> Unit) {
    val density = LocalDensity.current
    val bottom = ime.getBottom(density)
    val targetBottom = target.getBottom(density)
    val navBottom = nav.getBottom(density)
    SideEffect { if (keyboardSettled(bottom, targetBottom, navBottom)) onHeight(bottom - navBottom) }
}

/**
 * Picked attachments waiting for Send: square previews with a remove button, file icon otherwise. A tap on a photo draws on
 * it, which its pencil shows; a video has a play mark. An attachment that was just added scrolls into view.
 */
@Composable
private fun PreviewStrip(previews: List<String>, actions: ChatActions, modifier: Modifier) {
    val sizePx = with(LocalDensity.current) { PreviewSize.roundToPx() }
    val view = LocalViewConfiguration.current
    val touch = remember(view) { object : ViewConfiguration by view { override val minimumTouchTargetSize = DpSize(RemoveArea, RemoveArea) } }
    val list = rememberLazyListState()
    var count by remember { mutableIntStateOf(previews.size) }
    LaunchedEffect(previews.size) {
        val added = previews.size > count
        count = previews.size
        if (added) list.animateScrollToItem(previews.lastIndex)
    }
    LazyRow(
        state = list,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(start = 10.dp, end = 4.dp),
        modifier = modifier.padding(vertical = 6.dp),
    ) {
        items(previews, key = { it }) { key ->
            val thumbnail by produceState<Bitmap?>(null, key) { value = actions.previewThumbnail(key, sizePx) }
            Box(Modifier.size(PreviewSize).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                val bitmap = thumbnail
                if (bitmap != null) {
                    Image(
                        remember(bitmap) { bitmap.asImageBitmap() },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.ic_description_24dp),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                if (remember(key) { actions.canDrawOn(key) }) {
                    val draw = stringResource(R.string.tatrak_drawing_photo)
                    // beside the remove button, not around it: that one's enlarged touch target would take the middle too
                    Box(Modifier.matchParentSize().clickable(role = Role.Button) { actions.drawOn(key) }.semantics { contentDescription = draw })
                    PreviewMark(R.drawable.ic_edit_24dp, 26.dp, Modifier.align(Alignment.BottomStart).padding(4.dp).testTag("preview_pencil"))
                }
                if (remember(key) { actions.isVideo(key) }) {
                    PreviewMark(R.drawable.ic_play_arrow_24dp, 32.dp, Modifier.align(Alignment.Center).testTag("preview_play"))
                }
                CompositionLocalProvider(LocalViewConfiguration provides touch) {
                    Box(
                        Modifier.align(Alignment.TopEnd)
                            .size(RemoveArea)
                            .clickable(onClickLabel = stringResource(R.string.tatrak_chat_remove_attachment)) { actions.removePreview(key) },
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        PreviewMark(R.drawable.ic_close_24dp, 26.dp, Modifier.padding(4.dp), stringResource(R.string.tatrak_chat_remove_attachment))
                    }
                }
            }
        }
    }
}

/** A white icon on a dark circle, readable on any picture. */
@Composable
private fun PreviewMark(icon: Int, size: Dp, modifier: Modifier, description: String? = null) {
    Box(modifier.size(size).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = description, tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}

private val PreviewSize = 80.dp

/** Telegram's corner that removes a photo in its album preview; Compose's own 48 dp would reach the middle, which draws. */
private val RemoveArea = 36.dp

/** Holds the emoji picker between openings of the panel. */
internal class EmojiPickerSlot {
    var view: EmojiPickerView? = null
}

/**
 * The installed emoji2 picker. One per [slot] and chat screen: inflating it and loading its emoji
 * data took a frame hitch on every open.
 */
@Composable
internal fun EmojiPicker(slot: EmojiPickerSlot, onPick: (String) -> Unit, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            val view = slot.view ?: EmojiPickerView(context).also { slot.view = it }
            (view.parent as? ViewGroup)?.removeView(view)
            view
        },
        update = { view -> view.setOnEmojiPickedListener { onPick(it.emoji) } },
        modifier = modifier,
    )
}

/** Sticker tiles decoded at tile size, kept while the app runs (a few MB). */
private object StickerThumbs {
    private val cache =
        object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }

    fun cached(file: File, sizePx: Int): Bitmap? = cache.get(file.path + "@" + sizePx)

    fun decode(file: File, sizePx: Int): Bitmap? {
        cached(file, sizePx)?.let { return it }
        // sticker files are encrypted: decoded by the store, which refuses a damaged one
        val store = EncryptedMediaStore.get()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        store.decodeBitmap(file, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val bitmap = store.decodeBitmap(file, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        cache.put(file.path + "@" + sizePx, bitmap)
        return bitmap
    }
}

/** What sits in place of the keyboard under the composer. */
internal enum class KeyboardPanel { NONE, EMOJI, ATTACH }

/** Emoji (the installed emoji2 picker) and stickers in place of the keyboard, as tall as it was. */
@Composable
private fun EmojiPanel(
    height: Dp,
    input: TextFieldValue,
    onInputChange: (TextFieldValue) -> Unit,
    actions: ChatActions,
    emojiPicker: EmojiPickerSlot,
    container: Color = MaterialTheme.colorScheme.surface,
    /** False in a group private message (text only): emoji without the stickers tab. */
    stickers: Boolean = true,
) {
    val current by rememberUpdatedState(input)
    var stickerTab by rememberSaveable { mutableStateOf(false) }
    val showStickers = stickers && stickerTab
    Column(Modifier.fillMaxWidth().height(height)) {
        if (stickers) {
            TabRow(selectedTabIndex = if (stickerTab) 1 else 0, containerColor = container) {
                TextTab(stringResource(R.string.tatrak_chat_emoji), !stickerTab, { stickerTab = false })
                TextTab(stringResource(R.string.tatrak_stickers), stickerTab, { stickerTab = true })
            }
        }
        if (showStickers) {
            StickerGrid(actions, Modifier.weight(1f))
        } else {
            EmojiPicker(emojiPicker, { onInputChange(current.insertAtCursor(it)) }, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
private fun StickerGrid(actions: ChatActions, modifier: Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { StickerStore.load(context) }
    val scope = rememberCoroutineScope()
    val packs by StickerStore.stickers.collectAsState()
    var deleting by remember { mutableStateOf<File?>(null) }
    var deletingPack by remember { mutableStateOf<StickerPack?>(null) }
    val own = packs.firstOrNull()
    val tilePx = with(LocalDensity.current) { 76.dp.roundToPx() }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(76.dp),
        contentPadding = PaddingValues(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        item(key = "add") {
            StickerTile(R.drawable.ic_add_24dp, R.string.tatrak_stickers_add, actions::importStickers)
        }
        if (own != null && own.files.isNotEmpty()) {
            item(key = "share") {
                StickerTile(R.drawable.ic_share_24dp, R.string.tatrak_stickers_share, actions::shareStickers)
            }
        }
        for (pack in packs) {
            if (pack.id.isNotEmpty()) {
                item(key = "header-" + pack.id, span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp, top = 8.dp)) {
                        Text(
                            pack.name,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { deletingPack = pack }) {
                            Icon(
                                painterResource(R.drawable.ic_delete_24dp),
                                contentDescription = stringResource(R.string.tatrak_stickers_delete_pack),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            items(pack.files, key = { pack.id + "/" + it.name }, contentType = { "sticker" }) { file ->
                val bitmap by
                    produceState(StickerThumbs.cached(file, tilePx), file) {
                        if (value == null) {
                            value =
                                withContext(mediaDecodeDispatcher) {
                                    currentCoroutineContext().ensureActive()
                                    StickerThumbs.decode(file, tilePx)
                                }
                        }
                    }
                Box(
                    Modifier.aspectRatio(1f).padding(4.dp).combinedClickable(
                        onClickLabel = stringResource(R.string.tatrak_chat_send),
                        onLongClickLabel = stringResource(R.string.delete),
                        onLongClick = { deleting = file },
                    ) {
                        actions.sendSticker(file)
                    }
                ) {
                    bitmap?.let {
                        Image(
                            remember(it) { it.asImageBitmap() },
                            contentDescription = stringResource(R.string.tatrak_sticker),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
    if (packs.all { it.files.isEmpty() }) {
        Text(
            stringResource(R.string.tatrak_stickers_empty),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        )
    }
    deleting?.let { file ->
        ConfirmDelete(R.string.tatrak_sticker_delete, { deleting = null }) { scope.launch { StickerStore.delete(context, file) } }
    }
    deletingPack?.let { pack ->
        ConfirmDelete(R.string.tatrak_stickers_delete_pack_confirm, { deletingPack = null }) {
            scope.launch { StickerStore.deletePack(context, pack) }
        }
    }
}

@Composable
private fun StickerTile(icon: Int, label: Int, onClick: () -> Unit) {
    val text = stringResource(label)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.aspectRatio(1f).padding(4.dp).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClickLabel = text, onClick = onClick),
    ) {
        Icon(painterResource(icon), contentDescription = text, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ConfirmDelete(message: Int, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(stringResource(message)) },
        confirmButton = {
            TextButton(onClick = { onDelete(); onDismiss() }) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Replaces the selection (or inserts at the cursor) and puts the cursor after [text]. */
internal fun TextFieldValue.insertAtCursor(text: String): TextFieldValue {
    val start = minOf(selection.start, selection.end)
    val end = maxOf(selection.start, selection.end)
    return TextFieldValue(this.text.replaceRange(start, end, text), TextRange(start + text.length))
}

/** Inserts a link as a separate token while preserving the surrounding text. */
internal fun TextFieldValue.insertLinkAtCursor(link: String): TextFieldValue {
    val start = minOf(selection.start, selection.end)
    val end = maxOf(selection.start, selection.end)
    val before = if (start > 0 && !text[start - 1].isWhitespace()) " " else ""
    val after = if (end < text.length && !text[end].isWhitespace()) " " else ""
    return insertAtCursor(before + link + after)
}

internal fun appendToDraft(draft: String, link: String): String =
    draft + (if (draft.isNotEmpty() && !draft.last().isWhitespace()) " " else "") + link

/** The recording dot. */
private val RecordingRed = Color(0xFFE53935)

private const val HoldMillis = 250L
private const val MinRecordingMillis = 1000L

/**
 * The [panels] slide up from behind the input and back down, the last ones staying drawn on the way out. The default spring
 * is the composer's own height and `animateItem`'s, so a reply sent moves the messages in step (Telegram: 250 ms).
 */
@Composable
private fun ContextPanels(panels: (@Composable () -> Unit)?, content: @Composable (@Composable () -> Unit) -> Unit) {
    val last = remember { arrayOf(panels) }
    if (panels != null) last[0] = panels
    AnimatedVisibility(
        panels != null,
        enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
        modifier = Modifier.inertWhile(panels == null),
    ) {
        last[0]?.let { content(it) }
    }
}

/** The scheduled panel above [contextPanels]' panels. */
private fun contextPanels(
    composer: ComposerInfo,
    reply: ReplyPreview?,
    privateTo: String?,
    actions: ChatActions,
    scheduled: List<ScheduledStore.Row>,
    onScheduled: () -> Unit,
): (@Composable () -> Unit)? {
    val panels = contextPanels(composer, reply, privateTo, actions)
    if (scheduled.isEmpty()) return panels
    return {
        Column(Modifier.animateContentSize()) {
            ScheduledPanel(scheduled, onScheduled)
            panels?.invoke()
        }
    }
}

/** "N scheduled messages", "N scheduled, M not sent" or, all blocked, "N scheduled messages not sent"; opens the sheet. */
@Composable
private fun ScheduledPanel(scheduled: List<ScheduledStore.Row>, onClick: () -> Unit) {
    val blocked = scheduled.count { it.state == ScheduledStore.BLOCKED }
    val title =
        if (blocked == 0) pluralStringResource(R.plurals.tatrak_scheduled_count, scheduled.size, scheduled.size)
        else if (blocked == scheduled.size) pluralStringResource(R.plurals.tatrak_scheduled_count_not_sent, blocked, blocked)
        else stringResource(R.string.tatrak_scheduled_count_blocked, scheduled.size, blocked)
    // the next one that will go out; when every row is blocked, why the first one was
    val next = scheduled.filter { it.state != ScheduledStore.BLOCKED }.minOfOrNull { it.due }
    val text = if (next != null) scheduledTime(LocalContext.current, LocalConfiguration.current.locales[0], next) else blockText(scheduled.first()).orEmpty()
    ContextPanel(R.drawable.ic_schedule_24dp, title, text, onClose = null, onClick = onClick)
}

/**
 * The edit panel, or the reply and the private-message panels: both at once are a private reply (a PM quoting a
 * message). Starting an edit ends a private message, so the two never meet.
 */
private fun contextPanels(composer: ComposerInfo, reply: ReplyPreview?, privateTo: String?, actions: ChatActions): (@Composable () -> Unit)? {
    val editing = composer.editing
    return when {
        editing != null -> {
            { ContextPanel(R.drawable.ic_edit_24dp, stringResource(R.string.tatrak_chat_editing), editing.text, actions::cancelEdit) }
        }
        reply == null && privateTo == null -> null
        else -> {
            {
                Column {
                    if (reply != null) {
                        ContextPanel(R.drawable.ic_reply_24dp, stringResource(R.string.tatrak_chat_reply_to, reply.name), reply.text, actions::cancelReply, reply.thumbnailFor(actions))
                    }
                    if (privateTo != null) {
                        ContextPanel(R.drawable.ic_person_24dp, stringResource(R.string.send_private_message), privateTo, actions::cancelPrivateMessage)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ContextPanel(
    icon: Int,
    title: String,
    text: String,
    onClose: (() -> Unit)?,
    thumbnail: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth().height(52.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(start = 14.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Box(Modifier.width(2.dp).height(34.dp).background(colors.primary))
        Spacer(Modifier.width(8.dp))
        if (thumbnail != null) {
            thumbnail()
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = colors.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text.replace('\n', ' '), // else the one line shown is cut as wide as the first
                color = colors.onSurface,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onClose != null) {
            IconButton(onClick = onClose) {
                Icon(
                    painterResource(R.drawable.ic_close_24dp),
                    contentDescription = stringResource(R.string.cancel),
                    tint = colors.onSurfaceVariant,
                )
            }
        } else {
            Spacer(Modifier.width(14.dp))
        }
    }
}

/** Telegram's reply panel (ChatReplyContainer): a 34 dp square with 2 dp corners, the text 10 dp after it. */
private fun ReplyPreview.thumbnailFor(actions: ChatActions): (@Composable () -> Unit)? =
    if (thumbnail) { { ReplyThumbnail(uuid, 34.dp, 2.dp, actions) } } else null

@Composable
private fun Notice(text: String, actions: ChatActions) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = actions::openClassic) {
            Text(stringResource(R.string.tatrak_chat_classic_view), color = TatrakTheme.chatColors.link)
        }
    }
}
