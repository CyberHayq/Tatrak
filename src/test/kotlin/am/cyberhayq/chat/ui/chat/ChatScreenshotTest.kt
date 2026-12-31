package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.common.center
import am.cyberhayq.chat.ui.common.assertWhiteGlyph
import am.cyberhayq.chat.ui.common.assertOneSelectionBar
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuData
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.ui.platform.LocalView
import android.view.View
import am.cyberhayq.chat.ui.sideNavigationBar
import am.cyberhayq.chat.ui.assertNoTextUnderSideBar
import am.cyberhayq.chat.ui.theme.Accent
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.NightBackground
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.Corners
import android.content.Context
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.os.SystemClock
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assert
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.assertIsNotEnabled
import am.cyberhayq.chat.ui.common.MenuEntry
import androidx.compose.ui.test.click
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextRange
import eu.siacs.conversations.utils.UIHelper
import eu.siacs.conversations.entities.Message
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import am.cyberhayq.chat.ui.verifyKeyScreen
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import androidx.compose.ui.test.swipeDown
import eu.siacs.conversations.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Renders the chat screen on the JVM; images land in build/outputs/roborazzi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ChatScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private var backDispatcher: OnBackPressedDispatcher? = null

    private val LINK = "https://example.am/changes"

    private val FINGERPRINT = "3f2a9c41 b7e0d58a 61c4f9e2 0d7b3a68\n9e15c2f7 a4d860b3 c7f21e95 58b0a4d6"

    private val voice = MutableStateFlow(VoicePlayback("voice-1", true, 7_000, 19_000))

    /** Slate and Sea (style tokens): Sea by default, any other accent over the same slate surfaces; three night backgrounds. */
    @Test fun chatSlateLight() = capture("chat_slate_light", darkTheme = false, accent = Accent.SEA, style = TatrakStyle.SLATE_SEA) { privateChat(it) }

    @Test @Config(qualifiers = "+night")
    fun chatSlateDark() = capture("chat_slate_dark", darkTheme = true, accent = Accent.SEA, style = TatrakStyle.SLATE_SEA) { privateChat(it) }

    @Test @Config(qualifiers = "+night")
    fun chatSlateGraphiteDark() =
        capture("chat_slate_graphite_dark", darkTheme = true, accent = Accent.SEA, style = TatrakStyle.SLATE_SEA, nightBackground = NightBackground.GRAPHITE) {
            privateChat(it)
        }

    @Test @Config(qualifiers = "+night")
    fun chatSlateAmoledDark() =
        capture("chat_slate_amoled_dark", darkTheme = true, accent = Accent.SEA, style = TatrakStyle.SLATE_SEA, nightBackground = NightBackground.AMOLED) {
            privateChat(it)
        }

    @Test
    fun chatContactTime() = capture(
        "chat_contact_time",
        darkTheme = false,
        floating = true,
        act = { compose.onNodeWithText("Local time:", substring = true).assertIsDisplayed() },
    ) { privateChat(it).copy(contactZone = java.time.ZoneId.of("Asia/Yerevan")) }

    /** Glass, Warm Glass and Tinted Glass (violet): Telegram's bubbles and avatars over their own surfaces. */
    @Test fun chatGlassLight() = capture("chat_glass_light", darkTheme = false, style = TatrakStyle.GLASS) { privateChat(it) }

    @Test @Config(qualifiers = "+night")
    fun chatGlassDark() = capture("chat_glass_dark", darkTheme = true, style = TatrakStyle.GLASS) { privateChat(it) }

    @Test fun chatWarmLight() = capture("chat_warm_light", darkTheme = false, style = TatrakStyle.WARM) { privateChat(it) }

    @Test @Config(qualifiers = "+night")
    fun chatWarmDark() = capture("chat_warm_dark", darkTheme = true, style = TatrakStyle.WARM) { privateChat(it) }

    @Test fun chatTintedLight() = capture("chat_tinted_light", darkTheme = false, accent = Accent.VIOLET, style = TatrakStyle.TINTED) { privateChat(it) }

    @Test @Config(qualifiers = "+night")
    fun chatTintedDark() = capture("chat_tinted_dark", darkTheme = true, accent = Accent.VIOLET, style = TatrakStyle.TINTED) { privateChat(it) }

    @Test fun chatSlateGoldLight() =
        capture("chat_slate_gold_light", darkTheme = false, accent = Accent.GOLD, style = TatrakStyle.SLATE_SEA) { privateChat(it) }

    @Test fun chatLight() {
        capture("chat_light", darkTheme = false) { privateChat(it) }
        compose.onNodeWithContentDescription("In the app").assertExists()
        compose.onNodeWithContentDescription("Read").assertExists()
        compose.onNodeWithContentDescription("Delivered").assertExists()
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatDark() = capture("chat_dark", darkTheme = true) { privateChat(it) }

    @Test fun callButtonsAudio() = callButtons(CallButtons.AUDIO, bar = listOf("Audio call"), menu = "Video call")

    @Test fun callButtonsVideo() = callButtons(CallButtons.VIDEO, bar = listOf("Video call"), menu = "Audio call")

    @Test fun callButtonsBoth() = callButtons(CallButtons.BOTH, bar = listOf("Video call", "Audio call"), menu = null)

    /** The bar shows [bar]'s calls; the three-dot menu offers [menu], the call left off the bar. */
    private fun callButtons(buttons: CallButtons, bar: List<String>, menu: String?) {
        CallButtons.set(androidx.test.core.app.ApplicationProvider.getApplicationContext(), buttons)
        capture("chat_call_buttons_${buttons.key}", darkTheme = false) {
            privateChat(it).let { c -> c.copy(header = c.header.copy(canCall = true, canVideo = true)) }
        }
        for (call in listOf("Audio call", "Video call")) {
            if (call in bar) compose.onNodeWithContentDescription(call).assertExists()
            else compose.onNodeWithContentDescription(call).assertDoesNotExist()
        }
        compose.onNodeWithContentDescription("More options").performClick()
        for (call in listOf("Audio call", "Video call")) {
            if (call == menu) compose.onNodeWithText(call).assertExists() else compose.onNodeWithText(call).assertDoesNotExist()
        }
    }

    /** A tap on a call record calls back at once (the call asks for confirmation itself), with no menu between. */
    private fun callRecordTap(ongoing: Boolean): List<String> {
        val calls = mutableListOf<String>()
        val actions = object : NoChatActions() {
            override fun call(video: Boolean) { calls += "call video=$video" }
            override fun returnToCall() { calls += "return" }
        }
        capture("chat_call_record_tap", darkTheme = false, tap = "Missed call", actions = actions) {
            mediaChat(it).let { c -> c.copy(header = c.header.copy(canCall = true, ongoingCall = ongoing)) }
        }
        compose.onNodeWithText("Audio call").assertDoesNotExist()
        return calls
    }

    @Test fun callRecordTapCallsBack() = assertEquals(listOf("call video=false"), callRecordTap(ongoing = false))

    @Test fun callRecordTapReturnsToCall() = assertEquals(listOf("return"), callRecordTap(ongoing = true))

    @Test fun chatGroup() {
        capture("chat_group", darkTheme = false) { groupChat(it) }
        compose.onNodeWithContentDescription("Online").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatGroupDark() = capture("chat_group_dark", darkTheme = true) { groupChat(it) }

    private val mentionActions =
        object : ChatActions by FakeActions {
            override suspend fun mentionCandidates() =
                listOf("Aram", "Ani", "Anahit", "anton", "Arpi", "Ashot", "Mom", "Narek").map { MentionCandidate(it, UIHelper.getColorForName(it)) }

            override suspend fun mentionAvatar(nick: String, sizePx: Int): Bitmap? =
                if (nick == "Aram") letterAvatar(nick, 0xFF2E8B57.toInt()) else null
        }

    /** "@a" in a group: the participants whose nick starts with "a", any case. */
    @Test fun chatMentionSuggestions() {
        capture("chat_mention_suggestions", darkTheme = false, input = TextFieldValue("Who is free, @a", TextRange(15)), actions = mentionActions) {
            groupChat(it).let { st -> st.copy(composer = st.composer.copy(mentions = true)) }
        }
        compose.onNodeWithText("anton").assertExists()
        compose.onAllNodesWithText("Mom").assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatMentionSuggestionsSlateDark() =
        capture(
            "chat_mention_suggestions_slate_dark",
            darkTheme = true,
            accent = Accent.SEA,
            style = TatrakStyle.SLATE_SEA,
            input = TextFieldValue("@a", TextRange(2)),
            actions = mentionActions,
        ) {
            groupChat(it).let { st -> st.copy(composer = st.composer.copy(mentions = true)) }
        }

    /** The "@" button above "scroll down" while an unread mention is out of view; a tap jumps and it goes. */
    @Test fun chatMentionJump() {
        // the host side: ChatFragment keeps the seen mentions in the view model's tracker
        val tracker = MentionTracker()
        val actions = object : ChatActions by FakeActions {
            override fun mentionsSeen(uuids: Collection<String>) = tracker.markSeen(uuids)
        }
        capture("chat_mention_jump", darkTheme = false, actions = actions, mentions = tracker, act = {
            compose.onNode(hasScrollAction()).performScrollToIndex(4)
        }) { longGroupChat(it) }
        compose.onNodeWithContentDescription("Scroll to the newest message").assertExists()
        compose.onNodeWithContentDescription("Next mention").performClick()
        // the jump and its flash run in the list's scope after the click
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_mention_jumped.png")
        compose.onNodeWithText("Narek, are you coming", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Next mention").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatMentionJumpDark() = capture("chat_mention_jump_dark", darkTheme = true) { longGroupChat(it) }

    @Test fun avatarTapOpensTheParticipantMenu() {
        val asked = mutableListOf<String>()
        var picked: String? = null
        val actions = object : ChatActions by FakeActions {
            override fun mentionSender(uuid: String) = error("a tap must not mention")
            override fun senderMenu(uuid: String): List<MenuEntry> {
                asked += uuid
                return listOf(MenuEntry("Contact details") { picked = uuid }, MenuEntry("Send private message", enabled = false) {})
            }
        }
        groupChatWith(actions)
        compose.onAllNodesWithContentDescription("Participant")[0].performClick()
        assertEquals(1, asked.size)
        assert(asked[0] in setOf("g2", "g3", "g5", "g6")) { asked }
        compose.onNodeWithText("Send private message").assertIsNotEnabled()
        compose.onNodeWithText("Contact details").performClick()
        assertEquals(asked[0], picked)
    }

    @Test fun avatarLongPressMentionsTheSender() {
        val mentioned = mutableListOf<String>()
        val actions = object : ChatActions by FakeActions {
            override fun mentionSender(uuid: String) { mentioned += uuid }
            override fun senderMenu(uuid: String): List<MenuEntry> = error("a long press must not open the menu")
        }
        groupChatWith(actions)
        compose.onAllNodesWithContentDescription("Participant")[0].performTouchInput { longClick() }
        assertEquals(1, mentioned.size)
        assert(mentioned[0] in setOf("g2", "g3", "g5", "g6")) { mentioned }
    }

    private fun groupChatWith(actions: ChatActions) =
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatScreen(
                    groupChat(Samples(currentTextPalette())), TextFieldValue(), {}, null, actions, voice, MutableStateFlow(VoiceRecording()),
                )
            }
        }

    /** A phone on its side with three-button navigation: our bubbles ran under the bar (found 2026-12-14). */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun chatClearOfSideNavigationBar() = sideBar(floating = false)

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun chatFloatingClearOfSideNavigationBar() = sideBar(floating = true)

    private fun sideBar(floating: Boolean) {
        lateinit var view: View
        capture("chat_side_bar_$floating", darkTheme = false, floating = floating, act = { compose.runOnIdle { sideNavigationBar(view) } }) {
            view = LocalView.current
            privateChat(it)
        }
        compose.assertNoTextUnderSideBar("floating=$floating")
    }

    @Test fun chatMedia() = capture("chat_media", darkTheme = false) { mediaChat(it) }

    @Test
    @Config(qualifiers = "+night")
    fun chatMediaDark() = capture("chat_media_dark", darkTheme = true) { mediaChat(it) }

    /** Tatrak: captions (from monocles backups) under an image, a file and a voice message. */
    @Test fun chatCaptions() = capture("chat_captions", darkTheme = false) { captionChat(it) }

    @Test
    @Config(qualifiers = "+night")
    fun chatCaptionsDark() = capture("chat_captions_dark", darkTheme = true) { captionChat(it) }

    /** Tatrak: one received message with three photos, a file and a caption (XEP-0447); a tap acts on that file. */
    @Test fun chatAlbum() {
        val downloads = mutableListOf<String>()
        val actions = object : NoChatActions() {
            override suspend fun loadThumbnail(uuid: String, sizePx: Int): Bitmap =
                gradient(sizePx, mapOf("a1" to 0xFF4A90C2, "a2" to 0xFFC27A4A, "a3" to 0xFF5DAA68)[uuid]?.toInt() ?: 0xFF888888.toInt())

            override fun download(uuid: String) {
                downloads += uuid
            }
        }
        capture("chat_album", darkTheme = false, actions = actions) { albumChat(it) }
        compose.onNodeWithText("contract.pdf", useUnmergedTree = true).performClick()
        assertEquals(listOf("a4"), downloads)
    }

    @Test fun chatOmemoAlbum() {
        val actions = object : NoChatActions() {
            override suspend fun loadThumbnail(uuid: String, sizePx: Int): Bitmap =
                gradient(sizePx, mapOf("a1" to 0xFF4A90C2, "a2" to 0xFFC27A4A, "a3" to 0xFF5DAA68)[uuid]?.toInt() ?: 0xFF888888.toInt())
        }
        capture("chat_omemo_album", darkTheme = false, actions = actions) { samples ->
            val state = albumChat(samples)
            val album = state.items.first() as MessageItem
            state.copy(items = listOf(album.copy(
                files = album.files.take(3),
                caption = null,
                security = Security.ENCRYPTED,
                trustWarning = "The OMEMO key has not been verified",
            )) + state.items.drop(1))
        }
    }

    /** Tatrak: an album (XEP-0447 example 7) whose last file's source has not come yet: an inert row. */
    @Test fun chatAlbumPending() {
        val actions = object : NoChatActions() {
            override suspend fun loadThumbnail(uuid: String, sizePx: Int): Bitmap =
                gradient(sizePx, mapOf("a1" to 0xFF4A90C2, "a2" to 0xFFC27A4A)[uuid]?.toInt() ?: 0xFF888888.toInt())
        }
        capture("chat_album_pending", darkTheme = false, actions = actions) { albumPendingChat(it) }
    }

    /** RTL: under a wider reply quote the short text starts at the right edge and the time sits at the left one. */
    @Test
    fun chatRtl() = capture("chat_rtl", darkTheme = false, rtl = true) { privateChat(it) }

    @Test
    fun chatReplyPanel() =
        capture(
            "chat_reply",
            darkTheme = false,
            input = TextFieldValue("Sure, 10 works"),
            reply = ReplyPreview("m4", "Ani", "See you tomorrow at 10?", 0xFFE17076.toInt()),
        ) {
            privateChat(it)
        }

    /** A group private message (text only): the bar names the occupant; no attach button, no mic, the classic hint. */
    @Test fun chatPrivateMessage() {
        capture("chat_private_message", darkTheme = false, privateTo = "Ani") { groupChat(it) }
        compose.onNodeWithText("Send private message").assertExists()
        compose.onNodeWithText("Send clear text message", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Attach").assertDoesNotExist()
        compose.onNodeWithContentDescription("Record a voice message").assertDoesNotExist()
        compose.onNodeWithContentDescription("Send").assertIsNotEnabled()
    }

    /** A private reply: the reply panel over the private-message bar; floating bars, so the pill composer draws them. */
    @Test
    @Config(qualifiers = "+night")
    fun chatPrivateReplyDark() =
        capture(
            "chat_private_reply_dark",
            darkTheme = true,
            floating = true,
            reply = ReplyPreview("m4", "Ani", "See you tomorrow at 10?", 0xFFE17076.toInt()),
            privateTo = "Ani",
        ) {
            groupChat(it)
        }

    @Test fun chatReplyPhoto() = replyPhoto("chat_reply_photo", darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun chatReplyPhotoDark() = replyPhoto("chat_reply_photo_dark", darkTheme = true)

    @Test
    fun replyThumbnailDropsThePreviousPhotoWhileTheNewOneLoads() {
        var uuid by mutableStateOf("a")
        val second = CompletableDeferred<Bitmap>()
        fun bitmap(color: Color) = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(color.toArgb()) }
        val actions = object : NoChatActions() {
            override suspend fun loadThumbnail(uuid: String, sizePx: Int) =
                if (uuid == "a") bitmap(Color.Red) else second.await()
        }
        compose.setContent {
            ReplyThumbnail(uuid, 34.dp, 4.dp, actions, Modifier.testTag("reply-thumbnail"))
        }
        fun center(): Color {
            val pixels = compose.onNodeWithTag("reply-thumbnail").captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2]
        }
        assertEquals(Color.Red.toArgb(), center().toArgb())
        compose.runOnIdle { uuid = "b" }
        assertFalse(center().toArgb() == Color.Red.toArgb())
        compose.runOnIdle { second.complete(bitmap(Color.Blue)) }
        assertEquals(Color.Blue.toArgb(), center().toArgb())
    }

    /** Issue #29: a short quote over a long message spans the bubble, as Telegram's reply block. */
    @Test fun replyQuoteSpansTheBubble() =
        capture("chat_reply_wide", darkTheme = false) { s ->
            privateChat(s).let { st ->
                val answer =
                    s.text("w1", true, GroupPosition.SINGLE, "Sending this one while the network is down, it will go out later", "09:21", status = DeliveryStatus.SENT)
                        .copy(reply = ReplyHeader("Ani", "Ok", 0xFFE17076.toInt(), "m4"))
                st.copy(items = listOf(answer) + st.items.filter { it is DateItem })
            }
        }

    /** A bubble and the composer panel answering a photo: both show its thumbnail. */
    private fun replyPhoto(name: String, darkTheme: Boolean) =
        capture(
            name,
            darkTheme = darkTheme,
            input = TextFieldValue("And this one?"),
            reply = ReplyPreview("i1", "Davit", "Photo", 0xFFFAA774.toInt(), thumbnail = true),
        ) { s ->
            mediaChat(s).let { st ->
                val answer =
                    s.text("r1", true, GroupPosition.SINGLE, "Where was this taken?", "11:03", status = DeliveryStatus.READ)
                        .copy(reply = ReplyHeader("Davit", "Photo", 0xFFFAA774.toInt(), "i1", thumbnail = true))
                st.copy(items = listOf(answer) + st.items.filter { it.key == "i1" || it is DateItem })
            }
        }

    @Test
    fun chatWallpaper() = capture("chat_wallpaper", darkTheme = false) { privateChat(it).copy(wallpaper = "preset:ocean") }

    @Test
    @Config(qualifiers = "+night")
    fun chatWallpaperDark() = capture("chat_wallpaper_dark", darkTheme = true) { privateChat(it).copy(wallpaper = "preset:sunrise") }

    @Test
    fun chatWallpaperPattern() = capture("chat_wallpaper_pattern", darkTheme = false) { privateChat(it).copy(wallpaper = "preset:sky#leaves") }

    @Test
    @Config(qualifiers = "+night")
    fun chatWallpaperPatternDark() = capture("chat_wallpaper_pattern_dark", darkTheme = true) { privateChat(it).copy(wallpaper = "default#bubbles") }

    @Test
    fun chatGoldLight() = capture("chat_gold_light", darkTheme = false, accent = Accent.GOLD) { privateChat(it) }

    @Test
    fun chatGreenAccent() = capture("chat_green", darkTheme = false, accent = Accent.GREEN) { privateChat(it) }

    @Test
    fun chatRecording() {
        // the timer and the blinking dot never settle
        compose.mainClock.autoAdvance = false
        capture("chat_recording", darkTheme = false, recording = VoiceRecording(true, SystemClock.elapsedRealtime() - 12_000)) {
            privateChat(it)
        }
    }

    /** Play, pause and cancel on the round accent buttons, incoming and outgoing (all four kinds share RoundIcon). */
    private fun roundButtonsAreWhite(accent: Accent, dark: Boolean) {
        capture("chat_white_icons_${accent.key}_${if (dark) "dark" else "light"}", darkTheme = dark, accent = accent) { mediaChat(it) }
        for (label in listOf("Pause audio", "Play audio", "Cancel transmission")) {
            compose.assertWhiteGlyph("${accent.key} dark=$dark, $label", compose.onNodeWithContentDescription(label, useUnmergedTree = true).center)
        }
    }

    @Test @Config(qualifiers = "+night") fun roundButtonsAreWhiteAtNight() = roundButtonsAreWhite(Accent.BLUE, dark = true)

    @Test @Config(qualifiers = "+night") fun roundButtonsAreWhiteOnGoldAtNight() = roundButtonsAreWhite(Accent.GOLD, dark = true)

    @Test fun roundButtonsAreWhiteByDay() = roundButtonsAreWhite(Accent.CYAN, dark = false)

    @Test
    @Config(qualifiers = "+night")
    fun theRecordingMicrophoneIsWhiteAtNight() {
        compose.mainClock.autoAdvance = false
        capture(
            "chat_recording_dark",
            darkTheme = true,
            recording = VoiceRecording(true, SystemClock.elapsedRealtime() - 12_000),
            act = { compose.mainClock.advanceTimeBy(1_000) },
        ) { privateChat(it) }
        compose.assertWhiteGlyph("recording", compose.onNodeWithContentDescription("Record a voice message", useUnmergedTree = true).center)
    }

    @Test
    fun chatRecordingPlainFile() {
        // a recording through the plain-file fallback shows the open-lock mark beside the timer
        compose.mainClock.autoAdvance = false
        capture(
            "chat_recording_plain_file",
            darkTheme = false,
            recording = VoiceRecording(true, SystemClock.elapsedRealtime() - 12_000, plainFile = true),
            act = { compose.mainClock.advanceTimeBy(400) },
        ) { privateChat(it) }
    }

    @Test
    fun chatRecordingHeadsetConnecting() {
        // the headset microphone is being switched on: no timer yet
        compose.mainClock.autoAdvance = false
        capture(
            "chat_recording_headset_connecting",
            darkTheme = false,
            recording = VoiceRecording(active = true, connecting = true),
            act = { compose.mainClock.advanceTimeBy(400) },
        ) { privateChat(it) }
    }

    @Test
    fun chatEditing() =
        capture("chat_editing", darkTheme = false, input = TextFieldValue("Fixed the typo")) {
            privateChat(it).copy(
                composer =
                    ComposerInfo(
                        hint = "Send edited message",
                        editing = EditPreview("m6", "Fixd the typo"),
                    )
            )
        }

    /** A tap on a text bubble opens the menu (Telegram); a long press selects instead. */
    @Test
    fun chatTapMenu() {
        capture("chat_menu", darkTheme = false, tap = "Yes, an hour ago") { privateChat(it) }
        compose.onNodeWithContentDescription("More reactions").assertExists()
        compose.onNodeWithContentDescription("Cancel selection").assertDoesNotExist()
        assertReactionsUnderActions()
    }

    /** As in Telegram: with the menu open a tap on the message itself only closes it, also where the bubble has a tap of its own. */
    @Test
    fun aSecondTapOnTheMessageClosesTheMenu() {
        capture("chat_menu_tap_again", darkTheme = false, tap = "Yes, an hour ago") { privateChat(it) }
        tapTheCopy("Yes, an hour ago")
    }

    @Test
    fun aTapOnThePhotoInTheMenuOnlyClosesIt() {
        val actions = SelectionActions()
        capture("chat_menu_photo_tap_again", darkTheme = false, actions = actions, act = {
            val bubble = compose.onNodeWithText("11:00").fetchSemanticsNode().boundsInRoot
            compose.onRoot().performTouchInput { click(Offset(width - 20f, bubble.center.y)) }
        }) { photoChat(it) }
        tapTheCopy("11:00", above = 200f)
        assertEquals(emptyList<String>(), actions.calls)
    }

    /** The menu's copy lies over the row's own bubble; a real touch goes to whatever is on top. */
    private fun tapTheCopy(text: String, above: Float = 0f) {
        compose.onNodeWithContentDescription("More reactions").assertExists()
        val at = compose.onAllNodesWithText(text, substring = true).onLast().fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { click(at - Offset(0f, above)) }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithContentDescription("More reactions").assertDoesNotExist()
    }

    /** The reactions are the lowest part of the menu, near the thumb (owner, 2026-12-26). */
    private fun assertReactionsUnderActions() {
        val reactions = compose.onNodeWithContentDescription("More reactions").getBoundsInRoot()
        val reply = compose.onNodeWithText("Reply").getBoundsInRoot()
        assertTrue("reactions $reactions, reply $reply", reactions.top >= reply.bottom)
    }

    /** No room around a very long message: it moves, and the reactions still come last. */
    @Test
    fun chatTapMenuLongMessage() {
        val long = "Long message. " + "Many words in it. ".repeat(80)
        capture("chat_menu_long", darkTheme = false, tap = "Long message.") { s ->
            privateChat(s).let { st ->
                // the newest message: its end is at the bottom of the screen, its start above the top
                st.copy(items = st.items.drop(6).map { if (it is MessageItem && it.key == "m4") it.copy(text = AnnotatedString(long)) else it })
            }
        }
        assertReactionsUnderActions()
    }

    /** The user's frequently used reactions form a second row under the six suggestions; a tap reacts with one. */
    @Test
    fun chatMenuFrequentReactions() = frequentReactions("chat_menu_frequent", darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun chatMenuFrequentReactionsDark() = frequentReactions("chat_menu_frequent_dark", darkTheme = true)

    private fun frequentReactions(name: String, darkTheme: Boolean) {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        // 😮 is a suggestion already: it stays out of the second row (the sample chat shows 👍 and 🔥 chips, so neither is used here)
        listOf("🎉", "🎉", "🙏", "😮", "😮", "😮", "🤝").forEach { FrequentReactions.record(context, it) }
        val toggled = mutableListOf<String>()
        val actions = object : ChatActions by FakeActions {
            override fun toggleReaction(uuid: String, emoji: String) { toggled += emoji }
        }
        capture(name, darkTheme = darkTheme, actions = actions, tap = "Yes, an hour ago") { privateChat(it) }
        compose.onAllNodesWithText("😮").assertCountEquals(1)
        compose.onNodeWithText("🙏").assertExists()
        compose.onNodeWithText("🤝").assertExists()
        compose.onNodeWithText("🎉").performClick()
        assertEquals(listOf("🎉"), toggled)
    }

    /** An encrypted message kept after an unverified request to delete it. */
    @Test
    fun chatRetractUnverified() =
        capture("chat_retract_unverified", darkTheme = false) { s ->
            privateChat(s).let { st ->
                st.copy(items = st.items.map { if (it is MessageItem && it.key == "m4") it.copy(retractUnverified = true) else it })
            }
        }

    /** A retracted message stays as a placeholder (ChatSnapshot.content, TYPE_RETRACTED). */
    @Test
    fun chatRetractedPlaceholder() =
        capture("chat_retracted_placeholder", darkTheme = false) { s ->
            privateChat(s).let { st ->
                st.copy(
                    items =
                        st.items.map {
                            if (it is MessageItem && it.key == "m4")
                                it.copy(kind = MessageKind.INFO, text = AnnotatedString("Message deleted"))
                            else it
                        }
                )
            }
        }

    /** A window too low for the whole menu: the actions scroll, the reactions stay in it. */
    @Test
    @Config(qualifiers = "w891dp-h250dp-land-xxhdpi")
    fun chatTapMenuInALowWindow() {
        capture("chat_menu_low", darkTheme = false, tap = "Hey! Did you push") { s -> privateChat(s).let { it.copy(items = it.items.takeLast(2)) } }
        val window = compose.onRoot().getBoundsInRoot()
        val reactions = compose.onNodeWithContentDescription("More reactions").getBoundsInRoot()
        assertTrue("reactions $reactions in $window", reactions.bottom <= window.bottom && reactions.top >= window.top)
        compose.onNodeWithText("Share").performScrollTo().assertIsDisplayed()
        assertReactionsUnderActions()
    }

    /** The window was made very low with the menu open: the reactions leave the actions a row to scroll in. */
    @Test
    @Config(qualifiers = "w891dp-h120dp-land-xxhdpi")
    fun chatTapMenuInAVeryLowWindow() {
        // a second row of reactions
        FrequentReactions.record(androidx.test.core.app.ApplicationProvider.getApplicationContext(), "🔥")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                val item = privateChat(Samples(currentTextPalette())).items.filterIsInstance<MessageItem>().last()
                MessageMenu(item, isGroup = false, FakeActions, voice) {}
            }
        }
        compose.mainClock.advanceTimeBy(1000)
        // a real swipe: performScrollTo repeats for ever when a list has no height
        for (target in listOf(hasText("Share"), hasContentDescription("More reactions"))) {
            val list = compose.onNode(hasScrollAction() and hasAnyDescendant(target))
            val room = list.getBoundsInRoot()
            assertTrue("$room", room.bottom - room.top >= 40.dp)
            for (step in 1..20) {
                if (runCatching { compose.onNode(target).assertIsDisplayed() }.isSuccess) break
                list.performTouchInput { swipeUp(durationMillis = 400) }
                compose.mainClock.advanceTimeBy(1000)
            }
            compose.onNode(target).assertIsDisplayed()
        }
        captureScreenRoboImage("build/outputs/roborazzi/chat_menu_very_low.png")
    }

    /** Near the top: the actions, then the reactions go under the message, the message does not move. */
    @Test
    fun chatTapMenuNearTop() {
        capture("chat_menu_top", darkTheme = false, tap = "Hey! Did you push") { s ->
            // newest first: without the last four messages the first one is on screen
            privateChat(s).let { it.copy(items = it.items.drop(4)) }
        }
        assertReactionsUnderActions()
    }

    /** A received message with a known time received: "Message info" closes the menu; no times in the menu itself. */
    @Test
    fun chatTapMenuReceived() {
        capture("chat_menu_received", darkTheme = false, tap = "flag works now") { s -> withInfo(privateChat(s), key = null) }
        compose.onNodeWithText("Message info").assertExists()
        compose.onNodeWithText("Received", substring = true).assertDoesNotExist()
    }

    /** An OMEMO message: "Message info" opens the sheet with the times, trust and fingerprint; "Show this key" opens the key list. */
    @Test
    fun chatMessageInfoSheet() {
        val opened = mutableListOf<String>()
        val actions = object : ChatActions by FakeActions {
            override fun openMessageKey(uuid: String) { opened += uuid }
        }
        capture("chat_menu_key", darkTheme = false, actions = actions, tap = "flag works now") { s -> withInfo(privateChat(s), FINGERPRINT) }
        compose.onNodeWithText(FINGERPRINT).assertDoesNotExist()
        compose.onNodeWithText("Message info").performClick()
        compose.onNodeWithText("Message info").assertIsDisplayed() // now the sheet's title
        compose.onNodeWithText("Sent").assertExists()
        compose.onNodeWithText("Received").assertExists()
        compose.onAllNodesWithText("2025", substring = true).assertCountEquals(2)
        compose.onNodeWithText("OMEMO · verified ✓").assertExists()
        compose.onNodeWithText(FINGERPRINT).assertExists()
        compose.onNodeWithText("Show this key in the key list").performClick()
        assertEquals(listOf("m5"), opened)
    }

    /** The sheet's content on a 360 dp phone: a line of four fingerprint groups does not wrap. */
    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun messageInfoSheet() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                val item = withInfo(privateChat(Samples(currentTextPalette())), FINGERPRINT).items.first { it.key == "m5" } as MessageItem
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { MessageInfoSheetContent(item, onOpenKey = {}) }
            }
        }
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(FINGERPRINT).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(2, layouts.single().lineCount)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_message_info_sheet.png")
    }

    /** An own message in a private group: the sheet lists who has read it. */
    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun groupMessageInfoSheet() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                val item = (groupChat(Samples(currentTextPalette())).items.first { it.key == "g4" } as MessageItem)
                    .copy(readBy = listOf("Aram", "Mom"), encryptionKey = KeyInfo(R.string.encryption_choice_unencrypted))
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { MessageInfoSheetContent(item, onOpenKey = {}) }
            }
        }
        compose.onNodeWithText("Read by").assertExists()
        compose.onNodeWithText("Mom").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_group_message_info_sheet.png")
    }

    // --- who reacted: a long press on a reaction chip ---

    private val reactorRows =
        listOf(
            ReactorRow("a", "Aleksandr Konstantinopolsky", "👍", mine = false, tappable = true, color = UIHelper.getColorForName("Aleksandr"), letter = "A"),
            ReactorRow("b", "Boris", "👍", mine = false, tappable = true, color = UIHelper.getColorForName("Boris"), letter = "B"),
            ReactorRow("self", "You", "👍", mine = true, tappable = false, color = UIHelper.getColorForName("You"), letter = "Y"),
            ReactorRow("c", "Vika", "❤️", mine = false, tappable = true, color = UIHelper.getColorForName("Vika"), letter = "V"),
        )

    /** The sheet's content on a phone: the All tab, one tab per emoji, a long name cut with an ellipsis, own row marked "You". */
    private fun reactorsContent(name: String, darkTheme: Boolean) {
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    ReactorsSheetContent("m5", reactorRows, listOf("👍", "❤️"), "👍", FakeActions, onDismiss = {})
                }
            }
        }
        compose.onNodeWithText("All 4").assertExists()
        compose.onNodeWithText("👍 3").assertExists()
        compose.onNodeWithText("❤️ 1").assertExists()
        // the initial tab: only the thumbs-up rows
        compose.onNodeWithText("Vika").assertDoesNotExist()
        compose.onNodeWithText("You").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun reactorsSheet() = reactorsContent("chat_reactors_sheet", darkTheme = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun reactorsSheetDark() = reactorsContent("chat_reactors_sheet_dark", darkTheme = true)

    /** The tab of an emoji nobody reacts with any more falls back to All; with one emoji left there are no tabs. */
    @Test
    fun reactorsTabFallsBackToAll() {
        var rows by mutableStateOf(reactorRows)
        compose.setContent {
            TatrakTheme(darkTheme = false) { ReactorsSheetContent("m5", rows, listOf("👍", "❤️"), "❤️", FakeActions, onDismiss = {}) }
        }
        compose.onNodeWithText("Vika").assertExists()
        compose.onNodeWithText("Boris").assertDoesNotExist()
        rows = reactorRows.filter { it.emoji == "👍" }
        compose.waitForIdle()
        compose.onNodeWithText("Vika").assertDoesNotExist()
        compose.onNodeWithText("Boris").assertExists()
        compose.onNodeWithText("You").assertExists()
        compose.onNodeWithText("All 3").assertDoesNotExist()
    }

    /** A tap on another member's row opens the menu; choosing an entry closes the sheet first. Own rows do nothing. */
    @Test
    fun reactorRowMenuClosesTheSheetFirst() {
        val calls = mutableListOf<String>()
        val actions = object : ChatActions by FakeActions {
            override fun reactorMenu(uuid: String, who: String) = listOf(MenuEntry("Private message") { calls += "menu $who" })
        }
        compose.setContent {
            TatrakTheme(darkTheme = false) { ReactorsSheetContent("m5", reactorRows, listOf("👍", "❤️"), "👍", actions, onDismiss = { calls += "dismiss" }) }
        }
        compose.onNodeWithText("You").performClick()
        compose.onNodeWithText("Private message").assertDoesNotExist()
        compose.onNodeWithText("Boris").performClick()
        compose.onNodeWithText("Private message").performClick()
        assertEquals(listOf("dismiss", "menu b"), calls)
    }

    /** The rows behind m5's chips 👍 2 (Boris and the user) and 🔥 1 (Vika), as the snapshot puts them in the item. */
    private val m5Reactors = listOf(reactorRows[1], reactorRows[2], reactorRows[3].copy(emoji = "🔥"))

    /** The reactions a chip toggled, as "uuid emoji". */
    private val toggled = mutableListOf<String>()

    private val reactionActions = object : ChatActions by FakeActions {
        override fun toggleReaction(uuid: String, emoji: String) { toggled += "$uuid $emoji" }
    }

    /** m5 has the chips 👍 2 and 🔥 1. */
    private fun longPressChip() = compose.onNodeWithText("🔥", substring = true).performTouchInput { longClick() }

    /** The sheet opens on the pressed chip's tab: the 🔥 tab is selected, the 👍 rows are not listed. */
    @Test
    fun longPressOnChipOpensWhoReacted() {
        capture("chat_reactors_open", darkTheme = false, actions = reactionActions, act = { longPressChip() }) { privateChat(it) }
        compose.onNodeWithText("All 3").assertExists()
        compose.onNodeWithText("🔥 1").assertIsSelected()
        compose.onNodeWithText("👍 2").assertIsNotSelected()
        compose.onNodeWithText("Vika").assertExists()
        compose.onNodeWithText("Boris").assertDoesNotExist()
        compose.onNodeWithText("You").assertDoesNotExist()
        // the message is not selected and its menu is not open
        assertSelected(null)
        compose.onNodeWithContentDescription("More reactions").assertDoesNotExist()
    }

    private fun withoutReactingRights(st: ChatState) =
        st.copy(items = st.items.map { if (it is MessageItem && it.key == "m5") it.copy(actions = it.actions.copy(canReact = false, canRemoveReaction = false)) else it })

    /** A chip that cannot toggle (reaction limit, no rights) keeps the bubble's tap, and its only action is the long press. */
    @Test
    fun chipWithoutReactingRightsPassesTheTapToTheBubble() {
        capture("chat_reactors_no_rights_tap", darkTheme = false, actions = reactionActions, act = { compose.onNodeWithText("🔥", substring = true).performTouchInput { click() } }) {
            withoutReactingRights(privateChat(it))
        }
        // the bubble's tap: the message menu
        compose.onNodeWithText("Copy").assertExists()
        compose.onNodeWithText("Vika").assertDoesNotExist()
        assertSelected(null)
    }

    @Test
    fun chipWithoutReactingRightsStillOpensWhoReactedAndOnlyOffersThat() {
        capture("chat_reactors_no_rights", darkTheme = false, actions = reactionActions, act = {
            // TalkBack's long press: the semantic action itself, not a touch
            compose.onNodeWithText("🔥", substring = true).assertHasNoClickAction().performSemanticsAction(SemanticsActions.OnLongClick)
        }) { withoutReactingRights(privateChat(it)) }
        compose.onNodeWithText("Vika").assertExists()
        // not selected, no menu
        assertSelected(null)
        compose.onNodeWithText("Copy").assertDoesNotExist()
    }

    /** The sheet closes when its message loses its reactions (retracted, deleted, expired) or leaves the list. */
    @Test
    fun whoReactedSheetClosesWithItsMessage() {
        var mode by mutableStateOf(0)
        capture("chat_reactors_closing", darkTheme = false, actions = reactionActions, act = { longPressChip() }) { s ->
            privateChat(s).let { st ->
                when (mode) {
                    1 -> st.copy(items = st.items.map { if (it is MessageItem && it.key == "m5") it.copy(reactions = emptyList()) else it })
                    2 -> st.copy(items = st.items.filterNot { it.key == "m5" })
                    else -> st
                }
            }
        }
        compose.onNodeWithText("Vika").assertExists()
        mode = 1
        compose.waitForIdle()
        compose.onNodeWithText("Vika").assertDoesNotExist()
        // a later reaction does not bring it back
        mode = 0
        compose.waitForIdle()
        compose.onNodeWithText("Vika").assertDoesNotExist()
        longPressChip()
        compose.onNodeWithText("Vika").assertExists()
        mode = 2
        compose.waitForIdle()
        compose.onNodeWithText("Vika").assertDoesNotExist()
    }

    private fun isSelected(text: String) =
        compose.onNodeWithText(text, substring = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected) == true

    /** While messages are selected a hold or a tap on a chip toggles its row like on the bubble, and no sheet opens. */
    @Test
    fun pressOnChipWhileSelectingTogglesTheRow() {
        capture(
            "chat_reactors_selecting",
            darkTheme = false,
            actions = reactionActions,
            act = {
                compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
                assertSelected(1)
                assertTrue(isSelected("Yes, an hour ago"))
                assertFalse(isSelected("flag works now"))
                longPressChip()
            },
        ) { privateChat(it) }
        compose.onNodeWithText("Vika").assertDoesNotExist()
        compose.onNodeWithText("All 3").assertDoesNotExist()
        assertSelected(2)
        assertTrue(isSelected("Yes, an hour ago"))
        assertTrue(isSelected("flag works now"))
        // a short tap on the chip unselects the row; the reaction is not toggled either
        compose.onNodeWithText("🔥", substring = true).performTouchInput { click() }
        assertSelected(1)
        assertTrue(isSelected("Yes, an hour ago"))
        assertFalse(isSelected("flag works now"))
        assertEquals(emptyList<String>(), toggled)
        // out of selection mode the chip toggles again
        compose.onNodeWithContentDescription("Cancel selection").performClick()
        assertSelected(null)
        compose.onNodeWithText("🔥", substring = true).performTouchInput { click() }
        assertEquals(listOf("m5 🔥"), toggled)
    }

    /** TalkBack's double tap (or Enter) on a chip while selecting toggles the row like on the bubble; it sends no reaction. */
    @Test
    fun semanticClickOnChipWhileSelectingSelects() {
        capture("chat_reactors_selecting_talkback", darkTheme = false, actions = reactionActions, act = {
            compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
            // the chip has no node of its own: it is part of the bubble's, whose click selects
            compose.onNodeWithText("🔥", substring = true).assert(hasText("flag works now", substring = true))
                .performSemanticsAction(SemanticsActions.OnClick)
        }) { privateChat(it) }
        assertSelected(2)
        assertTrue(isSelected("flag works now"))
        assertEquals(emptyList<String>(), toggled)
    }

    /** A hold on a chip that stops a fling (the list takes the down in the Initial pass) opens no sheet and selects nothing. */
    @Test
    fun holdOnChipThatStopsAFlingOpensNothing() {
        val calls = mutableListOf<String>()
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                val m5 = withoutReactingRights(privateChat(Samples(currentTextPalette()))).items.first { it.key == "m5" } as MessageItem
                Box(Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(pass = PointerEventPass.Initial).consume() } }) {
                    MessageRow(
                        m5, false, FakeActions, voice,
                        onMenu = { _, _ -> calls += "menu" },
                        onSelect = { calls += "select" },
                        onSwipeReply = {},
                        onReactors = { _, emoji -> calls += "sheet $emoji" },
                    )
                }
            }
        }
        compose.onNodeWithText("🔥", substring = true).performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), calls)
    }

    /**
     * Two fingers: one on a chip, one elsewhere on the bubble. Neither the chip's long press (who reacted) nor the bubble's
     * (select) runs, in either order, also when the chip's finger lifts first and the other one stays past the timeout.
     */
    @Test
    fun secondFingerCancelsTheChipAndKeepsTheBubbleAside() {
        capture("chat_reactors_two_fingers", darkTheme = false, actions = reactionActions) { withoutReactingRights(privateChat(it)) }
        val chip = compose.onNodeWithText("🔥", substring = true)
        val chipBounds = chip.fetchSemanticsNode().boundsInRoot
        val text = compose.onNodeWithText("flag works now", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        // the end of the text, clear of the link
        val other = text.bottomRight - Offset(4f, 4f) - chipBounds.topLeft
        fun hold() = repeat(10) { chip.performTouchInput { advanceEventTime(100); move() } }
        // the bubble's finger first (on plain text, then on the quoted link: childLongPress), then a short touch on the chip:
        // the bubble's long press stands aside to the last finger
        for (first in listOf(other, text.center - chipBounds.topLeft)) {
            chip.performTouchInput { down(0, first); down(1, center); up(1) }
            hold()
            chip.performTouchInput { up(0) }
            compose.waitForIdle()
            assertSelected(null)
            compose.onNodeWithText("Vika").assertDoesNotExist()
        }
        // the chip's finger first and lifted first
        chip.performTouchInput { down(0, center); down(1, other); up(0) }
        hold()
        chip.performTouchInput { up(1) }
        compose.waitForIdle()
        assertSelected(null)
        compose.onNodeWithText("Vika").assertDoesNotExist()
        // both stay down past the timeout
        chip.performTouchInput { down(0, center); down(1, other) }
        hold()
        chip.performTouchInput { up(0); up(1) }
        compose.waitForIdle()
        assertSelected(null)
        compose.onNodeWithText("Vika").assertDoesNotExist()
        // the bubble's finger first, then the chip's, both still past the timeout (no moves in between)
        chip.performTouchInput { down(0, other); down(1, center) }
        compose.mainClock.advanceTimeBy(2_000)
        chip.performTouchInput { up(1); up(0) }
        compose.waitForIdle()
        assertSelected(null)
        compose.onNodeWithText("Vika").assertDoesNotExist()
    }

    /** An open sheet follows a rename under the same id and a swap that keeps the chips equal. */
    @Test
    fun openSheetFollowsRenameAndSwap() {
        var step by mutableStateOf(0)
        capture("chat_reactors_renamed", darkTheme = false, actions = reactionActions, act = { longPressChip() }) { s ->
            privateChat(s).let { st ->
                val fire =
                    when (step) {
                        1 -> m5Reactors[2].copy(name = "Viktoria")
                        2 -> m5Reactors[0].copy(emoji = "🔥")
                        else -> m5Reactors[2]
                    }
                st.copy(items = st.items.map { if (it is MessageItem && it.key == "m5") it.copy(reactors = m5Reactors.take(2) + fire) else it })
            }
        }
        compose.onNodeWithText("Vika").assertExists()
        step = 1
        compose.waitForIdle()
        compose.onNodeWithText("Viktoria").assertExists()
        compose.onNodeWithText("Vika").assertDoesNotExist()
        step = 2
        compose.waitForIdle()
        compose.onNodeWithText("Viktoria").assertDoesNotExist()
        compose.onNodeWithText("Boris").assertExists()
    }

    /** The sheet is part of the saved screen state: a rotation keeps it open. */
    @Test
    fun whoReactedSheetSurvivesRecreation() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            TatrakTheme(darkTheme = false) {
                ChatScreen(
                    state = privateChat(Samples(currentTextPalette())),
                    input = TextFieldValue(),
                    onInputChange = {},
                    reply = null,
                    actions = reactionActions,
                    voice = voice,
                    recording = MutableStateFlow(VoiceRecording()),
                )
            }
        }
        longPressChip()
        compose.onNodeWithText("Vika").assertExists()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Vika").assertExists()
    }

    /** m5 with sent and received times in a past year (the year shows, so the text does not depend on today) and an OMEMO key. */
    private fun withInfo(st: ChatState, key: String?) =
        st.copy(
            items =
                st.items.map {
                    if (it is MessageItem && it.key == "m5")
                        it.copy(
                            sentAt = at("2025-11-14T21:03:10"),
                            receivedAt = at("2025-11-14T21:03:15"),
                            encryptionKey = key?.let { k -> KeyInfo(R.string.encryption_choice_omemo, R.string.tatrak_chat_key_verified, k) },
                        )
                    else it
                }
        )

    private fun at(time: String) =
        java.time.LocalDateTime.parse(time).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** A long press on a link selects the message; the link's own tap must not eat it. */
    @Test
    fun longPressOnLinkSelects() {
        val opened = onLink("chat_menu_link") { performTouchInput { longClick() } }
        compose.onNodeWithContentDescription("Cancel selection").assertExists()
        // the release after the long press must not open the link as well
        assertEquals(emptyList<String>(), opened)
    }

    /** In a selected message a link is plain text for the text selection: holding it neither opens it nor unselects. API 27: see [longPressOnSelectedTextKeepsTheSelection]. */
    @Test @Config(sdk = [27])
    fun longPressOnLinkOfSelectedMessageKeepsIt() {
        val opened = onLink("chat_selection_link") { performTouchInput { longClick() } }
        compose.onNodeWithText(LINK, useUnmergedTree = true).performTouchInput { longClick() }
        assertSelected(1)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun tapOnLinkOpensIt() = assertEquals(listOf(LINK), onLink("chat_link_tap") { performClick() })

    /** Runs [gesture] on a message that is only a link; returns the links opened. */
    private fun onLink(name: String, gesture: SemanticsNodeInteraction.() -> Unit): List<String> {
        val opened = mutableListOf<String>()
        val actions = object : ChatActions by FakeActions {
            override fun openLink(url: String) { opened += url }
        }
        capture(name, darkTheme = false, actions = actions, act = {
            compose.onNodeWithText(LINK, useUnmergedTree = true).gesture()
        }) { s ->
            privateChat(s).let { st ->
                st.copy(items = st.items.map { if (it is MessageItem && it.key == "m2") s.text("m2", false, GroupPosition.LAST, LINK, "21:41") else it })
            }
        }
        return opened
    }

    // --- selecting messages (Telegram: long press selects, a drag selects more, a tap toggles) ---

    /** Records what the selection bar and a tap on media ask for. */
    private class SelectionActions : ChatActions by FakeActions {
        val calls = mutableListOf<String>()
        var onDeleted: (() -> Unit)? = null
        override fun openMedia(uuid: String) { calls += "media $uuid" }
        override fun copyMessages(uuids: List<String>) { calls += "copy $uuids" }
        override fun forwardMessages(uuids: List<String>) { calls += "forward $uuids" }
        override fun deleteMessages(uuids: List<String>, onDeleted: () -> Unit) {
            calls += "delete $uuids"
            this.onDeleted = onDeleted
        }
    }

    private fun center(text: String): Offset = compose.onNodeWithText(text, substring = true).fetchSemanticsNode().boundsInRoot.center

    /** Beside [text]'s bubble, on the empty side of its row. */
    private fun besideBubble(text: String): Offset {
        val width = compose.onRoot().fetchSemanticsNode().boundsInRoot.width
        val c = center(text)
        return Offset(if (c.x > width / 2) width * 0.05f else width * 0.95f, c.y)
    }

    /** Long press on [from], then the same finger over [over] in a few steps. */
    private fun longPressDrag(from: String, vararg over: String) = longPressDrag(center(from), *over)

    private fun longPressDrag(start: Offset, vararg over: String) {
        val points = over.map(::center)
        compose.onRoot().performTouchInput {
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            var at = start
            for (point in points) {
                val step = (point - at) / 4f
                repeat(4) { moveBy(step) }
                at = point
            }
            up()
        }
        compose.waitForIdle()
    }

    private fun selectionChat(s: Samples) =
        privateChat(s).let { st -> st.copy(items = st.items.map { if (it is MessageItem) it.copy(actions = it.actions.copy(canDelete = true)) else it }) }

    private fun assertSelected(count: Int?) {
        if (count == null) {
            compose.onNodeWithContentDescription("Cancel selection").assertDoesNotExist()
        } else {
            // the count beside the cross (message texts and reactions have digits too)
            val bar = compose.onNodeWithContentDescription("Cancel selection").fetchSemanticsNode().boundsInRoot
            assertTrue(compose.onAllNodesWithText(count.toString()).fetchSemanticsNodes().any { it.boundsInRoot.center.y in bar.top..bar.bottom })
        }
    }

    @Test
    fun longPressSelects() {
        capture("chat_selection_one", darkTheme = false, act = { compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() } }) { privateChat(it) }
        assertSelected(1)
        compose.onNodeWithContentDescription("More reactions").assertDoesNotExist()
    }

    /** The text selection toolbar's items, as the system would be handed them. */
    private class SelectionMenu : TextContextMenuProvider {
        var data: (() -> TextContextMenuData)? = null
        val items get() = data?.invoke()?.components.orEmpty().filterIsInstance<TextContextMenuItem>()
        fun tap(label: String) = items.single { it.label == label }.onClick(object : TextContextMenuSession { override fun close() = Unit })
        override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
            data = dataProvider::data
            try { kotlinx.coroutines.awaitCancellation() } finally { data = null }
        }
    }

    /** Selects the message, then a word of its text; [check] runs with the toolbar shown. */
    private fun selectAWord(canReply: Boolean, check: (SelectionMenu, List<Pair<String, String>>) -> Unit) {
        val quoted = mutableListOf<Pair<String, String>>()
        val actions = object : ChatActions by FakeActions {
            override fun quote(uuid: String, text: String) { quoted += uuid to text }
        }
        val menu = SelectionMenu()
        capture("chat_quote_part", darkTheme = false, actions = actions, selectionMenu = menu, act = {
            compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
        }) { s -> privateChat(s).let { st -> st.copy(items = st.items.map { if (it is MessageItem) it.copy(actions = it.actions.copy(canReply = canReply)) else it }) } }
        assertSelected(1)
        compose.onNodeWithText("Yes, an hour ago", substring = true, useUnmergedTree = true).performTouchInput { longClick(Offset(5f, 15f)) }
        compose.waitForIdle()
        check(menu, quoted)
    }

    /** API 27: see [longPressOnSelectedTextKeepsTheSelection]. */
    @Test @Config(sdk = [27])
    fun quoteTakesTheSelectedWordAndOpensTheField() = selectAWord(canReply = true) { menu, quoted ->
        compose.runOnIdle { menu.tap("Quote") }
        compose.waitForIdle()
        assertEquals(listOf("m3" to "Yes"), quoted.map { it.first to it.second.trimEnd(',') })
        assertSelected(null)
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test @Config(sdk = [27])
    fun noQuoteWhereOneCannotReply() = selectAWord(canReply = false) { menu, _ ->
        assertTrue(menu.items.isNotEmpty())
        assertEquals(emptyList<String>(), menu.items.map { it.label }.filter { it == "Quote" })
    }

    /** m3 to m5 passes the "Today" chip and the unread divider, which are not selectable; the bar hands them over oldest first. */
    @Test
    fun longPressDragSelectsAndCopies() {
        val actions = SelectionActions()
        capture("chat_selection", darkTheme = false, actions = actions, act = { longPressDrag("Yes, an hour ago", "flag works now") }) { selectionChat(it) }
        assertSelected(3)
        compose.onNodeWithContentDescription("Copy").performClick()
        assertEquals(listOf("copy [m3, m4, m5]"), actions.calls)
        assertSelected(null)
    }

    /**
     * A drag that starts on a selected message's row unselects (the mode set by the first row, as in Telegram); it starts
     * beside the bubble, since a long press on a selected message's text selects text.
     */
    @Test
    fun dragFromSelectedUnselects() {
        capture("chat_selection_unselect", darkTheme = false, act = {
            longPressDrag("flag works now", "Fixd the typo", "Sure, 10 works")
            longPressDrag(besideBubble("Fixd the typo"), "Sure, 10 works")
        }) { selectionChat(it) }
        assertSelected(1)
    }

    /**
     * Telegram: a long press on a selected message's text starts text selection; the message stays selected. API 27: from
     * 28 the selection shows the platform Magnifier, whose dismiss crashes under Robolectric (no Surface).
     */
    @Test @Config(sdk = [27])
    fun longPressOnSelectedTextKeepsTheSelection() {
        capture("chat_selection_text", darkTheme = false, act = {
            compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
            compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
        }) { selectionChat(it) }
        assertSelected(1)
    }

    @Test
    fun tapTogglesAndLastUnselectLeaves() {
        val actions = SelectionActions()
        capture("chat_selection_tap", darkTheme = false, actions = actions, act = { compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() } }) {
            selectionChat(it)
        }
        compose.onNodeWithText("Fixd the typo").performTouchInput { click() }
        assertSelected(2)
        compose.onNodeWithText("Fixd the typo").performTouchInput { click() }
        assertSelected(1)
        compose.onNodeWithContentDescription("More reactions").assertDoesNotExist()
        compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { click() }
        assertSelected(null)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test
    fun backAndCrossLeaveSelection() {
        capture("chat_selection_back", darkTheme = false, act = { compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() } }) { selectionChat(it) }
        compose.runOnIdle { backDispatcher!!.onBackPressed() }
        assertSelected(null)
        compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Cancel selection").performClick()
        assertSelected(null)
    }

    @Test
    fun forwardAndDeleteTheSelection() {
        val actions = SelectionActions()
        capture("chat_selection_actions", darkTheme = false, actions = actions, act = { longPressDrag("Yes, an hour ago", "flag works now") }) { selectionChat(it) }
        compose.onNodeWithContentDescription("Forward").performClick()
        longPressDrag("Fixd the typo", "Sure, 10 works")
        compose.onNodeWithContentDescription("Delete").performClick()
        // the selection stays until the dialog's delete runs
        assertSelected(2)
        compose.runOnIdle { actions.onDeleted!!() }
        assertSelected(null)
        assertEquals(listOf("forward [m3, m4, m5]", "delete [m6, m7]"), actions.calls)
    }

    /** Media keep their own tap; while selecting, the same tap toggles instead. */
    @Test
    fun tapOnPhotoOpensItOrToggles() {
        val actions = SelectionActions()
        capture("chat_selection_media", darkTheme = false, actions = actions, act = { compose.onNodeWithText("11:00").performTouchInput { click() } }) { photoChat(it) }
        assertEquals(listOf("media i1"), actions.calls)
        compose.onNodeWithContentDescription("More reactions").assertDoesNotExist()
        compose.onNodeWithText("11:00").performTouchInput { longClick() }
        compose.onNodeWithText("11:02").performTouchInput { click() }
        assertSelected(2)
        assertEquals(listOf("media i1"), actions.calls)
    }

    /** Holding the drag at the list's top edge scrolls up and selects on the way, up to the oldest message. */
    @Test
    fun dragAtTheTopEdgeScrollsAndSelects() {
        val actions = SelectionActions()
        capture("chat_selection_autoscroll", darkTheme = false, actions = actions, act = {
            val start = center("Reply number 24")
            val listTop = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot.top
            compose.onRoot().performTouchInput {
                down(start)
                advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
                val step = (Offset(start.x, listTop + 10f) - start) / 8f
                repeat(8) { moveBy(step) }
                advanceEventTime(3_000)
                moveBy(Offset(1f, 0f))
                up()
            }
        }) { longGroupChat(it) }
        compose.onNodeWithContentDescription("Copy").performClick()
        val copied = actions.calls.single()
        assertTrue(copied, copied.startsWith("copy [") && "x1" in copied && copied.endsWith("n24]"))
    }

    /** The selection survives an activity recreation (rotation). */
    @Test
    fun selectionSurvivesRecreation() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            TatrakTheme(darkTheme = false) {
                ChatScreen(
                    state = privateChat(Samples(currentTextPalette())),
                    input = TextFieldValue(),
                    onInputChange = {},
                    reply = null,
                    actions = FakeActions,
                    voice = voice,
                    recording = MutableStateFlow(VoiceRecording()),
                )
            }
        }
        compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
        restoration.emulateSavedInstanceStateRestore()
        assertSelected(1)
    }

    /** A selected message that leaves the list leaves the selection: the menu works again and it does not come back selected. */
    @Test
    fun vanishedMessageLeavesTheSelection() {
        var gone by mutableStateOf(false)
        capture("chat_selection_vanished", darkTheme = false, act = { compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() } }) { s ->
            selectionChat(s).let { st -> if (gone) st.copy(items = st.items.filterNot { it.key == "m3" }) else st }
        }
        assertSelected(1)
        gone = true
        compose.waitForIdle()
        assertSelected(null)
        compose.onNodeWithText("Fixd the typo").performTouchInput { click() }
        compose.onNodeWithContentDescription("More reactions").assertExists()
        compose.runOnIdle { backDispatcher!!.onBackPressed() }
        gone = false
        compose.waitForIdle()
        assertSelected(null)
    }

    /** The empty part of the row beside a bubble opens the menu (the bubble keeps its own tap). */
    @Test
    fun tapBesideBubbleOpensMenu() {
        val actions = SelectionActions()
        capture("chat_menu_beside", darkTheme = false, actions = actions, act = {
            val bubble = compose.onNodeWithText("11:00").fetchSemanticsNode().boundsInRoot
            compose.onRoot().performTouchInput { click(Offset(width - 20f, bubble.center.y)) }
        }) { photoChat(it) }
        compose.onNodeWithContentDescription("More reactions").assertExists()
        assertEquals(emptyList<String>(), actions.calls)
    }

    // Telegram: a flat leftward swipe replies; rightward or about 22° off horizontal it does not (the list scrolls)
    @Test fun telegramSwipeLeftReplies() = assertEquals(listOf("m7"), swipe(SwipeMethod.TELEGRAM, dx = -10f, dy = 0f))

    @Test fun telegramSwipeRightDoesNotReply() = assertEquals(emptyList<String>(), swipe(SwipeMethod.TELEGRAM, dx = 10f, dy = 0f))

    // a system cancel (e.g. the window loses the touch) past the trigger must not send the reply
    @Test fun telegramCancelDoesNotReply() = assertEquals(emptyList<String>(), swipe(SwipeMethod.TELEGRAM, dx = -10f, dy = 0f, cancel = true))

    @Test fun telegramDiagonalDoesNotReply() = assertEquals(emptyList<String>(), swipe(SwipeMethod.TELEGRAM, dx = -10f, dy = 4f))

    // Signal: rightward replies, also about 22° off horizontal (ItemTouchHelper takes up to 45°); leftward does not
    @Test fun signalSwipeRightReplies() = assertEquals(listOf("m7"), swipe(SwipeMethod.SIGNAL, dx = 10f, dy = 0f))

    @Test fun signalDiagonalReplies() = assertEquals(listOf("m7"), swipe(SwipeMethod.SIGNAL, dx = 10f, dy = 4f))

    @Test fun signalSwipeLeftDoesNotReply() = assertEquals(emptyList<String>(), swipe(SwipeMethod.SIGNAL, dx = -10f, dy = 0f))

    /** Past its limit the bubble stands still, and a finger coming back moves it only from there on. */
    @Test fun aBubbleStaysAtItsLimitUntilTheFingerIsBack() {
        var replies = 0
        swipeRow(selecting = { false }, onReply = { replies++ })
        val text = compose.onNodeWithText("Sure, 10 works")
        fun left() = text.fetchSemanticsNode().positionInRoot.x / compose.density.density
        val home = left()
        text.performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(10.dp.toPx(), 0f)) } // 200 dp, the limit is 96
        }
        compose.waitForIdle()
        assertEquals("held at its limit", home + 96f, left(), 0.5f)
        text.performTouchInput { repeat(8) { moveBy(Offset(-10.dp.toPx(), 0f)) } } // 120 dp are left
        compose.waitForIdle()
        assertEquals("the finger is not back yet", home + 96f, left(), 0.5f)
        text.performTouchInput { repeat(4) { moveBy(Offset(-10.dp.toPx(), 0f)) } }
        compose.waitForIdle()
        assertEquals("under the finger again", home + 80f, left(), 0.5f)
        text.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(1, replies)
    }

    @Test fun aBubbleGoesBackWhenSelectionStartsDuringItsSwipe() {
        var selecting by mutableStateOf(false)
        var replies = 0
        swipeRow(selecting = { selecting }, onReply = { replies++ })
        val text = compose.onNodeWithText("Sure, 10 works")
        val home = text.fetchSemanticsNode().positionInRoot.x
        text.performTouchInput {
            down(center)
            repeat(8) { moveBy(Offset(10.dp.toPx(), 0f)) }
        }
        compose.waitForIdle()
        assertTrue("the bubble did not follow", text.fetchSemanticsNode().positionInRoot.x > home)
        selecting = true
        compose.waitForIdle()
        assertEquals("still aside while selecting", home, text.fetchSemanticsNode().positionInRoot.x, 0.5f)
        text.performTouchInput { up() }
        selecting = false
        compose.waitForIdle()
        assertEquals(home, text.fetchSemanticsNode().positionInRoot.x, 0.5f)
        assertEquals(0, replies)
    }

    @Test fun telegramSwipeFollowsTheFingerInRtl() = swipeInRtl(SwipeMethod.TELEGRAM)

    @Test fun signalSwipeFollowsTheFingerInRtl() = swipeInRtl(SwipeMethod.SIGNAL)

    /** [SwipeMethod] names the finger's directions: the bubble goes with it and the icon shows at the edge it leaves. */
    private fun swipeInRtl(method: SwipeMethod) {
        swipeRow(selecting = { false }, onReply = {}, method, LayoutDirection.Rtl)
        val text = compose.onNodeWithText("Sure, 10 works")
        val home = text.fetchSemanticsNode().positionInRoot.x
        text.performTouchInput {
            down(center)
            repeat(8) { moveBy(Offset(10.dp.toPx() * method.direction, 0f)) }
        }
        compose.waitForIdle()
        val moved = (text.fetchSemanticsNode().positionInRoot.x - home) * method.direction
        val after = compose.onRoot().captureToImage().toPixelMap()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/swipe_rtl_${method.name.lowercase()}.png")
        // the icon's dark circle, above its arrow: the middle lies 12 dp of padding and half of 32 dp from the edge
        val dp = compose.density.density
        val inset = (28 * dp).toInt()
        val x = if (method.direction > 0) inset else after.width - inset
        val icon = after[x, (after.height / 2 - 11 * dp).toInt()].luminance() < 0.5f
        assertEquals("(with the finger, icon at the edge left); moved $moved px", true to true, (moved > 0f) to icon)
    }

    private fun swipeRow(
        selecting: () -> Boolean,
        onReply: () -> Unit,
        method: SwipeMethod = SwipeMethod.SIGNAL,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalSwipeMethod provides method, LocalLayoutDirection provides direction) {
                TatrakTheme(darkTheme = false) {
                    val m7 = privateChat(Samples(currentTextPalette())).items.first { it.key == "m7" } as MessageItem
                    MessageRow(m7, false, FakeActions, voice, onMenu = { _, _ -> }, onSelect = {}, onSwipeReply = { onReply() }, selecting = selecting())
                }
            }
        }
        compose.waitForIdle()
    }

    /** Drags message m7 in ten steps of ([dx], [dy]) dp; returns the messages replied to. */
    private fun swipe(method: SwipeMethod, dx: Float, dy: Float, cancel: Boolean = false): List<String> {
        val replied = mutableListOf<String>()
        val actions = object : ChatActions by FakeActions {
            override fun reply(uuid: String) { replied += uuid }
        }
        capture("chat_swipe", darkTheme = false, actions = actions, swipe = method, act = {
            compose.onNodeWithText("Sure, 10 works").performTouchInput {
                down(center)
                repeat(10) { moveBy(Offset(dx.dp.toPx(), dy.dp.toPx())) }
                if (cancel) cancel() else up()
            }
        }) { privateChat(it) }
        return replied
    }

    @Test
    fun menuPlacement() {
        // screen 0..1000, reactions 60, actions 300 (gaps included)
        fun at(top: Int, height: Int = 100) = MenuPlacement.of(top, height, strip = 60, menu = 300, top = 0, bottom = 1000)
        assertEquals(MenuPlacement.BELOW, at(400))
        assertEquals(MenuPlacement.BELOW, at(20))
        assertEquals(MenuPlacement.SWAPPED, at(600))
        assertEquals(MenuPlacement.ABOVE, at(850))
        assertEquals(MenuPlacement.SWAPPED, at(320, height = 600))
        assertEquals(null, at(100, height = 850))
        // only "reactions above, actions below" would fit: the message moves instead
        assertEquals(null, at(250, height = 400))
    }

    @Test
    fun chatEmpty() =
        capture("chat_empty", darkTheme = false) {
            ChatState(
                loaded = true,
                conversationUuid = "c1",
                header = ChatHeader("Lilit", "last seen recently", avatar = letterAvatar("Lilit", 0xFF6EC9CB.toInt())),
                composer = ComposerInfo(hint = "Send encrypted message"),
            )
        }

    @Test
    fun chatPgpAndBanner() =
        capture("chat_pgp_banner", darkTheme = false) {
            privateChat(it).copy(
                banner = ChatBanner.PGP_PENDING,
                composer = ComposerInfo(requiresClassic = true, hint = ""),
            )
        }

    /** A group the account could not join: the classic reason and its action. */
    @Test
    fun chatGroupKickedBanner() {
        val clicked = ArrayList<ChatBanner>()
        val actions = object : ChatActions by FakeActions {
            override fun bannerAction(banner: ChatBanner) { clicked += banner }
        }
        capture("chat_banner_group_kicked", darkTheme = false, actions = actions) { groupChat(it).copy(banner = ChatBanner.KICKED) }
        compose.onNodeWithText("Join").performClick()
        assertEquals(listOf(ChatBanner.KICKED), clicked)
    }

    @Test
    fun chatGroupNonAnonymousBanner() {
        capture("chat_banner_group_non_anonymous", darkTheme = false) { groupChat(it).copy(banner = ChatBanner.NON_ANONYMOUS) }
        compose.onNodeWithText("This is an open, non-anonymous room. Participants will see your XMPP address.").assertIsDisplayed()
        compose.onNodeWithText("Join").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+hy")
    fun chatGroupNonAnonymousBannerInArmenian() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        capture("chat_banner_group_non_anonymous_hy", darkTheme = false) { groupChat(it).copy(banner = ChatBanner.NON_ANONYMOUS) }
        val warning = context.getString(R.string.tatrak_chat_non_anonymous_room_warning)
        assertTrue(warning.any { it in '\u0530'..'\u058F' })
        compose.onNodeWithText(warning).assertIsDisplayed()
    }

    /** Block opens the classic block menu. */
    @Test
    fun chatStrangerBanner() {
        var blocked: Boolean? = null
        val actions = object : ChatActions by FakeActions {
            override fun block(domain: Boolean) { blocked = domain }
        }
        capture("chat_banner_stranger_menu", darkTheme = false, actions = actions, act = {
            compose.onNodeWithText("Block").performClick()
        }) { privateChat(it).copy(banner = ChatBanner.STRANGER, blockMenu = BlockMenu(blockContact = true, reject = false)) }
        compose.onNodeWithText("Reject request").assertDoesNotExist()
        compose.onNodeWithText("Block stranger").performClick()
        assertEquals(false, blocked)
    }

    /** Add back: a tap adds back, a long press opens the classic menu with Reject first. */
    @Test
    fun chatAddBackBlockMenu() {
        var added = false
        var rejected = false
        val actions = object : ChatActions by FakeActions {
            override fun bannerAction(banner: ChatBanner) { added = banner == ChatBanner.ADD_BACK }
            override fun rejectSubscription() { rejected = true }
        }
        capture("chat_banner_add_back_menu", darkTheme = false, actions = actions, act = {
            compose.onNodeWithText("Add back").performTouchInput { longClick() }
        }) { privateChat(it).copy(banner = ChatBanner.ADD_BACK, blockMenu = BlockMenu(blockContact = true, reject = true)) }
        assertFalse(added)
        compose.onNodeWithText("Block entire domain").assertExists()
        compose.onNodeWithText("Reject request").performClick()
        assertTrue(rejected)
        compose.onNodeWithText("Add back").performClick()
        assertTrue(added)
    }

    /** The server archive row above the oldest message and the contact's DND row below the newest. */
    @Test
    fun chatLoadMoreAndDnd() {
        var loads = 0
        val actions = object : ChatActions by FakeActions {
            override fun loadHistory() { loads++ }
        }
        capture("chat_load_more_dnd", darkTheme = false, actions = actions) {
            ChatState(
                loaded = true,
                conversationUuid = "c1",
                header = ChatHeader("Ani", "last seen recently", avatar = letterAvatar("Ani", 0xFFE17076.toInt())),
                items =
                    listOf(
                        ServiceItem("contact-status", "Today", AnnotatedString("Ani has paused their notifications"), R.drawable.ic_notifications_paused_24dp),
                        it.text("m1", false, GroupPosition.SINGLE, "Talk tomorrow", "09:12"),
                        it.date("Today"),
                        LoadMoreItem("Today"),
                    ),
                composer = ComposerInfo(hint = "Send message"),
            )
        }
        compose.onNodeWithText("Load more messages").performClick()
        assertEquals(1, loads)
    }

    /** Several members typing, and a read row with the readers' avatar under the own message. */
    @Test
    fun chatGroupTyping() =
        capture("chat_group_typing", darkTheme = false) {
            val chat = groupChat(it)
            val read = ServiceItem("read-g4", "Today", AnnotatedString("Aram, Mom have read up to this point"), avatar = letterAvatar("Aram", 0xFF2E8B57.toInt()))
            val items = chat.items.toMutableList().apply { add(indexOfFirst { item -> item.key == "g4" }, read) }
            chat.copy(
                header = ChatHeader("Family", "Aram, Mom are typing…", subtitleActive = true, avatar = letterAvatar("Family", 0xFFA695E7.toInt()), isGroup = true),
                items = items,
            )
        }

    // --- read marks in groups: avatar rows, the menu line ---

    private val readers =
        listOf("Mom" to 0xFFC2185B.toInt(), "Aram" to 0xFF2E8B57.toInt(), "Narek" to 0xFF1565C0.toInt(), "Ani" to 0xFFE17076.toInt(), "Vika" to 0xFFA695E7.toInt())

    private fun readersRow(key: String, count: Int, description: String) =
        ReadersItem("read-$key", "Today", readers.take(count).map { (name, color) -> Reader(name, letterAvatar(name, color)) }, description)

    /** Avatar rows under messages: one reader, three, five (three avatars and "+2"); the read check stays. */
    private fun groupReadAvatars(s: Samples): ChatState {
        val chat = groupChat(s)
        val rows =
            mapOf(
                "g2" to readersRow("g2", 1, "Mom has read up to this point"),
                "g3" to readersRow("g3", 3, "Mom, Aram, Narek have read up to this point"),
                "g4" to readersRow("g4", 5, "Everyone has read up to this point"),
            )
        return chat.copy(items = chat.items.flatMap { item -> listOfNotNull(rows[item.key], item) })
    }

    @Test
    fun chatGroupReadAvatars() {
        capture("chat_group_read_avatars", darkTheme = false) { groupReadAvatars(it) }
        // one element per row: its sentence, and a click; "+2" is not a node of its own
        compose.onNodeWithContentDescription("Everyone has read up to this point").assertHasClickAction()
        compose.onAllNodesWithText("+2").assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatGroupReadAvatarsDark() = capture("chat_group_read_avatars_dark", darkTheme = true) { groupReadAvatars(it) }

    /** A tap on an avatar row opens the sheet of that row's readers. */
    @Test
    fun readAvatarRowOpensTheReaders() {
        capture("chat_group_read_avatars_tap", darkTheme = false, act = {
            compose.onNodeWithContentDescription("Mom, Aram, Narek have read up to this point").performClick()
        }) { groupReadAvatars(it) }
        compose.onNodeWithText("Read by").assertExists()
        // Narek: the sender of two messages, and the row's third reader in the sheet
        compose.onAllNodesWithText("Narek").assertCountEquals(3)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun readersSheet() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ReadersSheetContent(readersRow("g4", 5, "").readers) }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_group_readers_sheet.png")
    }

    /** "Only in the message menu": the menu's first line names how many have read it and shows three of them. */
    private fun groupReadMenu(s: Samples): ChatState {
        val chat = groupChat(s)
        val names = readers.take(4)
        return chat.copy(
            items =
                chat.items.map { item ->
                    if (item.key == "g4") {
                        (item as MessageItem).copy(readBy = names.map { it.first }, readByAvatars = names.take(3).map { (name, color) -> letterAvatar(name, color) })
                    } else {
                        item
                    }
                },
        )
    }

    @Test
    fun chatGroupReadMenu() {
        capture("chat_group_read_menu", darkTheme = false, tap = "Count me in") { groupReadMenu(it) }
        // a tap opens Message info, with all four readers
        compose.onNodeWithText("Read by 4").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Message info").assertExists()
        compose.onNodeWithText("Ani").assertExists()
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatGroupReadMenuDark() = capture("chat_group_read_menu_dark", darkTheme = true, tap = "Count me in") { groupReadMenu(it) }

    /** One reader: the name instead of a count; a missing avatar falls back to the letter. */
    @Test
    fun readMenuLineWithOneReader() {
        capture("chat_group_read_menu_one", darkTheme = false, tap = "Count me in") { s ->
            groupReadMenu(s).let { chat ->
                chat.copy(items = chat.items.map { if (it.key == "g4") (it as MessageItem).copy(readBy = listOf("Mom"), readByAvatars = listOf(null)) else it })
            }
        }
        compose.onNodeWithText("Read by", substring = true).assertDoesNotExist()
        // the sender of one message, and the menu line
        compose.onAllNodesWithText("Mom").assertCountEquals(2)
    }

    /** More than one account: the account before the status, muted while the status is in the accent. */
    @Test
    fun chatAccountInSubtitle() =
        capture("chat_account_subtitle", darkTheme = false) {
            privateChat(it).copy(header = ChatHeader("Ani", "online", subtitleActive = true, avatar = letterAvatar("Ani", 0xFFE17076.toInt()), isOnline = true, account = "Work"))
        }

    /** A long account name is cut short and leaves the status its room. */
    @Test
    fun chatLongAccountKeepsTheStatus() =
        capture("chat_account_subtitle_long", darkTheme = false) {
            val account = "Engineering Operations and Incident Response"
            privateChat(it).copy(header = ChatHeader("Ani", "typing…", subtitleActive = true, avatar = letterAvatar("Ani", 0xFFE17076.toInt()), isOnline = true, account = account))
        }

    @Test
    fun chatAddBackBanner() =
        capture("chat_banner_add_back", darkTheme = false) { privateChat(it).copy(banner = ChatBanner.ADD_BACK) }

    @Test
    fun chatAllowBanner() =
        capture("chat_banner_allow", darkTheme = false) { privateChat(it).copy(banner = ChatBanner.ALLOW_SUBSCRIPTION) }

    @Test
    fun chatEncryptionMenu() =
        capture("chat_encryption_menu", darkTheme = false, act = {
            compose.onNodeWithContentDescription("More options").performClick()
            compose.onNodeWithText("Encrypted with OMEMO").performClick()
        }) {
            privateChat(it).copy(composer = ComposerInfo(hint = "Send encrypted message", encryption = Message.ENCRYPTION_AXOLOTL))
        }

    @Test
    fun importedPqHistory() {
        capture("chat_imported_pq", darkTheme = false) { samples ->
            privateChat(samples).copy(items = listOf(
                samples.date("Today"),
                samples.text("pq", false, GroupPosition.SINGLE, "Readable history from monocles", "11:00",
                    trust = "Imported PQ OMEMO2 history").copy(security = Security.NONE),
                samples.base("unavailable", false, GroupPosition.SINGLE, "11:01").copy(
                    kind = MessageKind.INFO,
                    security = Security.NONE,
                    text = AnnotatedString("This imported PQ OMEMO2 message was not decrypted by the source app.")),
            ))
        }
        compose.onNodeWithText("Imported PQ OMEMO2 history").assertExists()
    }

    /** The clip opens its menu in place of the keyboard; the emoji button swaps it for emoji and back; a pick closes it. */
    @Test
    fun chatAttachPanel() {
        var gallery = 0
        val actions = object : ChatActions by FakeActions {
            override fun attachGallery() { gallery++ }
        }
        capture("chat_attach_panel", darkTheme = false, actions = actions, act = {
            // a semantics click draws no press ripple: the ripple's phase varies from run to run and would fail the reference
            compose.onNodeWithContentDescription("Attach").performSemanticsAction(SemanticsActions.OnClick)
        }) { privateChat(it).let { st -> st.copy(composer = st.composer.copy(contacts = true)) } }
        compose.onNodeWithText("Gallery").assertIsDisplayed()
        compose.onNodeWithText("Contact").assertIsDisplayed()
        compose.onNodeWithContentDescription("Emoji").performClick()
        compose.onNodeWithText("Gallery").assertDoesNotExist()
        compose.onNodeWithText("Stickers").assertIsDisplayed()
        compose.onNodeWithContentDescription("Attach").performClick()
        compose.onNodeWithText("Stickers").assertDoesNotExist()
        compose.onNodeWithText("Gallery").performClick()
        assertEquals(1, gallery)
        compose.onNodeWithText("Gallery").assertDoesNotExist()
    }

    /** Two picks waiting for Send (a photo and a file without a preview) stand above the text field, which stays. */
    @Test
    fun chatAttachmentPreviews() {
        capture("chat_attachment_previews", darkTheme = false, previews = listOf("p1", "f1")) { privateChat(it) }
        compose.onAllNodesWithContentDescription("Remove attachment").assertCountEquals(2)
        compose.onNodeWithContentDescription("Send").assertExists()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    /** A photo (blue, white) has a pencil, a video a play mark, a file neither. */
    private fun previewStrip(name: String, dark: Boolean) =
        capture(name, darkTheme = dark, previews = listOf("p1", "w1", "v1", "f1", "p2")) { privateChat(it) }

    @Test fun chatPreviewStrip() = previewStrip("chat_preview_strip", dark = false)

    @Test @Config(qualifiers = "+night") fun chatPreviewStripNight() = previewStrip("chat_preview_strip_night", dark = true)

    @Test @Config(qualifiers = "w360dp-h800dp-xxhdpi") fun chatPreviewStripNarrow() = previewStrip("chat_preview_strip_narrow", dark = false)

    /** A search result opened: the chat jumps to the message and flashes it. */
    @Test
    fun chatJumpToMessage() {
        var focused: MessageFocus? = null
        val focus = MessageFocus("m2")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatScreen(
                    state = privateChat(Samples(currentTextPalette())),
                    input = TextFieldValue(),
                    onInputChange = {},
                    reply = null,
                    actions = FakeActions,
                    voice = voice,
                    recording = MutableStateFlow(VoiceRecording()),
                    focus = focus.takeIf { focused == null },
                    onFocused = { focused = it },
                )
            }
        }
        // the scroll, then the flash at its brightest
        compose.mainClock.advanceTimeBy(500)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_jump_to_message.png")
        assertEquals(focus, focused)
    }

    @Test
    fun chatAccentsAndNights() {
        var accent by mutableStateOf(Accent.BLUE)
        var dark by mutableStateOf(false)
        var night by mutableStateOf(NightBackground.BLUE_GREY)
        compose.setContent {
            TatrakTheme(darkTheme = dark, accent = accent, nightBackground = night) {
                val chat = privateChat(Samples(currentTextPalette()))
                ChatScreen(
                    state = chat,
                    input = TextFieldValue(),
                    onInputChange = {},
                    reply = null,
                    actions = FakeActions,
                    voice = voice,
                    recording = MutableStateFlow(VoiceRecording()),
                    previews = emptyList(),
                )
            }
        }
        // every accent by day and under each night background (Telegram style)
        for (option in Accent.entries) for (mode in listOf(null) + NightBackground.entries) {
            compose.runOnIdle { accent = option; dark = mode != null; night = mode ?: NightBackground.BLUE_GREY }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_accent_${option.key}_${mode?.key ?: "day"}.png")
        }
    }

    private fun capture(
        name: String,
        darkTheme: Boolean,
        input: TextFieldValue = TextFieldValue(),
        reply: ReplyPreview? = null,
        /** A message text to tap first (opens the menu). */
        tap: String? = null,
        recording: VoiceRecording = VoiceRecording(),
        accent: Accent = Accent.BLUE,
        previews: List<String> = emptyList(),
        style: TatrakStyle = TatrakStyle.TELEGRAM,
        nightBackground: NightBackground = NightBackground.BLUE_GREY,
        act: () -> Unit = {},
        actions: ChatActions = FakeActions,
        mentions: MentionTracker? = null,
        swipe: SwipeMethod = SwipeMethod.TELEGRAM,
        /** Off unless asked, also in the Glass styles (whose default is on): their plain chat screenshots stay as they were. */
        floating: Boolean = false,
        /** "Blur under bars" in effect; off unless asked, so the floating screenshots of step 4 stay as they were. */
        blur: BarBlur = BarBlur.OFF,
        privateTo: String? = null,
        rtl: Boolean = false,
        corners: Int = Corners.DEFAULT,
        /** Stands in for the system's text selection toolbar. */
        selectionMenu: TextContextMenuProvider? = null,
        state: @Composable (Samples) -> ChatState,
    ) {
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme, style = style, accent = accent, nightBackground = nightBackground, floatingBars = floating, barBlur = blur, corners = corners) {
              CompositionLocalProvider(LocalSwipeMethod provides swipe, LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LocalLayoutDirection.current,
                  LocalTextContextMenuToolbarProvider provides (selectionMenu ?: LocalTextContextMenuToolbarProvider.current)) {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                val samples = Samples(currentTextPalette())
                val chat = state(samples)
                ChatScreen(
                    state = chat,
                    input = input,
                    onInputChange = {},
                    reply = reply,
                    actions = actions,
                    voice = voice,
                    recording = MutableStateFlow(recording),
                    previews = previews,
                    seenMentions = mentions?.seen.orEmpty(),
                    privateTo = privateTo,
                )
              }
            }
        }
        if (tap != null) {
            // the end of the text, clear of links (a tap on a link opens it)
            compose.onNodeWithText(tap, substring = true, useUnmergedTree = true).performTouchInput { click(bottomRight - Offset(4f, 4f)) }
        }
        act()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        compose.onRoot().verifyKeyScreen(name)
    }

    // ---- chat preview: long press on a chat list avatar ----

    @Test fun chatPreviewLight() = preview("chat_preview_light", darkTheme = false)

    @Test @Config(qualifiers = "+night")
    fun chatPreviewDark() = preview("chat_preview_dark", darkTheme = true)

    private class ReadCounter : NoChatActions() {
        var reads = 0

        override fun markRead(uuid: String) {
            reads++
        }
    }

    /** No composer, no header buttons, nothing marked read, nothing opened by just looking. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun preview(name: String, darkTheme: Boolean) {
        val actions = ReadCounter()
        var opened = 0
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme) {
                ChatPreview(privateChat(Samples(currentTextPalette())), actions, onOpen = { opened++ }, onDismiss = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("This one failed", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
        assertEquals(0, actions.reads)
        assertEquals(0, opened)
    }

    /** A drag scrolls the chat and opens nothing; a tap, even on a bubble, opens it; neither marks anything read. */
    @Test fun chatPreviewTapOpensDragScrolls() {
        val actions = ReadCounter()
        var opened = 0
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatPreview(longGroupChat(Samples(currentTextPalette())), actions, onOpen = { opened++ }, onDismiss = {})
            }
        }
        compose.waitForIdle()
        fun top() = compose.onNodeWithText("Message number 17", useUnmergedTree = true).getBoundsInRoot().top
        val before = top()
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performTouchInput { swipeDown(startY = centerY - 150f, endY = centerY + 150f) }
        compose.waitForIdle()
        assertTrue("${top()} > $before", top() > before)
        assertEquals(0, opened)
        // held on a message and let go in place: a long press, not a tap (it would open the chat and mark it read)
        compose.onNodeWithText("Message number 17", useUnmergedTree = true).performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(0, opened)
        // a touch that stops a fling belongs to the list, it opens nothing
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performTouchInput { swipeDown(startY = centerY - 200f, endY = centerY + 200f, durationMillis = 60) }
        compose.mainClock.advanceTimeBy(48)
        val flingTop = top()
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0, opened)
        // the list moved little after the touch: it was the fling's touch (the guard is shown by removing it, which fails above)
        assertTrue("fling stopped at $flingTop, now ${top()}", abs((top() - flingTop).value) < 150f)
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(1, opened)
        // the card is the chat now: a second tap opens nothing more
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(1, opened)
        assertEquals(0, actions.reads)
    }

    /**
     * A tap makes the card the whole window at once and pulses it (Telegram's expandPreviewFragment); the chat
     * opens when the pulse ends, at the card's place; the full chat in the card still marks nothing read.
     */
    @Test fun chatPreviewSnapsAndPulses() {
        val actions = ReadCounter()
        val opened = mutableListOf<ScrollAnchor?>()
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatPreview(longGroupChat(Samples(currentTextPalette())), actions, onOpen = { opened += it }, onDismiss = {}, draft = "See you then")
            }
        }
        compose.waitForIdle()
        val window = compose.onRoot().getBoundsInRoot()
        val card = compose.onNodeWithTag(CHAT_PREVIEW_TAG)
        assertTrue("${card.getBoundsInRoot()} in $window", card.getBoundsInRoot().width < window.width)
        compose.mainClock.autoAdvance = false
        card.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(100)
        assertEquals(window.width, card.getBoundsInRoot().width)
        assertEquals(window.height, card.getBoundsInRoot().height)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_preview_pulse.png")
        assertTrue(opened.isEmpty())
        compose.mainClock.advanceTimeBy(300)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_preview_expanded.png")
        // not scrolled: the newest message at the bottom
        assertEquals(listOf(ScrollAnchor("n24", 0)), opened)
        assertEquals(0, actions.reads)
    }

    /** Back and an outside tap together close the card once (Telegram 13.2.1 fixed a second close taking the list too). */
    @Test fun chatPreviewClosesOnce() {
        var dismissed = 0
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                ChatPreview(privateChat(Samples(currentTextPalette())), NoChatActions(), onOpen = {}, onDismiss = { dismissed++ })
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { backDispatcher!!.onBackPressed() }
        compose.onRoot().performTouchInput { click(Offset(8f, 8f)) }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    /** Back while the card becomes the chat does nothing: the chat is on its way. */
    @Test fun chatPreviewBackWhileExpandingIsIgnored() {
        var dismissed = 0
        var opened = 0
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                ChatPreview(privateChat(Samples(currentTextPalette())), NoChatActions(), onOpen = { opened++ }, onDismiss = { dismissed++ })
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(50)
        compose.runOnIdle { backDispatcher!!.onBackPressed() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0, dismissed)
        assertEquals(1, opened)
    }

    /**
     * TalkBack: the card offers "Open chat" and "Close preview"; inside it the messages are read, one node each, and
     * nothing announces an action (a bubble's menu, a link, a reaction) that would do nothing in the preview.
     */
    @Test fun chatPreviewTalkBack() {
        var dismissed = 0
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatPreview(privateChat(Samples(currentTextPalette())), NoChatActions(), onOpen = {}, onDismiss = { dismissed++ })
            }
        }
        compose.waitForIdle()
        val card = compose.onNodeWithTag(CHAT_PREVIEW_TAG).fetchSemanticsNode()
        assertEquals("Open chat", card.config[SemanticsActions.OnClick].label)
        assertEquals("Close preview", card.config[SemanticsActions.Dismiss].label)
        val acting = mutableListOf<String>()
        fun walk(n: SemanticsNode) {
            n.children.forEach { child ->
                val actions = child.config.map { it.key }.filter { it == SemanticsActions.OnClick || it == SemanticsActions.OnLongClick || it == SemanticsActions.CustomActions }
                if (actions.isNotEmpty()) acting += "${actions.map { it.name }} ${child.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }}"
                walk(child)
            }
        }
        walk(card)
        assertEquals(emptyList<String>(), acting)
        compose.onNodeWithContentDescription("Sure, 10 works, 09:20", substring = true).assertExists()
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performSemanticsAction(SemanticsActions.Dismiss)
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    /**
     * The card takes the keyboard focus from what it covers (the list's search field stops taking text) and gives it
     * back when it closes in place; Tab stays out of its content; Enter expands it, and expanded it keeps every key.
     */
    @Test fun chatPreviewTakesTheKeyboardFocus() {
        var show by mutableStateOf(false)
        val field = FocusRequester()
        var opened = 0
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                Box(Modifier.fillMaxSize()) {
                    PreviewCovered(show) { BasicTextField("", {}, Modifier.focusRequester(field).testTag("search")) }
                    if (show) ChatPreview(privateChat(Samples(currentTextPalette())), NoChatActions(), onOpen = { opened++ }, onDismiss = { show = false })
                }
            }
        }
        compose.runOnIdle { field.requestFocus() }
        compose.onNodeWithTag("search", useUnmergedTree = true).assertIsFocused()
        show = true
        compose.waitForIdle()
        compose.onNodeWithTag("search", useUnmergedTree = true).assertIsNotFocused()
        val card = compose.onNodeWithTag(CHAT_PREVIEW_TAG)
        card.assertIsFocused()
        card.performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithTag("search", useUnmergedTree = true).assertIsNotFocused()
        // closed in place: the search field has the focus again
        compose.runOnIdle { backDispatcher!!.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag("search", useUnmergedTree = true).assertIsFocused()
        show = true
        compose.waitForIdle()
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals(1, opened)
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithTag(CHAT_PREVIEW_TAG).assertIsFocused()
    }

    /** TalkBack reads a preview row as the row shows it: the pack's host, the trust warning, the attachment's kind; no "Load more" button. */
    @Test fun chatPreviewRowSpeech() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                val s = Samples(currentTextPalette())
                val items =
                    listOf(
                        s.text("p", false, GroupPosition.SINGLE, "x", "10:01").copy(kind = MessageKind.STICKER_PACK, text = AnnotatedString("https://stickers.example.org/pack/42?key=abc")),
                        s.text("w", false, GroupPosition.SINGLE, "Hello", "10:02", trust = "Not a trusted key"),
                        s.text("f", true, GroupPosition.SINGLE, "", "10:03", status = DeliveryStatus.DELIVERED)
                            .copy(kind = MessageKind.FILE, file = FileInfo("report.pdf", "1.2 MB", FileState.LOCAL)),
                        LoadMoreItem("Today"),
                    )
                ChatPreview(privateChat(s).copy(items = items), NoChatActions(), onOpen = {}, onDismiss = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Sticker pack, stickers.example.org, 10:01").assertExists()
        compose.onNodeWithContentDescription("Not a trusted key, Hello, 10:02").assertExists()
        compose.onNodeWithContentDescription("file, report.pdf, 1.2 MB, 10:03, Delivered").assertExists()
        compose.onNodeWithText("Load more messages").assertDoesNotExist()
    }

    /** The chat a preview card became opens where the card stood, not at its usual place. */
    @Test fun chatOpensAtTheHandedOverPlace() {
        val list = LazyListState()
        lateinit var state: ChatState
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                state = longGroupChat(Samples(currentTextPalette()))
                ChatScreen(
                    state, TextFieldValue(), {}, null, NoChatActions(),
                    MutableStateFlow(VoicePlayback()), MutableStateFlow(VoiceRecording()),
                    listState = list, startAt = ScrollAnchor("n20", 7),
                )
            }
        }
        compose.waitForIdle()
        assertEquals(state.items.indexOfFirst { it.key == "n20" }, list.firstVisibleItemIndex)
        assertEquals(7, list.firstVisibleItemScrollOffset)
    }

    // ---- floating bars (step 4): header, banner and composer pills over the messages ----

    /** "Corners" (issue #20): square and half-rounded bubbles, composer island and header pieces. */
    @Test fun chatFloatingCorners0() = capture("chat_floating_corners_0", darkTheme = false, style = TatrakStyle.GLASS, floating = true, corners = 0) { privateChat(it) }
    @Test fun chatFloatingCorners50() = capture("chat_floating_corners_50", darkTheme = false, style = TatrakStyle.GLASS, floating = true, corners = 50) { privateChat(it) }
    @Test fun chatCorners0Telegram() = capture("chat_corners_0_telegram", darkTheme = false, corners = 0) { privateChat(it) }

    @Test fun chatFloatingGlassLight() = capture("chat_floating_glass_light", darkTheme = false, style = TatrakStyle.GLASS, floating = true) { privateChat(it) }

    @Test @Config(qualifiers = "+night")
    fun chatFloatingGlassDark() = capture("chat_floating_glass_dark", darkTheme = true, style = TatrakStyle.GLASS, floating = true) { privateChat(it) }

    /** Telegram's colours with the setting on: Slate's pill composer in the Telegram surface colours. */
    @Test fun chatFloatingTelegramLight() = capture("chat_floating_telegram_light", darkTheme = false, floating = true) { privateChat(it) }

    @Test fun chatFloatingSlateLight() =
        capture("chat_floating_slate_light", darkTheme = false, accent = Accent.SEA, style = TatrakStyle.SLATE_SEA, floating = true) { privateChat(it) }

    /** The banner is a pill of its own under the header's; its button still works. */
    @Test fun chatFloatingBanner() {
        var added = 0
        val actions = object : ChatActions by FakeActions {
            override fun bannerAction(banner: ChatBanner) { if (banner == ChatBanner.ADD_BACK) added++ }
        }
        capture("chat_floating_banner", darkTheme = false, style = TatrakStyle.GLASS, floating = true, actions = actions) {
            privateChat(it).copy(banner = ChatBanner.ADD_BACK)
        }
        val header = compose.onNodeWithContentDescription("Back").getBoundsInRoot()
        val banner = compose.onNodeWithText("Contact added you", substring = true).getBoundsInRoot()
        assertTrue("$header $banner", banner.top > header.bottom)
        compose.onNodeWithText("Add back").performClick()
        assertEquals(1, added)
    }

    @Test fun chatFloatingReply() =
        capture(
            "chat_floating_reply",
            darkTheme = false,
            style = TatrakStyle.GLASS,
            floating = true,
            input = TextFieldValue("Sure, 10 works"),
            reply = ReplyPreview("m4", "Ani", "See you tomorrow at 10?", 0xFFE17076.toInt()),
        ) { privateChat(it) }

    @Test fun floatingSelectionIsOneBar() {
        capture("chat_floating_selection_dark", darkTheme = true, style = TatrakStyle.TELEGRAM, floating = true, act = {
            compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
        }) { privateChat(it) }
        compose.assertOneSelectionBar("Cancel selection", "Copy")
    }

    @Test fun chatFloatingSelection() {
        capture("chat_floating_selection", darkTheme = false, style = TatrakStyle.GLASS, floating = true, act = {
            compose.onNodeWithText("Yes, an hour ago", substring = true).performTouchInput { longClick() }
        }) { privateChat(it) }
        assertSelected(1)
    }

    @Test fun chatFloatingAttachPanel() {
        capture("chat_floating_attach_panel", darkTheme = false, style = TatrakStyle.GLASS, floating = true, act = {
            compose.onNodeWithContentDescription("Attach").performClick()
        }) { privateChat(it) }
        compose.onNodeWithText("Gallery").assertIsDisplayed()
        // the panel takes the keyboard's place under the pill; the newest message still sits above the pill
        assertTrue(compose.onNodeWithText("This one failed").getBoundsInRoot().bottom < compose.onNodeWithContentDescription("Emoji").getBoundsInRoot().top)
    }

    /** Blur under bars (API 31+): messages and wallpaper show blurred through the header and composer pills, frosted and clear. */
    @Test @Config(sdk = [35])
    fun chatFloatingFrostedLight() = blurred("chat_floating_frosted_light", BarBlur.FROSTED, dark = false)

    @Test @Config(sdk = [35], qualifiers = "+night")
    fun chatFloatingFrostedDark() = blurred("chat_floating_frosted_dark", BarBlur.FROSTED, dark = true)

    @Test @Config(sdk = [35])
    fun chatFloatingClearLight() = blurred("chat_floating_clear_light", BarBlur.CLEAR, dark = false)

    @Test @Config(sdk = [35], qualifiers = "+night")
    fun chatFloatingClearDark() = blurred("chat_floating_clear_dark", BarBlur.CLEAR, dark = true)

    private fun blurred(name: String, mode: BarBlur, dark: Boolean) =
        capture(name, darkTheme = dark, style = TatrakStyle.GLASS, floating = true, blur = mode, act = {
            compose.onNode(hasScrollAction()).performScrollToIndex(3)
        }) { longGroupChat(it) }

    /** A tall input: the pill's own shadow must not show through the glass as a lighter box in its middle. */
    @Test @Config(sdk = [35])
    fun chatFloatingTallInput() =
        capture("chat_floating_tall_input", darkTheme = false, style = TatrakStyle.GLASS, floating = true, blur = BarBlur.FROSTED, input = TextFieldValue("\n\n\nGv\n")) {
            // nothing but the wallpaper under the pill: any change of shade inside it is the shadow
            privateChat(it).copy(items = emptyList())
        }.also {
            val image = android.graphics.BitmapFactory.decodeFile("build/outputs/roborazzi/chat_floating_tall_input.png")
            val pill = compose.onNodeWithContentDescription("Emoji").fetchSemanticsNode().boundsInRoot
            val x = image.width / 2
            val rows = (pill.top.toInt() - 250..pill.top.toInt() - 60 step 10).map { y -> android.graphics.Color.green(image.getPixel(x, y)) }
            assertTrue("shades down the empty input: $rows", rows.max() - rows.min() <= 2)
            val outside = (pill.bottom.toInt() until image.height).map { y -> android.graphics.Color.green(image.getPixel(x, y)) }
            assertTrue("no shadow below the pill: $outside", outside.min() <= outside.last() - 10)
        }

    /**
     * Glass with floating bars off: the classic full-width header and composer, glass, the messages scrolled under both and
     * shown through them blurred (frosted); dark with the banner, its own glass strip under the header.
     */
    @Test @Config(sdk = [35])
    fun chatGlassBarsFrostedLight() = glassBars("chat_glass_bars_frosted_light", dark = false)

    @Test @Config(sdk = [35], qualifiers = "+night")
    fun chatGlassBarsFrostedDark() = glassBars("chat_glass_bars_frosted_dark", dark = true, banner = ChatBanner.ADD_BACK)

    /** Telegram with floating bars off keeps its opaque classic bars, whatever "Blur under bars" says. */
    @Test @Config(sdk = [35])
    fun chatTelegramClassicBarsStayOpaque() =
        capture("chat_telegram_classic_bars", darkTheme = false, blur = BarBlur.FROSTED, act = {
            compose.onNode(hasScrollAction()).performScrollToIndex(3)
        }) { longGroupChat(it) }

    private fun glassBars(name: String, dark: Boolean, banner: ChatBanner? = null) =
        capture(name, darkTheme = dark, style = TatrakStyle.GLASS, blur = BarBlur.FROSTED, act = {
            compose.onNode(hasScrollAction()).performScrollToIndex(3)
        }) { longGroupChat(it).copy(banner = banner) }

    /** A landscape window too short for the header and the emoji panel: the panel is cut, the header stays free and takes taps. */
    @Test @Config(sdk = [35], qualifiers = "w800dp-h330dp-land-xhdpi")
    fun chatGlassBarsShortWindowKeepsTheHeader() {
        capture("chat_glass_bars_short_window", darkTheme = false, style = TatrakStyle.GLASS, blur = BarBlur.FROSTED, act = {
            compose.onNodeWithContentDescription("Emoji").performClick()
        }) { privateChat(it) }
        val header = compose.onNodeWithContentDescription("Back").fetchSemanticsNode().boundsInRoot
        val input = compose.onNodeWithContentDescription("Attach").fetchSemanticsNode().boundsInRoot
        assertTrue("composer at ${input.top} over the header to ${header.bottom}", input.top >= header.bottom)
    }

    /** The attach panel lifts the composer pill: its blur follows it; a reply block and the banner blur too. */
    @Test @Config(sdk = [35])
    fun chatFloatingBlurAttachPanel() {
        capture(
            "chat_floating_clear_attach_panel",
            darkTheme = false,
            style = TatrakStyle.GLASS,
            floating = true,
            blur = BarBlur.CLEAR,
            reply = ReplyPreview("m4", "Ani", "See you tomorrow at 10?", 0xFFE17076.toInt()),
            act = { compose.onNodeWithContentDescription("Attach").performClick() },
        ) { privateChat(it).copy(banner = ChatBanner.ADD_BACK) }
        compose.onNodeWithText("Gallery").assertIsDisplayed()
    }

    private fun floatingChat(
        input: () -> TextFieldValue = { TextFieldValue() },
        reply: () -> ReplyPreview? = { null },
        focus: () -> MessageFocus? = { null },
        state: @Composable (Samples) -> ChatState = { s -> privateChat(s).let { st -> st.copy(items = st.items.filterNot { it is UnreadItem }) } },
    ) {
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, floatingBars = true, barBlur = BarBlur.OFF) {
                ChatScreen(
                    state = state(Samples(currentTextPalette())),
                    input = input(),
                    onInputChange = {},
                    reply = reply(),
                    actions = FakeActions,
                    voice = voice,
                    recording = MutableStateFlow(VoiceRecording()),
                    focus = focus(),
                )
            }
        }
        compose.waitForIdle()
    }

    /** The top of the composer's input pill (its emoji button spans the pill's height). */
    private fun composerTop() = compose.onNodeWithContentDescription("Emoji").getBoundsInRoot().top

    /** The header pill's bottom: the 64 dp bar centres its 48 dp back button. */
    private fun headerBottom() = compose.onNodeWithContentDescription("Back").getBoundsInRoot().bottom + 8.dp

    /** The newest message rests just above the composer pill, and moves up by what the composer grows: a reply block, more lines. */
    @Test fun floatingListPadsForTheComposer() {
        var reply by mutableStateOf<ReplyPreview?>(null)
        var input by mutableStateOf(TextFieldValue())
        floatingChat(input = { input }, reply = { reply })
        fun newest() = compose.onNodeWithText("This one failed").getBoundsInRoot().bottom
        val rest = composerTop() - newest()
        assertTrue("gap $rest", rest > 0.dp && rest < 32.dp)
        val plain = newest()
        compose.runOnIdle { reply = ReplyPreview("m4", "Ani", "See you tomorrow at 10?", 0xFFE17076.toInt()) }
        compose.waitForIdle()
        // the 52 dp reply block and its 6 dp gap above the pill
        val replied = newest()
        assertEquals(58f, (plain - replied).value, 1f)
        assertEquals(rest.value, (composerTop() - 58.dp - replied).value, 1f)
        // the emoji button keeps to the bottom of the pill; the text field's top follows the pill's
        fun fieldTop() = compose.onNode(hasSetTextAction()).getBoundsInRoot().top
        val oneLine = fieldTop()
        compose.runOnIdle { input = TextFieldValue("one\ntwo\nthree") }
        compose.waitForIdle()
        // two more lines: the message moves up as far as the pill grew
        val grown = oneLine - fieldTop()
        assertTrue("grew $grown", grown > 30.dp)
        assertEquals(grown.value, (replied - newest()).value, 1f)
    }

    /** A search result is centred between the pills; the oldest one stops below the header, not under it. */
    @Test fun floatingFocusLandsBelowTheHeader() {
        var focus by mutableStateOf(MessageFocus("n12"))
        floatingChat(focus = { focus }) { longGroupChat(it).copy(unreadCount = 0, mentions = emptyList()) }
        val middle = compose.onNodeWithText("Reply number 12").getBoundsInRoot()
        val shown = (headerBottom() + composerTop()) / 2
        assertEquals(shown.value, ((middle.top + middle.bottom) / 2).value, 16f)
        compose.runOnIdle { focus = MessageFocus("x1") }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_floating_focus_oldest.png")
        val oldest = compose.onNodeWithText("Narek, are you coming", substring = true).getBoundsInRoot()
        assertTrue("${headerBottom()} $oldest", oldest.top > headerBottom())
    }

    /** "Scroll down" and "@" stay above the composer pill; messages hidden under the pill are not marked read. */
    @Test fun floatingJumpButtonsSitAboveTheComposer() {
        val read = mutableListOf<String>()
        val actions = object : ChatActions by FakeActions {
            override fun markRead(uuid: String) { read += uuid }
        }
        capture("chat_floating_scrolled", darkTheme = false, style = TatrakStyle.GLASS, floating = true, actions = actions, act = {
            compose.onNode(hasScrollAction()).performScrollToIndex(10)
        }) { longGroupChat(it) }
        // item 10 (n14) rests on the composer padding's edge; n15 and n16 lie under the pill
        assertEquals("n14", read.last())
        for (button in listOf("Scroll to the newest message", "Next mention")) {
            val bounds = compose.onNodeWithContentDescription(button).getBoundsInRoot()
            assertTrue("$button $bounds", bounds.bottom < composerTop() && bounds.top > headerBottom())
        }
    }

    // Slate and Sea phase 2: floating composer pill and soft bubbles (design_phase2.md items 2 and 5)
    @Test
    @Config(qualifiers = "+night")
    fun chatSlateReplyDark() =
        capture(
            "chat_slate_reply_dark",
            darkTheme = true,
            accent = Accent.SEA,
            style = TatrakStyle.SLATE_SEA,
            input = TextFieldValue("Sure, 10 works"),
            reply = ReplyPreview("m4", "Ani", "See you tomorrow at 10?", 0xFFE17076.toInt()),
        ) { privateChat(it) }

    @Test
    fun chatSlateEmojiPanel() =
        capture("chat_slate_emoji", darkTheme = false, accent = Accent.SEA, style = TatrakStyle.SLATE_SEA, act = {
            compose.onNodeWithContentDescription("Emoji").performClick()
        }) { privateChat(it) }

    @Test
    fun chatEmojiPanel() =
        capture("chat_emoji", darkTheme = false, act = {
            compose.onNodeWithContentDescription("Emoji").performClick()
        }) { privateChat(it) }

    /** "More reactions": the composer's emoji picker in a sheet (the picker loads its emoji asynchronously, empty here). */
    @Test
    fun reactionSheet() = reactionSheet("chat_reaction_sheet", darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun reactionSheetDark() = reactionSheet("chat_reaction_sheet_dark", darkTheme = true)

    private fun reactionSheet(name: String, darkTheme: Boolean) {
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme) {
                // the sheet's container and content colours
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    ReactionSheetContent(remember { EmojiPickerSlot() }) {}
                }
            }
        }
        compose.onNodeWithText("Add reaction").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    /** The picker is a View: with the sheet's own (dialog) theme its group names are white on the light sheet. */
    @Test
    fun reactionSheetKeepsTheScreensTheme() {
        val slot = EmojiPickerSlot()
        lateinit var screen: Context
        compose.setContent {
            screen = LocalContext.current
            TatrakTheme(darkTheme = false) { ReactionSheet(slot, {}, {}) }
        }
        compose.waitForIdle()
        assertSame(screen, slot.view!!.context)
    }

    @Test
    fun chatSlateRecording() {
        compose.mainClock.autoAdvance = false
        capture(
            "chat_slate_recording",
            darkTheme = false,
            accent = Accent.SEA,
            style = TatrakStyle.SLATE_SEA,
            recording = VoiceRecording(true, SystemClock.elapsedRealtime() - 12_000),
            act = { compose.mainClock.advanceTimeBy(400) }, // lets the row fade in
        ) { privateChat(it) }
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatSlateReadOnlyDark() =
        capture("chat_slate_readonly_dark", darkTheme = true, accent = Accent.SEA, style = TatrakStyle.SLATE_SEA) {
            privateChat(it).copy(composer = ComposerInfo(canWrite = false, hint = "You cannot write in this chat"))
        }

    private fun privateChat(s: Samples): ChatState {
        val items =
            listOf(
                    s.date("Yesterday"),
                    s.text("m1", false, GroupPosition.FIRST, "Hey! Did you push the *new build*?", "21:40"),
                    s.text("m2", false, GroupPosition.LAST, "The changelog is at https://example.am/changes", "21:41"),
                    s.text("m3", true, GroupPosition.SINGLE, "Yes, an hour ago 👍", "21:55", status = DeliveryStatus.READ,
                        reactions = listOf(ReactionChip("❤️", 1, false, listOf(Reader("Ani", letterAvatar("Ani", 0xFFE17076.toInt())))))),
                    s.date("Today"),
                    s.unread(2),
                    s.text("m4", false, GroupPosition.FIRST, "See you tomorrow at 10? Bring the board games", "09:12"),
                    s.text("m5", false, GroupPosition.LAST, "> The changelog is at https://example.am/changes\nAlso: the `--release` flag works now", "09:13",
                        reactions = listOf(
                            ReactionChip("👍", 2, true, listOf(Reader("You", null), Reader("Ani", letterAvatar("Ani", 0xFFE17076.toInt())))),
                            ReactionChip("🔥", 1, false, listOf(Reader("Ani", letterAvatar("Ani", 0xFFE17076.toInt())))),
                        )).copy(reactors = m5Reactors),
                    s.text("m6", true, GroupPosition.FIRST, "Fixd the typo", "09:20", status = DeliveryStatus.DELIVERED, edited = true),
                    s.text("m7", true, GroupPosition.MIDDLE, "Sure, 10 works", "09:20", status = DeliveryStatus.SENT)
                        .copy(reply = ReplyHeader("Ani", "See you tomorrow at 10? Bring the board games", 0xFFE17076.toInt(), "m4")),
                    s.text("m8", true, GroupPosition.LAST, "Sending this one while the network is down, it will go out later", "09:21", status = DeliveryStatus.SENDING),
                    s.emoji("m9", false, "😂", "09:30"),
                    s.text("m10", true, GroupPosition.SINGLE, "This one failed", "09:31", status = DeliveryStatus.FAILED,
                        actions = MessageActions(canRetry = true)),
                )
                .reversed()
        return ChatState(
            loaded = true,
            conversationUuid = "c1",
            header = ChatHeader("Ani", "online", subtitleActive = true, avatar = letterAvatar("Ani", 0xFFE17076.toInt()), isOnline = true, isInApp = true),
            items = items,
            unreadCount = 2,
            composer = ComposerInfo(hint = "Send encrypted message"),
        )
    }

    private fun groupChat(s: Samples): ChatState {
        val aram = 0xFF2E8B57.toInt()
        val mom = 0xFFC2185B.toInt()
        val items =
            listOf(
                    s.date("Today"),
                    s.service("Narek joined the group"),
                    s.text("g1", false, GroupPosition.FIRST, "Who is coming on Saturday?", "10:01", sender = "Aram", color = aram),
                    s.text("g2", false, GroupPosition.LAST, "We need a headcount for the table", "10:01", sender = "Aram", color = aram, avatar = true),
                    s.text("g3", false, GroupPosition.SINGLE, "Me and dad 🙂", "10:05", sender = "Mom", color = mom, avatar = true,
                        reactions = listOf(ReactionChip("❤️", 3, true, listOf(Reader("You", null), Reader("Aram", letterAvatar("Aram", 0xFF2E8B57.toInt())), Reader("Narek", null))))),
                    s.text("g4", true, GroupPosition.SINGLE, "Count me in", "10:07", status = DeliveryStatus.READ),
                    s.text("g5", false, GroupPosition.SINGLE, "This key has not been verified yet", "10:09", sender = "Narek", color = 0xFF1565C0.toInt(), avatar = true,
                        trust = "Untrusted"),
                    s.info("g6", false, "Message was not encrypted for this device.", "10:10", sender = "Narek", color = 0xFF1565C0.toInt()),
                )
                .reversed()
        return ChatState(
            loaded = true,
            conversationUuid = "c2",
            header = ChatHeader("Family", "5 participants", avatar = letterAvatar("Family", 0xFFA695E7.toInt()), isGroup = true),
            items = items,
            composer = ComposerInfo(hint = "Send encrypted message"),
        )
    }

    /** A group with an unread mention of "Narek" far above the newest messages. */
    private fun longGroupChat(s: Samples): ChatState {
        val aram = 0xFF2E8B57.toInt()
        val older =
            listOf(
                s.date("Today"),
                s.text("x1", false, GroupPosition.SINGLE, "Narek, are you coming on Saturday?", "09:12", sender = "Aram", color = aram, avatar = true),
            )
        val newer =
            (1..24).map { i ->
                if (i % 3 == 0) s.text("n$i", true, GroupPosition.SINGLE, "Reply number $i", "10:%02d".format(i), status = DeliveryStatus.READ)
                else s.text("n$i", false, GroupPosition.SINGLE, "Message number $i", "10:%02d".format(i), sender = "Aram", color = aram, avatar = true)
            }
        return groupChat(s).copy(items = (older + newer).reversed(), unreadCount = 25, mentions = listOf("x1"))
    }

    /** Videos before they are sent: one is compressed, one waits, one is uploaded. */
    private fun compressingChat(s: Samples): ChatState {
        fun video(key: String, status: String, progress: Int) =
            s.base(key, true, GroupPosition.SINGLE, "11:02", DeliveryStatus.SENDING)
                .copy(kind = MessageKind.IMAGE, media = MediaInfo(1280, 720, true, progress), statusText = status)
        return mediaChat(s).copy(
            items = listOf(
                video("waits", "waiting…", 0).copy(compressing = true),
                video("runs", "Compressing 40%", 40).copy(compressing = true),
                video("uploads", "sending (70% completed)", 70).copy(actions = MessageActions(canCancel = true)),
                s.date("Today"),
            ),
        )
    }

    private fun compressing(name: String, dark: Boolean) {
        val cancelled = mutableListOf<String>()
        val actions = object : NoChatActions() {
            override fun cancelTransfer(uuid: String) { cancelled += uuid }
            override suspend fun loadThumbnail(uuid: String, sizePx: Int) = FakeActions.loadThumbnail(uuid, sizePx)
        }
        capture(name, darkTheme = dark, actions = actions) { compressingChat(it) }
        val crosses = compose.onAllNodesWithContentDescription("Cancel transmission", useUnmergedTree = true)
        for (i in 0..2) crosses[i].performTouchInput { click() }
        assertEquals(setOf("waits", "runs", "uploads"), cancelled.toSet())
    }

    /** A video that is not a message yet cannot be the place the chat is read up to: the whole chat would count as read. */
    @Test fun aVideoBeforeItsSendingIsNoReadMark() {
        val read = mutableListOf<String>()
        val actions = object : ChatActions by FakeActions {
            override fun markRead(uuid: String) { read += uuid }
        }
        capture("chat_compressing_read_mark", darkTheme = false, actions = actions) { s ->
            val chat = compressingChat(s)
            chat.copy(items = chat.items.take(2) + s.text("real", false, GroupPosition.SINGLE, "Hello", "11:01"))
        }
        assertEquals(listOf("real"), read)
    }

    /** A video without a readable size and shape is a file row: it shows its X, which rests while messages are selected. */
    @Test fun aVideoWithoutAShapeCanBeCancelledByItsCross() {
        val cancelled = mutableListOf<String>()
        val actions = object : NoChatActions() {
            override fun cancelTransfer(uuid: String) { cancelled += uuid }
        }
        capture("chat_compressing_file", darkTheme = false, actions = actions) { s ->
            mediaChat(s).copy(items = listOf(
                s.base("runs", true, GroupPosition.SINGLE, "11:02", DeliveryStatus.SENDING)
                    .copy(kind = MessageKind.FILE, file = FileInfo("video.mp4", "60 MB", FileState.UPLOADING, 40), compressing = true),
                s.text("real", false, GroupPosition.SINGLE, "Hello", "11:01"),
            ))
        }
        val cross = compose.onNodeWithContentDescription("Cancel transmission", useUnmergedTree = true)
        cross.performTouchInput { click() }
        assertEquals(listOf("runs"), cancelled)
        compose.onNodeWithText("Hello").performTouchInput { longClick() }
        cross.performTouchInput { click() }
        assertEquals(listOf("runs"), cancelled)
    }

    @Test fun chatCompressingVideoLight() = compressing("chat_compressing_video_light", dark = false)

    @Test
    @Config(qualifiers = "+night")
    fun chatCompressingVideoDark() = compressing("chat_compressing_video_dark", dark = true)

    private fun mediaChat(s: Samples): ChatState {
        val items =
            listOf(
                    s.date("Today"),
                    s.base("i1", false, GroupPosition.SINGLE, "11:00").copy(kind = MessageKind.IMAGE, media = MediaInfo(1600, 1200, false)),
                    s.base("i2", true, GroupPosition.SINGLE, "11:02", DeliveryStatus.DELIVERED).copy(kind = MessageKind.IMAGE, media = MediaInfo(720, 1280, true)),
                    s.base("f1", false, GroupPosition.FIRST, "11:05").copy(kind = MessageKind.FILE, file = FileInfo("PDF document", "2.4 MB", FileState.REMOTE)),
                    s.base("f2", false, GroupPosition.LAST, "11:05").copy(kind = MessageKind.FILE, file = FileInfo("Word document", "Downloading (40%)", FileState.DOWNLOADING, 40), actions = MessageActions(canCancel = true)),
                    s.base("f3", true, GroupPosition.SINGLE, "11:06", DeliveryStatus.SENT).copy(kind = MessageKind.FILE, file = FileInfo("Audiobook", "121 MB", FileState.LOCAL)),
                    s.base("voice-1", false, GroupPosition.SINGLE, "11:08").copy(kind = MessageKind.AUDIO, audioDurationMs = 19_000),
                    s.base("voice-2", true, GroupPosition.SINGLE, "11:09", DeliveryStatus.READ).copy(kind = MessageKind.AUDIO, audioDurationMs = 4_000),
                    s.base("l1", false, GroupPosition.SINGLE, "11:10").copy(kind = MessageKind.LOCATION),
                    s.base("c1", false, GroupPosition.SINGLE, "11:20").copy(kind = MessageKind.CALL, call = CallInfo("Missed call", null, true, R.drawable.ic_call_missed_24db)),
                    s.base("c2", true, GroupPosition.SINGLE, "11:25").copy(kind = MessageKind.CALL, call = CallInfo("Outgoing call", "3 minutes", false, R.drawable.ic_call_made_24dp)),
                )
                .reversed()
        return ChatState(
            loaded = true,
            conversationUuid = "c3",
            header = ChatHeader("Davit", "typing…", subtitleActive = true, avatar = letterAvatar("Davit", 0xFFFAA774.toInt())),
            items = items,
            composer = ComposerInfo(hint = "Send encrypted message"),
        )
    }

    /** The two photos of [mediaChat] alone, so both are on screen. */
    private fun photoChat(s: Samples): ChatState = mediaChat(s).let { st -> st.copy(items = st.items.filter { it.key in setOf("i1", "i2") }) }

    private fun captionChat(s: Samples): ChatState {
        // the caption is set apart from the text, as ChatSnapshot does
        fun MessageItem.captioned(body: String, outgoing: Boolean) = copy(caption = s.text("x", outgoing, GroupPosition.SINGLE, body, "").text)
        val items =
            listOf(
                    s.date("Today"),
                    s.base("i1", false, GroupPosition.SINGLE, "11:00")
                        .copy(kind = MessageKind.IMAGE, media = MediaInfo(1600, 1200, false))
                        .captioned("Lake Sevan this morning, more at https://example.com/sevan", false),
                    s.base("i2", true, GroupPosition.SINGLE, "11:02", DeliveryStatus.DELIVERED)
                        .copy(kind = MessageKind.IMAGE, media = MediaInfo(720, 1280, false))
                        .captioned("Mine", true),
                    s.base("f1", false, GroupPosition.SINGLE, "11:05")
                        .copy(kind = MessageKind.FILE, file = FileInfo("PDF document", "2.4 MB", FileState.LOCAL))
                        .captioned("The contract, page 3 needs a signature", false),
                    // an attachment whose file is gone keeps its caption
                    s.base("f2", false, GroupPosition.SINGLE, "11:07")
                        .copy(kind = MessageKind.INFO, text = AnnotatedString("File deleted"))
                        .captioned("Old scan of the passport", false),
                    s.base("voice-1", true, GroupPosition.SINGLE, "11:09", DeliveryStatus.READ)
                        .copy(kind = MessageKind.AUDIO, audioDurationMs = 19_000)
                        .captioned("Listen to the end", true),
                )
                .reversed()
        return ChatState(
            loaded = true,
            conversationUuid = "c3",
            header = ChatHeader("Davit", "online", avatar = letterAvatar("Davit", 0xFFFAA774.toInt())),
            items = items,
            composer = ComposerInfo(hint = "Send encrypted message"),
        )
    }

    private fun albumChat(s: Samples): ChatState {
        fun photo(key: String, w: Int, h: Int) =
            s.base(key, false, GroupPosition.SINGLE, "11:00").copy(kind = MessageKind.IMAGE, media = MediaInfo(w, h, false))
        val album =
            s.base("a1", false, GroupPosition.SINGLE, "11:00").copy(
                kind = MessageKind.IMAGE,
                files =
                    listOf(
                        photo("a1", 1600, 1200),
                        photo("a2", 1200, 1600),
                        photo("a3", 1600, 900),
                        s.base("a4", false, GroupPosition.SINGLE, "11:00")
                            .copy(kind = MessageKind.FILE, file = FileInfo("contract.pdf", "2.4 MB", FileState.REMOTE)),
                    ),
                caption = s.text("x", false, GroupPosition.SINGLE, "Photos from Dilijan and the contract", "").text,
            )
        return ChatState(
            loaded = true,
            conversationUuid = "c3",
            header = ChatHeader("Davit", "online", avatar = letterAvatar("Davit", 0xFFFAA774.toInt())),
            items = listOf(album, s.date("Today")),
            composer = ComposerInfo(hint = "Send encrypted message"),
        )
    }

    private fun albumPendingChat(s: Samples): ChatState {
        val album = albumChat(s).items.first() as MessageItem
        // ChatSnapshot's row for a file still waiting for its source: INFO, so it takes no tap
        val pending =
            s.base("a4", false, GroupPosition.SINGLE, "11:00").copy(
                kind = MessageKind.INFO,
                file = FileInfo("contract.pdf", "Waiting for the sender", FileState.LOCAL),
            )
        return albumChat(s).copy(items = listOf(album.copy(files = album.files.take(2) + pending, caption = null), s.date("Today")))
    }

    class Samples(private val palette: TextPalette) {
        private val links = TextLinkStyles(SpanStyle(color = Color(palette.link)))

        fun date(day: String) = DateItem("date-$day", day)

        fun unread(count: Int) = UnreadItem("unread", "Today", count)

        fun service(text: String) = ServiceItem("s-$text", "Today", text)

        fun base(
            key: String,
            outgoing: Boolean,
            position: GroupPosition,
            time: String,
            status: DeliveryStatus = DeliveryStatus.NONE,
        ) =
            MessageItem(
                key = key,
                day = "Today",
                isOutgoing = outgoing,
                position = position,
                kind = MessageKind.TEXT,
                text = AnnotatedString(""),
                time = time,
                status = status,
                security = Security.ENCRYPTED,
                actions = MessageActions(canReply = true, canCopy = true, canEdit = outgoing, canShare = true, canReact = true, canRemoveReaction = true),
            )

        fun text(
            key: String,
            outgoing: Boolean,
            position: GroupPosition,
            body: String,
            time: String,
            status: DeliveryStatus = DeliveryStatus.NONE,
            edited: Boolean = false,
            reactions: List<ReactionChip> = emptyList(),
            sender: String? = null,
            color: Int = 0,
            avatar: Boolean = false,
            trust: String? = null,
            actions: MessageActions? = null,
        ): MessageItem {
            val formatted =
                MessageFormatter.format(
                        body,
                        if (outgoing) palette.textOutgoing else palette.textIncoming,
                        if (outgoing) palette.secondaryOutgoing else palette.secondaryIncoming,
                    )
                    .toAnnotatedString(links)
            val item = base(key, outgoing, position, time, status)
            return item.copy(
                text = formatted,
                edited = edited,
                reactions = reactions,
                senderName = if (position.isStart) sender else null,
                senderColor = color,
                showAvatar = avatar,
                avatar = if (avatar && sender != null) letterAvatar(sender, color) else null,
                avatarLetter = sender?.take(1) ?: "",
                trustWarning = trust,
                actions = actions ?: item.actions,
            )
        }

        fun emoji(key: String, outgoing: Boolean, emoji: String, time: String) =
            base(key, outgoing, GroupPosition.SINGLE, time).copy(kind = MessageKind.EMOJI, text = AnnotatedString(emoji))

        fun info(key: String, outgoing: Boolean, text: String, time: String, sender: String, color: Int) =
            base(key, outgoing, GroupPosition.SINGLE, time).copy(
                kind = MessageKind.INFO,
                text = AnnotatedString(text),
                senderName = sender,
                senderColor = color,
                showAvatar = true,
                avatar = letterAvatar(sender, color),
                actions = MessageActions.NONE,
            )
    }

    internal object FakeActions : NoChatActions() {
        override suspend fun loadThumbnail(uuid: String, sizePx: Int): Bitmap =
            gradient(sizePx, if (uuid == "i1") 0xFF4A90C2.toInt() else 0xFFC27A4A.toInt())

        override suspend fun previewThumbnail(key: String, sizePx: Int): Bitmap? =
            when (key.first()) {
                'p' -> gradient(sizePx, 0xFF4A90C2.toInt())
                'w' -> gradient(sizePx, 0xFFFFFFFF.toInt())
                'v' -> gradient(sizePx, 0xFFC27A4A.toInt())
                else -> null
            }

        override fun canDrawOn(key: String) = key.first() in "pw"

        override fun isVideo(key: String) = key.first() == 'v'

        // voice-1 has its bars, voice-2 keeps the plain bar of a file that cannot be decoded
        override suspend fun loadWaveform(uuid: String): ByteArray =
            if (uuid == "voice-1") ByteArray(VoiceWaveform.BARS) { ((it * 7 % 23) + (it % 5) * 2).coerceAtMost(31).toByte() } else ByteArray(0)
    }

    companion object {
        fun gradient(size: Int, color: Int): Bitmap {
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val paint = Paint()
            paint.shader =
                LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), color, 0xFF1B2B3A.toInt(), Shader.TileMode.CLAMP)
            Canvas(bitmap).drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            return bitmap
        }

        fun letterAvatar(name: String, color: Int): Bitmap {
            val size = 120
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(color)
            val paint =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = Color.White.toArgb()
                    textSize = size * 0.42f
                    textAlign = Paint.Align.CENTER
                }
            val y = size / 2f - (paint.descent() + paint.ascent()) / 2f
            canvas.drawText(name.take(1).uppercase(), size / 2f, y, paint)
            return bitmap
        }
    }
}
