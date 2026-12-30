package am.cyberhayq.chat.ui.onboarding

import am.cyberhayq.chat.ui.chat.Bubble
import am.cyberhayq.chat.ui.chat.ChatActions
import am.cyberhayq.chat.ui.chat.ContextPanel
import am.cyberhayq.chat.ui.chat.DeliveryStatus
import am.cyberhayq.chat.ui.chat.GroupPosition
import am.cyberhayq.chat.ui.chat.MediaInfo
import am.cyberhayq.chat.ui.chat.MessageItem
import am.cyberhayq.chat.ui.chat.MessageKind
import am.cyberhayq.chat.ui.chat.NoChatActions
import am.cyberhayq.chat.ui.chat.ReplyArrow
import am.cyberhayq.chat.ui.chat.SwipeMethod
import am.cyberhayq.chat.ui.chat.VoicePlayback
import am.cyberhayq.chat.ui.chat.VoiceWaveform
import am.cyberhayq.chat.ui.chat.floatingPill
import am.cyberhayq.chat.ui.chatlist.ArchiveRow
import am.cyberhayq.chat.ui.chatlist.ChatListBottomBar
import am.cyberhayq.chat.ui.chatlist.ChatListItem
import am.cyberhayq.chat.ui.chatlist.ChatRow
import am.cyberhayq.chat.ui.chatlist.ChatSwipe
import am.cyberhayq.chat.ui.chatlist.ClassicBars
import am.cyberhayq.chat.ui.chatlist.FloatingBottomBar
import am.cyberhayq.chat.ui.chatlist.FloatingSearchButton
import am.cyberhayq.chat.ui.chatlist.FloatingTopBar
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.chatlist.NewChatButton
import am.cyberhayq.chat.ui.chatlist.NewChatFab
import am.cyberhayq.chat.ui.chatlist.PlainTopBar
import am.cyberhayq.chat.ui.chatlist.RowHeight
import am.cyberhayq.chat.ui.chatlist.SearchOnTop
import am.cyberhayq.chat.ui.chatlist.hasMainTabs
import am.cyberhayq.chat.ui.chatlist.swipeFill
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.LocalAvatarShape
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.backdropSource
import am.cyberhayq.chat.ui.theme.barShape
import am.cyberhayq.chat.ui.theme.glassBackdrop
import am.cyberhayq.chat.ui.theme.rememberBarBackdrop
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.UIHelper
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow

private val StageWidth = 360.dp
private val StageHeight = 400.dp

private const val ANNA = "anna@example.org"
private const val LEO = "leo@example.net"

/**
 * A page's scene at [progress] 0..1. It is laid out at one fixed size and scaled through the density, so
 * it stays sharp when a small screen or a large font leaves it less room. Nothing in it can be touched,
 * focused or read by TalkBack: the page's title and text say the same.
 */
@Composable
internal fun OnboardingScene(page: OnboardingPage, progress: () -> Float, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier.clearAndSetSemantics {}.focusProperties { canFocus = false },
        contentAlignment = Alignment.Center,
    ) {
        val scale = min(maxWidth / StageWidth, maxHeight / StageHeight).coerceAtLeast(0.1f)
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density * scale, fontScale = 1f)) {
            Box(
                Modifier.size(StageWidth, StageHeight)
                    .clip(RoundedCornerShape(24.dp))
                    .background(TatrakTheme.chatColors.chatBackground)
            ) {
                when (page) {
                    OnboardingPage.NO_PHONE -> PhoneScene(progress)
                    OnboardingPage.ENCRYPTED -> EncryptedScene(progress)
                    OnboardingPage.LOOKS -> LooksScene(progress)
                    OnboardingPage.REPLY -> ReplyScene(progress)
                    OnboardingPage.ORDER -> OrderScene(progress)
                    OnboardingPage.BACKUP -> BackupScene(progress)
                }
            }
        }
        // lies over the real rows and bubbles and takes their touches; the pager around it still swipes
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
    }
}

/** 0 before [from], 1 after [to], even in between. */
private fun phase(progress: Float, from: Float, to: Float) = ((progress - from) / (to - from)).coerceIn(0f, 1f)

private fun eased(progress: Float, from: Float, to: Float) = FastOutSlowInEasing.transform(phase(progress, from, to))

/** [text] with [amount] (0..1) of its characters replaced, the same ones for the same text. */
internal fun scramble(text: String, amount: Float): String {
    val random = Random(text.length)
    return String(
        CharArray(text.length) {
            val threshold = random.nextFloat()
            val code = "0123456789abcdef"[random.nextInt(16)]
            if (threshold >= amount) text[it] else if (code == text[it]) 'x' else code
        }
    )
}

private fun letterAvatar(name: String): Bitmap {
    val size = 120
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(UIHelper.getColorForName(name))
    val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = size * 0.42f
            textAlign = Paint.Align.CENTER
        }
    canvas.drawText(name.take(1).uppercase(), size / 2f, size / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
    return bitmap
}

/** The sample photo: a sunset over two hills, drawn here so that no picture file ships. */
private fun samplePhoto(): Bitmap {
    val bitmap = Bitmap.createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val height = PHOTO_HEIGHT.toFloat()
    paint.shader = LinearGradient(0f, 0f, 0f, height, 0xFF5B6BB5.toInt(), 0xFFFFB27A.toInt(), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, PHOTO_WIDTH.toFloat(), height, paint)
    paint.shader = null
    paint.color = 0xFFFFF1C9.toInt()
    canvas.drawCircle(370f, 120f, 36f, paint)
    paint.color = 0xFF4A5A7A.toInt()
    canvas.drawOval(-120f, 150f, 380f, 420f, paint)
    paint.color = 0xFF2F3E59.toInt()
    canvas.drawOval(200f, 170f, 700f, 440f, paint)
    return bitmap
}

private const val PHOTO_WIDTH = 540
private const val PHOTO_HEIGHT = 240

/** The bubbles' actions: nothing but the sample photo and the sample voice bars. */
private class SceneActions : NoChatActions() {
    private val photo = samplePhoto()

    override fun cachedThumbnail(uuid: String): Bitmap = photo

    override suspend fun loadWaveform(uuid: String) = ByteArray(VoiceWaveform.BARS) { (4 + it * 37 % 28).toByte() }
}

private val NoVoice = MutableStateFlow(VoicePlayback())

private fun message(
    key: String,
    text: String,
    outgoing: Boolean,
    kind: MessageKind = MessageKind.TEXT,
) =
    MessageItem(
        key = key,
        day = "",
        isOutgoing = outgoing,
        position = GroupPosition.SINGLE,
        kind = kind,
        text = AnnotatedString(text),
        time = "18:02",
        status = if (outgoing) DeliveryStatus.READ else DeliveryStatus.NONE,
        media = if (kind == MessageKind.IMAGE) MediaInfo(PHOTO_WIDTH, PHOTO_HEIGHT, isVideo = false) else null,
        audioDurationMs = if (kind == MessageKind.AUDIO) 14_000 else 0,
    )

private fun chat(title: String, preview: String, sender: String? = null, unread: Int = 0) =
    ChatListItem(
        uuid = title,
        title = title,
        isGroup = sender != null,
        preview = preview,
        previewSender = sender,
        isDraft = false,
        isServicePreview = false,
        isTyping = false,
        timestamp = 0L,
        unreadCount = unread,
        isMuted = false,
        isPinned = false,
        outgoingStatus = null,
        isOnline = false,
        isArchived = false,
        avatar = letterAvatar(title),
    )

/** Anna, the family group, Leo, the book club: private chats and groups in turn. */
@Composable
private fun sampleChats(): List<ChatListItem> {
    val anna = stringResource(R.string.tatrak_onboarding_anna)
    val leo = stringResource(R.string.tatrak_onboarding_leo)
    val family = stringResource(R.string.tatrak_onboarding_family)
    val books = stringResource(R.string.tatrak_onboarding_books)
    val hello = stringResource(R.string.tatrak_onboarding_hello)
    val answer = stringResource(R.string.tatrak_onboarding_answer)
    val dinner = stringResource(R.string.tatrak_onboarding_dinner)
    val chapter = stringResource(R.string.tatrak_onboarding_chapter)
    return remember(anna, leo, family, books, hello, answer, dinner, chapter) {
        listOf(
            chat(anna, hello, unread = 1),
            chat(family, dinner, sender = leo, unread = 3),
            chat(leo, answer),
            chat(books, chapter, sender = anna),
        )
    }
}

@Composable
private fun SceneRow(chat: ChatListItem, modifier: Modifier) =
    ChatRow(chat, time = "18:02", selected = false, onClick = {}, onLongClick = {}, modifier = modifier)

@Composable
private fun SceneLabel(text: Int, modifier: Modifier = Modifier) =
    Text(
        stringResource(text),
        fontSize = 13.sp,
        lineHeight = 16.sp, // two lines ("Slate and Sea" in Armenian) fit the 36 dp above a phone
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth(),
    )

/** The number fades, the address is typed, the message lands in a friend's other app on another server. */
@Composable
private fun PhoneScene(progress: () -> Float) {
    val colors = MaterialTheme.colorScheme
    val chatColors = TatrakTheme.chatColors
    val hello = stringResource(R.string.tatrak_onboarding_hello)
    val typed by remember(progress) { derivedStateOf { (phase(progress(), 0.22f, 0.46f) * ANNA.length).toInt() } }
    // a number and an address read from left to right in every language
    val field = TextStyle(fontSize = 18.sp, color = colors.onSurface, textDirection = TextDirection.Ltr)
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(
            Modifier.fillMaxWidth().height(52.dp).background(colors.surface, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text("+1 202 555 0100", style = field, modifier = Modifier.graphicsLayer { alpha = 1f - phase(progress(), 0.1f, 0.2f) })
            Text(ANNA.take(typed), style = field)
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            AppCard(ANNA, colors.surface, colors.onSurface, RoundedCornerShape(20.dp), FontFamily.Default, Modifier.align(Alignment.CenterStart))
            AppCard(LEO, FriendSurface, Color.White, RoundedCornerShape(4.dp), FontFamily.Monospace, Modifier.align(Alignment.CenterEnd))
            SceneMessage(
                hello, chatColors.bubbleOutgoing, chatColors.textOutgoing, RoundedCornerShape(14.dp), FontFamily.Default,
                Modifier.offset(10.dp, 120.dp).graphicsLayer { alpha = phase(progress(), 0.48f, 0.54f) },
            )
            SceneMessage(
                hello, FriendBubble, Color.Black, RoundedCornerShape(2.dp), FontFamily.Monospace,
                Modifier
                    .offset { IntOffset(lerp(10f, 182f, eased(progress(), 0.6f, 0.82f)).dp.roundToPx(), 120.dp.roundToPx()) }
                    .graphicsLayer { alpha = phase(progress(), 0.6f, 0.68f) },
            )
        }
    }
}

// the friend's app: deliberately not a Tatrak style, and no real app's look
private val FriendSurface = Color(0xFF26323A)
private val FriendBubble = Color(0xFFFFC857)

@Composable
private fun AppCard(address: String, surface: Color, text: Color, shape: Shape, font: FontFamily, modifier: Modifier) =
    Box(modifier.width(148.dp).fillMaxHeight().background(surface, shape).padding(12.dp)) {
        Text(address, fontSize = 12.sp, color = text, fontFamily = font, maxLines = 1, style = TextStyle(textDirection = TextDirection.Ltr))
    }

@Composable
private fun SceneMessage(text: String, background: Color, color: Color, shape: Shape, font: FontFamily, modifier: Modifier) =
    Text(
        text,
        fontSize = 13.sp,
        color = color,
        fontFamily = font,
        modifier = modifier.width(128.dp).background(background, shape).padding(10.dp),
    )

/** The chat as its owner reads it; a copy slides out of it and turns into what the storage holds. No padlock. */
@Composable
private fun EncryptedScene(progress: () -> Float) {
    val hello = stringResource(R.string.tatrak_onboarding_hello)
    val actions = remember { SceneActions() }
    val messages =
        remember(hello) {
            listOf(
                message("tour-text", hello, outgoing = false),
                message("tour-photo", "", outgoing = true, kind = MessageKind.IMAGE),
                message("tour-voice", "", outgoing = false, kind = MessageKind.AUDIO),
            )
        }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 20.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.height(44.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
            SceneLabel(R.string.tatrak_onboarding_seen, Modifier.weight(1f))
            SceneLabel(R.string.tatrak_onboarding_stored, Modifier.weight(1f).graphicsLayer { alpha = phase(progress(), 0.5f, 0.6f) })
        }
        Box(Modifier.weight(1f)) {
            // the copy first, so that it comes out from behind the phone
            PhoneChat(
                messages, actions,
                Modifier.offset { IntOffset((PhoneStep * eased(progress(), 0.25f, 0.55f)).roundToPx(), 0) },
            ) { index -> phase(progress(), 0.4f + index * 0.1f, 0.55f + index * 0.1f) }
            PhoneChat(messages, actions, Modifier) { 0f }
        }
    }
}

private val PhoneWidth = 162.dp
private val PhoneStep = PhoneWidth + 12.dp

/** [messages] on a small phone; [scrambled] by the message's place. */
@Composable
private fun PhoneChat(messages: List<MessageItem>, actions: ChatActions, modifier: Modifier, scrambled: (Int) -> Float) {
    val shape = RoundedCornerShape(18.dp)
    val density = LocalDensity.current
    Box(
        modifier.width(PhoneWidth).fillMaxHeight()
            .background(TatrakTheme.chatColors.chatBackground, shape)
            .border(2.dp, MaterialTheme.colorScheme.onSurfaceVariant, shape)
    ) {
        CompositionLocalProvider(LocalDensity provides Density(density.density * 0.75f, density.fontScale)) {
            Column(Modifier.fillMaxSize().padding(4.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                messages.forEachIndexed { index, item -> BubbleLine(item, actions) { scrambled(index) } }
            }
        }
    }
}

/** A real bubble; [scrambled] 0..1 covers it with what is stored instead (null: never). */
@Composable
private fun BubbleLine(item: MessageItem, actions: ChatActions, scrambled: (() -> Float)? = null) =
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = if (item.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box {
            Bubble(item, actions, NoVoice, if (scrambled == null) Modifier else Modifier.graphicsLayer { alpha = 1f - scrambled() })
            if (scrambled != null) Text(
                remember(item.key) { scramble(" ".repeat(600 + item.key.hashCode().mod(97)), 1f) },
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = CipherText,
                overflow = TextOverflow.Ellipsis, // clipping would cut a line through the middle
                modifier =
                    Modifier.matchParentSize()
                        .graphicsLayer { alpha = scrambled() }
                        .clip(RoundedCornerShape(12.dp))
                        .background(CipherSurface)
                        .padding(8.dp),
            )
        }
    }

private val CipherSurface = Color(0xFF1B2530)
private val CipherText = Color(0xFF7FD1AE)

/** Where a chat of [sampleChats] stands in one state of the list. */
private class Slot(val row: Int, val shown: Boolean = true)

private class ListStep(val from: Float, val tab: Int, val slots: List<Slot>)

/** All, Personal, Groups, then All again with the book club gone into the archive row on top. */
private val ListSteps =
    listOf(
        ListStep(0f, 0, listOf(Slot(0), Slot(1), Slot(2), Slot(3))),
        ListStep(0.12f, 1, listOf(Slot(0), Slot(1, false), Slot(1), Slot(3, false))),
        ListStep(0.25f, 2, listOf(Slot(0, false), Slot(0), Slot(1, false), Slot(1))),
        ListStep(0.4f, 0, listOf(Slot(1), Slot(2), Slot(3), Slot(0, false))),
    )

/** The row (fractional while it moves) and the opacity of chat [index]. */
private fun placeOf(index: Int, progress: Float): Pair<Float, Float> {
    val now = ListSteps.indexOfLast { progress >= it.from }
    val step = ListSteps[now]
    val to = step.slots[index]
    val from = if (now == 0) to else ListSteps[now - 1].slots[index]
    val moved = eased(progress, step.from, step.from + 0.06f)
    val row = if (from.shown) lerp(from.row.toFloat(), to.row.toFloat(), moved) else to.row.toFloat()
    return row to lerp(if (from.shown) 1f else 0f, if (to.shown) 1f else 0f, moved)
}

/**
 * The folders in turn, then the swipe on a chat as it is set: a finger drags the family chat, and the next folder opens, the chat
 * leaves, or it comes back read or with its mark.
 */
@Composable
private fun OrderScene(progress: () -> Float) {
    val colors = MaterialTheme.colorScheme
    val swipe = ChatSwipe.remember()
    // a row shows its pin only when nothing is unread
    val chats = sampleChats().map { if (swipe == ChatSwipe.PIN) it.copy(unreadCount = 0) else it }
    val folders = swipe == ChatSwipe.FOLDERS
    val leaves = swipe == ChatSwipe.ARCHIVE || swipe == ChatSwipe.DELETE
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    val choice = { phase(progress(), OnboardingPage.ORDER.choiceFrom, 1f) }
    // how far the finger's drag has moved the chat or the folder, as a part of the width
    val shift = {
        val dragged = 0.55f * eased(choice(), 0.1f, 0.36f)
        if (folders || leaves) lerp(dragged, 1f, eased(choice(), 0.42f, 0.54f)) else dragged * (1f - eased(choice(), 0.42f, 0.54f))
    }
    val done by remember(progress) { derivedStateOf { choice() > 0.42f } }
    val step by remember(progress) { derivedStateOf { ListSteps.last { progress() >= it.from }.tab } }
    val tab = if (folders && done) 1 else step
    val fill = swipeFill(swipe)
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(R.string.tatrak_tab_all, R.string.tatrak_tab_personal, R.string.tatrak_tab_groups).forEachIndexed { index, name ->
                Text(
                    stringResource(name),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    color = if (index == tab) colors.primary else colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Box(Modifier.fillMaxSize().graphicsLayer { if (folders) translationX = shift() * size.width * sign }) {
                ArchiveRow(
                    chats.takeLast(1), hidden = false, onClick = {}, onToggleHidden = {},
                    modifier = Modifier.graphicsLayer { alpha = phase(progress(), 0.42f, 0.48f) },
                )
                chats.forEachIndexed { index, chat ->
                    val swiped = index == SWIPED && !folders
                    Box(
                        Modifier
                            .offset {
                                val closing = if (leaves && index > SWIPED) eased(choice(), 0.56f, 0.68f) else 0f
                                IntOffset(0, (RowHeight * (placeOf(index, progress()).first - closing)).roundToPx())
                            }
                            .graphicsLayer {
                                alpha = placeOf(index, progress()).second * if (swiped && leaves) 1f - phase(choice(), 0.54f, 0.6f) else 1f
                            }
                            .drawBehind {
                                val width = if (swiped) shift() * size.width else 0f
                                if (width > 0f) drawRect(fill, Offset(if (sign < 0f) size.width - width else 0f, 0f), Size(width, size.height))
                            }
                    ) {
                        if (swiped) Icon(
                            painterResource(swipe.icon(chat)), null, tint = Color.White,
                            modifier = Modifier.align(Alignment.CenterEnd).padding(horizontal = 24.dp)
                                .graphicsLayer { alpha = (shift() * 5f).coerceAtMost(1f) },
                        )
                        SceneRow(
                            if (!swiped || !done) chat
                            else chat.copy(
                                unreadCount = if (swipe == ChatSwipe.READ) 0 else chat.unreadCount,
                                isPinned = swipe == ChatSwipe.PIN,
                                isMuted = swipe == ChatSwipe.MUTE,
                            ),
                            Modifier.graphicsLayer { if (swiped) translationX = shift() * size.width * sign },
                        )
                    }
                }
            }
            if (folders) Box(Modifier.fillMaxSize().graphicsLayer { translationX = (shift() - 1f) * size.width * sign }) {
                chats.filter { !it.isGroup }.forEachIndexed { row, chat -> SceneRow(chat, Modifier.offset(y = RowHeight * row)) }
            }
            Finger(choice, start = { size -> Offset(size.width * (0.5f - 0.3f * sign), RowHeight.toPx() * 2.6f) }) {
                0.55f * eased(choice(), 0.1f, 0.36f) * it.width * sign
            }
        }
    }
}

/** The family group's place in [sampleChats]. */
private const val SWIPED = 1

/** A finger that comes, moves by [travel] and lifts, at the same moments of a [choice] in every scene. */
@Composable
private fun Finger(choice: () -> Float, start: Density.(Size) -> Offset, travel: Density.(Size) -> Float) {
    val colour = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxSize()) {
        val shown = phase(choice(), 0.02f, 0.1f) * (1f - phase(choice(), 0.4f, 0.46f))
        if (shown > 0f) {
            val at = start(size) + Offset(travel(size), 0f)
            drawCircle(colour, 20.dp.toPx(), at, alpha = 0.25f * shown)
            drawCircle(colour, 20.dp.toPx(), at, alpha = 0.5f * shown, style = Stroke(1.5.dp.toPx()))
        }
    }
}

/**
 * A finger drags a real bubble the way the set method wants it, as far as it takes, and the reply opens. Then the way
 * back to the chat list with that method, and the chat again.
 */
@Composable
private fun ReplyScene(progress: () -> Float) {
    val chats = sampleChats()
    val telegram = SwipeMethod.remember() == SwipeMethod.TELEGRAM
    val reply = remember(progress) { { phase(progress(), 0f, 0.5f) } }
    val back = { phase(progress(), 0.5f, 1f) }
    val dragged = { eased(back(), 0.1f, 0.36f) }
    // how far the chat has left, 0..1; it opens again at the end
    val away = {
        val drag = if (telegram) BACK_DRAG * dragged() else 0f
        lerp(drag, 1f, eased(back(), 0.42f, if (telegram) 0.51f else 0.47f)) * (1f - eased(back(), 0.8f, 0.85f))
    }
    val slides = { telegram && back() < 0.7f }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .graphicsLayer {
                    translationX = if (slides()) -0.25f * size.width * (1f - away()) else 0f
                    alpha = if (away() == 0f) 0f else 1f // covered: nothing of it at the scene's round corners
                }
        ) {
            chats.forEach { SceneRow(it, Modifier) }
        }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationX = away() * if (slides()) size.width else 48.dp.toPx()
                alpha = if (slides()) 1f else 1f - away()
            }.background(TatrakTheme.chatColors.chatBackground)
        ) { ReplyChat(reply) }
        if (!telegram) BackArrow { dragged() * (1f - phase(back(), 0.42f, 0.47f)) }
        // from anywhere on the chat, or from the screen's edge for the system's own gesture
        Finger(back, start = { Offset(if (telegram) it.width * 0.2f else 6.dp.toPx(), 188.dp.toPx()) }) {
            dragged() * if (telegram) BACK_DRAG * it.width else 72.dp.toPx()
        }
    }
}

/** How much of the width the finger drags the chat before it lets go. */
private const val BACK_DRAG = 0.55f

/** The arrow Android draws at the left edge during its back gesture, [shown] 0..1. */
@Composable
private fun BackArrow(shown: () -> Float) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxSize()) {
        val out = shown()
        if (out <= 0f) return@Canvas
        val at = Offset(lerp(-20f, 28f, out).dp.toPx(), 188.dp.toPx())
        val arm = 5.dp.toPx()
        drawCircle(colors.primaryContainer, 20.dp.toPx(), at)
        for (side in listOf(-arm, arm)) {
            drawLine(colors.onPrimaryContainer, at + Offset(-arm / 2, 0f), at + Offset(arm / 2, side), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun ReplyChat(progress: () -> Float) {
    val method = SwipeMethod.remember()
    val colors = MaterialTheme.colorScheme
    val anna = stringResource(R.string.tatrak_onboarding_anna)
    val hello = stringResource(R.string.tatrak_onboarding_hello)
    val actions = remember { SceneActions() }
    val photo = remember { message("tour-photo", "", outgoing = true, kind = MessageKind.IMAGE) }
    val asked = remember(hello) { message("tour-hello", hello, outgoing = false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl // the message stands on the right
    val dragged = { eased(progress(), 0.1f, 0.36f) }
    val shift = { dragged() * (1f - eased(progress(), 0.42f, 0.54f)) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = 24.dp), Arrangement.spacedBy(12.dp)) {
            BubbleLine(photo, actions)
            Box(Modifier.fillMaxWidth()) {
                ReplyArrow(method, shift)
                Box(Modifier.graphicsLayer { translationX = shift() * method.trigger.toPx() * method.direction }) { BubbleLine(asked, actions) }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.surfaceContainer)) {
            val panel = 52.dp
            Box(Modifier.clipToBounds().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val height = (panel.toPx() * eased(progress(), 0.46f, 0.6f)).roundToInt()
                layout(placeable.width, height) { placeable.place(0, 0) }
            }) {
                ContextPanel(R.drawable.ic_reply_24dp, stringResource(R.string.tatrak_chat_reply_to, anna), hello, onClose = {})
            }
            Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_attach_file_24dp), null, Modifier.size(22.dp), colors.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Icon(painterResource(R.drawable.ic_mic_24dp), null, Modifier.size(22.dp), colors.primary)
            }
        }
        Finger(progress, start = { size -> Offset(size.width * if (rtl) 0.67f else 0.33f, 188.dp.toPx()) }) { dragged() * method.trigger.toPx() * method.direction }
    }
}

/** The chat list and a chat in the user's own look, side by side; rows and messages come one after another. */
@Composable
private fun LooksScene(progress: () -> Float) {
    Row(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
        StylePhone(Modifier.weight(1f)) { StyleList(progress) }
        StylePhone(Modifier.weight(1f)) { StyleChat(progress) }
    }
}

/** A small phone: its screen is laid out larger and drawn smaller. */
@Composable
private fun StylePhone(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val density = LocalDensity.current
    val phone = RoundedCornerShape(18.dp)
    CompositionLocalProvider(LocalDensity provides Density(density.density * 0.58f, density.fontScale)) {
        Box(modifier.fillMaxHeight().clip(phone).border(3.dp, MaterialTheme.colorScheme.outline, phone), content = content)
    }
}

/** The [index]th of the things that come one after another. */
private fun Modifier.coming(index: Int, progress: () -> Float) =
    graphicsLayer {
        val from = 0.1f + 0.2f * index
        val shown = eased(progress(), from, from + 0.15f)
        alpha = shown
        translationY = (1f - shown) * 16.dp.toPx()
    }

/** The main screen, with the bars and buttons the style in force has. */
@Composable
private fun BoxScope.StyleList(progress: () -> Float) {
    val chats = sampleChats()
    val colors = MaterialTheme.colorScheme
    val floating = LocalFloatingBars.current
    val slate = !floating && hasMainTabs()
    val searchOnTop = SearchOnTop.remember()
    val backdrop = rememberBarBackdrop()
    val bar = @Composable {
        PlainTopBar(
            stringResource(R.string.app_name), R.drawable.tatrak_ic_menu_24dp, "",
            onNavigation = if (hasMainTabs()) null else ({}), onSearch = {}, showSearch = !floating || searchOnTop,
        )
    }
    val tabs = @Composable { StyleTabs(floating) }
    Column(Modifier.fillMaxSize().backdropSource(backdrop).background(colors.background).padding(top = if (floating) 104.dp else 108.dp)) {
        chats.forEachIndexed { index, chat -> SceneRow(chat, Modifier.coming(index, progress)) }
    }
    if (floating) FloatingTopBar(backdrop, tabs, bar) else ClassicBars(backdrop) { bar(); tabs() }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        Column(Modifier.align(Alignment.End).padding(16.dp), Arrangement.spacedBy(16.dp)) {
            if (NewChatFab.remember()) {
                if (floating) NewChatButton({}, Modifier.size(48.dp), barShape())
                else NewChatButton({}, if (slate) Modifier.size(48.dp) else Modifier)
            }
            if (floating && !searchOnTop) FloatingSearchButton({}, backdrop)
        }
        if (floating) FloatingBottomBar(true, MainTab.CHATS, null, {}, backdrop)
        else if (slate) ChatListBottomBar(true, MainTab.CHATS, {})
    }
}

/** The first folder tabs, still: the real row needs the list's own pager. */
@Composable
private fun StyleTabs(floating: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    // the free width shared as the real row does
    Row(Modifier.fillMaxWidth().background(TatrakTheme.chatColors.topBar).padding(horizontal = 8.dp), Arrangement.SpaceAround) {
        listOf(R.string.tatrak_tab_all, R.string.tatrak_tab_personal, R.string.tatrak_tab_groups).forEachIndexed { index, name ->
            Text(
                stringResource(name),
                fontSize = if (floating) 14.sp else 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                color = if (index == 0) accent else TatrakTheme.chatColors.onTopBarMuted,
                modifier = Modifier
                    .drawBehind { if (index == 0) drawRect(accent, Offset(12.dp.toPx(), size.height - 3.dp.toPx()), Size(size.width - 24.dp.toPx(), 3.dp.toPx())) }
                    .padding(horizontal = 12.dp, vertical = if (floating) 6.dp else 12.dp),
            )
        }
    }
}

/** A chat with the bars the style in force has. */
@Composable
private fun BoxScope.StyleChat(progress: () -> Float) {
    val anna = stringResource(R.string.tatrak_onboarding_anna)
    val hello = stringResource(R.string.tatrak_onboarding_hello)
    val answer = stringResource(R.string.tatrak_onboarding_answer)
    val avatar = remember(anna) { letterAvatar(anna).asImageBitmap() }
    val actions = remember { SceneActions() }
    val messages =
        remember(hello, answer) {
            listOf(
                message("tour-photo", "", outgoing = true, kind = MessageKind.IMAGE),
                message("tour-hello", hello, outgoing = false),
                message("tour-answer", answer, outgoing = true),
                message("tour-voice", "", outgoing = false, kind = MessageKind.AUDIO),
            )
        }
    val colors = MaterialTheme.colorScheme
    val chatColors = TatrakTheme.chatColors
    val floating = LocalFloatingBars.current
    val pillInput = floating || TatrakStyle.remember() == TatrakStyle.SLATE_SEA
    val backdrop = rememberBarBackdrop()
    Column(
        Modifier.fillMaxSize()
            .backdropSource(backdrop)
            .background(chatColors.chatBackground)
            .padding(bottom = if (pillInput) 64.dp else 54.dp)
            .wrapContentHeight(Alignment.Bottom, unbounded = true)
    ) {
        messages.forEachIndexed { index, item -> Box(Modifier.coming(index, progress)) { BubbleLine(item, actions) } }
    }
    StyleBar(if (floating) floatingPill(backdrop?.mode ?: BarBlur.OFF) else chatColors.topBar, floating, backdrop, Modifier) {
        Image(avatar, null, Modifier.size(32.dp).clip(LocalAvatarShape.current))
        Text(anna, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = chatColors.onTopBar, maxLines = 1)
    }
    StyleBar(if (floating) floatingPill(backdrop?.mode ?: BarBlur.OFF) else colors.surfaceContainer, pillInput, backdrop, Modifier.align(Alignment.BottomCenter)) {
        Icon(painterResource(R.drawable.ic_attach_file_24dp), null, Modifier.size(22.dp), colors.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_mic_24dp), null, Modifier.size(22.dp), colors.primary)
    }
}

/** A chat's header or input: a floating [pill] or a full-width bar. */
@Composable
private fun StyleBar(fill: Color, pill: Boolean, backdrop: BarBackdrop?, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    val shape = if (pill) RoundedCornerShape(24.dp) else RectangleShape
    Row(
        modifier.padding(if (pill) 8.dp else 0.dp).fillMaxWidth().height(48.dp)
            .glassBackdrop(backdrop, shape)
            .background(fill, shape)
            .padding(horizontal = 10.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
        content,
    )
}

/** A file leaves the old apps (by name only), a bar runs, the chats are back. File and bar stay to the end. */
@Composable
private fun BackupScene(progress: () -> Float) {
    val colors = MaterialTheme.colorScheme
    val chats = sampleChats()
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (app in listOf("Conversations", "monocles chat")) {
                Text(
                    app,
                    fontSize = 15.sp,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f).background(colors.surfaceVariant, RoundedCornerShape(12.dp)).padding(vertical = 12.dp),
                )
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(276.dp)
                .background(colors.surface, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
        ) {
            LinearProgressIndicator(
                progress = { phase(progress(), 0.42f, 0.85f) },
                modifier =
                    Modifier.fillMaxWidth().padding(start = 72.dp, top = 30.dp, end = 24.dp).graphicsLayer {
                        alpha = phase(progress(), 0.38f, 0.42f)
                    },
                trackColor = colors.surfaceVariant,
            )
            chats.take(3).forEachIndexed { index, chat ->
                val from = 0.48f + index * 0.13f
                SceneRow(
                    chat,
                    Modifier.offset(y = 60.dp + RowHeight * index).graphicsLayer { alpha = phase(progress(), from, from + 0.1f) },
                )
            }
        }
        Icon(
            painterResource(R.drawable.ic_description_48dp),
            contentDescription = null,
            tint = colors.primary,
            modifier =
                Modifier
                    .offset {
                        val moved = eased(progress(), 0.14f, 0.36f)
                        IntOffset(lerp(160f, 18f, moved).dp.roundToPx(), lerp(72f, 136f, moved).dp.roundToPx())
                    }
                    .size(40.dp)
                    .graphicsLayer { alpha = phase(progress(), 0.04f, 0.12f) },
        )
    }
}
