package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.ui.chatlist.inErrorColor
import am.cyberhayq.chat.ui.common.MenuEntry
import am.cyberhayq.chat.ui.common.sideInsets
import am.cyberhayq.chat.ui.theme.contentOn
import am.cyberhayq.chat.ui.theme.LocalCorners
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.toSize
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import am.cyberhayq.chat.ui.theme.glassBackdrop
import am.cyberhayq.chat.ui.theme.outerShadow
import am.cyberhayq.chat.ui.theme.backdropSource
import am.cyberhayq.chat.ui.theme.fadeUnderBars
import am.cyberhayq.chat.ui.theme.rememberBarBackdrop
import am.cyberhayq.chat.ui.chatlist.ClassicBars
import am.cyberhayq.chat.ui.chatlist.FloatingTopBar
import am.cyberhayq.chat.ui.chatlist.LocalHeaderPills
import am.cyberhayq.chat.ui.chatlist.PieceInset
import am.cyberhayq.chat.ui.chatlist.PresenceDot
import am.cyberhayq.chat.ui.chatlist.TatrakAppBar
import am.cyberhayq.chat.ui.common.BAR_FADE_MS
import am.cyberhayq.chat.ui.common.BarFade
import am.cyberhayq.chat.ui.common.ChangeVisibility
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.material3.Scaffold
import androidx.compose.ui.graphics.RectangleShape
import am.cyberhayq.chat.ui.theme.NavigationBarStyle
import am.cyberhayq.chat.ui.theme.StatusBarIcons
import am.cyberhayq.chat.ui.theme.rememberStringPreference
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.produceState
import androidx.compose.runtime.Stable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.utils.UIHelper
import java.io.File
import java.time.ZoneId
import java.util.Date
import java.util.TimeZone
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** Everything the chat screen asks of its host; messages are referenced by uuid only. */
interface ChatActions {
    fun back()

    fun openDetails()

    fun openSearch()

    fun toggleMute()

    fun togglePin()

    fun openClassic()

    /** The button of [banner], as the classic snackbar's listener for that case. */
    fun bannerAction(banner: ChatBanner)

    /** [BlockMenu]: block the whole domain, or this contact alone. */
    fun block(domain: Boolean) {}

    /** [BlockMenu]: decline the pending subscription request without blocking. */
    fun rejectSubscription() {}

    /** The "Load more messages" row: MessageAdapter.loadMoreMessages. */
    fun loadHistory() {}

    /** An R.id.encryption_choice_* of the classic menu. */
    fun selectEncryption(itemId: Int)

    fun send()

    fun attachGallery()

    /** Camera photo, the classic ATTACHMENT_CHOICE_TAKE_PHOTO flow. */
    fun takePhoto()

    /** Camera video, the classic ATTACHMENT_CHOICE_RECORD_VIDEO flow. */
    fun recordVideo()

    fun attachFile()

    fun attachLocation()

    /** A phone contact as a vCard file, the classic ATTACHMENT_CHOICE_CONTACT flow. */
    fun attachContact()

    /** Hold-to-record began; false when it could not (permission asked, PGP, no microphone). */
    fun startRecording(): Boolean

    fun stopRecording(send: Boolean)

    fun loadMore()

    /** The newest message on screen once scrolling settles. */
    fun markRead(uuid: String)

    fun reply(uuid: String)

    /** Reply to [uuid] with only [text], the part of it that was selected. */
    fun quote(uuid: String, text: String) {}

    /** The message [uuid] answers is not loaded: load older history until it is, then show it. */
    fun openReply(uuid: String) {}

    fun cancelReply()

    fun edit(uuid: String)

    fun cancelEdit()

    fun copy(uuid: String)

    fun retry(uuid: String)

    fun share(uuid: String)

    fun toggleReaction(uuid: String, emoji: String)

    /** A reaction from the picker sheet, as AddReactionActivity adds it (never removes one). */
    fun addReaction(uuid: String, emoji: String)

    fun openMedia(uuid: String)

    fun download(uuid: String)

    fun saveFile(uuid: String)

    fun cancelTransfer(uuid: String)

    fun sendSticker(file: File)

    /** Picks pictures from the gallery and adds them to [StickerStore]. */
    fun importStickers()

    /** Uploads the own set as a pack and puts its link into the composer. */
    fun shareStickers()

    /** Copies a received sticker into the own set. */
    fun addSticker(uuid: String)

    /** This chat's wallpaper spec ([Wallpapers]); null follows the app-wide one. */
    fun setWallpaper(spec: String?)

    /** Picks a photo from the gallery and makes it this chat's wallpaper. */
    fun pickWallpaperPhoto()

    /** Asks: delete on this device only, or (own messages) for everyone via XEP-0424. */
    fun delete(uuid: String)

    /** Selection bar: [delete]'s question once for all [uuids] (oldest first), then [onDeleted] once they are gone. */
    fun deleteMessages(uuids: List<String>, onDeleted: () -> Unit) {}

    /** Selection bar: the texts of [uuids] (oldest first) on the clipboard in Telegram's format. */
    fun copyMessages(uuids: List<String>) {}

    /** Selection bar: one chat picker for [uuids] (oldest first); the texts arrive as a quote, the files together. */
    fun forwardMessages(uuids: List<String>) {}

    fun openLocation(uuid: String)

    fun toggleVoice(uuid: String)

    /** [fraction] of the clip that is loaded in the player, 0..1. */
    fun seekVoice(uuid: String, fraction: Float)

    /** The bars of a voice bubble ([VoiceWaveform]); empty when the file cannot be decoded, null while unavailable. */
    suspend fun loadWaveform(uuid: String): ByteArray? = null

    fun openLink(url: String)

    /** Called off the main thread by the image bubbles; null while unavailable. */
    suspend fun loadThumbnail(uuid: String, sizePx: Int): Bitmap?

    /** The thumbnail if it is already in memory (a map lookup), so a rebound bubble starts with it. */
    fun cachedThumbnail(uuid: String): Bitmap? = null

    /** Square preview of a picked attachment waiting for Send; null for files without one. */
    suspend fun previewThumbnail(key: String, sizePx: Int): Bitmap? = null

    fun removePreview(key: String) {}

    /** Whether the picked attachment is a photo that can be drawn on ([drawOn]). */
    fun canDrawOn(key: String): Boolean = false

    /** Opens [PhotoDrawingScreen] for a picked photo. */
    fun drawOn(key: String) {}

    /** Whether the picked attachment is a video, which gets a play mark. */
    fun isVideo(key: String): Boolean = false

    /** Header call button; the classic audio / video call flow with its permission checks. */
    fun call(video: Boolean) {}

    /** Opens the running call with this contact. */
    fun returnToCall() {}

    fun viewEditHistory(uuid: String) {}

    fun showError(uuid: String) {}

    /** The key list (contact's or own account's) with this message's key highlighted. */
    fun openMessageKey(uuid: String) {}

    fun openWith(uuid: String) {}

    fun deleteFile(uuid: String) {}

    fun copyLink(uuid: String) {}

    fun copyUrl(uuid: String) {}

    /** Opens the in-app chat picker with this message, not the system chooser. */
    fun forward(uuid: String) {}

    fun archive() {}

    fun clearHistory() {}

    fun toggleBlock() {}

    /** Ctrl+Up: edit the newest own message; false when there is none. */
    fun editLast(): Boolean = false

    /** Group avatar long press: the classic onContactPictureClicked, which puts the sender's nick into the message. */
    fun mentionSender(uuid: String) {}

    /** Group avatar tap: the classic onContactPictureLongClicked participant menu's visible entries; none outside a group. */
    fun senderMenu(uuid: String): List<MenuEntry> = emptyList()

    /** A reactor's avatar; called off the main thread; null while unavailable. */
    suspend fun reactorAvatar(uuid: String, who: String, sizePx: Int): Bitmap? = null

    /** Tap on another member's row: the avatar tap's participant menu; empty outside a group. */
    fun reactorMenu(uuid: String, who: String): List<MenuEntry> = emptyList()

    /** The private-message bar's X: the classic composer's cancel, setNextCounterpart(null). */
    fun cancelPrivateMessage() {}

    /** The group's participants for the "@" list, own nick left out; called off the main thread. */
    suspend fun mentionCandidates(): List<MentionCandidate> = emptyList()

    /** A participant's avatar for the "@" list; null while unavailable. */
    suspend fun mentionAvatar(nick: String, sizePx: Int): Bitmap? = null

    /** These mentions ([ChatState.mentions]) were shown on screen or jumped to. */
    fun mentionsSeen(uuids: Collection<String>) {}

    /** The loaded chat has made its initial scroll; the next layout shows its first messages. */
    fun listReady() {}

    /** The send button's long-press menu: opens the schedule picker for the composer's text. */
    fun scheduleMessage() {}

    /** The picker's choice for [pick], already within its bounds. */
    fun schedulePicked(pick: SchedulePick, due: Long) {}

    fun dismissSchedulePick() {}

    /** The scheduled sheet's buttons, with the row as the user saw it. */
    fun sendScheduledNow(row: ScheduledStore.Row) {}

    fun changeScheduledTime(row: ScheduledStore.Row) {}

    fun deleteScheduled(row: ScheduledStore.Row) {}
}

/** Does nothing (no read markers either): the chat preview's actions and the tests' base. */
internal open class NoChatActions : ChatActions {
    override fun back() = Unit
    override fun openDetails() = Unit
    override fun openSearch() = Unit
    override fun toggleMute() = Unit
    override fun togglePin() = Unit
    override fun openClassic() = Unit
    override fun bannerAction(banner: ChatBanner) = Unit
    override fun selectEncryption(itemId: Int) = Unit
    override fun send() = Unit
    override fun attachGallery() = Unit
    override fun attachFile() = Unit
    override fun attachLocation() = Unit
    override fun attachContact() = Unit
    override fun takePhoto() = Unit
    override fun recordVideo() = Unit
    override fun startRecording() = false
    override fun stopRecording(send: Boolean) = Unit
    override fun loadMore() = Unit
    override fun markRead(uuid: String) = Unit
    override fun reply(uuid: String) = Unit
    override fun cancelReply() = Unit
    override fun edit(uuid: String) = Unit
    override fun cancelEdit() = Unit
    override fun copy(uuid: String) = Unit
    override fun retry(uuid: String) = Unit
    override fun share(uuid: String) = Unit
    override fun toggleReaction(uuid: String, emoji: String) = Unit
    override fun addReaction(uuid: String, emoji: String) = Unit
    override fun openMedia(uuid: String) = Unit
    override fun download(uuid: String) = Unit
    override fun saveFile(uuid: String) = Unit
    override fun seekVoice(uuid: String, fraction: Float) = Unit
    override fun cancelTransfer(uuid: String) = Unit
    override fun delete(uuid: String) = Unit
    override fun setWallpaper(spec: String?) = Unit
    override fun pickWallpaperPhoto() = Unit
    override fun sendSticker(file: File) = Unit
    override fun importStickers() = Unit
    override fun shareStickers() = Unit
    override fun addSticker(uuid: String) = Unit
    override fun openLocation(uuid: String) = Unit
    override fun toggleVoice(uuid: String) = Unit
    override fun openLink(url: String) = Unit
    override suspend fun loadThumbnail(uuid: String, sizePx: Int): Bitmap? = null
}

/**
 * Scroll to and briefly highlight this message once it is in the list (a search result).
 * [id] tells two requests for the same message apart.
 */
@Immutable
data class MessageFocus(val uuid: String, val id: Long = System.nanoTime())

/** [thumbnail]: the answered message's picture is drawn beside the text (see [hasReplyThumbnail]). */
@Immutable
data class ReplyPreview(val uuid: String, val name: String, val text: String, val color: Int, val thumbnail: Boolean = false)

/** Older messages are asked for while this many items are left above the top visible one. */
private const val LOAD_MORE_AHEAD = 25

@Composable
fun ChatScreen(
    state: ChatState,
    input: TextFieldValue,
    onInputChange: (TextFieldValue) -> Unit,
    reply: ReplyPreview?,
    actions: ChatActions,
    voice: StateFlow<VoicePlayback>,
    recording: StateFlow<VoiceRecording>,
    modifier: Modifier = Modifier,
    focus: MessageFocus? = null,
    onFocused: (MessageFocus) -> Unit = {},
    /** Keys of picked attachments waiting for Send. */
    previews: List<String> = emptyList(),
    /** A short notice (string resource) that fades in at the top of the chat. */
    notice: Int? = null,
    /** The notice has faded out: clear it, so the next one shows again and an old one does not come back. */
    onNoticeShown: () -> Unit = {},
    /** Mentions already shown or jumped to; dropped from the "@" button. */
    seenMentions: Set<String> = emptySet(),
    /** A group private message's occupant (text only); null when writing to the room. */
    privateTo: String? = null,
    /** Read-only, for [ChatPreview]: no composer, no banner, no header buttons, no message menu or selection. */
    preview: Boolean = false,
    /** The message list's scroll state, when the caller must see it ([ChatPreview]: a touch that stops a fling). */
    listState: LazyListState? = null,
    /** Where the list opens instead of the unread divider: a [ChatPreview] card that became this chat. */
    startAt: ScrollAnchor? = null,
    /** The voice mini bar under the header, above the banner (the default shows none). */
    voiceBar: StateFlow<VoiceBarState?> = NoVoiceBar,
    voiceBarActions: VoiceBarActions = NoVoiceBarActions,
    /** The open schedule picker; its state lives with the host, which reopens it after the trust screen. */
    schedulePick: SchedulePick? = null,
) {
    val menu = remember(state.conversationUuid) { mutableStateOf<Pair<String, Rect>?>(null) }
    val menuKey = remember(menu) { derivedStateOf { menu.value?.first } }
    val sendMenu = remember(state.conversationUuid) { SendMenuState() }
    // the menu overlays fill this screen; the bounds of the long-pressed bubble or send button are taken relative to it
    val screen = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // the message whose "more reactions" picker is open; dropped when the fragment shows another conversation
    var reactingTo by rememberSaveable(state.conversationUuid) { mutableStateOf<String?>(null) }
    val reactionPicker = remember { EmojiPickerSlot() }
    var infoFor by rememberSaveable(state.conversationUuid) { mutableStateOf<String?>(null) }
    // message uuid and pressed emoji of the open "who reacted" sheet; dropped with the conversation
    var reactorsFor by rememberSaveable(state.conversationUuid) { mutableStateOf(emptyList<String>()) }
    // key of the avatar read row whose readers sheet is open
    var readersFor by rememberSaveable(state.conversationUuid) { mutableStateOf<String?>(null) }
    var wallpaperOpen by rememberSaveable { mutableStateOf(false) }
    var scheduledOpen by rememberSaveable(state.conversationUuid) { mutableStateOf(false) }
    var selection by rememberSaveable(state.conversationUuid) { mutableStateOf(emptyList<String>()) }
    // newest first like the list; messages that left the list drop out
    val selected = remember(selection, state.items) {
        if (selection.isEmpty()) {
            emptyList()
        } else {
            val keys = selection.toHashSet()
            state.items.filterIsInstance<MessageItem>().filter { it.key in keys }
        }
    }
    val selecting = selected.isNotEmpty()
    // vanished keys go from the saved selection too, so they neither block the menu nor come back selected
    LaunchedEffect(selected) { if (state.items.isNotEmpty() && selected.size != selection.size) selection = selected.map { it.key } }
    BackHandler(enabled = selecting) { selection = emptyList() }
    // parts of messages quoted so far: each one opens the keyboard (Telegram). Not saved: a rotation does not open it again
    var quotes by remember { mutableIntStateOf(0) }
    BlockSwipeBack(selecting)
    val uriHandler = remember(actions) {
        object : UriHandler {
            override fun openUri(uri: String) = actions.openLink(uri)
        }
    }
    CompositionLocalProvider(
        LocalUriHandler provides uriHandler,
        // Material's default tracking looks loose next to the bubbles
        LocalTextStyle provides LocalTextStyle.current.copy(letterSpacing = 0.sp),
        LocalMenuMessage provides menuKey,
    ) {
        Box(modifier.fillMaxSize().onPlaced { screen[0] = it }) {
            val global = rememberStringPreference(AppSettings.WALLPAPER)
            val wallpaper = state.wallpaper ?: global
            val dark = ChatScreenTheme.colors.isDark
            // transparent three buttons over the wallpaper, without the system's contrast scrim; the scrim below keeps them readable
            // a side-mounted bar (landscape) keeps the system scrim: our own one covers only the bottom edge
            val sideBar = WindowInsets.tappableElement.let { it.getLeft(LocalDensity.current, LayoutDirection.Ltr) + it.getRight(LocalDensity.current, LayoutDirection.Ltr) > 0 }
            if (LocalFloatingBars.current && !preview && !sideBar) NavigationBarStyle(darkIcons = !dark)
            // blur under floating bars: the wallpaper is drawn with the messages too, so the bars blur both; this one shows
            // where the messages are masked (around the header's pieces)
            val backdrop = rememberBarBackdrop()
            val floating = LocalFloatingBars.current
            // Glass with floating bars off: the classic bars and composer, glass, over the messages running under them
            val glass = LocalGlassBars.current
            ChatWallpaper(wallpaper, dark, Modifier.fillMaxSize())
            val tint =
                Wallpapers.preset(wallpaper)?.takeIf { it.id != Wallpapers.DEFAULT }
                    ?.let { (if (dark) it.night else it.day)[0] }
            CompositionLocalProvider(LocalWallpaperTint provides tint) {
                val header = @Composable {
                    // here, not in the two bars: while they fade both are composed. The preview's dialog sits over the list,
                    // which owns the status bar; its dispose would reset it
                    if (!preview) StatusBarIcons(dark = TatrakTheme.chatColors.topBar.luminance() > 0.5f)
                    val lastSelected = remember { arrayOf(selected) }
                    if (selecting) lastSelected[0] = selected
                    val oldestFirst = lastSelected[0].asReversed()
                    BarFade(selecting) { bySelection -> if (bySelection) {
                        fun keys(can: (MessageActions) -> Boolean) = oldestFirst.filter { can(it.actions) }.map { it.key }.takeIf { it.isNotEmpty() }
                        SelectionBar(
                            count = oldestFirst.size,
                            onClose = { selection = emptyList() },
                            onCopy = keys { it.canCopy }?.let { { actions.copyMessages(it); selection = emptyList() } },
                            onForward = keys { it.canShare }?.let { { actions.forwardMessages(it); selection = emptyList() } },
                            onDelete =
                                if (oldestFirst.all { it.actions.canDelete }) {
                                    { actions.deleteMessages(oldestFirst.map { it.key }) { selection = emptyList() } }
                                } else {
                                    null
                                },
                        )
                    } else {
                        ChatTopBar(state.header, state.composer.encryption, actions, preview) { wallpaperOpen = true }
                    } }
                }
                // read through a State, so a new message does not make a new onMenu and recompose every row
                val headerState = rememberUpdatedState(state.header)
                val messages: @Composable (PaddingValues?) -> Unit = { bars ->
                    key(state.conversationUuid) {
                        MessageList(
                            state, actions, voice, focus, onFocused, seenMentions,
                            selection = remember(selected) { selected.map { it.key } },
                            onSelectionChange = { if (!preview) selection = it },
                            onQuote = { item, text ->
                                actions.quote(item.key, text)
                                selection = emptyList()
                                quotes++
                            },
                            onMenu = { item, bubble ->
                                if (selecting || preview) Unit
                                // a call record's only action is the call back, and that asks for confirmation itself (RtpCallStarter)
                                else if (item.kind == MessageKind.CALL) { if (headerState.value.ongoingCall) actions.returnToCall() else if (headerState.value.canCall) actions.call(false) }
                                else menu.value = item.key to bounds(screen[0], bubble)
                            },
                            // while selecting the chips have no long press: a press anywhere on a row toggles it
                            onReactors = if (preview || selecting) null else { item, emoji -> reactorsFor = listOf(item.key, emoji) },
                            onReaders = if (preview || selecting) null else { item -> readersFor = item.key },
                            bars = bars,
                            blurred = backdrop != null,
                            preview = preview,
                            external = listState,
                            startAt = startAt,
                        )
                    }
                }
                val composer: @Composable (Modifier) -> Unit = { composerModifier ->
                    if (!preview) Column(composerModifier.fillMaxWidth()) {
                        state.contactZone?.let { zone -> key(zone) { ContactTimeChip(zone) } }
                        Composer(
                            composer = state.composer,
                            input = input,
                            onInputChange = onInputChange,
                            reply = reply,
                            privateTo = privateTo,
                            actions = actions,
                            recording = recording,
                            previews = previews,
                            newest = state.items.firstNotNullOfOrNull { it as? MessageItem }?.key,
                            backdrop = backdrop,
                            scheduled = state.scheduled,
                            onScheduled = { scheduledOpen = true },
                            sendMenu = sendMenu,
                            typeRequest = quotes,
                        )
                    }
                }
                if (floating || glass) {
                    // a short window: the composer (its emoji panel) gets the height left under the bars, as in the classic column
                    var barsHeight by remember { mutableIntStateOf(0) }
                    // the messages fill the screen under the pills (or the glass bars); the Scaffold measures the bars before the
                    // body and hands it their heights in the same pass (no frame late), which the list reads while laid out
                    Scaffold(
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets(0),
                        // the margins take touches too: messages faded out under them are not tappable
                        topBar = {
                            Column(Modifier.pointerInput(Unit) {}.onSizeChanged { barsHeight = it.height }) {
                                if (floating) {
                                    FloatingTopBar(backdrop, content = header)
                                    if (!preview) VoiceBar(voiceBar, voiceBarActions, backdrop)
                                    // Telegram 13's pinned bar: 7 dp from the sides and under the header glass
                                    ChangeVisibility(state.banner) { ChatBannerBar(it, state.blockMenu, actions, Modifier.sideInsets().padding(start = 7.dp, end = 7.dp, top = 7.dp - PieceInset), floating = true, backdrop) }
                                } else {
                                    ClassicBars(backdrop) {
                                        header()
                                        if (!preview) VoiceBar(voiceBar, voiceBarActions)
                                    }
                                    // its own glass, in its own colour, under the bar's
                                    ChangeVisibility(state.banner.takeIf { !preview }) { ChatBannerBar(it, state.blockMenu, actions, backdrop = backdrop) }
                                }
                            }
                        },
                        bottomBar = {
                            composer(
                                Modifier.layout { measurable, constraints ->
                                    val room = (constraints.maxHeight - barsHeight).coerceAtLeast(0)
                                    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = room))
                                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                                }.pointerInput(Unit) {}
                            )
                        },
                    ) { bars ->
                        Box(Modifier.fillMaxSize()) {
                            // one call site for the messages with blur on or off: switching it keeps the list's scroll
                            // with blur, the messages dim under the header, the banner and the composer (the pills show
                            // them blurred): the mask sits outside the recording, as in the chat list
                            // glass bars cover their whole width, over the wallpaper drawn in the backdrop: no mask; with blur off
                            // the list fades under them itself, as under the pills
                            Box(
                                Modifier.fillMaxSize()
                                    .then(if (floating && backdrop != null) Modifier.fadeUnderBars(bars, topVisible = true) else Modifier)
                                    .backdropSource(backdrop)
                            ) {
                                if (backdrop != null) ChatWallpaper(wallpaper, dark, Modifier.fillMaxSize())
                                messages(bars)
                            }
                            // glass bars: the composer covers the navigation bar
                            if (floating) NavigationBarScrim(TatrakTheme.chatColors.chatBackground, Modifier.align(Alignment.BottomCenter))
                            ChatNotice(notice, onNoticeShown, Modifier.align(Alignment.TopCenter).padding(bars).padding(top = 12.dp))
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        header()
                        if (!preview) VoiceBar(voiceBar, voiceBarActions)
                        // above the list, not over it: a banner that wraps to two lines pushes the messages down
                        ChangeVisibility(state.banner.takeIf { !preview }) { ChatBannerBar(it, state.blockMenu, actions) }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            messages(null)
                            ChatNotice(notice, onNoticeShown, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                        }
                        composer(Modifier)
                    }
                }
            }
            val open = menu.value
            val menuItem = open?.let { (key) -> state.items.firstOrNull { it.key == key } as? MessageItem }
            MenuHost(menuItem?.let { it to open.second }) { (item, anchor), appear, closing ->
                MessageMenu(item, state.header.isGroup, actions, voice, anchor, { reactingTo = it }, { infoFor = it }, appear, closing) { menu.value = null }
            }
            MenuHost(Unit.takeIf { sendMenu.open }) { _, appear, closing ->
                SendMenu({ bounds(screen[0], sendMenu.button) }, actions::scheduleMessage, appear, closing) { sendMenu.open = false }
            }
        }
    }
    if (wallpaperOpen) {
        WallpaperSheet(
            current = state.wallpaper,
            forChat = true,
            onPick = actions::setWallpaper,
            onPhoto = actions::pickWallpaperPhoto,
            onDismiss = { wallpaperOpen = false },
        )
    }
    if (scheduledOpen && !preview) ScheduledSheet(state.scheduled, actions) { scheduledOpen = false }
    schedulePick?.let { pick -> key(pick) { SchedulePicker(pick, { actions.schedulePicked(pick, it) }, actions::dismissSchedulePick) } }
    reactingTo?.let { uuid ->
        ReactionSheet(reactionPicker, onPick = { actions.addReaction(uuid, it) }, onDismiss = { reactingTo = null })
    }
    infoFor?.let { key ->
        (state.items.firstOrNull { it.key == key } as? MessageItem)?.let { item ->
            MessageInfoSheet(item, onOpenKey = { actions.openMessageKey(key) }, onDismiss = { infoFor = null })
        }
    }
    readersFor?.let { key ->
        val item = state.items.firstOrNull { it.key == key } as? ReadersItem
        if (item == null) {
            // the row moved to a later message or the mode changed; not before the first load (a restored sheet)
            if (state.loaded) LaunchedEffect(Unit) { readersFor = null }
        } else {
            ReadersSheet(item.readers, onDismiss = { readersFor = null })
        }
    }
    if (reactorsFor.isNotEmpty()) {
        val (uuid, emoji) = reactorsFor
        val item = state.items.firstOrNull { it.key == uuid } as? MessageItem
        if (item == null || item.reactions.isEmpty()) {
            // the message left the list or lost its reactions (retracted, deleted, expired)
            // not before the first load: a restored sheet waits for its message
            if (state.loaded) LaunchedEffect(Unit) { reactorsFor = emptyList() }
        } else {
            ReactorsSheet(uuid, item.reactors, item.reactions.map { it.emoji }, emoji, actions, onDismiss = { reactorsFor = emptyList() })
        }
    }
}

/**
 * Keeps the three navigation buttons readable over a busy wallpaper now that the system's scrim is off: [background]
 * fading in from transparent over the navigation bar and 24 dp above it. Drawn only with three-button navigation
 * (`tappableElement` is 0 with gestures) and never takes touches.
 */
@Composable
private fun NavigationBarScrim(background: Color, modifier: Modifier = Modifier) {
    val bar = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding()
    if (bar > 0.dp) {
        Box(
            modifier.fillMaxWidth().height(bar + 24.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, background.copy(alpha = 0.5f))))
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTopBar(header: ChatHeader, encryption: Int?, actions: ChatActions, preview: Boolean, onWallpaper: () -> Unit) {
    val callButtons = CallButtons.remember()
    // same header as the chat list (Telegram's default day theme: white bar, dark text)
    val bar = TatrakTheme.chatColors
    val onBar = bar.onTopBar
    var menuOpen by remember { mutableStateOf(false) }
    var encryptionOpen by remember { mutableStateOf(false) }
    // floating header: the chat title pill fills the room between the back button and the actions (owner, 2026-12-02); 17.5 / 13.5 sp
    val pill = LocalHeaderPills.current != null
    TatrakAppBar(
        ownTitlePadding = true,
        // landscape: keep the actions clear of a side navigation bar or cutout
        windowInsets = if (preview) WindowInsets(0) else WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = bar.topBar,
                titleContentColor = onBar,
                navigationIconContentColor = onBar,
                actionIconContentColor = onBar,
            ),
        navigationIcon = {
            if (!preview) IconButton(onClick = actions::back) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back_24dp),
                    contentDescription = stringResource(R.string.tatrak_chat_back),
                )
            }
        },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                // Telegram: the 40 dp avatar 3 dp in from the glass, 17 dp after the text
                modifier = Modifier.fillMaxWidth().then(if (preview) Modifier else Modifier.clickable(onClick = actions::openDetails)).then(if (pill) Modifier.padding(start = 3.dp, end = 17.dp) else Modifier),
            ) {
                Box(Modifier.size(40.dp)) {
                    LetterAvatar(
                        header.avatar,
                        header.title.take(1).uppercase(),
                        remember(header.title) { UIHelper.getColorForName(header.title) },
                        40.dp,
                        17.sp,
                    )
                    if (header.isOnline) {
                        PresenceDot(header.isInApp, bar.online, bar.topBar.copy(alpha = 1f), Modifier.align(Alignment.BottomEnd))
                    }
                }
                Spacer(Modifier.width(if (pill) 9.dp else 12.dp))
                Column {
                    Text(
                        header.styledTitle?.inErrorColor() ?: AnnotatedString(header.title),
                        fontSize = if (pill) 17.5.sp else 18.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // the line leaves with its last text; Telegram's title moves over 320 ms as well (ChatAvatarContainer)
                    val line = header.subtitle != null || header.account != null
                    val last = remember { arrayOf(header) }
                    if (line) last[0] = header
                    AnimatedVisibility(
                        line,
                        enter = fadeIn(SubtitleSpec) + expandVertically(tween(SUBTITLE_MS, easing = EaseOutQuint)),
                        exit = fadeOut(SubtitleSpec) + shrinkVertically(tween(SUBTITLE_MS, easing = EaseOutQuint)),
                    ) {
                        val header = last[0]
                        val size = if (pill) 13.5.sp else 14.sp
                        // "tester · online": each part ellipsized on its own, so a long account name never hides the status
                        Row {
                            header.account?.let {
                                Text(
                                    it,
                                    fontSize = size,
                                    color = bar.onTopBarMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 120.dp),
                                )
                                if (header.subtitle != null) Text(" · ", fontSize = size, color = bar.onTopBarMuted, maxLines = 1)
                            }
                            header.subtitle?.let { subtitle ->
                                Crossfade(subtitle to header.subtitleActive, Modifier.weight(1f, fill = false), SubtitleSpec, "subtitle") { (text, active) ->
                                    Text(
                                        text,
                                        fontSize = size,
                                        color = if (active) MaterialTheme.colorScheme.primary else bar.onTopBarMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        actions = {
            if (preview) return@TatrakAppBar
            // the call left off the bar goes to the menu; an ongoing call always shows its return button
            val video = header.canCall && header.canVideo && !header.ongoingCall
            val buttons = if (video) callButtons else CallButtons.AUDIO
            if (video && buttons != CallButtons.AUDIO) {
                IconButton(onClick = { actions.call(true) }) {
                    Icon(painterResource(R.drawable.ic_videocam_24dp), contentDescription = stringResource(R.string.video_call))
                }
            }
            if (header.canCall && buttons != CallButtons.VIDEO) {
                IconButton(onClick = { if (header.ongoingCall) actions.returnToCall() else actions.call(false) }) {
                    Icon(
                        painterResource(if (header.ongoingCall) R.drawable.ic_phone_in_talk_24dp else R.drawable.ic_call_24dp),
                        contentDescription = stringResource(if (header.ongoingCall) R.string.ongoing_call else R.string.audio_call),
                    )
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        painterResource(R.drawable.tatrak_ic_more_vert_24dp),
                        contentDescription = stringResource(R.string.more_options),
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = {
                        menuOpen = false
                        encryptionOpen = false
                    },
                ) {
                    if (encryptionOpen && encryption != null) {
                        // the classic menu's single-choice group
                        listOf(
                                Triple(R.id.encryption_choice_none, Message.ENCRYPTION_NONE, R.string.encryption_choice_unencrypted),
                                Triple(R.id.encryption_choice_axolotl, Message.ENCRYPTION_AXOLOTL, R.string.encryption_choice_omemo),
                                Triple(R.id.encryption_choice_pgp, Message.ENCRYPTION_PGP, R.string.encryption_choice_pgp),
                            )
                            .forEach { (id, value, label) ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(label)) },
                                    leadingIcon = {
                                        if (encryption == value) {
                                            Icon(painterResource(R.drawable.ic_check_24dp), contentDescription = null)
                                        } else {
                                            Spacer(Modifier.size(24.dp))
                                        }
                                    },
                                    onClick = {
                                        menuOpen = false
                                        encryptionOpen = false
                                        actions.selectEncryption(id)
                                    },
                                )
                            }
                        return@DropdownMenu
                    }
                    (listOfNotNull(
                            when (buttons) {
                                CallButtons.AUDIO -> if (video) Triple(R.string.video_call, R.drawable.ic_videocam_24dp, { actions.call(true) }) else null
                                CallButtons.VIDEO -> Triple(R.string.audio_call, R.drawable.ic_call_24dp, { actions.call(false) })
                                CallButtons.BOTH -> null
                            },
                            Triple(R.string.search_messages, R.drawable.ic_search_24dp, actions::openSearch),
                            if (header.isMuted) {
                                Triple(R.string.tatrak_unmute, R.drawable.ic_notifications_24dp, actions::toggleMute)
                            } else {
                                Triple(R.string.tatrak_mute, R.drawable.ic_notifications_off_24dp, actions::toggleMute)
                            },
                            Triple(
                                if (header.isPinned) R.string.tatrak_unpin else R.string.tatrak_pin,
                                R.drawable.tatrak_ic_pin_24dp,
                                actions::togglePin,
                            ),
                            Triple(R.string.tatrak_wallpaper, R.drawable.ic_image_24dp, onWallpaper),
                            Triple(R.string.action_archive_chat, R.drawable.ic_archive_24dp, actions::archive),
                            Triple(R.string.clear_conversation_history, R.drawable.ic_delete_24dp, actions::clearHistory),
                            Triple(R.string.tatrak_chat_classic_view, R.drawable.ic_open_with_24dp, actions::openClassic),
                        ) +
                            listOfNotNull(
                                header.isBlocked?.let {
                                    Triple(
                                        if (it) R.string.unblock_contact else R.string.block_contact,
                                        R.drawable.tatrak_ic_block_24dp,
                                        actions::toggleBlock,
                                    )
                                }
                            ))
                        .forEach { (label, icon, action) ->
                            DropdownMenuItem(
                                text = { Text(stringResource(label)) },
                                leadingIcon = {
                                    Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                },
                                onClick = {
                                        menuOpen = false
                                    action()
                                },
                            )
                        }
                    if (encryption != null) {
                        // opens the classic menu's choices in this menu
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        when (encryption) {
                                            Message.ENCRYPTION_PGP -> R.string.encrypted_with_openpgp
                                            Message.ENCRYPTION_AXOLOTL -> R.string.encrypted_with_omemo
                                            else -> R.string.not_encrypted
                                        }
                                    )
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    painterResource(
                                        if (encryption == Message.ENCRYPTION_NONE) R.drawable.ic_lock_open_outline_24dp else R.drawable.ic_lock_24dp
                                    ),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            onClick = { encryptionOpen = true },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun MessageList(
    state: ChatState,
    actions: ChatActions,
    voice: StateFlow<VoicePlayback>,
    focus: MessageFocus?,
    onFocused: (MessageFocus) -> Unit,
    seenMentions: Set<String>,
    /** Selected message keys, newest first. */
    selection: List<String>,
    onSelectionChange: (List<String>) -> Unit,
    onQuote: (MessageItem, String) -> Unit,
    onMenu: (MessageItem, LayoutCoordinates?) -> Unit,
    /** Long press on a reaction chip; null (the preview): the chips have none. */
    onReactors: ((MessageItem, String) -> Unit)?,
    /** Tap on an avatar read row; null (the preview, selecting): the row is not a button. */
    onReaders: ((ReadersItem) -> Unit)? = null,
    /** Floating bars: their heights (the Scaffold's padding); the list runs under them, pads for them and fades into them. */
    bars: PaddingValues? = null,
    /** The bars blur the list under them: no fade at the bars, the messages stay visible beside and (blurred) under them. */
    blurred: Boolean = false,
    /** [ChatPreview]: never marks anything read, whatever [actions] does, and has no selection. */
    preview: Boolean = false,
    external: LazyListState? = null,
    startAt: ScrollAnchor? = null,
) {
    val padded = bars != null
    val listState = external ?: rememberLazyListState()
    val scope = rememberCoroutineScope()
    val items by rememberUpdatedState(state.items)
    val isGroup = state.header.isGroup

    // no read markers until the chat has scrolled to the unread divider
    var initialScrollDone by remember(state.generation) { mutableStateOf(false) }
    InitialScroll(state, listState, padded, startAt) {
        initialScrollDone = true
        actions.listReady()
    }
    FollowNewMessages(state, listState)

    LaunchedEffect(listState) {
        snapshotFlow {
                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                // keyed by size: still near the top after a small page loads asks for the next one. 25 items ahead,
                // Telegram's checkLoadCount while scrolling (ChatActivity); with 5 a fast fling hit the top first
                if (last >= 0 && last >= items.size - 1 - LOAD_MORE_AHEAD) items.size else -1
            }
            .filter { it >= 0 }
            .distinctUntilChanged()
            .collect { actions.loadMore() }
    }
    LaunchedEffect(listState) {
        snapshotFlow {
                if (!initialScrollDone || listState.isScrollInProgress) {
                    null
                } else {
                    listState.layoutInfo.shownItems(padded).firstNotNullOfOrNull {
                        // a video that is not a message yet is no place to have read up to
                        (items.getOrNull(it.index) as? MessageItem)?.takeUnless { m -> m.compressing }?.key
                    }
                }
            }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { if (!preview) actions.markRead(it) }
    }

    Box(Modifier.fillMaxSize().sideInsets()) {
        if (state.loaded && state.items.isEmpty()) {
            EmptyChat(Modifier.align(Alignment.Center).then(if (bars != null) Modifier.padding(bars) else Modifier))
        }
        // stable lambda: a new one would recompose every row through the composition local
        val currentItems by rememberUpdatedState(items)
        val flash = remember { MessageFlash() }
        val openMessage: (String) -> Unit = remember(listState) {
            { key ->
                val index = currentItems.indexOfFirst { it.key == key }
                if (index >= 0) {
                    scope.launch {
                        listState.animateToCenter(index, padded)
                        flash.run(key)
                    }
                }
            }
        }
        // a search result: waits until the host has loaded the message, then centres and flashes it
        val currentOnFocused by rememberUpdatedState(onFocused)
        LaunchedEffect(focus, state.items, initialScrollDone) {
            val target = focus ?: return@LaunchedEffect
            if (!initialScrollDone) return@LaunchedEffect
            val index = state.items.indexOfFirst { it.key == target.uuid }
            if (index < 0) return@LaunchedEffect
            currentOnFocused(target)
            // not in this effect: the next snapshot (avatars) would cancel it halfway
            scope.launch {
                listState.centerOn(index, padded)
                flash.run(target.uuid)
            }
        }
        // mentions of our nick: done once shown on screen (after the initial scroll) or jumped to; the view model keeps them
        val pendingMentions = remember(state.mentions, seenMentions) { state.mentions.filterNot { it in seenMentions } }
        LaunchedEffect(listState, pendingMentions) {
            if (pendingMentions.isEmpty()) return@LaunchedEffect
            val wanted = pendingMentions.toHashSet()
            snapshotFlow {
                    if (!initialScrollDone) emptyList() else listState.layoutInfo.shownItems(padded).mapNotNull { it.key as? String }.filter { it in wanted }
                }
                .filter { it.isNotEmpty() }
                .collect(actions::mentionsSeen)
        }
        val currentSelection by rememberUpdatedState(selection)
        val currentOnSelectionChange by rememberUpdatedState(onSelectionChange)
        // set by a row's long press, read by the list's pointer handler for the rest of that gesture
        val drag = remember { arrayOfNulls<SelectionDrag>(1) }
        val onSelect: (MessageItem) -> Unit = remember(preview) {
            // preview: a long press arms no selection drag, which would take the gesture from the list
            if (preview) return@remember { _ -> }
            { item ->
                val next = toggled(currentSelection, item.key)
                // from an unselected row the drag selects, even when the cap kept this row out
                drag[0] = SelectionDrag(item.key, next, item.key !in currentSelection)
                currentOnSelectionChange(next)
            }
        }
        val selectionSet = remember(selection) { selection.toHashSet() }
        // Telegram: 200 ms, easing out on the way in and in on the way out
        val selectMode = animateFloatAsState(
            if (selection.isEmpty()) 0f else 1f,
            tween(BAR_FADE_MS, easing = if (selection.isEmpty()) EaseIn else EaseOut),
            label = "selection",
        )
        val checks by remember { derivedStateOf { selectMode.value > 0f } }
        val selectProgress = remember { { selectMode.value } }
        CompositionLocalProvider(LocalOpenMessage provides openMessage) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                contentPadding =
                    if (bars != null) remember(bars) { BarsPadding(bars, 8.dp) }
                    else PaddingValues(top = 8.dp, bottom = 8.dp),
                modifier =
                    Modifier.fillMaxSize()
                        // blurred: the box round the list masks it down to the header's bottom (ChatScreen)
                        .then(if (bars != null && !blurred) Modifier.fadeUnderBars(bars, topVisible = true) else Modifier)
                        .then(
                            if (preview) Modifier
                            else Modifier.pointerInput(listState) {
                                selectionGestures(listState, drag, scope, { currentSelection }, { currentItems }, padded) { currentOnSelectionChange(it) }
                            }
                        ),
            ) {
                items(state.items, key = { it.key }, contentType = { it.contentType }) { item ->
                    when (item) {
                        is MessageItem ->
                            MessageRow(
                                item = item,
                                isGroup = isGroup,
                                actions = actions,
                                voice = voice,
                                onMenu = onMenu,
                                onSelect = onSelect,
                                onSwipeReply = { actions.reply(it.key) },
                                modifier = Modifier.animateItem().then(flash.modifier(item.key)).then(if (preview) Modifier.previewSpeech(previewSpeech(item)) else Modifier),
                                selecting = selection.isNotEmpty(),
                                selected = item.key in selectionSet,
                                checks = checks || selection.isNotEmpty(),
                                selectProgress = selectProgress,
                                onReactors = onReactors,
                                onQuote = onQuote,
                            )
                        is DateItem -> DateChip(item.day, Modifier.animateItem().padding(vertical = 6.dp))
                        is UnreadItem -> UnreadDivider(Modifier.animateItem())
                        is ServiceItem -> ServiceMessage(item, Modifier.animateItem())
                        is ReadersItem -> ReadersRow(item, onClick = onReaders?.let { { it(item) } }, Modifier.animateItem())
                        // the preview loads no history: a button there would do nothing
                        is LoadMoreItem -> if (!preview) LoadMoreRow(actions, Modifier.animateItem())
                    }
                }
            }
        }
        FloatingDate(
            listState,
            padded,
            { index -> items.getOrNull(index)?.day },
            if (bars != null) Modifier.align(Alignment.TopCenter).padding(bars).padding(top = 6.dp)
            else Modifier.align(Alignment.TopCenter).padding(top = 6.dp),
        )
        val showFab by remember { derivedStateOf { listState.firstVisibleItemIndex > 2 } }
        Column(Modifier.align(Alignment.BottomEnd).then(if (bars != null) Modifier.padding(bars) else Modifier).padding(end = 12.dp, bottom = 12.dp)) {
            // Telegram's "@" above "scroll down": the oldest unread mention first
            AnimatedVisibility(visible = pendingMentions.isNotEmpty(), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                JumpButton(pendingMentions.size, stringResource(R.string.tatrak_chat_next_mention), onClick = {
                    val target = pendingMentions.firstOrNull() ?: return@JumpButton
                    actions.mentionsSeen(listOf(target))
                    val index = state.items.indexOfFirst { it.key == target }
                    if (index >= 0) {
                        scope.launch {
                            listState.centerOn(index, padded)
                            flash.run(target)
                        }
                    }
                }) {
                    Text("@", fontSize = 22.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            AnimatedVisibility(visible = showFab, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                ScrollToBottomButton(state.unreadCount) {
                    scope.launch {
                        // from far away: a jump near the end, then the same slide
                        if (listState.firstVisibleItemIndex > 30) listState.scrollToItem(10)
                        listState.animateScrollToItem(0)
                    }
                }
            }
        }
    }
}

/**
 * Scrolls [index] to the middle of the viewport: search results and mention jumps. Measured from where the item landed:
 * near the oldest loaded message scrollToItem stops early, and a fixed half-viewport step pushed it off screen.
 * [padded]: the middle of the part between the floating bars.
 */
private suspend fun LazyListState.centerOn(index: Int, padded: Boolean) {
    scrollToItem(index)
    fromCenter(index, padded)?.let { scrollBy(it) }
}

/** [centerOn] for a jump to a quoted message, which moves there. The size of a row not laid out yet is a guess, corrected on arrival. */
private suspend fun LazyListState.animateToCenter(index: Int, padded: Boolean) {
    if (fromCenter(index, padded) == null) {
        val rows = layoutInfo.visibleItemsInfo
        val size = if (rows.isEmpty()) 0 else rows.sumOf { it.size } / rows.size
        animateScrollToItem(index, -((layoutInfo.shownHeight(padded) - size) / 2).coerceAtLeast(0))
    }
    fromCenter(index, padded)?.let { animateScrollBy(it) }
}

/** How far row [index] is from the middle of what a reader sees; null while it is not laid out. */
private fun LazyListState.fromCenter(index: Int, padded: Boolean): Float? {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
    return item.offset - ((layoutInfo.shownHeight(padded) - item.size) / 2f).coerceAtLeast(0f)
}

/**
 * The list's height a reader sees: with floating bars ([padded]) the list runs under them and its content padding is
 * hidden, so only the part between the paddings counts. Item offsets start at the bottom padding's edge (reversed list).
 */
private fun LazyListLayoutInfo.shownHeight(padded: Boolean): Int =
    if (padded) viewportSize.height - beforeContentPadding - afterContentPadding else viewportSize.height

/** The laid out items a reader sees: with floating bars ([padded]) the items wholly under a bar (or the keyboard) are left out. */
private fun LazyListLayoutInfo.shownItems(padded: Boolean): List<LazyListItemInfo> =
    if (!padded) visibleItemsInfo else visibleItemsInfo.filter { it.offset + it.size > 0 && it.offset < shownHeight(true) }

/** [bars] plus [gap] at the top and bottom, read when the list is laid out: the keyboard growing the composer only re-lays it out. */
private class BarsPadding(private val bars: PaddingValues, private val gap: Dp) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp

    override fun calculateTopPadding() = bars.calculateTopPadding() + gap

    override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp

    override fun calculateBottomPadding() = bars.calculateBottomPadding() + gap
}

/** The short highlight of a message jumped to (search result, quoted message), as in Telegram. */
@Stable
private class MessageFlash {
    var key by mutableStateOf<String?>(null)
        private set

    val alpha = Animatable(0f)

    suspend fun run(target: String) {
        key = target
        alpha.snapTo(0f)
        alpha.animateTo(1f, tween(200))
        delay(700)
        alpha.animateTo(0f, tween(600))
        if (key == target) key = null
    }

    /** Drawn behind the whole row, so it reads as a band across the screen. */
    @Composable
    fun modifier(itemKey: String): Modifier {
        if (key != itemKey) return Modifier
        val color = MaterialTheme.colorScheme.primary
        return Modifier.drawBehind { drawRect(color.copy(alpha = 0.22f * alpha.value)) }
    }
}

/** Opens a newly bound chat at the "Unread messages" divider, otherwise at the bottom. */
@Composable
private fun InitialScroll(state: ChatState, listState: LazyListState, padded: Boolean, startAt: ScrollAnchor?, onDone: () -> Unit) {
    val done = remember(state.generation) { booleanArrayOf(false) }
    LaunchedEffect(state.generation, state.loaded) {
        if (!state.loaded || done[0]) return@LaunchedEffect
        done[0] = true
        val anchor = startAt?.let { a -> state.items.indexOfFirst { it.key == a.key } }?.takeIf { it >= 0 }
        val divider = state.items.indexOfFirst { it is UnreadItem }
        if (anchor != null) {
            // where the preview card stood, so the chat's first frame is the card's last
            listState.scrollToItem(anchor, startAt.offset)
        } else if (divider >= 0) {
            listState.scrollToItem(divider)
            val viewport = listState.layoutInfo.shownHeight(padded)
            listState.scrollBy(-(viewport * 0.75f))
        }
        onDone()
    }
}

/** [ChatPreview]: TalkBack reads the message as one node; its buttons, links and reactions would do nothing there. */
private fun Modifier.previewSpeech(speech: String): Modifier = clearAndSetSemantics { contentDescription = speech }

/** What a message row shows, in its order, as [ChatPreview] reads it: the same texts and labels the bubble draws. */
@Composable
private fun previewSpeech(item: MessageItem): String {
    val content =
        when (item.kind) {
            MessageKind.TEXT, MessageKind.EMOJI, MessageKind.INFO -> listOf(item.text.text)
            MessageKind.IMAGE -> listOf(stringResource(if (item.media?.isVideo == true) R.string.video else R.string.image))
            MessageKind.STICKER -> listOf(stringResource(R.string.tatrak_sticker))
            MessageKind.AUDIO -> listOf(stringResource(R.string.audio), item.audioDurationMs.takeIf { it > 0 }?.let(::formatDuration))
            MessageKind.FILE -> listOf(stringResource(R.string.file), item.file?.title, item.file?.subtitle)
            MessageKind.LOCATION -> listOf(stringResource(R.string.location))
            MessageKind.CALL -> listOf(item.call?.title, item.call?.duration)
            // StickerPackContent: the host, not the long link
            MessageKind.STICKER_PACK ->
                listOf(stringResource(R.string.tatrak_stickers_pack_card), item.text.text.toHttpUrlOrNull()?.host)
        }
    return (
        listOf(
            item.trustWarning,
            item.senderName,
            if (item.senderIsContact) stringResource(R.string.tatrak_in_your_contacts) else null,
            item.reply?.let { "${it.name}: ${it.text}" },
        ) +
            content +
            listOf(
                item.caption?.text,
                if (item.retractUnverified) stringResource(R.string.tatrak_retract_unverified) else null,
                if (item.edited) stringResource(R.string.tatrak_chat_edited) else null,
                item.statusText ?: item.time,
                statusDescription(item.status)?.let { stringResource(it) },
            ) +
            // as the chip: the names when it shows who reacted
            item.reactions.map { "${it.emoji} ${if (it.reactors.isEmpty()) it.count else it.reactors.joinToString { r -> r.name }}" }
        )
        .filterNot { it.isNullOrEmpty() }
        .joinToString(", ")
}

private const val SUBTITLE_MS = 320
private val SubtitleSpec = tween<Float>(SUBTITLE_MS, easing = EaseOutQuint)

/** Keeps the newest message in view when it arrives while the user is at the bottom. */
@Composable
private fun FollowNewMessages(state: ChatState, listState: LazyListState) {
    // the newest message, not a status or read row that may sit below it
    val newest = state.items.firstNotNullOfOrNull { it as? MessageItem }
    val previous = remember(state.generation) { arrayOfNulls<String>(1) }
    val scope = rememberCoroutineScope()
    // SideEffect: before this frame's measure, so the new item lands in the same frame as the composer change
    SideEffect {
        val key = newest?.key ?: return@SideEffect
        val before = previous[0]
        previous[0] = key
        if (before == null || before == key) return@SideEffect
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 && !listState.isScrollInProgress) {
            // stay at the bottom instead of keeping the old first item by key: animateItem then slides the older
            // messages up with the same spring as the composer's height, so a shrinking composer does not jerk the list
            listState.requestScrollToItem(0)
        } else if (newest.isOutgoing || listState.firstVisibleItemIndex <= 2) {
            scope.launch { listState.animateScrollToItem(0) }
        }
    }
}

@Composable
private fun FloatingDate(
    listState: LazyListState,
    /** Floating bars: the date of the topmost row a reader sees, not of one under the header pill. */
    padded: Boolean,
    dayAt: (Int) -> String?,
    modifier: Modifier,
) {
    val day by remember {
        derivedStateOf {
            val top = listState.layoutInfo.shownItems(padded).lastOrNull()
            top?.let { dayAt(it.index) }
        }
    }
    var visible by remember { mutableStateOf(false) }
    val scrolling = listState.isScrollInProgress
    LaunchedEffect(scrolling) {
        if (scrolling) {
            visible = true
        } else {
            delay(1200)
            visible = false
        }
    }
    AnimatedVisibility(visible && day != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        DateChip(day.orEmpty())
    }
}

@Composable
private fun ContactTimeChip(zone: ZoneId) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val format = remember(context, zone) {
        android.text.format.DateFormat.getTimeFormat(context).apply { timeZone = TimeZone.getTimeZone(zone) }
    }
    val time by produceState(format.format(Date()), format, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                value = format.format(Date(now))
                delay(60_000L - now % 60_000L)
            }
        }
    }
    Box(Modifier.fillMaxWidth().padding(bottom = 2.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(
                stringResource(R.string.tatrak_contact_local_time, time),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun DateChip(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = ChatScreenTheme.colors.serviceText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier =
                Modifier.clip(RoundedCornerShape(12.dp))
                    .background(ChatScreenTheme.colors.serviceBackground)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun ServiceMessage(item: ServiceItem, modifier: Modifier = Modifier) {
    val colors = ChatScreenTheme.colors
    Box(modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).background(colors.serviceBackground).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // decorative: the text names the readers; the classic avatar is half transparent
            item.avatar?.let { avatar ->
                Image(
                    remember(avatar) { avatar.asImageBitmap() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.padding(end = 6.dp).size(20.dp).clip(CircleShape).alpha(0.5f),
                )
            }
            if (item.icon != 0) {
                Icon(painterResource(item.icon), null, Modifier.padding(end = 6.dp).size(16.dp), tint = colors.serviceText)
            }
            Text(item.text, color = colors.serviceText, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
        }
    }
}

@Composable
private fun UnreadDivider(modifier: Modifier = Modifier) {
    val colors = ChatScreenTheme.colors
    Box(
        modifier.fillMaxWidth().padding(vertical = 8.dp).background(colors.unreadDivider),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.tatrak_chat_unread_messages),
            color = colors.unreadDividerText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(vertical = 5.dp),
        )
    }
}

@Composable
private fun EmptyChat(modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .padding(horizontal = 48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ChatScreenTheme.colors.serviceBackground)
                .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text(
            stringResource(R.string.tatrak_chat_empty_title),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.tatrak_chat_empty_subtitle),
            color = Color.White,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ScrollToBottomButton(unread: Int, onClick: () -> Unit) {
    JumpButton(unread, null, onClick) {
        Icon(
            painterResource(R.drawable.tatrak_chat_ic_expand_more_24dp),
            contentDescription = stringResource(R.string.tatrak_chat_scroll_to_bottom),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp),
        )
    }
}

/** A round button over the list with a [count] badge on top; [description] names it when [content] does not. */
@Composable
private fun JumpButton(count: Int, description: String?, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 3.dp,
            modifier =
                Modifier.padding(top = 10.dp)
                    .size(44.dp)
                    .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        ) {
            Box(contentAlignment = Alignment.Center) { content() }
        }
        val last = remember { intArrayOf(count) }
        if (count > 0) last[0] = count
        val badge = last[0]
        AnimatedVisibility(count > 0, Modifier.align(Alignment.TopCenter), scaleIn() + fadeIn(), scaleOut() + fadeOut()) {
            Text(
                if (badge > 999) "999+" else badge.toString(),
                color = contentOn(TatrakTheme.chatColors.unreadBadge),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier.widthIn(min = 22.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(TatrakTheme.chatColors.unreadBadge)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * A short notice that does not flash: it fades in after a moment, stays long enough to read and
 * fades out slowly. A one-shot event: [onShown] clears it.
 */
@Composable
private fun ChatNotice(notice: Int?, onShown: () -> Unit, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf<Int?>(null) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(notice) {
        if (notice == null) {
            visible = false
            return@LaunchedEffect
        }
        delay(700)
        shown = notice
        visible = true
        delay(2500)
        visible = false
        onShown()
    }
    AnimatedVisibility(visible, modifier = modifier, enter = fadeIn(tween(450)), exit = fadeOut(tween(700))) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = ChatScreenTheme.colors.serviceBackground,
            contentColor = ChatScreenTheme.colors.serviceText,
        ) {
            Text(
                shown?.let { stringResource(it) } ?: "",
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

/** Telegram 13's pinned bar: min(18 dp, half its height), so not a capsule at 44 dp. */
private val BannerRadius = 18.dp

/**
 * [floating]: a pill of its own under the header's (Telegram's pinned bar), in the composer's pill colour; over [backdrop]
 * blurred. Glass bars: the classic full-width strip in the same glass ([floatingPill]) without the pills' rim.
 */
@Composable
private fun ChatBannerBar(banner: ChatBanner, blockMenu: BlockMenu?, actions: ChatActions, modifier: Modifier = Modifier, floating: Boolean = false, backdrop: BarBackdrop? = null) {
    val shape = if (floating) RoundedCornerShape(BannerRadius * LocalCorners.current) else RectangleShape
    Surface(
        color =
            if (floating || LocalGlassBars.current) floatingPill(backdrop?.mode ?: BarBlur.OFF)
            else MaterialTheme.colorScheme.surface,
        shape = shape,
        modifier = modifier.fillMaxWidth().outerShadow(2.dp, shape).glassBackdrop(backdrop, shape, rim = floating),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            // the longer classic texts (a public group's warning) take two lines
            modifier = Modifier.sideInsets().padding(start = 16.dp, end = 4.dp).heightIn(min = 44.dp).padding(vertical = 4.dp),
        ) {
            Text(
                stringResource(banner.text),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            val button = banner.button
            val withMenu = banner == ChatBanner.STRANGER || banner == ChatBanner.ADD_BACK || banner == ChatBanner.ALLOW_SUBSCRIPTION
            if (button != null && withMenu && blockMenu != null) {
                Box {
                    var menu by remember { mutableStateOf(false) }
                    val label = stringResource(button)
                    // a TextButton takes no long press: its look, with the classic snackbar's long-press menu
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier =
                            Modifier.heightIn(min = 40.dp)
                                .clip(ButtonDefaults.textShape)
                                .combinedClickable(
                                    role = Role.Button,
                                    onClick = { if (banner == ChatBanner.STRANGER) menu = true else actions.bannerAction(banner) },
                                    onLongClickLabel = stringResource(R.string.block),
                                    onLongClick = if (banner == ChatBanner.STRANGER) null else ({ menu = true }),
                                )
                                .padding(ButtonDefaults.TextButtonContentPadding)
                                .wrapContentHeight(),
                    )
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (blockMenu.reject) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.reject_request)) },
                                onClick = { menu = false; actions.rejectSubscription() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.block_entire_domain)) },
                            onClick = { menu = false; actions.block(domain = true) },
                        )
                        if (blockMenu.blockContact) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.block_stranger)) },
                                onClick = { menu = false; actions.block(domain = false) },
                            )
                        }
                    }
                }
            } else if (button != null) {
                // the classic Unblock hides itself once tapped until the screen updates: no second request while the
                // first is on its way, back after a while if the server refused or the domain dialog was cancelled
                var sent by remember(banner) { mutableStateOf(false) }
                LaunchedEffect(sent) {
                    if (sent) {
                        delay(3000)
                        sent = false
                    }
                }
                TextButton(
                    onClick = {
                        if (banner == ChatBanner.BLOCKED) sent = true
                        actions.bannerAction(banner)
                    },
                    enabled = !sent,
                ) { Text(stringResource(button)) }
            }
        }
    }
}

/** MessageAdapter's load-more row: a text button in the middle. */
@Composable
private fun LoadMoreRow(actions: ChatActions, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        TextButton(
            onClick = actions::loadHistory,
            colors = ButtonDefaults.textButtonColors(containerColor = ChatScreenTheme.colors.serviceBackground, contentColor = ChatScreenTheme.colors.serviceText),
        ) {
            Text(stringResource(R.string.load_more_messages))
        }
    }
}

/** The bounds of [bubble] (or the send button) in [screen]'s coordinates, unclipped; empty when either is gone. */
private fun bounds(screen: LayoutCoordinates?, bubble: LayoutCoordinates?): Rect =
    if (screen != null && bubble != null && screen.isAttached && bubble.isAttached) {
        Rect(screen.localPositionOf(bubble, Offset.Zero), bubble.size.toSize())
    } else {
        Rect.Zero
    }
