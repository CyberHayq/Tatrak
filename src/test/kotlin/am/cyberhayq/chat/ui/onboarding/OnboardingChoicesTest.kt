package am.cyberhayq.chat.ui.onboarding

import androidx.compose.runtime.mutableStateOf
import am.cyberhayq.chat.ui.chat.SwipeMethod
import am.cyberhayq.chat.ui.chatlist.ChatSwipe
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.app.UiModeManager
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.annotation.ArrayRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.util.SettingsUtils
import eu.siacs.conversations.utils.UIHelper
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The settings the tour lets a user choose: what a tap writes, what is marked, and what the scene then plays. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class OnboardingChoicesTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val preferences: SharedPreferences get() = PreferenceManager.getDefaultSharedPreferences(compose.activity)

    @After fun dayAsItWas() = AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_UNSPECIFIED)

    private fun set(key: String, value: String) = preferences.edit().putString(key, value).commit()

    private fun entry(@ArrayRes entries: Int, @ArrayRes values: Int, key: String): String {
        val resources = compose.activity.resources
        return resources.getStringArray(entries)[resources.getStringArray(values).indexOf(key)]
    }

    private fun reply(method: SwipeMethod) = entry(R.array.tatrak_swipe_method_entries, R.array.tatrak_swipe_method_values, method.key)

    private fun chat(swipe: ChatSwipe) = entry(R.array.tatrak_chat_swipe_entries, R.array.tatrak_chat_swipe_values, swipe.key)

    private fun theme(value: String) = entry(R.array.themes, R.array.themes_values, value)

    private fun string(id: Int) = compose.activity.getString(id)

    /** The tour of the three pages with choices, at [page]. */
    private fun show(page: OnboardingPage) {
        compose.setContent { TatrakTheme(darkTheme = false) { OnboardingScreen(OnboardingTour.CHOICES) {} } }
        repeat(OnboardingTour.CHOICES.pages.indexOf(page)) { next() }
        compose.onNodeWithText(string(page.title)).assertIsDisplayed()
    }

    private fun next() {
        compose.onNodeWithText(string(R.string.next)).performClick()
        compose.waitForIdle()
    }

    /** A tap on [label] writes [value] under [key] and nothing else, and marks the option. */
    private fun choose(label: String, key: String, value: String) {
        val before = HashMap(preferences.all)
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(before + (key to value), HashMap(preferences.all))
        compose.onNodeWithText(label).assertIsSelected()
    }

    @Test
    fun aTapWritesTheReplySwipe() {
        show(OnboardingPage.REPLY)
        compose.onNodeWithText(reply(SwipeMethod.SIGNAL)).performScrollTo().assertIsSelected() // the default
        choose(reply(SwipeMethod.TELEGRAM), SwipeMethod.KEY, "telegram")
        compose.onNodeWithText(reply(SwipeMethod.SIGNAL)).assertIsNotSelected()
        choose(reply(SwipeMethod.SIGNAL), SwipeMethod.KEY, "signal")
    }

    /** Seen on the emulator: the line about the folder names came with a tap and pushed the page up. */
    @Test
    fun aTapDoesNotMoveThePage() {
        show(OnboardingPage.ORDER)
        val title = compose.onNodeWithText(string(OnboardingPage.ORDER.title))
        val top = title.fetchSemanticsNode().positionInRoot.y
        compose.onNodeWithText(chat(ChatSwipe.ARCHIVE)).performClick()
        compose.waitForIdle()
        assertEquals(top, title.fetchSemanticsNode().positionInRoot.y)
    }

    @Test
    fun aTapWritesTheChatSwipe() {
        show(OnboardingPage.ORDER)
        compose.onNodeWithText(chat(ChatSwipe.FOLDERS)).performScrollTo().assertIsSelected()
        compose.onNodeWithText(string(R.string.tatrak_onboarding_order_names)).assertDoesNotExist()
        for (swipe in listOf(ChatSwipe.ARCHIVE, ChatSwipe.READ)) {
            choose(chat(swipe), ChatSwipe.KEY, swipe.key)
            compose.onNodeWithText(string(R.string.tatrak_onboarding_order_names)).performScrollTo().assertIsDisplayed()
        }
        choose(chat(ChatSwipe.FOLDERS), ChatSwipe.KEY, "folders")
        for (swipe in listOf(ChatSwipe.PIN, ChatSwipe.MUTE, ChatSwipe.DELETE))
            compose.onNodeWithText(chat(swipe)).assertDoesNotExist()
    }

    /** Chosen in the settings before, and not among the three offered: shown and marked, so it is not lost. */
    @Test fun aPinSetBeforeIsMarked() = markedAmongTheOffered(ChatSwipe.PIN)

    @Test fun aMuteSetBeforeIsMarked() = markedAmongTheOffered(ChatSwipe.MUTE)

    @Test fun aDeleteSetBeforeIsMarked() = markedAmongTheOffered(ChatSwipe.DELETE)

    private fun markedAmongTheOffered(swipe: ChatSwipe) {
        set(ChatSwipe.KEY, swipe.key)
        show(OnboardingPage.ORDER)
        compose.onNodeWithText(chat(swipe)).performScrollTo().assertIsSelected()
        choose(chat(ChatSwipe.READ), ChatSwipe.KEY, "read")
        // still there: a tap by mistake can be taken back
        choose(chat(swipe), ChatSwipe.KEY, swipe.key)
    }

    @Test
    fun aTapWritesTheStyleAndTheTheme() {
        show(OnboardingPage.LOOKS)
        compose.onNodeWithText(string(R.string.tatrak_style_glass)).performScrollTo().assertIsSelected()
        choose(string(R.string.tatrak_style_telegram), TatrakStyle.KEY, "telegram")
        compose.onNodeWithText(theme("automatic")).performScrollTo().assertIsSelected()
        choose(theme("light"), AppSettings.THEME, "light")
        choose(theme("dark"), AppSettings.THEME, "dark")
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())
        val app = ApplicationProvider.getApplicationContext<Application>()
        SettingsUtils.tellNightMode(app) // called once Tatrak is off the screen (StartScreenThemeTest)
        val android = shadowOf(app.getSystemService(UiModeManager::class.java))
        assertEquals("Android's start screen", UiModeManager.MODE_NIGHT_YES, android.applicationNightMode)
        choose(theme("automatic"), AppSettings.THEME, "automatic")
    }

    @Test
    fun aGlassTintStays() {
        set(TatrakStyle.KEY, "warm")
        // the style in force, tapped again, keeps the user's own bars
        preferences.edit().putBoolean(FloatingBars.KEY, false).commit()
        show(OnboardingPage.LOOKS)
        val glass = string(R.string.tatrak_style_glass)
        compose.onNodeWithText(glass).performScrollTo().assertIsSelected()
        choose(glass, TatrakStyle.KEY, "warm")
    }

    /** "Floating bars" stored before the tour made every style look like Glass. */
    @Test
    fun aChosenStyleBringsItsOwnBars() {
        preferences.edit().putBoolean(FloatingBars.KEY, true).commit()
        var floating = false
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                floating = LocalFloatingBars.current
                OnboardingScreen(OnboardingTour.CHOICES) {}
            }
        }
        for ((label, bars) in listOf(R.string.tatrak_style_telegram to false, R.string.tatrak_style_slate_sea to false, R.string.tatrak_style_glass to true)) {
            compose.onNodeWithText(string(label)).performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(string(label), bars, floating)
        }
    }

    @Test
    fun pagingThroughWritesNothing() {
        val before = HashMap(preferences.all)
        show(OnboardingPage.ORDER)
        compose.onNodeWithText(string(R.string.skip)).performClick()
        compose.waitForIdle()
        assertEquals(before, HashMap(preferences.all))
    }

    /** The option already marked plays too: it is how a user sees it again. */
    @Test
    fun everyTapPlaysTheScene() {
        show(OnboardingPage.REPLY)
        val rest = root()
        compose.mainClock.autoAdvance = false
        for (method in listOf(SwipeMethod.SIGNAL, SwipeMethod.TELEGRAM, SwipeMethod.TELEGRAM)) {
            compose.onNodeWithText(reply(method)).performClick()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy((OnboardingPage.REPLY.sceneMs * REPLY_DRAGGED).toLong())
            assertFalse("$method stands still", sceneOf(rest).sameAs(sceneOf(root())))
            compose.mainClock.advanceTimeBy(8000)
            assertTrue("$method does not end with the reply open", sceneOf(rest).sameAs(sceneOf(root())))
        }
    }

    private fun root(): Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()

    /** The upper part of the screen, without the options. */
    private fun sceneOf(screen: Bitmap) = Bitmap.createBitmap(screen, 0, 0, screen.width, screen.height * 2 / 5)

    private val progress = mutableFloatStateOf(0f)

    private fun scene(page: OnboardingPage, direction: LayoutDirection = LayoutDirection.Ltr) =
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) {
                    OnboardingScene(page, { progress.floatValue }, Modifier.size(360.dp, 400.dp))
                }
            }
        }

    private fun at(value: Float): Bitmap {
        compose.runOnIdle { progress.floatValue = value }
        return root()
    }

    private fun Bitmap.dp(x: Float, y: Float) = getPixel((x * width / 360).toInt(), (y * height / 400).toInt())

    /** The lines of the incoming message in the reply scene. */
    private val message = 175 * 3 until 200 * 3

    /** The edge of the white (incoming) bubble that looks to the middle of the chat; the outer 48 dp may hold the arrow. */
    private fun bubbleEnd(image: Bitmap, direction: LayoutDirection): Int {
        val inner = 48 * 3 until image.width - 48 * 3
        return (if (direction == LayoutDirection.Rtl) inner else inner.reversed()).first { x -> message.any { image.getPixel(x, it) == -1 } }
    }

    @Test fun signalDragsTheMessageRight() = theMessageMoves(SwipeMethod.SIGNAL, LayoutDirection.Ltr)

    @Test fun telegramDragsTheMessageLeft() = theMessageMoves(SwipeMethod.TELEGRAM, LayoutDirection.Ltr)

    /** As in the chat itself, neither the way nor the arrow's side turns with the language. */
    @Test
    fun rightToLeftTheMessageMovesTheSameWay() {
        theMessageMoves(SwipeMethod.TELEGRAM, LayoutDirection.Rtl)
        compose.runOnIdle { set(SwipeMethod.KEY, SwipeMethod.SIGNAL.key) }
        val rest = at(0f)
        val dragged = at(REPLY_DRAGGED)
        // over the wallpaper left of the message, where the drag to the right leaves room
        val arrow = 0 until 44 * 3
        assertTrue("no arrow", message.any { y -> arrow.any { rest.getPixel(it, y) != dragged.getPixel(it, y) } })
    }

    private fun theMessageMoves(method: SwipeMethod, direction: LayoutDirection) {
        set(SwipeMethod.KEY, method.key)
        scene(OnboardingPage.REPLY, direction)
        val start = bubbleEnd(at(0f), direction)
        val dragged = bubbleEnd(at(REPLY_DRAGGED), direction)
        val way = (dragged - start) * method.direction
        assertTrue("moved by $way px", way >= method.trigger.value * 3 * 0.9f)
        assertEquals(start, bubbleEnd(at(1f), direction))
    }

    /** Telegram's way back: the chat goes with the finger, the list comes out beneath it from the left. */
    @Test
    fun telegramDragsTheChatOffTheList() {
        for (direction in LayoutDirection.entries) {
            val (rest, dragged) = goBack(SwipeMethod.TELEGRAM, direction)
            // the photo, 24 dp from the top, went right by the drag
            assertNotEquals("$direction", rest.dp(150f, 60f), dragged.dp(150f, 60f))
            assertNotEquals("$direction", rest.dp(140f, 280f), dragged.dp(140f, 280f))
        }
    }

    /** Signal's: the system's gesture from the edge shows its arrow, and the chat stays until the finger lifts. */
    @Test
    fun signalLeavesTheChatWhereItIs() {
        for (direction in LayoutDirection.entries) {
            val (rest, dragged) = goBack(SwipeMethod.SIGNAL, direction)
            for (y in listOf(60f, 390f)) for (x in 100..340 step 20) {
                assertEquals("$direction, $x, $y", rest.dp(x.toFloat(), y), dragged.dp(x.toFloat(), y))
            }
            assertNotEquals("no arrow, $direction", rest.dp(28f, 172f), dragged.dp(28f, 172f))
        }
    }

    private val direction = mutableStateOf(LayoutDirection.Ltr)
    private var shown = false

    /** The scene with its reply open and half way back; the list alone and the open chat after that are checked here. */
    private fun goBack(method: SwipeMethod, writing: LayoutDirection): Pair<Bitmap, Bitmap> {
        set(SwipeMethod.KEY, method.key)
        direction.value = writing
        if (!shown) compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) {
                    OnboardingScene(OnboardingPage.REPLY, { progress.floatValue }, Modifier.size(360.dp, 400.dp))
                }
            }
        }
        shown = true
        val rest = at(0.5f)
        val dragged = at(BACK_DRAGGED)
        val name = "${method.key}_${writing.name.lowercase()}"
        dragged.save("tour_back_$name")
        val list = at(LIST)
        list.save("tour_back_list_$name")
        rtl = writing == LayoutDirection.Rtl
        listOf(R.string.tatrak_onboarding_anna, R.string.tatrak_onboarding_family, R.string.tatrak_onboarding_leo).forEachIndexed { row, person ->
            val x = if (rtl) 360f - AVATAR_X else AVATAR_X
            val colour = UIHelper.getColorForName(string(person))
            val seen = list.dp(x, ROW * row + AVATAR_Y)
            for (shift in listOf(0, 8, 16)) assertTrue("$writing: no $row in the list", abs((seen shr shift and 255) - (colour shr shift and 255)) < 6)
        }
        assertTrue("$method does not end in the chat", rest.sameAs(at(1f)))
        return rest to dragged
    }

    private fun Bitmap.save(name: String) =
        java.io.File("build/outputs/roborazzi/$name.png").outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** Every style's list and chat, side by side, at rest. */
    @Test
    fun theLooksShowTheMainScreen() {
        val looks = mutableStateOf(Triple(TatrakStyle.TELEGRAM, false, LayoutDirection.Ltr))
        compose.setContent {
            val (style, dark, writing) = looks.value
            CompositionLocalProvider(LocalLayoutDirection provides writing) {
                TatrakTheme(darkTheme = dark, style = style) { OnboardingScene(OnboardingPage.LOOKS, { progress.floatValue }, Modifier.size(360.dp, 400.dp)) }
            }
        }
        val seen = mutableListOf<Bitmap>()
        for (style in listOf(TatrakStyle.TELEGRAM, TatrakStyle.SLATE_SEA, TatrakStyle.GLASS)) for (dark in listOf(false, true)) for (writing in LayoutDirection.entries) {
            compose.runOnIdle { looks.value = Triple(style, dark, writing) }
            val image = at(1f)
            image.save("tour_looks_${style.name.lowercase()}_${if (dark) "night" else "day"}_${writing.name.lowercase()}")
            seen += image
        }
        for (one in seen.indices) for (other in 0 until one) assertFalse("$one is like $other", seen[one].sameAs(seen[other]))
    }

    /** Also the style and the theme already chosen play the scene once more. */
    @Test
    fun aTapOnALookPlaysItsScene() {
        set(AppSettings.THEME, "light")
        show(OnboardingPage.LOOKS)
        val glass = string(R.string.tatrak_style_glass)
        for (label in listOf(glass, theme("light"))) {
            compose.onNodeWithText(label).performScrollTo()
            compose.waitForIdle()
            val rest = root()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText(label).performClick()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(OnboardingPage.LOOKS.sceneMs / 4L)
            assertFalse("$label plays nothing", sceneOf(rest).sameAs(sceneOf(root())))
            compose.mainClock.advanceTimeBy(5000)
            assertTrue(sceneOf(rest).sameAs(sceneOf(root())))
            compose.mainClock.autoAdvance = true
        }
    }

    /** The end colour of the strip a dragged row uncovers, and the row's own name by its picture. */
    private fun assertChat(image: Bitmap, row: Int, name: Int) {
        val x = if (rtl) 360f - AVATAR_X else AVATAR_X
        val colour = UIHelper.getColorForName(string(name))
        val seen = image.dp(x, TABS + ROW * row + AVATAR_Y)
        for (shift in listOf(0, 8, 16)) {
            assertTrue("row $row is not ${string(name)}", abs((seen shr shift and 255) - (colour shr shift and 255)) < 6)
        }
    }

    private var rtl = false

    private fun chatScene(swipe: ChatSwipe, direction: LayoutDirection = LayoutDirection.Ltr) {
        rtl = direction == LayoutDirection.Rtl
        set(ChatSwipe.KEY, swipe.key)
        scene(OnboardingPage.ORDER, direction)
        val before = at(CHOICE_FROM)
        assertChat(before, 1, R.string.tatrak_onboarding_anna)
        assertChat(before, 2, R.string.tatrak_onboarding_family)
        assertChat(before, 3, R.string.tatrak_onboarding_leo)
    }

    @Test
    fun theFolderChanges() {
        chatScene(ChatSwipe.FOLDERS)
        val end = at(1f)
        assertChat(end, 0, R.string.tatrak_onboarding_anna)
        assertChat(end, 1, R.string.tatrak_onboarding_leo)
    }

    @Test fun theArchivedChatLeaves() = theChatLeaves(ChatSwipe.ARCHIVE)

    @Test fun theDeletedChatLeaves() = theChatLeaves(ChatSwipe.DELETE)

    private fun theChatLeaves(swipe: ChatSwipe) {
        chatScene(swipe)
        assertUncovered()
        val end = at(1f)
        assertChat(end, 1, R.string.tatrak_onboarding_anna)
        assertChat(end, 2, R.string.tatrak_onboarding_leo)
    }

    @Test
    fun theUnreadCountGoesOut() {
        chatScene(ChatSwipe.READ)
        val before = badge(at(CHOICE_FROM))
        assertUncovered()
        val end = at(1f)
        assertChat(end, 2, R.string.tatrak_onboarding_family)
        assertTrue("no count at first", before > 100)
        assertEquals(0, badge(end))
    }

    /** Pin and mute come back with their mark. */
    @Test
    fun pinAndMuteLeaveTheChatWithItsMark() {
        for ((index, swipe) in listOf(ChatSwipe.PIN, ChatSwipe.MUTE).withIndex()) {
            if (index == 0) chatScene(swipe) else compose.runOnIdle { set(ChatSwipe.KEY, swipe.key) }
            val before = at(CHOICE_FROM)
            val end = at(1f)
            assertChat(end, 2, R.string.tatrak_onboarding_family)
            assertFalse("$swipe leaves no mark", before.sameAs(end))
        }
    }

    @Test
    fun rightToLeftTheChatMovesTheOtherWay() {
        chatScene(ChatSwipe.ARCHIVE, LayoutDirection.Rtl)
        assertUncovered()
    }

    /** Half way the row has uncovered the action's colour at the end of the line. */
    private fun assertUncovered() {
        val x = if (rtl) 4f else 356f
        val y = TABS + ROW * 2 + 6
        val plain = at(CHOICE_FROM).dp(x, y)
        assertNotEquals(plain, at(CHOICE_FROM + (1 - CHOICE_FROM) * DRAGGED).dp(x, y))
    }

    /** The saturated pixels at the end of the third row: its unread count. */
    private fun badge(image: Bitmap): Int {
        val scale = image.width / 360f
        var count = 0
        for (x in (300 * scale).toInt() until (352 * scale).toInt()) for (y in ((TABS + ROW * 2 + 36) * scale).toInt() until ((TABS + ROW * 3 - 4) * scale).toInt()) {
            val pixel = image.getPixel(x, y)
            if ((pixel and 255) - (pixel shr 16 and 255) > 60) count++
        }
        return count
    }

    /** Every option's last frame, by day and night. */
    @Test fun lastFramesByDay() = lastFrames(dark = false, name = "day")

    @Test fun lastFramesByNight() = lastFrames(dark = true, name = "night")

    private fun lastFrames(dark: Boolean, name: String) {
        compose.setContent { TatrakTheme(darkTheme = dark) { OnboardingScreen(OnboardingTour.CHOICES) {} } }
        for ((label, file) in
            listOf(
                string(R.string.tatrak_style_telegram) to "telegram",
                string(R.string.tatrak_style_slate_sea) to "slate",
                string(R.string.tatrak_style_glass) to "glass",
            )) frame(label, "looks_${file}_$name")
        next()
        for (method in SwipeMethod.entries) frame(reply(method), "reply_${method.key}_$name")
        next()
        for (swipe in listOf(ChatSwipe.FOLDERS, ChatSwipe.ARCHIVE, ChatSwipe.READ)) frame(chat(swipe), "chat_${swipe.key}_$name")
    }

    private fun frame(label: String, name: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tour_choice_$name.png")
    }

    /** The longest texts on a small screen with a large font: every option can be reached. */
    @Test
    @Config(qualifiers = "ru-w320dp-h533dp-xhdpi")
    fun smallScreenWithALargeFont() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f)) {
                TatrakTheme(darkTheme = false) { OnboardingScreen(OnboardingTour.CHOICES) {} }
            }
        }
        for (style in listOf(R.string.tatrak_style_telegram, R.string.tatrak_style_slate_sea, R.string.tatrak_style_glass)) {
            compose.onNodeWithText(string(style)).performScrollTo().assertIsDisplayed()
        }
        for (value in listOf("automatic", "light", "dark")) compose.onNodeWithText(theme(value)).performScrollTo().assertIsDisplayed()
        next()
        for (method in SwipeMethod.entries) compose.onNodeWithText(reply(method)).performScrollTo().assertIsDisplayed()
        next()
        for (swipe in listOf(ChatSwipe.FOLDERS, ChatSwipe.ARCHIVE, ChatSwipe.READ)) {
            compose.onNodeWithText(chat(swipe)).performScrollTo().assertIsDisplayed()
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tour_choice_small_large_font.png")
    }

    private companion object {
        /** Half way through a swipe, as a part of the scene or of its choice. */
        const val DRAGGED = 0.38f
        /** The reply is the first half of its scene, the way back the second. */
        const val REPLY_DRAGGED = DRAGGED / 2
        const val BACK_DRAGGED = 0.5f + DRAGGED / 2
        const val LIST = 0.82f
        /** Where the order scene comes to the chosen swipe. */
        const val CHOICE_FROM = 0.6f
        const val TABS = 48f
        const val ROW = 72f
        const val AVATAR_X = 37f
        const val AVATAR_Y = 16f
    }
}
