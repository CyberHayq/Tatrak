package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.activity.ActivityStore
import am.cyberhayq.chat.ui.accounts.AccountEntry
import am.cyberhayq.chat.ui.accounts.AccountStatus
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import eu.siacs.conversations.R
import eu.siacs.conversations.xmpp.Jid
import org.junit.Assert.assertEquals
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

    private var back: OnBackPressedDispatcher? = null

    /**
     * Floating: Glass with its dock; classic: Slate Sea's bar, the one classic layout with tabs ([hasMainTabs]). Without
     * [tab]: the Settings page's item; the default classic [items] have no Settings, so there Profile is the Settings page.
     */
    private fun show(
        floating: Boolean,
        dark: Boolean,
        tab: MainTab? = null,
        items: List<MainTab> =
            if (floating) listOf(MainTab.CHATS, MainTab.CALLS, MainTab.SETTINGS, MainTab.MEDIA, MainTab.PROFILE)
            else listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.MEDIA, MainTab.PROFILE),
        page: @Composable (dock: @Composable (BarBackdrop?) -> Unit) -> Unit,
    ) {
        DockItems.set(ApplicationProvider.getApplicationContext(), items)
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

    /** Activity as a main tab: no back arrow, its last row clear of the dock, the count on its item. */
    private fun activity(floating: Boolean, dark: Boolean, name: String) {
        val entries = (1..9).map { n ->
            val sender = Jid.of("contact$n@example.org")
            ActivityItem(ActivityStore.Entry("$n", "a", sender, false, sender, null, null, n.toLong()), "", null, canAct = true)
        }
        show(floating, dark, MainTab.ACTIVITY, listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS, MainTab.ACTIVITY, MainTab.PROFILE)) { dock ->
            CompositionLocalProvider(LocalActivityCount provides entries.size) {
                ActivityFeedScreen(emptyList(), loaded = true, onBack = {}, onAccount = {}, entries = entries, dock = dock)
            }
        }
        compose.onNodeWithContentDescription(ApplicationProvider.getApplicationContext<Application>().getString(R.string.tatrak_chat_back)).assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun activityFloating() = activity(floating = true, dark = false, "dock_activity_floating")

    @Test
    @Config(qualifiers = "+night")
    fun activityFloatingDark() = activity(floating = true, dark = true, "dock_activity_floating_dark")

    @Test
    fun activityClassic() = activity(floating = false, dark = false, "dock_activity_classic")

    @Test
    @Config(qualifiers = "+ru")
    fun activityFloatingRussian() = activity(floating = true, dark = false, "dock_activity_floating_ru")

    @Test
    @Config(qualifiers = "+hy")
    fun activityFloatingArmenian() = activity(floating = true, dark = false, "dock_activity_floating_hy")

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

    /** A recreated page starts with no files: the restored selection waits for them instead of being dropped. */
    @Test
    fun mediaSelectionOutlivesRecreation() {
        var state by mutableStateOf(media)
        val restore = StateRestorationTester(compose)
        restore.setContent { TatrakTheme { MediaBrowserScreen(state, NoMediaActions) } }
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))[0].performTouchInput { longClick() }
        compose.onNodeWithText("1").assertExists()
        state = MediaState(allChats = true)
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("1").assertExists()
        state = media
        compose.onNodeWithText("1").assertExists()
        // a load without the file drops it
        state = media.copy(items = media.items.drop(1))
        compose.onNodeWithText("1").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+night")
    fun mediaFloatingDark() = mediaSelected(floating = true, dark = true, "dock_media_floating_dark")

    @Test
    fun mediaClassic() = mediaSelected(floating = false, dark = false, "dock_media_classic")

    @Test
    @Config(qualifiers = "+night")
    fun mediaClassicDark() = mediaSelected(floating = false, dark = true, "dock_media_classic_dark")

    private val online = AccountEntry("a", "ani@tatrak.am", "Online", AccountStatus.CONNECTED, enabled = true)

    private fun profile(floating: Boolean, dark: Boolean, name: String) {
        // a bar with a Settings item, so the classic one's Profile is My profile too
        show(floating, dark, MainTab.PROFILE, listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.SETTINGS, MainTab.PROFILE)) {
            val items = DockItems.remember()
            ProfilePage(ani, online, {}, {}, it, menu = menuSections(NoListActions, items, {}, true, {}, 3), onToggleTheme = {})
        }
        compose.onNodeWithText("Online").assertExists()
        compose.onNodeWithText("Edit account").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun profileFloating() = profile(floating = true, dark = false, "dock_profile_floating")

    @Test
    @Config(qualifiers = "+night")
    fun profileFloatingDark() = profile(floating = true, dark = true, "dock_profile_floating_dark")

    @Test
    fun profileClassic() = profile(floating = false, dark = false, "dock_profile_classic")

    @Test
    @Config(qualifiers = "+night")
    fun profileClassicDark() = profile(floating = false, dark = true, "dock_profile_classic_dark")

    /** Several accounts on "All accounts": no account's status, and the account list as the only action. */
    @Test
    fun profileAllAccounts() {
        var all = 0
        show(floating = true, dark = false, MainTab.PROFILE) { ProfilePage(AccountHeader("Ani", "ani@tatrak.am", null, all = true), null, {}, { all++ }, it) }
        compose.onNodeWithText("ani@tatrak.am").assertDoesNotExist()
        compose.onNodeWithText("Edit account").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_profile_all_accounts.png")
        compose.onNodeWithText("All accounts").assertExists()
        compose.onNodeWithText("Choose account").performClick()
        assertEquals(1, all)
    }

    /** No account at all: the "All accounts" header over the account list's action, not a blank one. */
    @Test
    fun profileNoAccounts() {
        show(floating = true, dark = false, MainTab.PROFILE) { ProfilePage(null, null, {}, {}, it, loaded = true) }
        compose.onNodeWithText("All accounts").assertExists()
        compose.onNodeWithText("Choose account").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_profile_no_accounts.png")
    }
}
