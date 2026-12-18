package am.cyberhayq.chat.ui.onboarding

import am.cyberhayq.chat.ui.chat.Bubble
import am.cyberhayq.chat.ui.chat.ChatActions
import am.cyberhayq.chat.ui.chat.DeliveryStatus
import am.cyberhayq.chat.ui.chat.GroupPosition
import am.cyberhayq.chat.ui.chat.MediaInfo
import am.cyberhayq.chat.ui.chat.MessageItem
import am.cyberhayq.chat.ui.chat.MessageKind
import am.cyberhayq.chat.ui.chat.NoChatActions
import am.cyberhayq.chat.ui.chat.VoicePlayback
import am.cyberhayq.chat.ui.chat.VoiceWaveform
import am.cyberhayq.chat.ui.chat.floatingPill
import am.cyberhayq.chat.ui.chatlist.ArchiveRow
import am.cyberhayq.chat.ui.chatlist.ChatListItem
import am.cyberhayq.chat.ui.chatlist.ChatRow
import am.cyberhayq.chat.ui.chatlist.RowHeight
import am.cyberhayq.chat.ui.theme.Corners
import am.cyberhayq.chat.ui.theme.Accent
import am.cyberhayq.chat.ui.theme.AvatarShape
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.LocalAvatarShape
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.NightBackground
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.backdropSource
import am.cyberhayq.chat.ui.theme.glassBackdrop
import am.cyberhayq.chat.ui.theme.rememberBarBackdrop
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.UIHelper
import kotlin.math.min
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

private class Look(val name: Int, val style: TatrakStyle, val accent: Accent, val dark: Boolean)

/** The styles of Appearance, under the names they have there. */
private val Looks =
    listOf(
        Look(R.string.tatrak_style_telegram, TatrakStyle.TELEGRAM, Accent.BLUE, false),
        Look(R.string.tatrak_style_glass, TatrakStyle.GLASS, Accent.ORANGE, false),
        Look(R.string.tatrak_style_slate_sea, TatrakStyle.SLATE_SEA, Accent.SEA, true),
    )

@Composable
private fun OrderScene(progress: () -> Float) {
    val colors = MaterialTheme.colorScheme
    val chats = sampleChats()
    val tab by remember(progress) { derivedStateOf { ListSteps.last { progress() >= it.from }.tab } }
    val looksShown by remember(progress) { derivedStateOf { progress() > 0.6f } }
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
            ArchiveRow(
                chats.takeLast(1), hidden = false, onClick = {}, onToggleHidden = {},
                modifier = Modifier.graphicsLayer { alpha = phase(progress(), 0.42f, 0.48f) },
            )
            chats.forEachIndexed { index, chat ->
                SceneRow(
                    chat,
                    Modifier
                        .offset { IntOffset(0, (RowHeight * placeOf(index, progress()).first).roundToPx()) }
                        .graphicsLayer { alpha = placeOf(index, progress()).second },
                )
            }
        }
    }
    if (looksShown) LooksRow(progress)
}

/** The same chat in every style, one after another, all there at the end. */
@Composable
private fun LooksRow(progress: () -> Float) {
    val anna = stringResource(R.string.tatrak_onboarding_anna)
    val hello = stringResource(R.string.tatrak_onboarding_hello)
    val answer = stringResource(R.string.tatrak_onboarding_answer)
    val avatar = remember(anna) { letterAvatar(anna).asImageBitmap() }
    val actions = remember { SceneActions() }
    val messages =
        remember(hello, answer) {
            listOf(
                message("tour-early", "", outgoing = true, kind = MessageKind.IMAGE),
                message("tour-hello", hello, outgoing = false),
                message("tour-answer", answer, outgoing = true),
                message("tour-voice", "", outgoing = false, kind = MessageKind.AUDIO),
                message("tour-photo", "", outgoing = true, kind = MessageKind.IMAGE),
            )
        }
    Row(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = phase(progress(), 0.6f, 0.65f) }
            .background(TatrakTheme.chatColors.chatBackground)
            .padding(horizontal = 10.dp, vertical = 16.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Looks.forEachIndexed { index, look ->
            val from = 0.63f + 0.1f * index
            Column(
                Modifier.weight(1f).graphicsLayer {
                    val shown = eased(progress(), from, from + 0.09f)
                    alpha = shown
                    scaleX = lerp(0.85f, 1f, shown)
                    scaleY = scaleX
                },
                Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.height(36.dp), Alignment.BottomCenter) { SceneLabel(look.name) }
                StylePhone(look, anna, avatar, messages, actions)
            }
        }
    }
}

/**
 * A chat with the bars [look]'s style has by default. Dynamic colours off: they would make the styles look alike.
 * Reads and writes no setting.
 */
@Composable
private fun StylePhone(look: Look, name: String, avatar: ImageBitmap, messages: List<MessageItem>, actions: ChatActions) =
    TatrakTheme(
        darkTheme = look.dark,
        style = look.style,
        accent = look.accent,
        dynamicColors = false,
        nightBackground = NightBackground.BLUE_GREY,
        avatarShape = AvatarShape.effective(look.style, null),
        floatingBars = FloatingBars.effective(look.style, null),
        barBlur = BarBlur.effective(null),
        corners = Corners.DEFAULT,
    ) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * 0.66f, density.fontScale)) {
            val colors = MaterialTheme.colorScheme
            val chatColors = TatrakTheme.chatColors
            val floating = LocalFloatingBars.current
            val pillInput = floating || look.style == TatrakStyle.SLATE_SEA
            val backdrop = rememberBarBackdrop()
            val phone = RoundedCornerShape(26.dp)
            Box(Modifier.fillMaxSize().clip(phone).border(2.dp, colors.outline, phone)) {
                Column(
                    Modifier.fillMaxSize()
                        .backdropSource(backdrop)
                        .background(chatColors.chatBackground)
                        .padding(bottom = if (pillInput) 64.dp else 54.dp)
                        .wrapContentHeight(Alignment.Bottom, unbounded = true)
                ) {
                    messages.forEach { BubbleLine(it, actions) }
                }
                StyleBar(if (floating) floatingPill(backdrop?.mode ?: BarBlur.OFF) else chatColors.topBar, floating, backdrop, Modifier) {
                    Image(avatar, null, Modifier.size(32.dp).clip(LocalAvatarShape.current))
                    Text(name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = chatColors.onTopBar, maxLines = 1)
                }
                StyleBar(if (floating) floatingPill(backdrop?.mode ?: BarBlur.OFF) else colors.surfaceContainer, pillInput, backdrop, Modifier.align(Alignment.BottomCenter)) {
                    Icon(painterResource(R.drawable.ic_attach_file_24dp), null, Modifier.size(22.dp), colors.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Icon(painterResource(R.drawable.ic_mic_24dp), null, Modifier.size(22.dp), colors.primary)
                }
            }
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
