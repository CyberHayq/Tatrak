package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.ui.fragment.settings.settingsSections
import am.cyberhayq.chat.ui.media.MediaActions
import am.cyberhayq.chat.ui.media.MediaBrowserScreen
import am.cyberhayq.chat.ui.media.MediaItem
import am.cyberhayq.chat.ui.media.MediaState
import am.cyberhayq.chat.ui.media.MediaTab
import android.graphics.Bitmap
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import eu.siacs.conversations.R
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The dock's own pages ([SettingsPage] and the rest) with the floating dock and the classic bar. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DockPagesScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private val ani = AccountHeader("Ani", "ani@tatrak.am", null)

    /** Floating: Glass with its dock; classic: Slate Sea's bar, the one classic layout with tabs ([hasMainTabs]). */
    private var back: OnBackPressedDispatcher? = null

    /** Without [tab]: the Settings page's own (the classic bar's Profile is Settings while the bar has no Settings item). */
    private fun show(floating: Boolean, dark: Boolean, tab: MainTab? = null, page: @Composable (dock: @Composable (BarBackdrop?) -> Unit) -> Unit) {
        // floating: a dock with a Settings item of its own; classic: the default, where Profile stands for Settings
        if (floating) DockItems.set(ApplicationProvider.getApplicationContext(), listOf(MainTab.CHATS, MainTab.CALLS, MainTab.SETTINGS, MainTab.MEDIA, MainTab.PROFILE))
        else DockItems.set(ApplicationProvider.getApplicationContext(), listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.MEDIA, MainTab.PROFILE))
        compose.setContent {
            TatrakTheme(
                darkTheme = dark,
                style = if (floating) TatrakStyle.GLASS else TatrakStyle.SLATE_SEA,
                floatingBars = floating,
                barBlur = BarBlur.OFF,
            ) {
                back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                page { backdrop -> TabDock(tab ?: if (floating) MainTab.SETTINGS else MainTab.PROFILE, ani, {}, backdrop) }
            }
        }
    }

    @Composable
    private fun Settings(dock: @Composable (BarBackdrop?) -> Unit) {
        val context = LocalContext.current
        SettingsPage(ani, {}, { settingsSections(context) {} }, dock)
    }

    @Test
    fun settingsFloating() {
        show(floating = true, dark = false) { Settings(it) }
        compose.onNodeWithText("ani@tatrak.am").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_settings_floating.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun settingsFloatingDark() {
        show(floating = true, dark = true) { Settings(it) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_settings_floating_dark.png")
    }

    @Test
    fun settingsClassic() {
        show(floating = false, dark = false) { Settings(it) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_settings_classic.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun settingsClassicDark() {
        show(floating = false, dark = true) { Settings(it) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_settings_classic_dark.png")
    }

    private object NoMediaActions : MediaActions {
        override fun back() {}

        override fun open(key: String) {}

        override fun share(keys: Set<String>) {}

        override fun save(keys: Set<String>) {}

        override fun delete(keys: Set<String>) {}

        override fun canSave(keys: Set<String>) = true

        override suspend fun thumbnail(key: String, sizePx: Int): Bitmap? =
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
                eraseColor(listOf(0xFF8E7CC3.toInt(), 0xFF6FA8DC.toInt(), 0xFF93C47D.toInt())[key.hashCode().mod(3)])
            }
    }

    private val media =
        MediaState((1..14).map { MediaItem("m$it", MediaTab.MEDIA, "IMG_$it.jpg", "", R.drawable.ic_image_48dp, video = it == 2, thumbnail = true) }, loaded = true, allChats = true)

    /** The Media page with its first file selected by a long press. */
    private fun mediaSelected(floating: Boolean, dark: Boolean, name: String) {
        show(floating, dark, MainTab.MEDIA) { MediaBrowserScreen(media, NoMediaActions, dock = it) }
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))[0].performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    /** The first Back clears the selection; only the next one is the tabs' (to Chats). */
    @Test
    fun mediaFloating() {
        mediaSelected(floating = true, dark = false, "dock_media_floating")
        // the selection bar's title: the count
        compose.onNodeWithText("1").assertExists()
        compose.runOnIdle { back!!.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("1").assertDoesNotExist()
        assertFalse(back!!.hasEnabledCallbacks())
    }

    @Test
    @Config(qualifiers = "+night")
    fun mediaFloatingDark() = mediaSelected(floating = true, dark = true, "dock_media_floating_dark")

    @Test
    fun mediaClassic() = mediaSelected(floating = false, dark = false, "dock_media_classic")

    @Test
    @Config(qualifiers = "+night")
    fun mediaClassicDark() = mediaSelected(floating = false, dark = true, "dock_media_classic_dark")
}
